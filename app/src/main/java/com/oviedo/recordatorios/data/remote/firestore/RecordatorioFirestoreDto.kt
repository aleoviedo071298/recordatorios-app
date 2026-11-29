package com.oviedo.recordatorios.data.remote.firestore

/**
 * Documento de Firestore (users/{uid}/reminders/{reminderId}).
 * Los valores por defecto generan el constructor sin argumentos que
 * Firestore necesita para deserializar.
 */
data class RecordatorioFirestoreDto(
    val titulo: String = "",
    val descripcion: String = "",
    val categoria: String = "",
    val prioridad: String = "",
    val estado: String = "",
    val fecha: Long = 0L,
    val eliminado: Boolean = false,
    val versionRemota: Long = 0L,
    val ultimaOperacionId: String = ""
)
