package com.oviedo.recordatorios.data.sync

import androidx.room.withTransaction
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.mapper.toEntityRemota
import com.oviedo.recordatorios.data.remote.firestore.RemotoRecordatorios
import java.util.UUID

/**
 * Resuelve un conflicto con la versión que elige la persona.
 *
 * - Conservar local: se toma como base la versión remota leída ahora y el
 *   cambio local se vuelve a enviar. Si el servidor cambia otra vez antes
 *   del envío, la transacción lo detecta y se genera un conflicto nuevo:
 *   nunca se pisa en silencio una modificación remota posterior.
 * - Conservar remota: Room toma los datos del servidor y el registro queda
 *   sincronizado.
 */
class ResolverConflictos(
    private val database: RecordatoriosDatabase,
    private val remoto: RemotoRecordatorios,
    private val uidActual: () -> String?
) {
    private fun verificarSesion(uid: String) {
        check(uid.isNotBlank() && uidActual() == uid) { "La sesión cambió" }
    }

    suspend fun resolver(uid: String, conflictoId: Int, conservarLocal: Boolean) {
        verificarSesion(uid)

        val conflictosDao = database.conflictoDao()
        val dao = database.recordatorioDao()

        val conflicto = conflictosDao.obtenerConflicto(conflictoId, uid)
            ?: error("El conflicto ya fue resuelto")
        val reminderId = conflicto.recordatorioRemotoId

        // Se lee la versión remota actual, no la que se guardó al detectar el conflicto.
        val remotoActual = remoto.obtenerPorId(uid, reminderId)
            ?: error("El recordatorio ya no existe en el servidor")
        val remota = remotoActual.toEntityRemota(uid, reminderId)
            ?: error("La versión remota no es válida")

        verificarSesion(uid)

        database.withTransaction {
            verificarSesion(uid)

            conflictosDao.obtenerConflicto(conflictoId, uid)
                ?: error("El conflicto ya fue resuelto")

            val local = dao.obtenerPorIdRemoto(uid, reminderId)
                ?: error("Registro local no encontrado")

            if (local.pendienteSincronizacion) {
                val filas = if (conservarLocal) {
                    dao.conservarVersionLocal(
                        uid = uid,
                        reminderId = reminderId,
                        versionEsperada = local.versionLocal,
                        versionRemota = remotoActual.versionRemota,
                        operacionId = UUID.randomUUID().toString()
                    )
                } else {
                    dao.conservarVersionRemota(
                        uid = uid,
                        reminderId = reminderId,
                        versionEsperada = local.versionLocal,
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
                check(filas == 1) { "El recordatorio cambió. Volvé a intentarlo." }
            }
            // Si ya no tenía cambios pendientes, el conflicto quedó sin efecto.

            check(conflictosDao.marcarResuelto(conflictoId, uid) == 1) {
                "El conflicto ya fue resuelto"
            }
        }
    }
}
