package com.oviedo.recordatorios.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Todas las consultas reciben el uid y filtran por usuarioId: una sesión
 * nunca puede leer ni modificar filas de otra cuenta guardadas en el
 * mismo dispositivo.
 */
@Dao
interface RecordatorioDao {

    // ---------- Escritura local ----------

    @Insert
    suspend fun insertar(recordatorio: RecordatorioEntity): Long

    /** Inserta un registro descargado; si su idRemoto ya existe, no hace nada. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertarSiNoExiste(recordatorio: RecordatorioEntity): Long

    /**
     * Modifica un recordatorio solo si nadie lo cambió desde que se leyó
     * (versionLocal). Cada cambio genera una operación nueva para enviar.
     */
    @Query("""
        UPDATE recordatorios
        SET titulo = :titulo,
            descripcion = :descripcion,
            categoria = :categoria,
            prioridad = :prioridad,
            estado = :estado,
            pendienteSincronizacion = 1,
            errorSincronizacion = NULL,
            versionLocal = versionLocal + 1,
            operacionPendienteId = :operacionId
        WHERE id = :id
          AND usuarioId = :uid
          AND eliminado = 0
          AND versionLocal = :versionEsperada
    """)
    suspend fun actualizarPorUsuario(
        id: Int,
        uid: String,
        versionEsperada: Long,
        titulo: String,
        descripcion: String?,
        categoria: String,
        prioridad: String,
        estado: String,
        operacionId: String
    ): Int

    /** Borrado lógico: queda pendiente hasta que Firestore lo confirme. */
    @Query("""
        UPDATE recordatorios
        SET eliminado = 1,
            pendienteSincronizacion = 1,
            errorSincronizacion = NULL,
            versionLocal = versionLocal + 1,
            operacionPendienteId = :operacionId
        WHERE id = :id
          AND usuarioId = :uid
          AND eliminado = 0
          AND versionLocal = :versionEsperada
    """)
    suspend fun eliminarPorUsuarioYVersion(
        id: Int,
        uid: String,
        versionEsperada: Long,
        operacionId: String
    ): Int

    // ---------- Consultas observadas por la interfaz ----------

    @Query("""
        SELECT * FROM recordatorios
        WHERE usuarioId = :uid AND eliminado = 0
        ORDER BY fecha DESC
    """)
    fun observarPorUsuario(uid: String): Flow<List<RecordatorioEntity>>

    /** Filtro por estado dentro de la cuenta (por ejemplo, solo los completados). */
    @Query("""
        SELECT * FROM recordatorios
        WHERE usuarioId = :uid AND estado = :estado AND eliminado = 0
        ORDER BY fecha DESC
    """)
    fun filtrarPorEstado(uid: String, estado: String): Flow<List<RecordatorioEntity>>

    @Query("""
        SELECT * FROM recordatorios
        WHERE id = :id AND usuarioId = :uid AND eliminado = 0
    """)
    fun obtenerPorIdYUsuario(id: Int, uid: String): Flow<RecordatorioEntity?>

    @Query("""
        SELECT COUNT(*) FROM recordatorios
        WHERE usuarioId = :uid
          AND pendienteSincronizacion = 1
          AND errorSincronizacion IS NULL
    """)
    fun observarCantidadPendientes(uid: String): Flow<Int>

    @Query("""
        SELECT COUNT(*) FROM recordatorios
        WHERE usuarioId = :uid AND errorSincronizacion IS NOT NULL
    """)
    fun observarCantidadConError(uid: String): Flow<Int>

    // ---------- Sincronización ----------

    /**
     * Cambios para enviar. Los rechazados o en conflicto quedan fuera hasta
     * que se reintenten o se resuelvan, así no bloquean al resto.
     */
    @Query("""
        SELECT * FROM recordatorios
        WHERE usuarioId = :uid
          AND pendienteSincronizacion = 1
          AND errorSincronizacion IS NULL
        ORDER BY id
    """)
    suspend fun obtenerPendientesPorUsuario(uid: String): List<RecordatorioEntity>

    @Query("""
        SELECT COUNT(*) FROM recordatorios
        WHERE usuarioId = :uid
          AND pendienteSincronizacion = 1
          AND errorSincronizacion IS NULL
    """)
    suspend fun contarPendientesPorUsuario(uid: String): Int

    /** Incluye registros eliminados lógicamente. */
    @Query("""
        SELECT * FROM recordatorios
        WHERE usuarioId = :uid AND idRemoto = :reminderId
        LIMIT 1
    """)
    suspend fun obtenerPorIdRemoto(uid: String, reminderId: String): RecordatorioEntity?

    @Query("""
        SELECT * FROM recordatorios
        WHERE id = :id AND usuarioId = :uid
        LIMIT 1
    """)
    suspend fun obtenerEntidad(id: Int, uid: String): RecordatorioEntity?

    @Query("""
        UPDATE recordatorios
        SET operacionPendienteId = :operacionId
        WHERE id = :id
          AND usuarioId = :uid
          AND pendienteSincronizacion = 1
          AND operacionPendienteId = ''
    """)
    suspend fun asignarOperacionPendiente(id: Int, uid: String, operacionId: String): Int

    /**
     * Confirma el envío solo si el registro no cambió mientras se enviaba
     * (misma versionLocal) y si nadie más actualizó la versión remota.
     */
    @Query("""
        UPDATE recordatorios
        SET pendienteSincronizacion = 0,
            errorSincronizacion = NULL,
            versionRemota = :versionRemota,
            operacionPendienteId = ''
        WHERE id = :id
          AND usuarioId = :uid
          AND versionLocal = :versionLocal
          AND versionRemota = :versionEsperada
          AND pendienteSincronizacion = 1
    """)
    suspend fun confirmarSincronizacion(
        id: Int,
        uid: String,
        versionLocal: Long,
        versionEsperada: Long,
        versionRemota: Long
    ): Int

    /**
     * El servidor aceptó una versión anterior, pero el registro cambió
     * durante el envío: se guarda la nueva versión remota y el registro
     * sigue pendiente para enviar el cambio más reciente.
     */
    @Query("""
        UPDATE recordatorios
        SET versionRemota = :nuevaVersion
        WHERE id = :id
          AND usuarioId = :uid
          AND pendienteSincronizacion = 1
          AND versionLocal > :versionEnviada
          AND versionRemota = :versionEsperada
    """)
    suspend fun registrarVersionConfirmada(
        id: Int,
        uid: String,
        versionEnviada: Long,
        versionEsperada: Long,
        nuevaVersion: Long
    ): Int

    /** Rechazo permanente o conflicto: el registro sale de la cola de envío. */
    @Query("""
        UPDATE recordatorios
        SET errorSincronizacion = :mensaje
        WHERE id = :id AND usuarioId = :uid AND versionLocal = :versionEnviada
    """)
    suspend fun marcarError(id: Int, uid: String, versionEnviada: Long, mensaje: String): Int

    /**
     * Vuelve a poner en cola los rechazados de la cuenta. Los que tienen un
     * conflicto abierto no se tocan: se resuelven desde la pantalla de conflictos.
     */
    @Query("""
        UPDATE recordatorios
        SET errorSincronizacion = NULL
        WHERE usuarioId = :uid
          AND errorSincronizacion IS NOT NULL
          AND (idRemoto IS NULL OR idRemoto NOT IN (
              SELECT recordatorioRemotoId FROM conflictos
              WHERE usuarioId = :uid AND resuelto = 0
          ))
    """)
    suspend fun limpiarErrores(uid: String): Int

    /**
     * Aplica un cambio descargado solo si no hay cambios locales sin enviar
     * y si la versión del servidor es más nueva que la conocida.
     */
    @Query("""
        UPDATE recordatorios
        SET titulo = :titulo,
            descripcion = :descripcion,
            categoria = :categoria,
            prioridad = :prioridad,
            estado = :estado,
            fecha = :fecha,
            eliminado = :eliminado,
            versionRemota = :versionRemota
        WHERE id = :id
          AND usuarioId = :uid
          AND pendienteSincronizacion = 0
          AND versionRemota < :versionRemota
    """)
    suspend fun aplicarCambioRemoto(
        id: Int,
        uid: String,
        titulo: String,
        descripcion: String?,
        categoria: String,
        prioridad: String,
        estado: String,
        fecha: Long,
        eliminado: Boolean,
        versionRemota: Long
    ): Int

    // ---------- Resolución de conflictos ----------

    @Query("""
        UPDATE recordatorios
        SET versionRemota = :versionRemota,
            operacionPendienteId = :operacionId,
            pendienteSincronizacion = 1,
            errorSincronizacion = NULL
        WHERE usuarioId = :uid
          AND idRemoto = :reminderId
          AND versionLocal = :versionEsperada
          AND pendienteSincronizacion = 1
    """)
    suspend fun conservarVersionLocal(
        uid: String,
        reminderId: String,
        versionEsperada: Long,
        versionRemota: Long,
        operacionId: String
    ): Int

    @Query("""
        UPDATE recordatorios
        SET titulo = :titulo,
            descripcion = :descripcion,
            categoria = :categoria,
            prioridad = :prioridad,
            estado = :estado,
            fecha = :fecha,
            eliminado = :eliminado,
            pendienteSincronizacion = 0,
            errorSincronizacion = NULL,
            versionRemota = :versionRemota,
            versionLocal = versionLocal + 1,
            operacionPendienteId = ''
        WHERE usuarioId = :uid
          AND idRemoto = :reminderId
          AND versionLocal = :versionEsperada
          AND pendienteSincronizacion = 1
    """)
    suspend fun conservarVersionRemota(
        uid: String,
        reminderId: String,
        versionEsperada: Long,
        titulo: String,
        descripcion: String?,
        categoria: String,
        prioridad: String,
        estado: String,
        fecha: Long,
        eliminado: Boolean,
        versionRemota: Long
    ): Int
}
