package com.oviedo.recordatorios.data

import com.oviedo.recordatorios.EstadoRecordatorio
import com.oviedo.recordatorios.Prioridad
import com.oviedo.recordatorios.Recordatorio
import com.oviedo.recordatorios.data.local.RecordatorioDao
import com.oviedo.recordatorios.data.mapper.toDomain
import com.oviedo.recordatorios.data.mapper.toEntity
import com.oviedo.recordatorios.data.preferences.OrdenListado
import com.oviedo.recordatorios.data.preferences.PreferenciasApp
import com.oviedo.recordatorios.data.sync.ProgramadorSync
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Repositorio local-first.
 *
 * - Room es la fuente de verdad: toda lectura de la interfaz sale de acá y
 *   siempre filtrada por el uid de la sesión activa.
 * - Toda escritura se aplica primero en Room, queda pendiente y después se
 *   programa la sincronización con Firestore.
 * - Cuando cambia la sesión, los Flow pasan a los datos de la nueva cuenta
 *   (o a una lista vacía si no hay sesión).
 */
class RepositorioRoom(
    private val dao: RecordatorioDao,
    private val preferencias: Flow<PreferenciasApp>,
    private val sesion: Flow<String?>,
    private val uidActual: () -> String?,
    private val programador: ProgramadorSync
) : RecordatorioRepository {

    private fun uidRequerido(): String =
        uidActual() ?: throw IllegalStateException("No hay una sesión iniciada")

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observarListado(): Flow<ListadoRecordatorios> =
        sesion.distinctUntilChanged().flatMapLatest { uid ->
            if (uid == null) {
                flowOf(ListadoRecordatorios(emptyList(), 0))
            } else {
                combine(
                    dao.observarPorUsuario(uid),
                    preferencias.distinctUntilChanged()
                ) { entidades, prefs ->
                    val recordatorios = entidades.map { it.toDomain() }
                    val visibles = if (prefs.mostrarCompletados) {
                        recordatorios
                    } else {
                        recordatorios.filter { it.estado != EstadoRecordatorio.Completado }
                    }
                    ListadoRecordatorios(
                        recordatorios = ordenar(visibles, prefs.ordenListado),
                        totalGuardados = entidades.size
                    )
                }
            }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observarPorId(id: Int): Flow<Recordatorio?> =
        sesion.distinctUntilChanged().flatMapLatest { uid ->
            if (uid == null) flowOf(null)
            else dao.obtenerPorIdYUsuario(id, uid).map { it?.toDomain() }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observarEstadoSincronizacion(): Flow<EstadoSincronizacionGeneral> =
        sesion.distinctUntilChanged().flatMapLatest { uid ->
            if (uid == null) {
                flowOf(EstadoSincronizacionGeneral())
            } else {
                combine(
                    dao.observarCantidadPendientes(uid),
                    dao.observarCantidadConError(uid),
                    programador.observarEnCurso(uid)
                ) { pendientes, conError, enCurso ->
                    EstadoSincronizacionGeneral(pendientes, conError, enCurso)
                }
            }
        }

    override suspend fun obtenerPorId(id: Int): Recordatorio? =
        dao.obtenerPorIdYUsuario(id, uidRequerido()).first()?.toDomain()

    override suspend fun crearRecordatorio(recordatorio: Recordatorio) {
        val uid = uidRequerido()
        dao.insertar(
            recordatorio.toEntity().copy(
                id = 0,
                usuarioId = uid,
                idRemoto = UUID.randomUUID().toString(),
                pendienteSincronizacion = true,
                eliminado = false,
                versionLocal = 1L,
                versionRemota = 0L,
                errorSincronizacion = null,
                operacionPendienteId = UUID.randomUUID().toString()
            )
        )
        programador.programar(uid)
    }

    override suspend fun actualizarRecordatorio(recordatorio: Recordatorio) {
        val uid = uidRequerido()
        val actual = dao.obtenerPorIdYUsuario(recordatorio.id, uid).first()
            ?: throw IllegalArgumentException("Recordatorio no encontrado")
        val datos = recordatorio.toEntity()

        val filas = dao.actualizarPorUsuario(
            id = recordatorio.id,
            uid = uid,
            versionEsperada = actual.versionLocal,
            titulo = datos.titulo,
            descripcion = datos.descripcion,
            categoria = datos.categoria,
            prioridad = datos.prioridad,
            estado = datos.estado,
            operacionId = UUID.randomUUID().toString()
        )
        check(filas == 1) { "El recordatorio cambió. Volvé a intentarlo." }
        programador.programar(uid)
    }

    override suspend fun eliminarRecordatorio(id: Int) {
        val uid = uidRequerido()
        val actual = dao.obtenerPorIdYUsuario(id, uid).first()
            ?: throw IllegalArgumentException("Recordatorio no encontrado")

        val filas = dao.eliminarPorUsuarioYVersion(
            id = id,
            uid = uid,
            versionEsperada = actual.versionLocal,
            operacionId = UUID.randomUUID().toString()
        )
        check(filas == 1) { "El recordatorio cambió. Volvé a intentarlo." }
        programador.programar(uid)
    }

    override suspend fun reintentarSincronizacion() {
        val uid = uidActual() ?: return
        dao.limpiarErrores(uid)
        programador.programar(uid)
    }

    private fun ordenar(lista: List<Recordatorio>, orden: OrdenListado): List<Recordatorio> =
        when (orden) {
            OrdenListado.FECHA -> lista.sortedByDescending { it.fecha }
            OrdenListado.TITULO -> lista.sortedBy { it.titulo.lowercase() }
            OrdenListado.PRIORIDAD -> lista.sortedWith(
                compareBy<Recordatorio> {
                    when (it.prioridad) {
                        Prioridad.Alta -> 0
                        Prioridad.Media -> 1
                        Prioridad.Baja -> 2
                    }
                }.thenByDescending { it.fecha }
            )
        }
}
