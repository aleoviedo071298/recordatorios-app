package com.oviedo.recordatorios

import android.app.Application
import android.util.Log
import androidx.room.Room
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.oviedo.recordatorios.data.RecordatorioRepository
import com.oviedo.recordatorios.data.RepositorioRoom
import com.oviedo.recordatorios.data.auth.AuthRepository
import com.oviedo.recordatorios.data.auth.FirebaseAuthRepository
import com.oviedo.recordatorios.data.local.RecordatoriosDatabase
import com.oviedo.recordatorios.data.local.TODAS_LAS_MIGRACIONES
import com.oviedo.recordatorios.data.preferences.PreferenciasRepository
import com.oviedo.recordatorios.data.remote.firestore.FirestoreRecordatoriosDataSource
import com.oviedo.recordatorios.data.sync.ImportadorFirestore
import com.oviedo.recordatorios.data.sync.ProgramadorFirestore
import com.oviedo.recordatorios.data.sync.ResolverConflictos
import com.oviedo.recordatorios.data.sync.SincronizadorFirestore
import com.oviedo.recordatorios.ui.viewmodel.AuthViewModelFactory

/**
 * Contenedor de dependencias: crea una única instancia de la base de
 * datos, de DataStore, de Firebase y de los repositorios.
 */
class RecordatoriosApplication : Application() {

    val firebaseAuth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    fun uidActual(): String? = firebaseAuth.currentUser?.uid

    val database: RecordatoriosDatabase by lazy {
        Room.databaseBuilder(
            applicationContext,
            RecordatoriosDatabase::class.java,
            "recordatorios_database"
        )
            .addMigrations(*TODAS_LAS_MIGRACIONES)
            .build()
    }

    val programador: ProgramadorFirestore by lazy { ProgramadorFirestore(applicationContext) }

    val preferenciasRepository: PreferenciasRepository by lazy {
        PreferenciasRepository(applicationContext)
    }

    val firestoreDataSource: FirestoreRecordatoriosDataSource by lazy {
        FirestoreRecordatoriosDataSource(firestore, ::uidActual)
    }

    val authRepository: AuthRepository by lazy {
        FirebaseAuthRepository(firebaseAuth, programador)
    }

    val authViewModelFactory by lazy { AuthViewModelFactory(authRepository) }

    val repositorio: RecordatorioRepository by lazy {
        RepositorioRoom(
            dao = database.recordatorioDao(),
            preferencias = preferenciasRepository.preferencias,
            sesion = authRepository.usuarioActual,
            uidActual = ::uidActual,
            programador = programador
        )
    }

    val resolverConflictos: ResolverConflictos by lazy {
        ResolverConflictos(database, firestoreDataSource, ::uidActual)
    }

    fun crearSincronizador() = SincronizadorFirestore(
        dao = database.recordatorioDao(),
        conflictos = database.conflictoDao(),
        remoto = firestoreDataSource,
        uidActual = ::uidActual
    )

    fun crearImportador() = ImportadorFirestore(database, firestoreDataSource, ::uidActual)

    override fun onCreate() {
        super.onCreate()
        configurarEmuladorFirebase()
        programador.cancelarTrabajosAntiguos()
        // Con una sesión ya abierta, se retoman los pendientes al iniciar.
        uidActual()?.let { programador.programar(it) }
    }

    /**
     * Solo en debug y solo si se definió FIREBASE_EMULATOR_HOST: apunta a
     * Firebase Emulator Suite para probar sin tocar el proyecto real.
     * La variante release siempre usa el proyecto de Firebase.
     */
    private fun configurarEmuladorFirebase() {
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        if (!BuildConfig.DEBUG || host.isBlank()) return
        firebaseAuth.useEmulator(host, 9099)
        firestore.useEmulator(host, 8080)
        Log.i("FIREBASE", "Usando Firebase Emulator Suite en $host")
    }
}
