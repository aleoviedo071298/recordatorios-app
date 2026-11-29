package com.oviedo.recordatorios.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Base local. Es la fuente de verdad de la interfaz: Firestore solo la
 * complementa mediante la sincronización. Las migraciones 1 a 8 conservan
 * los datos existentes; no se usa fallbackToDestructiveMigration.
 */
@Database(
    entities = [RecordatorioEntity::class, ConflictoEntity::class],
    version = 8,
    exportSchema = true
)
abstract class RecordatoriosDatabase : RoomDatabase() {
    abstract fun recordatorioDao(): RecordatorioDao
    abstract fun conflictoDao(): ConflictoDao
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE recordatorios ADD COLUMN idRemoto TEXT")
        db.execSQL(
            "ALTER TABLE recordatorios ADD COLUMN eliminado INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE recordatorios ADD COLUMN versionLocal INTEGER NOT NULL DEFAULT 0"
        )
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE recordatorios ADD COLUMN errorSincronizacion TEXT")
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS index_recordatorios_idRemoto " +
                "ON recordatorios(idRemoto)"
        )
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            ALTER TABLE recordatorios
            ADD COLUMN usuarioId TEXT NOT NULL DEFAULT ''
            """.trimIndent()
        )
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            ALTER TABLE recordatorios
            ADD COLUMN versionRemota INTEGER NOT NULL DEFAULT 0
            """.trimIndent()
        )
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            ALTER TABLE recordatorios
            ADD COLUMN operacionPendienteId
            TEXT NOT NULL DEFAULT ''
            """.trimIndent()
        )
    }
}

val MIGRATION_7_8 = object : Migration(7, 8) {

    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS conflictos (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                usuarioId TEXT NOT NULL,
                recordatorioRemotoId TEXT NOT NULL,
                tituloLocal TEXT NOT NULL,
                tituloRemoto TEXT NOT NULL,
                fechaDeteccion INTEGER NOT NULL,
                resuelto INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}

val TODAS_LAS_MIGRACIONES = arrayOf(
    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
    MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8
)
