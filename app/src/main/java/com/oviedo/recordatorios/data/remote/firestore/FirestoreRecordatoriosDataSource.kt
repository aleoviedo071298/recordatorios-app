package com.oviedo.recordatorios.data.remote.firestore

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/**
 * Acceso a Cloud Firestore. Estructura: users/{uid}/reminders/{reminderId}.
 *
 * Antes de cada operación se comprueba que [uidActual] coincida con el uid
 * pedido, para no operar con datos de otra cuenta. Las reglas de seguridad
 * del servidor aplican la misma restricción del lado de Firebase.
 */
class FirestoreRecordatoriosDataSource(
    private val firestore: FirebaseFirestore,
    private val uidActual: () -> String?
) : RemotoRecordatorios {

    private fun coleccion(uid: String) =
        firestore.collection("users")
            .document(uid)
            .collection("reminders")

    private fun verificarUsuario(uid: String) {
        if (uid.isBlank() || uidActual() != uid) {
            throw ErrorRemotoException(
                TipoErrorRemoto.SESION,
                "La sesión no corresponde al usuario solicitado"
            )
        }
    }

    override suspend fun guardarConVersion(
        uid: String,
        reminderId: String,
        recordatorio: RecordatorioFirestoreDto,
        versionEsperada: Long,
        operacionId: String
    ): Long = traducirErrores {
        verificarUsuario(uid)
        require(reminderId.isNotBlank())
        require(operacionId.isNotBlank())

        val referencia = coleccion(uid).document(reminderId)

        // La transacción lee y escribe de forma atómica: si otro dispositivo
        // modificó el documento entre la lectura y la escritura, Firestore
        // la vuelve a ejecutar y la comparación de versión lo detecta.
        firestore.runTransaction { transaccion ->
            val documento = transaccion.get(referencia)
            val versionActual = documento.getLong("versionRemota") ?: 0L
            val ultimaOperacion = documento.getString("ultimaOperacionId").orEmpty()

            if (documento.exists() && ultimaOperacion == operacionId) {
                // Reintento de una operación que el servidor ya aplicó.
                versionActual
            } else {
                if (versionActual != versionEsperada) {
                    throw ConflictoVersionException()
                }
                val versionNueva = versionActual + 1L
                transaccion.set(
                    referencia,
                    recordatorio.copy(
                        versionRemota = versionNueva,
                        ultimaOperacionId = operacionId
                    )
                )
                versionNueva
            }
        }.await()
    }

    override suspend fun obtenerTodos(
        uid: String
    ): List<Pair<String, RecordatorioFirestoreDto>> = traducirErrores {
        verificarUsuario(uid)
        coleccion(uid)
            .get(Source.SERVER)
            .await()
            .documents
            .mapNotNull { documento ->
                documento.toObject(RecordatorioFirestoreDto::class.java)
                    ?.let { documento.id to it }
            }
    }

    override suspend fun obtenerPorId(
        uid: String,
        reminderId: String
    ): RecordatorioFirestoreDto? = traducirErrores {
        verificarUsuario(uid)
        require(reminderId.isNotBlank())
        coleccion(uid)
            .document(reminderId)
            .get(Source.SERVER)
            .await()
            .toObject(RecordatorioFirestoreDto::class.java)
    }

    /**
     * Convierte las excepciones de Firestore en errores propios de la
     * capa de datos, para que la sincronización no dependa del proveedor.
     */
    private suspend fun <T> traducirErrores(bloque: suspend () -> T): T {
        try {
            return bloque()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErrorRemotoException) {
            throw e
        } catch (e: Exception) {
            val cadena = generateSequence(e as Throwable) { it.cause }.toList()

            cadena.filterIsInstance<ConflictoVersionException>().firstOrNull()?.let { throw it }

            val firestoreError = cadena.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
            val tipo = when (firestoreError?.code) {
                Code.PERMISSION_DENIED,
                Code.INVALID_ARGUMENT,
                Code.OUT_OF_RANGE,
                Code.FAILED_PRECONDITION -> TipoErrorRemoto.PERMANENTE

                Code.UNAUTHENTICATED -> TipoErrorRemoto.SESION

                else -> TipoErrorRemoto.TEMPORAL
            }
            throw ErrorRemotoException(
                tipo,
                firestoreError?.code?.name ?: e.javaClass.simpleName,
                e
            )
        }
    }
}
