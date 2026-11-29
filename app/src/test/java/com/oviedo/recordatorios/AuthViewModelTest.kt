package com.oviedo.recordatorios

import com.oviedo.recordatorios.data.auth.AuthRepository
import com.oviedo.recordatorios.data.auth.ErrorAutenticacion
import com.oviedo.recordatorios.ui.state.AuthUiState
import com.oviedo.recordatorios.ui.viewmodel.AuthViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Doble de prueba: simula Firebase Auth sin red. */
private class AuthFalso(uidInicial: String? = null) : AuthRepository {
    val sesion = MutableStateFlow(uidInicial)
    var sesionValida = true
    var errorAlIngresar: String? = null
    var bloqueo: CompletableDeferred<Unit>? = null
    var cierres = 0

    override val usuarioActual = sesion
    override fun uidActual() = sesion.value

    override suspend fun registrar(email: String, password: String) = iniciarSesion(email, password)

    override suspend fun iniciarSesion(email: String, password: String): String {
        bloqueo?.await()
        errorAlIngresar?.let { throw ErrorAutenticacion(it) }
        sesion.value = "uid-$email"
        return "uid-$email"
    }

    override suspend fun verificarSesion(): Boolean {
        if (!sesionValida) cerrarSesion()
        return sesionValida
    }

    override fun cerrarSesion() {
        cierres++
        sesion.value = null
    }
}

class AuthViewModelTest {

    @get:Rule
    val regla = ReglaDispatcherPrincipal()

    @Test
    fun sinSesionGuardada_muestraAcceso() = runTest {
        val vm = AuthViewModel(AuthFalso())
        assertEquals(AuthUiState.SinSesion(null), vm.authState.value)
    }

    @Test
    fun reaperturaConSesionExistente_quedaAutenticado() = runTest {
        val vm = AuthViewModel(AuthFalso(uidInicial = "uid-a"))
        assertEquals(AuthUiState.Autenticado("uid-a"), vm.authState.value)
    }

    @Test
    fun sesionInvalida_alReabrir_cierraSesionYExplicaElMotivo() = runTest {
        val auth = AuthFalso(uidInicial = "uid-a").apply { sesionValida = false }
        val vm = AuthViewModel(auth)

        val estado = vm.authState.value
        assertTrue(estado is AuthUiState.SinSesion && estado.mensaje != null)
        assertEquals(1, auth.cierres)
    }

    @Test
    fun inicioDeSesion_pasaPorProcesandoYTerminaAutenticado() = runTest {
        val auth = AuthFalso().apply { bloqueo = CompletableDeferred() }
        val vm = AuthViewModel(auth)

        vm.iniciarSesion("ana@test.com", "secreto1")
        assertEquals(AuthUiState.Procesando, vm.authState.value)

        auth.bloqueo!!.complete(Unit)
        assertEquals(AuthUiState.Autenticado("uid-ana@test.com"), vm.authState.value)
    }

    @Test
    fun credencialesIncorrectas_muestranErrorSinDetallesDelProveedor() = runTest {
        val auth = AuthFalso().apply { errorAlIngresar = "Correo o contraseña incorrectos." }
        val vm = AuthViewModel(auth)

        vm.iniciarSesion("ana@test.com", "secreto1")
        assertEquals(AuthUiState.Error("Correo o contraseña incorrectos."), vm.authState.value)
    }

    @Test
    fun datosInvalidos_noLlamanAlProveedor() = runTest {
        val vm = AuthViewModel(AuthFalso())

        vm.iniciarSesion("no-es-un-correo", "secreto1")
        assertTrue(vm.authState.value is AuthUiState.Error)

        vm.registrar("ana@test.com", "123")
        assertEquals(
            AuthUiState.Error("La contraseña debe tener al menos 6 caracteres."),
            vm.authState.value
        )
    }

    @Test
    fun cierreDeSesion_vuelveAAcceso() = runTest {
        val auth = AuthFalso(uidInicial = "uid-a")
        val vm = AuthViewModel(auth)

        vm.cerrarSesion()
        assertEquals(AuthUiState.SinSesion(null), vm.authState.value)
        assertEquals(1, auth.cierres)
    }
}
