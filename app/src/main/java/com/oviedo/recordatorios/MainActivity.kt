package com.oviedo.recordatorios

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oviedo.recordatorios.ui.navigation.RecordatoriosNavHost
import com.oviedo.recordatorios.ui.screens.PantallaAcceso
import com.oviedo.recordatorios.ui.state.AuthUiState
import com.oviedo.recordatorios.ui.theme.RecordatoriosAppTheme
import com.oviedo.recordatorios.ui.viewmodel.AuthViewModel
import com.oviedo.recordatorios.ui.viewmodel.ConflictosViewModelFactory
import com.oviedo.recordatorios.ui.viewmodel.PreferenciasViewModel
import com.oviedo.recordatorios.ui.viewmodel.PreferenciasViewModelFactory
import com.oviedo.recordatorios.ui.viewmodel.RecordatoriosViewModelFactory

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repositorio = (application as RecordatoriosApplication).repositorio
        val viewModelFactory = RecordatoriosViewModelFactory(repositorio)
        val preferenciasFactory = PreferenciasViewModelFactory(
            (application as RecordatoriosApplication).preferenciasRepository
        )
        setContent {
            val app = application as RecordatoriosApplication
            val authViewModel: AuthViewModel = viewModel(
                factory = app.authViewModelFactory
            )

            val authState by authViewModel.authState
                .collectAsStateWithLifecycle()

            val preferenciasViewModel: PreferenciasViewModel = viewModel(
                factory = preferenciasFactory
            )

            val preferencias by preferenciasViewModel.preferencias
                .collectAsStateWithLifecycle()

            RecordatoriosAppTheme(
                darkTheme = preferencias.temaOscuro
            ) {
                when (val sesion = authState) {

                    AuthUiState.Cargando -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }

                    is AuthUiState.SinSesion,
                    AuthUiState.Procesando,
                    is AuthUiState.Error -> {
                        PantallaAcceso(
                            factory = app.authViewModelFactory
                        )
                    }

                    is AuthUiState.Autenticado -> {
                        LaunchedEffect(sesion.uid) {
                            app.programador.programar(sesion.uid)
                        }
                        val conflictosFactory = remember(sesion.uid) {
                            ConflictosViewModelFactory(
                                uid = sesion.uid,
                                dao = app.database.conflictoDao(),
                                resolver = app.resolverConflictos,
                                programador = app.programador
                            )
                        }
                        key(sesion.uid) {
                            RecordatoriosNavHost(
                                viewModelFactory = viewModelFactory,
                                preferenciasFactory = preferenciasFactory,
                                conflictosFactory = conflictosFactory,
                                uid = sesion.uid,
                                onCerrarSesion = {
                                    authViewModel.cerrarSesion()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

fun nombreCategoria(categoria: Categoria): String =
    when (categoria) {
        Categoria.Estudio -> "Estudio"
        Categoria.Trabajo -> "Trabajo"
        Categoria.Personal -> "Personal"
    }

fun nombrePrioridad(prioridad: Prioridad): String =
    when (prioridad) {
        Prioridad.Alta -> "Alta"
        Prioridad.Media -> "Media"
        Prioridad.Baja -> "Baja"
    }

fun nombreEstado(estado: EstadoRecordatorio): String =
    when (estado) {
        EstadoRecordatorio.Pendiente -> "Pendiente"
        EstadoRecordatorio.Completado -> "Completado"
        EstadoRecordatorio.Cancelado -> "Cancelado"
    }
