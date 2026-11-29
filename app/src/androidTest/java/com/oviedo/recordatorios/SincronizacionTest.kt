package com.oviedo.recordatorios

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.oviedo.recordatorios.data.RepositorioRoom
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.preferences.PreferenciasApp
import com.oviedo.recordatorios.data.remote.firestore.TipoErrorRemoto
import com.oviedo.recordatorios.data.sync.ImportadorFirestore
import com.oviedo.recordatorios.data.sync.ResultadoFirestoreSync
import com.oviedo.recordatorios.data.sync.SincronizadorFirestore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Escenarios de sincronización con Room real (en memoria) y un Firestore
 * simulado. Cada prueba indica qué pasa en Room y en el servidor.
 */
@RunWith(AndroidJUnit4::class)
class SincronizacionTest {

    private lateinit var db: RecordatoriosDatabase
    private lateinit var sesion: SesionFalsa
    private lateinit var remoto: RemotoFalso
    private lateinit var programador: ProgramadorFalso
    private lateinit var repo: RepositorioRoom
    private lateinit var sincronizador: SincronizadorFirestore

    private val uid = "uid-ana"

    private fun nuevo(titulo: String) = Recordatorio(
        id = 0, titulo = titulo, descripcion = null,
        categoria = Categoria.Trabajo, prioridad = Prioridad.Alta,
        estado = EstadoRecordatorio.Pendiente
    )

    @Before
    fun preparar() {
        db = baseEnMemoria()
        sesion = SesionFalsa(uid)
        remoto = RemotoFalso(sesion.actual)
        programador = ProgramadorFalso()
        repo = RepositorioRoom(
            dao = db.recordatorioDao(),
            preferencias = flowOf(PreferenciasApp()),
            sesion = sesion.flujo,
            uidActual = sesion.actual,
            programador = programador
        )
        sincronizador = SincronizadorFirestore(
            db.recordatorioDao(), db.conflictoDao(), remoto, sesion.actual
        )
    }

    @After
    fun cerrar() = db.close()

    private suspend fun unico() = db.recordatorioDao().observarPorUsuario(uid).first().single()

    @Test
    fun crear_seGuardaPendienteYAlSincronizarQuedaConfirmado() = runTest {
        repo.crearRecordatorio(nuevo("Entregar TP"))

        // Room: pendiente, versión remota 0. Firestore: vacío.
        assertTrue(unico().pendienteSincronizacion)
        assertTrue(remoto.documentos[uid].isNullOrEmpty())
        assertEquals(listOf(uid), programador.programados)

        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))

        // Room: sincronizado, versión 1. Firestore: un documento con el mismo UUID.
        val local = unico()
        assertFalse(local.pendienteSincronizacion)
        assertEquals(1L, local.versionRemota)
        assertEquals("Entregar TP", remoto.documentos.getValue(uid).getValue(local.idRemoto!!).titulo)
    }

    @Test
    fun modificarSinConexion_quedaPendienteYSeEnviaAlVolverLaRed() = runTest {
        repo.crearRecordatorio(nuevo("Entregar TP"))
        sincronizador.sincronizar(uid)
        val id = unico().id

        remoto.errorAntesDeEscribir = TipoErrorRemoto.TEMPORAL // sin conexión
        repo.actualizarRecordatorio(repo.obtenerPorId(id)!!.copy(titulo = "Entregar TP final"))

        assertEquals(ResultadoFirestoreSync.REINTENTAR, sincronizador.sincronizar(uid))
        assertTrue(unico().pendienteSincronizacion)
        assertEquals("Entregar TP", remoto.documentos.getValue(uid).values.single().titulo)

        remoto.errorAntesDeEscribir = null // vuelve la red
        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))
        assertFalse(unico().pendienteSincronizacion)
        assertEquals(2L, unico().versionRemota)
        assertEquals("Entregar TP final", remoto.documentos.getValue(uid).values.single().titulo)
    }

    @Test
    fun reintentoDespuesDeUnCorte_noDuplicaNiAplicaDosVeces() = runTest {
        repo.crearRecordatorio(nuevo("Entregar TP"))

        // El servidor guarda, pero la respuesta no llega (corte o app cerrada).
        remoto.errorDespuesDeEscribir = true
        assertEquals(ResultadoFirestoreSync.REINTENTAR, sincronizador.sincronizar(uid))
        assertTrue(unico().pendienteSincronizacion)

        // El reintento usa la misma operación: el servidor la reconoce.
        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))

        assertEquals(1, remoto.escrituras)
        assertEquals(1, remoto.documentos.getValue(uid).size)
        assertEquals(1L, unico().versionRemota)
        assertFalse(unico().pendienteSincronizacion)
    }

    @Test
    fun eliminar_seSincronizaComoBorradoLogico() = runTest {
        repo.crearRecordatorio(nuevo("Borrar"))
        sincronizador.sincronizar(uid)
        val local = unico()

        repo.eliminarRecordatorio(local.id)
        assertTrue(db.recordatorioDao().observarPorUsuario(uid).first().isEmpty())

        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))
        val documento = remoto.documentos.getValue(uid).getValue(local.idRemoto!!)
        assertTrue(documento.eliminado)
        assertEquals(2L, documento.versionRemota)
    }

    @Test
    fun cambioRemotoConcurrente_registraUnSoloConflictoYNoBloqueaElResto() = runTest {
        repo.crearRecordatorio(nuevo("Compartido"))
        sincronizador.sincronizar(uid)
        val compartido = unico()

        // Otro dispositivo modifica el documento; acá se edita sin enterarse.
        remoto.modificarDesdeOtroDispositivo(uid, compartido.idRemoto!!, "Cambio remoto")
        repo.actualizarRecordatorio(repo.obtenerPorId(compartido.id)!!.copy(titulo = "Cambio local"))
        repo.crearRecordatorio(nuevo("Otro"))

        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))
        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))

        // Un solo conflicto abierto aunque se sincronizó dos veces.
        val conflictos = db.conflictoDao().observarPendientes(uid).first()
        assertEquals(1, conflictos.size)
        assertEquals("Cambio local", conflictos.single().tituloLocal)
        assertEquals("Cambio remoto", conflictos.single().tituloRemoto)

        // El remoto no se pisó y el otro recordatorio sí se envió.
        assertEquals("Cambio remoto", remoto.documentos.getValue(uid).getValue(compartido.idRemoto!!).titulo)
        assertEquals(2, remoto.documentos.getValue(uid).size)
        assertNotNull(db.recordatorioDao().obtenerEntidad(compartido.id, uid)!!.errorSincronizacion)
    }

    @Test
    fun rechazoPermanente_marcaErrorYSigueConLosDemas() = runTest {
        repo.crearRecordatorio(nuevo("Rechazado"))
        remoto.errorAntesDeEscribir = TipoErrorRemoto.PERMANENTE

        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))
        assertNotNull(unico().errorSincronizacion)
        assertEquals(1, db.recordatorioDao().observarCantidadConError(uid).first())

        // Reintento manual: vuelve a la cola y se envía.
        remoto.errorAntesDeEscribir = null
        repo.reintentarSincronizacion()
        assertEquals(ResultadoFirestoreSync.COMPLETADO, sincronizador.sincronizar(uid))
        assertFalse(unico().pendienteSincronizacion)
    }

    @Test
    fun sesionCambiada_noEnviaDatosDeLaCuentaAnterior() = runTest {
        repo.crearRecordatorio(nuevo("Privado de Ana"))
        sesion.flujo.value = "uid-beto"

        assertEquals(ResultadoFirestoreSync.SESION_INVALIDA, sincronizador.sincronizar(uid))
        assertEquals(0, remoto.escrituras)
        assertTrue(db.recordatorioDao().obtenerPendientesPorUsuario(uid).isNotEmpty())
    }

    @Test
    fun otroDispositivo_recuperaLosRecordatoriosDeLaCuenta() = runTest {
        repo.crearRecordatorio(nuevo("Desde el celular"))
        sincronizador.sincronizar(uid)

        // Segundo dispositivo: base vacía, misma cuenta, mismo servidor.
        val otraBase = baseEnMemoria()
        try {
            val importador = ImportadorFirestore(otraBase, remoto, sesion.actual)
            assertEquals(ImportadorFirestore.Resultado.COMPLETADO, importador.importar(uid))

            val recuperado = otraBase.recordatorioDao().observarPorUsuario(uid).first().single()
            assertEquals("Desde el celular", recuperado.titulo)
            assertFalse(recuperado.pendienteSincronizacion)
            assertEquals(1L, recuperado.versionRemota)

            // Importar de nuevo no duplica.
            importador.importar(uid)
            assertEquals(1, otraBase.recordatorioDao().observarPorUsuario(uid).first().size)
        } finally {
            otraBase.close()
        }
    }

    @Test
    fun importacion_noPisaUnCambioLocalPendiente() = runTest {
        repo.crearRecordatorio(nuevo("Original"))
        sincronizador.sincronizar(uid)
        val local = unico()

        remoto.modificarDesdeOtroDispositivo(uid, local.idRemoto!!, "Remoto")
        repo.actualizarRecordatorio(repo.obtenerPorId(local.id)!!.copy(titulo = "Local sin enviar"))

        ImportadorFirestore(db, remoto, sesion.actual).importar(uid)
        assertEquals("Local sin enviar", unico().titulo)
        assertTrue(unico().pendienteSincronizacion)
    }

    @Test
    fun importacion_actualizaUnRegistroSinCambiosLocales() = runTest {
        repo.crearRecordatorio(nuevo("Original"))
        sincronizador.sincronizar(uid)
        val local = unico()

        remoto.modificarDesdeOtroDispositivo(uid, local.idRemoto!!, "Editado en la web")
        ImportadorFirestore(db, remoto, sesion.actual).importar(uid)

        assertEquals("Editado en la web", unico().titulo)
        assertEquals(2L, unico().versionRemota)
    }
}
