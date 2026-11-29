package com.oviedo.recordatorios.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit

/** Programa y observa la sincronización de una cuenta. */
interface ProgramadorSync {
    fun programar(uid: String)
    fun cancelar(uid: String)
    fun observarEnCurso(uid: String): Flow<Boolean>
}

/**
 * Implementación con WorkManager.
 *
 * - Un trabajo único por usuario ("firestore_sync_{uid}").
 * - KEEP: si ya hay uno esperando o ejecutándose, no se encola otro. El
 *   trabajo en curso vuelve a revisar los pendientes al terminar, así que
 *   los cambios nuevos no se pierden y no se acumulan trabajos.
 * - Requiere red y reintenta con backoff exponencial.
 * - WorkManager guarda el trabajo en disco: si Android cierra la app,
 *   se retoma; los cambios siguen marcados como pendientes en Room.
 */
class ProgramadorFirestore(context: Context) : ProgramadorSync {

    private val workManager = WorkManager.getInstance(context.applicationContext)

    override fun programar(uid: String) {
        if (uid.isBlank()) return

        val trabajo = OneTimeWorkRequestBuilder<SincronizacionFirestoreWorker>()
            .setInputData(workDataOf(SincronizacionFirestoreWorker.CLAVE_UID to uid))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(ETIQUETA)
            .build()

        workManager.enqueueUniqueWork(nombre(uid), ExistingWorkPolicy.KEEP, trabajo)
    }

    override fun cancelar(uid: String) {
        if (uid.isBlank()) return
        workManager.cancelUniqueWork(nombre(uid))
    }

    override fun observarEnCurso(uid: String): Flow<Boolean> =
        workManager.getWorkInfosForUniqueWorkFlow(nombre(uid))
            .map { trabajos -> trabajos.any { it.state == WorkInfo.State.RUNNING } }

    /** Cancela trabajos de versiones anteriores de la app (Actividad 3). */
    fun cancelarTrabajosAntiguos() {
        workManager.cancelUniqueWork("sincronizacion_recordatorios")
    }

    companion object {
        const val ETIQUETA = "sincronizacion_firestore"
        fun nombre(uid: String) = "firestore_sync_$uid"
    }
}
