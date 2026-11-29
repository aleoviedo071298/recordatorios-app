package com.oviedo.recordatorios

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.oviedo.recordatorios.data.RepositorioRoom
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.preferences.PreferenciasApp
import com.oviedo.recordatorios.data.remote.firestore.ErrorRemotoException
import com.oviedo.recordatorios.data.sync.ResolverConflictos
import com.oviedo.recordatorios.data.sync.SincronizadorFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SeguridadYConflictosTest {

    private lateinit var db: RecordatoriosDatabase
    private lateinit var sesion: SesionFalsa
    private lateinit var remoto: RemotoFalso
    private lateinit var repo: RepositorioRoom

    private fun nuevo(titulo: String) = Recordatorio(
        id = 0, titulo = titulo, descripcion = null,
        categoria = Categoria.Personal, prioridad = Prioridad.Media,
        estado = EstadoRecordatorio.Pendiente
    )

    @Before
    fun preparar() {
        db = baseEnMemoria()
        sesion = SesionFalsa("uid-ana")
        remoto = RemotoFalso(sesion.actual)
        repo = RepositorioRoom(
            db.recordatorioDao(), flowOf(PreferenciasApp()), sesion.flujo, sesion.actual, ProgramadorFalso()
        )
    }

    @After
    fun cerrar() = db.close()

    // ---------- Aislamiento entre cuentas en el mismo dispositivo ----------

    @Test
    fun otraCuenta_noVeLosRecordatoriosDeLaAnterior() = runTest {
        repo.crearRecordatorio(nuevo("Privado de Ana"))
        assertEquals(1, repo.observarListado().first().recordatorios.size)

        sesion.flujo.value = "uid-beto"
        val listadoBeto = repo.observarListado().first()
        assertTrue(listadoBeto.recordatorios.isEmpty())
        assertEquals(0, listadoBeto.totalGuardados)
    }

    @Test
    fun sinSesion_elListadoQuedaVacio() = runTest {
        repo.crearRecordatorio(nuevo("Privado de Ana"))
        sesion.flujo.value = null
        assertTrue(repo.observarListado().first().recordatorios.isEmpty())
    }

    @Test
    fun otraCuenta_noPuedeLeerNiModificarUnRegistroAjenoPorId() = runTest {
        repo.crearRecordatorio(nuevo("Privado de Ana"))
        val idDeAna = db.recordatorioDao().observarPorUsuario("uid-ana").first().single().id

        sesion.flujo.value = "uid-beto"
        assertNull(repo.obtenerPorId(idDeAna))
        assertNull(repo.observarPorId(idDeAna).first())

        try {
            repo.eliminarRecordatorio(idDeAna)
            fail("Beto no debería poder eliminar un registro de Ana")
        } catch (e: IllegalArgumentException) {
            // Esperado: el registro no existe para esta cuenta.
        }
        assertEquals(1, db.recordatorioDao().observarPorUsuario("uid-ana").first().size)
    }

    @Test
    fun fuenteRemota_rechazaOperarConElUidDeOtraCuenta() = runTest {
        sesion.flujo.value = "uid-beto"
        try {
            remoto.obtenerTodos("uid-ana")
            fail("No debería poder leer la colección de otra cuenta")
        } catch (e: ErrorRemotoException) {
            // Esperado.
        }
    }

    @Test
    fun contadoresDeSincronizacion_soloCuentanLaCuentaActiva() = runTest {
        repo.crearRecordatorio(nuevo("De Ana"))
        sesion.flujo.value = "uid-beto"
        assertEquals(0, repo.observarEstadoSincronizacion().first().pendientes)
    }

    // ---------- Resolución de conflictos ----------

    private suspend fun prepararConflicto(): Pair<Int, String> {
        val sincronizador = SincronizadorFirestore(db.recordatorioDao(), db.conflictoDao(), remoto, sesion.actual)
        repo.crearRecordatorio(nuevo("Original"))
        sincronizador.sincronizar("uid-ana")
        val local = db.recordatorioDao().observarPorUsuario("uid-ana").first().single()

        remoto.modificarDesdeOtroDispositivo("uid-ana", local.idRemoto!!, "Remoto")
        repo.actualizarRecordatorio(repo.obtenerPorId(local.id)!!.copy(titulo = "Local"))
        sincronizador.sincronizar("uid-ana")

        val conflicto = db.conflictoDao().observarPendientes("uid-ana").first().single()
        return conflicto.id to local.idRemoto!!
    }

    @Test
    fun conservarRemota_actualizaRoomYCierraElConflicto() = runTest {
        val (conflictoId, _) = prepararConflicto()

        ResolverConflictos(db, remoto, sesion.actual).resolver("uid-ana", conflictoId, conservarLocal = false)

        val local = db.recordatorioDao().observarPorUsuario("uid-ana").first().single()
        assertEquals("Remoto", local.titulo)
        assertFalse(local.pendienteSincronizacion)
        assertNull(local.errorSincronizacion)
        assertEquals(2L, local.versionRemota)
        assertTrue(db.conflictoDao().observarPendientes("uid-ana").first().isEmpty())
    }

    @Test
    fun conservarLocal_reenviaSobreLaVersionRemotaActual() = runTest {
        val (conflictoId, reminderId) = prepararConflicto()

        ResolverConflictos(db, remoto, sesion.actual).resolver("uid-ana", conflictoId, conservarLocal = true)
        val sincronizador = SincronizadorFirestore(db.recordatorioDao(), db.conflictoDao(), remoto, sesion.actual)
        sincronizador.sincronizar("uid-ana")

        assertEquals("Local", remoto.documentos.getValue("uid-ana").getValue(reminderId).titulo)
        assertEquals(3L, remoto.documentos.getValue("uid-ana").getValue(reminderId).versionRemota)
        assertTrue(db.conflictoDao().observarPendientes("uid-ana").first().isEmpty())
    }

    @Test
    fun conservarLocal_conOtroCambioRemotoPosterior_generaUnConflictoNuevo() = runTest {
        val (conflictoId, reminderId) = prepararConflicto()
        ResolverConflictos(db, remoto, sesion.actual).resolver("uid-ana", conflictoId, conservarLocal = true)

        // Antes de reenviar, el otro dispositivo vuelve a modificar.
        remoto.modificarDesdeOtroDispositivo("uid-ana", reminderId, "Remoto 2")
        SincronizadorFirestore(db.recordatorioDao(), db.conflictoDao(), remoto, sesion.actual)
            .sincronizar("uid-ana")

        assertEquals("Remoto 2", remoto.documentos.getValue("uid-ana").getValue(reminderId).titulo)
        assertEquals(1, db.conflictoDao().observarPendientes("uid-ana").first().size)
    }

    @Test
    fun conflictoDeOtraCuenta_noSePuedeResolver() = runTest {
        val (conflictoId, _) = prepararConflicto()
        sesion.flujo.value = "uid-beto"
        try {
            ResolverConflictos(db, remoto, sesion.actual).resolver("uid-ana", conflictoId, conservarLocal = false)
            fail("Una sesión ajena no debería resolver el conflicto")
        } catch (e: IllegalStateException) {
            // Esperado.
        }
        sesion.flujo.value = "uid-ana"
        assertEquals(1, db.conflictoDao().observarPendientes("uid-ana").first().size)
        // El documento remoto no cambió.
        assertEquals("Remoto", remoto.documentos.getValue("uid-ana").values.single().titulo)
    }
}
