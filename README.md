# RecordatoriosApp

> App Android hecha con Kotlin y Jetpack Compose para gestionar recordatorios. La versión final usa Room como fuente local, sincroniza cada cuenta con Cloud Firestore, identifica a las personas con Firebase Authentication y se distribuye como APK y AAB release firmados.

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-34A853?style=for-the-badge&logo=android&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white)
![Firebase](https://img.shields.io/badge/Firebase-FFCA28?style=for-the-badge&logo=firebase&logoColor=black)
![Room](https://img.shields.io/badge/Room-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&logo=gradle&logoColor=white)

## Acerca del proyecto

Proyecto de **Programación Mobile**: Teclab, Tecnicatura Superior en Programación (Bimestre 2B). La app se desarrolló de forma incremental a lo largo de los cuatro módulos de la materia.

| Entrega | Contenido |
|---|---|
| **Actividad 1** | Proyecto inicial, modelo de dominio con data classes y sealed classes, primera pantalla de listado. |
| **Actividad 2** | Listado, creación y detalle; formulario validado; ViewModel + UiState + StateFlow; Navigation Compose. |
| **Actividad 3** | DataStore, Room, repositorio local-first, sincronización en segundo plano y funcionamiento offline. |
| **Actividad 4** (actual) | Firebase Authentication, Cloud Firestore por usuario, reglas de seguridad, resolución de conflictos, pruebas automatizadas y release firmada. |

**Versión actual:** `1.0.0-rc1` (`versionCode` 4).

## Stack tecnológico

| Capa | Detalle |
|---|---|
| **Lenguaje** | Kotlin 2.2 (KSP para Room) |
| **UI** | Jetpack Compose + Material 3, Navigation Compose 2.10 |
| **Estado** | ViewModel, StateFlow, Coroutines, `collectAsStateWithLifecycle` |
| **Persistencia local** | Room 2.8 (recordatorios y conflictos) · Preferences DataStore (configuración) |
| **Cloud** | Firebase Authentication (correo y contraseña) · Cloud Firestore |
| **Segundo plano** | WorkManager 2.11 |
| **SDK** | `minSdk` 26 · `targetSdk` / `compileSdk` 37 |

## Arquitectura

La interfaz siempre lee de **Room**. Firestore complementa los datos locales mediante una sincronización controlada: la app funciona igual sin conexión y envía los cambios cuando vuelve la red.

```
Compose ──evento──▶ ViewModel ──▶ RepositorioRoom ──1. escribe (pendiente)──▶ Room
   ▲                                   │                                      │
   └──────── StateFlow ◀── Flow (filtrado por uid) ◀─────────────────────────┘
                                       │ 2. programa
                                       ▼
            WorkManager ──▶ SincronizadorFirestore ──▶ Firestore  users/{uid}/reminders/{id}
            (trabajo único  ImportadorFirestore    ◀──  (transacción con versión)
             por cuenta)    ResolverConflictos
```

- Ninguna función `@Composable` llama a Firebase. Los ViewModel dependen de interfaces (`RecordatorioRepository`, `AuthRepository`), no de clases de Firebase.
- Los errores del proveedor se traducen en la capa de datos: la interfaz recibe estados de carga, éxito y error con mensajes propios.

## Sincronización con Firestore

Cada recordatorio tiene un UUID estable (`idRemoto`) que es el id del documento en Firestore, así un reintento modifica el mismo documento y no crea otro.

| Campo | Uso |
|---|---|
| `pendienteSincronizacion` | Hay cambios locales sin confirmar por el servidor. |
| `operacionPendienteId` / `ultimaOperacionId` | Identifican cada cambio. Si un envío se repite (corte de red, app cerrada antes de confirmar), el servidor reconoce la operación y no la aplica dos veces. |
| `versionLocal` | Sube con cada edición local; solo se confirma lo que realmente se envió. |
| `versionRemota` | Versión del documento. La escritura es una transacción que exige la versión esperada: si otro dispositivo lo cambió, se detecta un conflicto. |
| `eliminado` | Borrado lógico, que también se sincroniza. |

| Situación | Qué hace la app |
|---|---|
| Sin red, timeout o servidor no disponible | El cambio queda pendiente; WorkManager reintenta con backoff exponencial. |
| Rechazo permanente (permisos, datos inválidos) | El registro queda con error, se sigue con los demás y se puede reintentar desde la interfaz. |
| Conflicto (cambio remoto concurrente) | Se registra un solo conflicto por registro y no se bloquea al resto. En la pantalla **Conflictos** se elige conservar la versión local o la remota. |
| Sesión distinta o inválida | Se detiene sin enviar ni guardar datos de otra cuenta. |

La descarga (`ImportadorFirestore`) recupera los datos en otro dispositivo y nunca pisa un cambio local pendiente.

## Seguridad

- **Autenticación:** Firebase Authentication. La app no guarda contraseñas ni tokens; al abrirla verifica la sesión con el servidor y, si la cuenta fue deshabilitada o eliminada, cierra la sesión.
- **Autorización en el servidor:** [`firestore.rules`](firestore.rules) permite a cada cuenta leer y escribir solo `users/{su uid}/reminders`, valida los campos, exige que la versión suba de a una y no permite borrar documentos. La visibilidad de los botones no es el único control.
- **Aislamiento local:** todas las consultas de Room filtran por `usuarioId`. Al cambiar de cuenta, la otra persona no ve los datos de la sesión anterior; al cerrar sesión se cancela la sincronización de esa cuenta.
- **Protección local:** la base y las preferencias están excluidas de las copias de seguridad de Android.
- **Firma:** la clave y sus contraseñas no están en el repositorio.

## Pruebas

| Tipo | Qué cubre | Cómo ejecutarlas |
|---|---|---|
| Unitarias (JVM) | ViewModels con repositorios simulados (cargando, éxito, error, sesión inválida), mapeos y validaciones | `./gradlew testDebugUnitTest` |
| Instrumentadas | Room real con Firestore simulado: creación, edición offline, reintento sin duplicar, borrado, recuperación en otro dispositivo, conflictos, aislamiento entre cuentas y migraciones 1 → 8 | `./gradlew connectedDebugAndroidTest` (emulador o dispositivo) |
| Reglas de Firestore | 16 casos con Firebase Emulator Suite: acceso propio, acceso ajeno, sin sesión, versión y validación de datos | `.\firestore-tests\correr.ps1` (requiere Node.js) |

## Configuración y compilación

**Requisitos:** Android Studio reciente con SDK 37, y un emulador o un dispositivo con depuración USB.

```bash
git clone https://github.com/aleoviedo071298/recordatorios-app.git
```

1. Abrir la carpeta en Android Studio y esperar la sincronización de Gradle.
2. Ejecutar la configuración `app` (variante debug).

**Firebase Emulator (opcional, solo debug):** con `RECORDATORIOS_FIREBASE_EMULATOR_HOST=10.0.2.2` en `gradle.properties`, la variante debug usa Auth y Firestore locales en lugar del proyecto real. Ver [`gradle.properties.example`](gradle.properties.example).

### Release firmada

1. Crear un keystore fuera del control de versiones (por ejemplo, en `keystore/`, que está en `.gitignore`).
2. Copiar [`keystore.properties.example`](keystore.properties.example) como `keystore.properties` y completar ruta, alias y contraseñas.
3. Generar los artefactos:

```bash
./gradlew assembleRelease bundleRelease
```

Salidas: `app/build/outputs/apk/release/app-release.apk` y `app/build/outputs/bundle/release/app-release.aab`. Sin `keystore.properties` la release se compila sin firmar.

| Build type | versionName | Uso |
|---|---|---|
| `debug` | `1.0.0-rc1-debug` | Desarrollo; puede apuntar a Firebase Emulator. |
| `release` | `1.0.0-rc1` | Versión candidata para testers: firmada, R8 activado, no depurable. |

## Estructura

```
app/src/main/java/com/oviedo/recordatorios/
├── MainActivity.kt / RecordatoriosApplication.kt   Navegación según la sesión y dependencias
├── data/
│   ├── auth/            AuthRepository y su implementación con Firebase
│   ├── local/           Entidades, DAO, base de datos y migraciones (esquema en app/schemas)
│   ├── mapper/          Dominio ↔ Room ↔ Firestore
│   ├── preferences/     DataStore
│   ├── remote/firestore Fuente remota y modelo del documento
│   └── sync/            Sincronizador, importador, conflictos y WorkManager
└── ui/                  Pantallas, componentes, estados y ViewModels
```

---

**Alejandro Oviedo** · [LinkedIn](https://www.linkedin.com/in/aleoviedo071298/) · [GitHub](https://github.com/aleoviedo071298)
