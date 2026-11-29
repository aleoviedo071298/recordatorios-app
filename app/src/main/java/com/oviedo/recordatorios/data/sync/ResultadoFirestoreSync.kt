package com.oviedo.recordatorios.data.sync

enum class ResultadoFirestoreSync {
    /** No quedan cambios pendientes de la cuenta (o los que quedan tienen error o conflicto). */
    COMPLETADO,

    /** Falló la red o el servidor, o hubo cambios durante el envío: se reintenta. */
    REINTENTAR,

    /** La sesión cambió o dejó de ser válida: se detiene sin reintentar. */
    SESION_INVALIDA
}
