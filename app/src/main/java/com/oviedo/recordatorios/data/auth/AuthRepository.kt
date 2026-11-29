package com.oviedo.recordatorios.data.auth

import kotlinx.coroutines.flow.Flow

/**
 * Contrato de autenticación que usa el ViewModel. No expone tipos de
 * Firebase: los errores llegan como [ErrorAutenticacion] con un mensaje
 * listo para mostrar.
 */
interface AuthRepository {

    /** uid de la sesión activa, o null si no hay sesión. Emite cada cambio. */
    val usuarioActual: Flow<String?>

    fun uidActual(): String?

    suspend fun registrar(email: String, password: String): String

    suspend fun iniciarSesion(email: String, password: String): String

    /**
     * Comprueba con el servidor que la sesión guardada siga siendo válida
     * (cuenta eliminada o deshabilitada, credenciales revocadas). Si no lo
     * es, cierra la sesión y devuelve false.
     */
    suspend fun verificarSesion(): Boolean

    fun cerrarSesion()
}

class ErrorAutenticacion(mensaje: String, causa: Throwable? = null) :
    RuntimeException(mensaje, causa)
