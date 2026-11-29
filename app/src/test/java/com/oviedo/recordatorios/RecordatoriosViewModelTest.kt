package com.oviedo.recordatorios

import com.oviedo.recordatorios.data.EstadoSincronizacionGeneral
import com.oviedo.recordatorios.data.ListadoRecordatorios
import com.oviedo.recordatorios.data.RecordatorioRepository
import com.oviedo.recordatorios.ui.state.EstadoEnvio
import com.oviedo.recordatorios.ui.state.ListadoUiState
import com.oviedo.recordatorios.ui.viewmodel.RecordatoriosViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Repositorio simulado: el listado se controla desde la prueba. */
private class RepositorioFalso : RecordatorioRepository {
    val listado = MutableSharedFlow<ListadoRecordatorios>(replay = 1)
    var errorListado: Exception? = null
    var errorAlCrear: Exception? = null
    val creados = mutableListOf<Recordatorio>()

    override fun observarListado(): Flow<ListadoRecordatorios> = flow {
        errorListado?.let { throw it }
        listado.collect { emit(it) }
    }
    override fun observarPorId(id: Int): Flow<Recordatorio?> = flowOf(null)
    override fun observarEstadoSincronizacion() = flowOf(EstadoSincronizacionGeneral())
    override suspend fun obtenerPorId(id: Int): Recordatorio? = null
    override suspend fun crearRecordatorio(recordatorio: Recordatorio) {
        errorAlCrear?.let { throw it }
        creados += recordatorio
    }
    override suspend fun actualizarRecordatorio(recordatorio: Recordatorio) = Unit
    override suspend fun eliminarRecordatorio(id: Int) = Unit
    override suspend fun reintentarSincronizacion() = Unit
}

@OptIn(ExperimentalCoroutinesApi::class)
class RecordatoriosViewModelTest {

    @get:Rule
    val regla = ReglaDispatcherPrincipal()

    private val ejemplo = Recordatorio(
        id = 1, titulo = "Estudiar", descripcion = null,
        categoria = Categoria.Estudio, prioridad = Prioridad.Alta,
        estado = EstadoRecordatorio.Pendiente
    )

    @Test
    fun listado_pasaDeCargandoAContenido() = runTest {
        val repo = RepositorioFalso()
        val vm = RecordatoriosViewModel(repo)
        backgroundScope.launch(regla.dispatcher) { vm.listadoState.collect {} }

        assertEquals(ListadoUiState.Cargando, vm.listadoState.value)

        repo.listado.emit(ListadoRecordatorios(listOf(ejemplo), 1))
        assertEquals(ListadoUiState.Contenido(listOf(ejemplo)), vm.listadoState.value)
    }

    @Test
    fun listadoSinDatos_muestraVacio() = runTest {
        val repo = RepositorioFalso()
        val vm = RecordatoriosViewModel(repo)
        backgroundScope.launch(regla.dispatcher) { vm.listadoState.collect {} }

        repo.listado.emit(ListadoRecordatorios(emptyList(), 0))
        assertEquals(ListadoUiState.Vacio(hayOcultos = false), vm.listadoState.value)
    }

    @Test
    fun errorDelRepositorio_muestraError() = runTest {
        val repo = RepositorioFalso().apply { errorListado = IllegalStateException("Sin acceso") }
        val vm = RecordatoriosViewModel(repo)
        backgroundScope.launch(regla.dispatcher) { vm.listadoState.collect {} }

        assertEquals(ListadoUiState.Error("Sin acceso"), vm.listadoState.value)
    }

    @Test
    fun guardarFormularioValido_terminaEnExito() = runTest {
        val repo = RepositorioFalso()
        val vm = RecordatoriosViewModel(repo)

        vm.actualizarTitulo("Comprar pan")
        vm.actualizarCategoria(Categoria.Personal)
        vm.actualizarPrioridad(Prioridad.Media)
        vm.guardar()

        assertEquals(EstadoEnvio.Exito, vm.formularioState.value.estadoEnvio)
        assertEquals("Comprar pan", repo.creados.single().titulo)
    }

    @Test
    fun errorAlGuardar_terminaEnErrorYPermiteReintentar() = runTest {
        val repo = RepositorioFalso().apply { errorAlCrear = IllegalStateException("No hay una sesión iniciada") }
        val vm = RecordatoriosViewModel(repo)

        vm.actualizarTitulo("Comprar pan")
        vm.actualizarCategoria(Categoria.Personal)
        vm.actualizarPrioridad(Prioridad.Media)
        vm.guardar()

        val estado = vm.formularioState.value
        assertTrue(estado.estadoEnvio is EstadoEnvio.Error)
        assertTrue(estado.puedeGuardar)
    }

    @Test
    fun formularioInvalido_noLlamaAlRepositorio() = runTest {
        val repo = RepositorioFalso()
        val vm = RecordatoriosViewModel(repo)

        vm.actualizarTitulo("ab")
        vm.guardar()

        assertTrue(repo.creados.isEmpty())
        assertEquals(EstadoEnvio.Inactivo, vm.formularioState.value.estadoEnvio)
    }
}
