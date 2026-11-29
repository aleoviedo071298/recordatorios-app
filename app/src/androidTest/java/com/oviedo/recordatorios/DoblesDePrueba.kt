package com.oviedo.recordatorios

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.remote.firestore.ConflictoVersionException
import com.oviedo.recordatorios.data.remote.firestore.ErrorRemotoException
import com.oviedo.recordatorios.data.remote.firestore.RecordatorioFirestoreDto
import com.oviedo.recordatorios.data.remote.firestore.RemotoRecordatorios
import com.oviedo.recordatorios.data.remote.firestore.TipoErrorRemoto
import com.oviedo.recordatorios.data.sync.ProgramadorSync
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

fun baseEnMemoria(): RecordatoriosDatabase =
    Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        RecordatoriosDatabase::class.java
    ).allowMainThreadQueries().build()

/** Sesión controlada por la prueba (reemplaza a Firebase Auth). */
class SesionFalsa(uid: String?) {
    val flujo = MutableStateFlow(uid)
    val actual: () -> String? = { flujo.value }
}

/**
 * Firestore simulado con la misma lógica que FirestoreRecordatoriosDataSource:
 * versión remota, ultimaOperacionId y una colección por usuario.
 */
class RemotoFalso(private val sesion: () -> String?) : RemotoRecordatorios {

    /** uid -> (reminderId -> documento) */
    val documentos = mutableMapOf<String, MutableMap<String, RecordatorioFirestoreDto>>()
    var escrituras = 0

    /** Falla antes de escribir (sin red, timeout o rechazo). */
    var errorAntesDeEscribir: TipoErrorRemoto? = null

    /** Escribe y después falla: simula que la app se cerró antes de confirmar. */
    var errorDespuesDeEscribir = false

    var errorAlLeer: TipoErrorRemoto? = null

    private fun verificar(uid: String) {
        if (sesion() != uid) throw ErrorRemotoException(TipoErrorRemoto.SESION, "Otra cuenta")
    }

    /** Simula una modificación hecha desde otro dispositivo. */
    fun modificarDesdeOtroDispositivo(uid: String, reminderId: String, titulo: String) {
        val actual = documentos.getValue(uid).getValue(reminderId)
        documentos.getValue(uid)[reminderId] = actual.copy(
            titulo = titulo,
            versionRemota = actual.versionRemota + 1,
            ultimaOperacionId = "otro-dispositivo-${actual.versionRemota + 1}"
        )
    }

    override suspend fun guardarConVersion(
        uid: String,
        reminderId: String,
        recordatorio: RecordatorioFirestoreDto,
        versionEsperada: Long,
        operacionId: String
    ): Long {
        verificar(uid)
        errorAntesDeEscribir?.let { throw ErrorRemotoException(it, it.name) }

        val coleccion = documentos.getOrPut(uid) { mutableMapOf() }
        val actual = coleccion[reminderId]
        if (actual != null && actual.ultimaOperacionId == operacionId) {
            return actual.versionRemota
        }
        val versionActual = actual?.versionRemota ?: 0L
        if (versionActual != versionEsperada) throw ConflictoVersionException()

        val nueva = versionActual + 1
        coleccion[reminderId] = recordatorio.copy(versionRemota = nueva, ultimaOperacionId = operacionId)
        escrituras++

        if (errorDespuesDeEscribir) {
            errorDespuesDeEscribir = false
            throw ErrorRemotoException(TipoErrorRemoto.TEMPORAL, "Conexión cortada")
        }
        return nueva
    }

    override suspend fun obtenerTodos(uid: String): List<Pair<String, RecordatorioFirestoreDto>> {
        verificar(uid)
        errorAlLeer?.let { throw ErrorRemotoException(it, it.name) }
        return documentos[uid].orEmpty().map { it.key to it.value }
    }

    override suspend fun obtenerPorId(uid: String, reminderId: String): RecordatorioFirestoreDto? {
        verificar(uid)
        errorAlLeer?.let { throw ErrorRemotoException(it, it.name) }
        return documentos[uid]?.get(reminderId)
    }
}

class ProgramadorFalso : ProgramadorSync {
    val programados = mutableListOf<String>()
    val cancelados = mutableListOf<String>()
    override fun programar(uid: String) { programados += uid }
    override fun cancelar(uid: String) { cancelados += uid }
    override fun observarEnCurso(uid: String): Flow<Boolean> = flowOf(false)
}
