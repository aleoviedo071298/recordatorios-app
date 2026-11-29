package com.oviedo.recordatorios.data.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.oviedo.recordatorios.RecordatoriosApplication
import kotlinx.coroutines.CancellationException

/**
 * Trabajo en segundo plano: envía los pendientes de la cuenta y después
 * descarga los datos remotos. Si la sesión ya no corresponde al uid con
 * el que se programó, termina sin tocar nada.
 */
class SincronizacionFirestoreWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val uid = inputData.getString(CLAVE_UID) ?: return Result.failure()
        val app = applicationContext as RecordatoriosApplication

        if (app.uidActual() != uid) return Result.failure()

        return try {
            when (app.crearSincronizador().sincronizar(uid)) {
                ResultadoFirestoreSync.SESION_INVALIDA -> Result.failure()
                ResultadoFirestoreSync.REINTENTAR -> Result.retry()
                ResultadoFirestoreSync.COMPLETADO -> {
                    val importador = app.crearImportador()
                    when (importador.importar(uid)) {
                        ImportadorFirestore.Resultado.COMPLETADO -> {
                            Log.d("SYNC_FIRESTORE", "Descarga: ${importador.ultimoResumen}")
                            Result.success()
                        }
                        ImportadorFirestore.Resultado.REINTENTAR -> Result.retry()
                        ImportadorFirestore.Resultado.SESION_INVALIDA -> Result.failure()
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("SYNC_FIRESTORE", "Error inesperado en la sincronización", e)
            Result.retry()
        }
    }

    companion object {
        const val CLAVE_UID = "uid"
    }
}
