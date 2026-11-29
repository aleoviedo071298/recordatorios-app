package com.oviedo.recordatorios

import com.oviedo.recordatorios.data.local.RecordatorioEntity
import com.oviedo.recordatorios.data.mapper.toDomain
import com.oviedo.recordatorios.data.mapper.toEntityRemota
import com.oviedo.recordatorios.data.mapper.toFirestoreDto
import com.oviedo.recordatorios.data.preferences.OrdenListado
import com.oviedo.recordatorios.data.remote.firestore.RecordatorioFirestoreDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapeosTest {

    private val documento = RecordatorioFirestoreDto(
        titulo = "  Estudiar Room  ",
        descripcion = "   ",
        categoria = "Estudio",
        prioridad = "Alta",
        estado = "Pendiente",
        fecha = 1_700_000_000_000L,
        eliminado = false,
        versionRemota = 3,
        ultimaOperacionId = "op-1"
    )

    @Test
    fun documentoValido_seConvierteEnEntidadSincronizadaDelUsuario() {
        val entidad = documento.toEntityRemota("uid-a", "rem-1")!!

        assertEquals("uid-a", entidad.usuarioId)
        assertEquals("rem-1", entidad.idRemoto)
        assertEquals("Estudiar Room", entidad.titulo)
        assertNull(entidad.descripcion)
        assertEquals(3L, entidad.versionRemota)
        assertFalse(entidad.pendienteSincronizacion)
    }

    @Test
    fun documentoSinTituloOSinIdentificadores_seDescarta() {
        assertNull(documento.copy(titulo = " ").toEntityRemota("uid-a", "rem-1"))
        assertNull(documento.toEntityRemota("", "rem-1"))
        assertNull(documento.toEntityRemota("uid-a", ""))
    }

    @Test
    fun valoresDesconocidos_usanLosPredeterminados() {
        val entidad = documento.copy(categoria = "Otra", prioridad = "X", estado = "")
            .toEntityRemota("uid-a", "rem-1")!!

        assertEquals("Personal", entidad.categoria)
        assertEquals("Media", entidad.prioridad)
        assertEquals("Pendiente", entidad.estado)
    }

    @Test
    fun entidadADocumento_conservaVersionYBorradoLogico() {
        val entidad = RecordatorioEntity(
            id = 7, titulo = "Pagar", descripcion = null, categoria = "Personal",
            prioridad = "Baja", estado = "Pendiente", fecha = 5L,
            eliminado = true, versionRemota = 2, usuarioId = "uid-a"
        )
        val dto = entidad.toFirestoreDto()

        assertEquals("", dto.descripcion)
        assertTrue(dto.eliminado)
        assertEquals(2L, dto.versionRemota)
    }

    @Test
    fun estadoDeSincronizacion_seDerivaDeLaEntidad() {
        val base = RecordatorioEntity(
            id = 1, titulo = "Prueba", descripcion = null, categoria = "Trabajo",
            prioridad = "Baja", estado = "Pendiente", fecha = 1L
        )

        assertEquals(EstadoSincronizacion.Pendiente, base.toDomain().estadoSincronizacion)
        assertEquals(
            EstadoSincronizacion.Sincronizado,
            base.copy(pendienteSincronizacion = false).toDomain().estadoSincronizacion
        )
        assertEquals(
            EstadoSincronizacion.Error("Conflicto"),
            base.copy(errorSincronizacion = "Conflicto").toDomain().estadoSincronizacion
        )
    }

    @Test
    fun ordenDesconocido_vuelveAFecha() {
        assertEquals(OrdenListado.FECHA, OrdenListado.desdeTexto("ALFABETICO_INVERSO"))
        assertEquals(OrdenListado.FECHA, OrdenListado.desdeTexto(null))
        assertEquals(OrdenListado.TITULO, OrdenListado.desdeTexto("TITULO"))
    }
}
