package com.oviedo.recordatorios.data.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.oviedo.recordatorios.data.sync.ProgramadorSync
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await

/**
 * Autenticación con Firebase (correo y contraseña). La app no guarda la
 * contraseña ni el token: Firebase administra la sesión.
 */
class FirebaseAuthRepository(
    private val auth: FirebaseAuth,
    private val programador: ProgramadorSync
) : AuthRepository {

    override val usuarioActual: Flow<String?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged()

    override fun uidActual(): String? = auth.currentUser?.uid

    override suspend fun registrar(email: String, password: String): String =
        traducir {
            requireNotNull(
                auth.createUserWithEmailAndPassword(email.trim(), password).await().user?.uid
            )
        }

    override suspend fun iniciarSesion(email: String, password: String): String =
        traducir {
            requireNotNull(
                auth.signInWithEmailAndPassword(email.trim(), password).await().user?.uid
            )
        }

    override suspend fun verificarSesion(): Boolean {
        val usuario = auth.currentUser ?: return false
        return try {
            usuario.reload().await()
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthInvalidUserException) {
            // Cuenta eliminada, deshabilitada o credenciales revocadas.
            cerrarSesion()
            false
        } catch (e: Exception) {
            // Sin conexión: se mantiene la sesión para seguir trabajando offline.
            true
        }
    }

    override fun cerrarSesion() {
        val uid = auth.currentUser?.uid
        // Primero se cancela la sincronización de la cuenta que sale.
        if (uid != null) programador.cancelar(uid)
        auth.signOut()
    }

    private suspend fun <T> traducir(bloque: suspend () -> T): T {
        try {
            return bloque()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val mensaje = when (e) {
                is FirebaseAuthWeakPasswordException ->
                    "La contraseña es muy débil. Usá al menos 6 caracteres."
                is FirebaseAuthUserCollisionException ->
                    "Ya existe una cuenta con ese correo."
                is FirebaseAuthInvalidUserException,
                is FirebaseAuthInvalidCredentialsException ->
                    "Correo o contraseña incorrectos."
                is FirebaseNetworkException ->
                    "No hay conexión. Revisá internet e intentá de nuevo."
                is FirebaseTooManyRequestsException ->
                    "Demasiados intentos. Esperá un momento."
                else -> "No se pudo completar la operación. Intentá de nuevo."
            }
            throw ErrorAutenticacion(mensaje, e)
        }
    }
}
