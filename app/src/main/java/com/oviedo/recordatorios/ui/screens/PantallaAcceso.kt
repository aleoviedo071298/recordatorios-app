package com.oviedo.recordatorios.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.oviedo.recordatorios.ui.state.AuthUiState
import com.oviedo.recordatorios.ui.viewmodel.AuthViewModel
import com.oviedo.recordatorios.ui.viewmodel.AuthViewModelFactory

@Composable
fun PantallaAcceso(
    factory: AuthViewModelFactory
) {
    val authViewModel: AuthViewModel = viewModel(
        factory = factory
    )

    val estado by authViewModel.authState
        .collectAsStateWithLifecycle()

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var esRegistro by rememberSaveable { mutableStateOf(false) }

    val procesando = estado == AuthUiState.Procesando

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "RecordatoriosApp",
            style = MaterialTheme.typography.headlineMedium
        )

        Spacer(Modifier.height(24.dp))

        Text(
            text = if (esRegistro) {
                "Crear cuenta"
            } else {
                "Iniciar sesión"
            },
            style = MaterialTheme.typography.titleLarge
        )

        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Correo electrónico") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Contraseña") },
            visualTransformation =
                PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                if (esRegistro) {
                    authViewModel.registrar(email, password)
                } else {
                    authViewModel.iniciarSesion(email, password)
                }
            },
            enabled = !procesando &&
                email.isNotBlank() &&
                password.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                if (procesando) {
                    "Procesando..."
                } else if (esRegistro) {
                    "Registrarme"
                } else {
                    "Ingresar"
                }
            )
        }

        TextButton(
            onClick = {
                esRegistro = !esRegistro
            },
            enabled = !procesando
        ) {
            Text(
                if (esRegistro) {
                    "Ya tengo cuenta"
                } else {
                    "Crear una cuenta"
                }
            )
        }

        when (val actual = estado) {
            is AuthUiState.Error -> Text(
                text = actual.mensaje,
                color = MaterialTheme.colorScheme.error
            )
            is AuthUiState.SinSesion -> actual.mensaje?.let {
                Text(text = it, color = MaterialTheme.colorScheme.error)
            }
            else -> Unit
        }
    }
}
