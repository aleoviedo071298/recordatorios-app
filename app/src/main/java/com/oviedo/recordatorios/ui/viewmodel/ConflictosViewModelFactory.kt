package com.oviedo.recordatorios.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.oviedo.recordatorios.data.local.ConflictoDao
import com.oviedo.recordatorios.data.sync.ProgramadorSync
import com.oviedo.recordatorios.data.sync.ResolverConflictos

class ConflictosViewModelFactory(
    private val uid: String,
    private val dao: ConflictoDao,
    private val resolver: ResolverConflictos,
    private val programador: ProgramadorSync
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ConflictosViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ConflictosViewModel(uid, dao, resolver, programador) as T
        }
        throw IllegalArgumentException("ViewModel desconocido: ${modelClass.name}")
    }
}
