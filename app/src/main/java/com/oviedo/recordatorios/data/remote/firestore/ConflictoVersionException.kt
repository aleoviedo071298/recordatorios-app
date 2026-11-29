package com.oviedo.recordatorios.data.remote.firestore

class ConflictoVersionException :
    RuntimeException("El documento remoto cambió")
