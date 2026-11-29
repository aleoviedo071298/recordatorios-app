package com.oviedo.recordatorios.data.remote.firestore

/**
 * Contrato de la fuente remota. La sincronización depende de esta
 * interfaz y no de Firestore directamente, así se puede probar con un
 * doble de prueba.
 */
interface RemotoRecordatorios {

    /**
     * Escribe el documento solo si su versión en el servidor sigue siendo
     * [versionEsperada]. Si [operacionId] ya fue aplicada, no escribe de
     * nuevo y devuelve la versión actual (reintento idempotente).
     *
     * @return la versión remota confirmada.
     * @throws ConflictoVersionException si el documento cambió en el servidor.
     * @throws ErrorRemotoException ante fallos de red, permisos o sesión.
     */
    suspend fun guardarConVersion(
        uid: String,
        reminderId: String,
        recordatorio: RecordatorioFirestoreDto,
        versionEsperada: Long,
        operacionId: String
    ): Long

    /** Todos los documentos del usuario, leídos del servidor. */
    suspend fun obtenerTodos(uid: String): List<Pair<String, RecordatorioFirestoreDto>>

    /** Un documento leído del servidor, o null si no existe. */
    suspend fun obtenerPorId(uid: String, reminderId: String): RecordatorioFirestoreDto?
}

/** Cómo debe reaccionar la sincronización ante un fallo remoto. */
enum class TipoErrorRemoto {
    /** Sin red, timeout o servidor no disponible: se reintenta más tarde. */
    TEMPORAL,

    /** El servidor rechazó el dato (permisos, formato): reintentar no lo arregla. */
    PERMANENTE,

    /** La sesión ya no es válida: hay que detener la sincronización. */
    SESION
}

class ErrorRemotoException(
    val tipo: TipoErrorRemoto,
    mensaje: String,
    causa: Throwable? = null
) : RuntimeException(mensaje, causa)
