package com.oviedo.recordatorios.data.local

import androidx.room.Dao
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConflictoDao {

    @Query("""
        SELECT * FROM conflictos
        WHERE usuarioId = :uid AND resuelto = 0
        ORDER BY fechaDeteccion DESC
    """)
    fun observarPendientes(uid: String): Flow<List<ConflictoEntity>>

    @Query("""
        SELECT * FROM conflictos
        WHERE id = :id AND usuarioId = :uid AND resuelto = 0
        LIMIT 1
    """)
    suspend fun obtenerConflicto(id: Int, uid: String): ConflictoEntity?

    @Query("""
        SELECT COUNT(*) FROM conflictos
        WHERE usuarioId = :uid AND resuelto = 0
    """)
    suspend fun contarConflictos(uid: String): Int

    @Query("""
        UPDATE conflictos
        SET resuelto = 1
        WHERE id = :id AND usuarioId = :uid AND resuelto = 0
    """)
    suspend fun marcarResuelto(id: Int, uid: String): Int

    /** Si ya hay un conflicto abierto para el registro, actualiza sus datos. */
    @Query("""
        UPDATE conflictos
        SET tituloLocal = :tituloLocal,
            tituloRemoto = :tituloRemoto,
            fechaDeteccion = :fecha
        WHERE usuarioId = :uid
          AND recordatorioRemotoId = :reminderId
          AND resuelto = 0
    """)
    suspend fun actualizarAbierto(
        uid: String,
        reminderId: String,
        tituloLocal: String,
        tituloRemoto: String,
        fecha: Long
    ): Int

    /** Registra un conflicto solo si no existe otro abierto para el mismo registro. */
    @Query("""
        INSERT INTO conflictos (
            usuarioId, recordatorioRemotoId, tituloLocal, tituloRemoto,
            fechaDeteccion, resuelto
        )
        SELECT :uid, :reminderId, :tituloLocal, :tituloRemoto, :fecha, 0
        WHERE NOT EXISTS (
            SELECT 1 FROM conflictos
            WHERE usuarioId = :uid
              AND recordatorioRemotoId = :reminderId
              AND resuelto = 0
        )
    """)
    suspend fun registrarSiNoExiste(
        uid: String,
        reminderId: String,
        tituloLocal: String,
        tituloRemoto: String,
        fecha: Long
    )
}
