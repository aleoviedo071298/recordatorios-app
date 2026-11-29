package com.oviedo.recordatorios.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oviedo.recordatorios.data.auth.AuthRepository
import com.oviedo.recordatorios.data.auth.ErrorAutenticacion
import com.oviedo.recordatorios.ui.state.AuthUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AuthViewModel(
    private val repositorio: AuthRepository
) : ViewModel() {

    private val _authState = MutableStateFlow<AuthUiState>(AuthUiState.Cargando)
    val authState: StateFlow<AuthUiState> = _authState.asStateFlow()

    /** Motivo a mostrar la próxima vez que no haya sesión (por ejemplo, sesión vencida). */
    private var motivoSinSesion: String? = null

    init {
        viewModelScope.launch {
            if (repositorio.uidActual() != null && !repositorio.verificarSesion()) {
                motivoSinSesion = "Tu sesión ya no es válida. Iniciá sesión de nuevo."
                _authState.value = AuthUiState.SinSesion(motivoSinSesion)
            }
        }
        viewModelScope.launch {
            repositorio.usuarioActual.collect { uid ->
                // Mientras se procesa un inicio de sesión, el resultado lo define esa operación.
                if (_authState.value == AuthUiState.Procesando && uid == null) return@collect
                _authState.value = if (uid != null) {
                    motivoSinSesion = null
                    AuthUiState.Autenticado(uid)
                } else {
                    AuthUiState.SinSesion(motivoSinSesion)
                }
            }
        }
    }

    fun iniciarSesion(email: String, password: String) {
        ejecutar(email, password, registro = false)
    }

    fun registrar(email: String, password: String) {
        ejecutar(email, password, registro = true)
    }

    fun cerrarSesion() {
        motivoSinSesion = null
        repositorio.cerrarSesion()
    }

    private fun ejecutar(email: String, password: String, registro: Boolean) {
        if (_authState.value == AuthUiState.Procesando) return

        validar(email, password)?.let {
            _authState.value = AuthUiState.Error(it)
            return
        }

        _authState.value = AuthUiState.Procesando
        viewModelScope.launch {
            try {
                val uid = if (registro) {
                    repositorio.registrar(email, password)
                } else {
                    repositorio.iniciarSesion(email, password)
                }
                motivoSinSesion = null
                _authState.value = AuthUiState.Autenticado(uid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ErrorAutenticacion) {
                _authState.value = AuthUiState.Error(e.message ?: MENSAJE_GENERICO)
            } catch (e: Exception) {
                _authState.value = AuthUiState.Error(MENSAJE_GENERICO)
            }
        }
    }

    private fun validar(email: String, password: String): String? = when {
        !EMAIL.matches(email.trim()) -> "Ingresá un correo válido."
        password.length < 6 -> "La contraseña debe tener al menos 6 caracteres."
        else -> null
    }

    private companion object {
        const val MENSAJE_GENERICO = "No se pudo completar la operación. Intentá de nuevo."
        val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
