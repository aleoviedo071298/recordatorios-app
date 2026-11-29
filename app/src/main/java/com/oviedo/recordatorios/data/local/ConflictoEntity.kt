package com.oviedo.recordatorios.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "conflictos")
data class ConflictoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val usuarioId: String,
    val recordatorioRemotoId: String,
    val tituloLocal: String,
    val tituloRemoto: String,
    val fechaDeteccion: Long = System.currentTimeMillis(),
    val resuelto: Boolean = false
)
