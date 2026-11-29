package com.oviedo.recordatorios.data.sync

import android.util.Log
import com.oviedo.recordatorios.data.local.ConflictoDao
import com.oviedo.recordatorios.data.local.RecordatorioDao
import com.oviedo.recordatorios.data.local.RecordatorioEntity
import com.oviedo.recordatorios.data.mapper.toFirestoreDto
import com.oviedo.recordatorios.data.remote.firestore.ConflictoVersionException
import com.oviedo.recordatorios.data.remote.firestore.ErrorRemotoException
import com.oviedo.recordatorios.data.remote.firestore.RemotoRecordatorios
import com.oviedo.recordatorios.data.remote.firestore.TipoErrorRemoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Envía a Firestore los cambios pendientes de una cuenta.
 *
 * Cada cambio local tiene un operacionPendienteId. La escritura remota es
 * una transacción que compara versionRemota y guarda ultimaOperacionId:
 * si el envío se repite (reintento, app cerrada antes de confirmar), el
 * servidor reconoce la operación y no la aplica dos veces.
 *
 * - Error temporal: se corta y se reintenta más tarde.
 * - Rechazo permanente: el registro queda con error y se sigue con el resto.
 * - Conflicto: se registra para que la persona elija una versión.
 */
class SincronizadorFirestore(
    private val dao: RecordatorioDao,
    private val conflictos: ConflictoDao,
    private val remoto: RemotoRecordatorios,
    private val uidActual: () -> String?,
    private val reloj: () -> Long = System::currentTimeMillis
) {

    suspend fun sincronizar(uid: String): ResultadoFirestoreSync = mutex.withLock {
        if (uid.isBlank() || uidActual() != uid) {
            return@withLock ResultadoFirestoreSync.SESION_INVALIDA
        }

        for (pendiente in dao.obtenerPendientesPorUsuario(uid)) {
            if (uidActual() != uid) return@withLock ResultadoFirestoreSync.SESION_INVALIDA

            when (enviar(uid, pendiente)) {
                Envio.CONFIRMADO, Envio.RECHAZADO, Envio.EN_CONFLICTO, Envio.OMITIDO -> Unit
                Envio.TEMPORAL -> return@withLock ResultadoFirestoreSync.REINTENTAR
                Envio.SESION -> return@withLock ResultadoFirestoreSync.SESION_INVALIDA
            }
        }

        if (dao.contarPendientesPorUsuario(uid) == 0) {
            ResultadoFirestoreSync.COMPLETADO
        } else {
            // Hubo cambios nuevos durante el envío: se procesan en el próximo intento.
            ResultadoFirestoreSync.REINTENTAR
        }
    }

    private enum class Envio { CONFIRMADO, RECHAZADO, EN_CONFLICTO, OMITIDO, TEMPORAL, SESION }

    private suspend fun enviar(uid: String, pendiente: RecordatorioEntity): Envio {
        if (pendiente.operacionPendienteId.isBlank()) {
            dao.asignarOperacionPendiente(pendiente.id, uid, UUID.randomUUID().toString())
        }

        // Se relee para trabajar con la versión vigente y su operación.
        val registro = dao.obtenerEntidad(pendiente.id, uid) ?: return Envio.OMITIDO
        val reminderId = registro.idRemoto
        if (!registro.pendienteSincronizacion ||
            registro.errorSincronizacion != null ||
            registro.operacionPendienteId.isBlank() ||
            reminderId.isNullOrBlank()
        ) {
            return Envio.OMITIDO
        }

        return try {
            val nuevaVersion = remoto.guardarConVersion(
                uid = uid,
                reminderId = reminderId,
                recordatorio = registro.toFirestoreDto(),
                versionEsperada = registro.versionRemota,
                operacionId = registro.operacionPendienteId
            )
            confirmar(uid, registro, nuevaVersion)
            Envio.CONFIRMADO

        } catch (e: CancellationException) {
            throw e

        } catch (e: ConflictoVersionException) {
            resolverConflictoDetectado(uid, registro, reminderId)

        } catch (e: ErrorRemotoException) {
            when (e.tipo) {
                TipoErrorRemoto.TEMPORAL -> {
                    log("Error temporal id=${registro.id}: ${e.message}")
                    Envio.TEMPORAL
                }
                TipoErrorRemoto.PERMANENTE -> {
                    dao.marcarError(
                        registro.id, uid, registro.versionLocal,
                        "El servidor rechazó el cambio (${e.message})."
                    )
                    log("Rechazo permanente id=${registro.id}: ${e.message}")
                    Envio.RECHAZADO
                }
                TipoErrorRemoto.SESION -> Envio.SESION
            }

        } catch (e: Exception) {
            log("Error inesperado id=${registro.id}: ${e.message}")
            Envio.TEMPORAL
        }
    }

    private suspend fun confirmar(uid: String, registro: RecordatorioEntity, nuevaVersion: Long) {
        val confirmadas = dao.confirmarSincronizacion(
            id = registro.id,
            uid = uid,
            versionLocal = registro.versionLocal,
            versionEsperada = registro.versionRemota,
            versionRemota = nuevaVersion
        )
        if (confirmadas == 0) {
            // Se modificó durante el envío: se guarda la versión aceptada y
            // el cambio nuevo queda pendiente con su propia operación.
            dao.registrarVersionConfirmada(
                id = registro.id,
                uid = uid,
                versionEnviada = registro.versionLocal,
                versionEsperada = registro.versionRemota,
                nuevaVersion = nuevaVersion
            )
        }
        log("Confirmado id=${registro.id} version=$nuevaVersion filas=$confirmadas")
    }

    /**
     * La versión remota no es la esperada. Si el servidor ya tiene esta misma
     * operación (se aplicó pero no llegó a confirmarse), se confirma. Si no,
     * otra sesión cambió el documento y es un conflicto real.
     */
    private suspend fun resolverConflictoDetectado(
        uid: String,
        registro: RecordatorioEntity,
        reminderId: String
    ): Envio {
        val actual = try {
            remoto.obtenerPorId(uid, reminderId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErrorRemotoException) {
            return if (e.tipo == TipoErrorRemoto.SESION) Envio.SESION else Envio.TEMPORAL
        } catch (e: Exception) {
            return Envio.TEMPORAL
        } ?: return Envio.TEMPORAL

        if (actual.ultimaOperacionId == registro.operacionPendienteId) {
            confirmar(uid, registro, actual.versionRemota)
            return Envio.CONFIRMADO
        }

        val ahora = reloj()
        val actualizados = conflictos.actualizarAbierto(
            uid = uid,
            reminderId = reminderId,
            tituloLocal = registro.titulo,
            tituloRemoto = actual.titulo,
            fecha = ahora
        )
        if (actualizados == 0) {
            conflictos.registrarSiNoExiste(
                uid = uid,
                reminderId = reminderId,
                tituloLocal = registro.titulo,
                tituloRemoto = actual.titulo,
                fecha = ahora
            )
        }
        dao.marcarError(
            registro.id, uid, registro.versionLocal,
            "Conflicto: el recordatorio cambió en otro dispositivo."
        )
        log("Conflicto id=${registro.id} remota=${actual.versionRemota} local=${registro.versionRemota}")
        return Envio.EN_CONFLICTO
    }

    private fun log(mensaje: String) {
        try {
            Log.d("SYNC_FIRESTORE", mensaje)
        } catch (_: RuntimeException) {
            // android.util.Log no está disponible en pruebas unitarias de la JVM.
        }
    }

    private companion object {
        /** Compartido: nunca dos sincronizaciones al mismo tiempo en el proceso. */
        val mutex = Mutex()
    }
}
