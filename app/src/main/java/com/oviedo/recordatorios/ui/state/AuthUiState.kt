package com.oviedo.recordatorios.ui.state

sealed interface AuthUiState {
    /** Se está comprobando si hay una sesión guardada. */
    data object Cargando : AuthUiState

    /** No hay sesión. [mensaje] explica por qué, si la sesión se perdió. */
    data class SinSesion(val mensaje: String? = null) : AuthUiState

    /** Registro o inicio de sesión en curso. */
    data object Procesando : AuthUiState

    data class Autenticado(val uid: String) : AuthUiState

    data class Error(val mensaje: String) : AuthUiState
}
