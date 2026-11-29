package com.oviedo.recordatorios

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.local.TODAS_LAS_MIGRACIONES
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Crea una base con el esquema de la versión 1 (Actividad 3) y la abre con
 * la versión actual. Room valida que el esquema final coincida exactamente
 * con las entidades; si una migración estuviera mal, la apertura falla.
 */
@RunWith(AndroidJUnit4::class)
class MigracionesTest {

    private val contexto = ApplicationProvider.getApplicationContext<Context>()
    private val nombre = "migracion-test.db"

    @Before
    @After
    fun limpiar() {
        contexto.deleteDatabase(nombre)
    }

    private fun crearBaseVersion1() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(contexto)
            .name(nombre)
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS recordatorios (
                            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            titulo TEXT NOT NULL,
                            descripcion TEXT,
                            categoria TEXT NOT NULL,
                            prioridad TEXT NOT NULL,
                            estado TEXT NOT NULL,
                            fecha INTEGER NOT NULL,
                            pendienteSincronizacion INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL(
                        "INSERT INTO recordatorios (titulo, descripcion, categoria, prioridad, " +
                            "estado, fecha, pendienteSincronizacion) VALUES " +
                            "('Dato viejo', 'Desde la versión 1', 'Estudio', 'Alta', 'Pendiente', 123, 1)"
                    )
                }

                override fun onUpgrade(
                    db: androidx.sqlite.db.SupportSQLiteDatabase,
                    oldVersion: Int,
                    newVersion: Int
                ) = Unit
            })
            .build()
        FrameworkSQLiteOpenHelperFactory().create(config).apply {
            writableDatabase.close()
            close()
        }
    }

    @Test
    fun migracionDeLaVersion1ALaActual_conservaLosDatos() = runTest {
        crearBaseVersion1()

        val db = Room.databaseBuilder(contexto, RecordatoriosDatabase::class.java, nombre)
            .addMigrations(*TODAS_LAS_MIGRACIONES)
            .allowMainThreadQueries()
            .build()
        try {
            // Abrir la base ejecuta las migraciones y valida el esquema.
            val cursor = db.openHelper.readableDatabase.query(
                "SELECT titulo, descripcion, usuarioId, versionLocal, versionRemota, " +
                    "operacionPendienteId, eliminado FROM recordatorios"
            )
            cursor.use {
                assertTrue(it.moveToFirst())
                assertEquals("Dato viejo", it.getString(0))
                assertEquals("Desde la versión 1", it.getString(1))
                assertEquals("", it.getString(2))
                assertEquals(0L, it.getLong(3))
                assertEquals(0L, it.getLong(4))
                assertEquals("", it.getString(5))
                assertEquals(0, it.getInt(6))
            }
            assertEquals(8, db.openHelper.readableDatabase.version)

            // La tabla de conflictos (versión 8) funciona.
            db.conflictoDao().registrarSiNoExiste("uid", "rem", "a", "b", 1L)
            assertEquals(1, db.conflictoDao().observarPendientes("uid").first().size)

            // El registro sin dueño (usuarioId vacío) no es visible para ninguna cuenta.
            assertTrue(db.recordatorioDao().observarPorUsuario("uid").first().isEmpty())
        } finally {
            db.close()
        }
    }
}
