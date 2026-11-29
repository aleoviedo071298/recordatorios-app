package com.oviedo.recordatorios.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oviedo.recordatorios.ui.viewmodel.ConflictosViewModel
import com.oviedo.recordatorios.ui.viewmodel.ConflictosViewModelFactory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaConflictos(
    factory: ConflictosViewModelFactory,
    onVolver: () -> Unit
) {
    val vm: ConflictosViewModel = viewModel(
        factory = factory
    )

    val conflictos by vm.conflictos.collectAsStateWithLifecycle()
    val procesando by vm.procesando.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Conflictos de sincronización") },
                navigationIcon = {
                    TextButton(onClick = onVolver) {
                        Text("Volver")
                    }
                }
            )
        }
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (error != null) {
                Text(
                    text = error ?: "",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp)
                )
            }

            if (conflictos.isEmpty()) {
                Text(
                    text = "No hay conflictos pendientes",
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(
                        items = conflictos,
                        key = { it.id }
                    ) { conflicto ->

                        ElevatedCard(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement =
                                    Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "Conflicto detectado",
                                    style = MaterialTheme.typography.titleMedium
                                )

                                Text("Versión local:")
                                Text(
                                    text = conflicto.tituloLocal,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                HorizontalDivider()

                                Text("Versión remota:")
                                Text(
                                    text = conflicto.tituloRemoto,
                                    style = MaterialTheme.typography.bodyLarge
                                )

                                Button(
                                    onClick = {
                                        vm.resolverConflicto(
                                            conflicto.id,
                                            true
                                        )
                                    },
                                    enabled = procesando == null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Conservar versión local")
                                }

                                OutlinedButton(
                                    onClick = {
                                        vm.resolverConflicto(
                                            conflicto.id,
                                            false
                                        )
                                    },
                                    enabled = procesando == null,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Conservar versión remota")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
