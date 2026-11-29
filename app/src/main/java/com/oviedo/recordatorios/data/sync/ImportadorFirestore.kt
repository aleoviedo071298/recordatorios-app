package com.oviedo.recordatorios.data.sync

import androidx.room.withTransaction
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.mapper.toEntityRemota
import com.oviedo.recordatorios.data.remote.firestore.ErrorRemotoException
import com.oviedo.recordatorios.data.remote.firestore.RemotoRecordatorios
import com.oviedo.recordatorios.data.remote.firestore.TipoErrorRemoto
import kotlinx.coroutines.CancellationException

/**
 * Descarga los recordatorios de la cuenta y los guarda en Room. Así se
 * recuperan los datos en otro dispositivo o después de reinstalar.
 *
 * - Un registro nuevo se inserta (IGNORE sobre el índice único de idRemoto).
 * - Uno existente se actualiza solo si no tiene cambios locales sin enviar
 *   y si la versión del servidor es más nueva.
 * - Un documento inválido se descarta.
 */
class ImportadorFirestore(
    private val database: RecordatoriosDatabase,
    private val remoto: RemotoRecordatorios,
    private val uidActual: () -> String?
) {

    enum class Resultado { COMPLETADO, REINTENTAR, SESION_INVALIDA }

    data class Resumen(val nuevos: Int, val actualizados: Int, val descartados: Int)

    var ultimoResumen: Resumen? = null
        private set

    suspend fun importar(uid: String): Resultado {
        if (uid.isBlank() || uidActual() != uid) return Resultado.SESION_INVALIDA

        val documentos = try {
            remoto.obtenerTodos(uid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErrorRemotoException) {
            return when (e.tipo) {
                TipoErrorRemoto.SESION -> Resultado.SESION_INVALIDA
                TipoErrorRemoto.PERMANENTE -> Resultado.COMPLETADO
                TipoErrorRemoto.TEMPORAL -> Resultado.REINTENTAR
            }
        } catch (e: Exception) {
            return Resultado.REINTENTAR
        }

        val dao = database.recordatorioDao()
        var nuevos = 0
        var actualizados = 0
        var descartados = 0

        val sesionVigente = database.withTransaction {
            // Si la sesión cambió durante la descarga, no se guarda nada.
            if (uidActual() != uid) return@withTransaction false

            for ((reminderId, dto) in documentos) {
                val remota = dto.toEntityRemota(uid, reminderId)
                if (remota == null) {
                    descartados++
                    continue
                }

                val local = dao.obtenerPorIdRemoto(uid, reminderId)
                if (local == null) {
                    if (dao.insertarSiNoExiste(remota) > 0) nuevos++
                } else if (!local.pendienteSincronizacion) {
                    actualizados += dao.aplicarCambioRemoto(
                        id = local.id,
                        uid = uid,
                        titulo = remota.titulo,
                        descripcion = remota.descripcion,
                        categoria = remota.categoria,
                        prioridad = remota.prioridad,
                        estado = remota.estado,
                        fecha = remota.fecha,
                        eliminado = remota.eliminado,
                        versionRemota = remota.versionRemota
                    )
                }
                // Con cambios locales pendientes gana la versión local; si el
                // servidor cambió, el envío lo detecta como conflicto.
            }
            true
        }

        ultimoResumen = Resumen(nuevos, actualizados, descartados)
        return if (sesionVigente) Resultado.COMPLETADO else Resultado.SESION_INVALIDA
    }
}
