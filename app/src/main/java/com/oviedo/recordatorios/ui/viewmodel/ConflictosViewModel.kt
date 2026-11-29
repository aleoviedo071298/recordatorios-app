package com.oviedo.recordatorios.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.oviedo.recordatorios.data.local.ConflictoDao
import com.oviedo.recordatorios.data.sync.ProgramadorSync
import com.oviedo.recordatorios.data.sync.ResolverConflictos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Conflictos abiertos de la cuenta [uid]. Se crea uno nuevo por sesión. */
class ConflictosViewModel(
    private val uid: String,
    private val dao: ConflictoDao,
    private val resolver: ResolverConflictos,
    private val programador: ProgramadorSync
) : ViewModel() {

    val conflictos = dao.observarPendientes(uid).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _procesando = MutableStateFlow<Int?>(null)
    val procesando = _procesando.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun resolverConflicto(conflictoId: Int, conservarLocal: Boolean) {
        if (_procesando.value != null) return
        _procesando.value = conflictoId
        _error.value = null

        viewModelScope.launch {
            try {
                resolver.resolver(uid = uid, conflictoId = conflictoId, conservarLocal = conservarLocal)
                // Con la versión local hay que volver a enviar el cambio.
                if (conservarLocal) programador.programar(uid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _error.value = e.message ?: "No se pudo resolver el conflicto. Revisá la conexión."
            } finally {
                _procesando.value = null
            }
        }
    }
}
