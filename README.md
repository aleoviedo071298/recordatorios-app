# RecordatoriosApp

App de recordatorios para Android hecha con Kotlin y Jetpack Compose. Es el trabajo práctico de **Programación Mobile** (Teclab, Tecnicatura Superior en Programación) y la fui armando a lo largo de los cuatro módulos de la materia.

## Entregas

- **Actividad 1:** proyecto inicial, modelo de datos y la primera pantalla con el listado.
- **Actividad 2:** pantallas de listado, creación y detalle, formulario con validaciones, ViewModel y navegación.
- **Actividad 3:** DataStore, Room, sincronización en segundo plano y uso sin internet.
- **Actividad 4 (esta):** cuentas con Firebase Authentication, sincronización con Cloud Firestore, reglas de seguridad y versión release firmada.

Versión actual: `1.0.0-rc1` (versionCode 4).

## Capturas

Pruebas hechas en el emulador (Pixel 9 Pro, API 37) con el proyecto de Firebase.

| Crear | Editar sin internet | Vuelve la conexión |
|:---:|:---:|:---:|
| <img src="docs/actividad4/01_crear_sincronizado.png" width="220" alt="Recordatorio creado y sincronizado"> | <img src="docs/actividad4/02_offline_pendiente.png" width="220" alt="Cambio pendiente en modo avión"> | <img src="docs/actividad4/03_reconexion_sincronizado.png" width="220" alt="Cambio sincronizado al volver la red"> |
| Queda sincronizado. | Queda pendiente hasta que vuelva la red. | Se manda y queda sincronizado. |

| Reinstalar la app | Otra cuenta | Sesión inválida |
|:---:|:---:|:---:|
| <img src="docs/actividad4/04_reinstalar_recupera.png" width="220" alt="Datos recuperados después de reinstalar"> | <img src="docs/actividad4/05_otra_cuenta.png" width="220" alt="Otra cuenta solo ve sus datos"> | <img src="docs/actividad4/06_sesion_invalida.png" width="220" alt="Sesión cerrada por cuenta inhabilitada"> |
| Los datos vuelven desde Firestore. | Solo se ven los recordatorios de esa cuenta. | Si la cuenta se inhabilita, se cierra la sesión. |

El mismo recordatorio en Firestore después de editarlo sin internet (no se duplicó, solo subió la versión):

<img src="docs/actividad4/09_firestore_documento.png" width="600" alt="Documento en la consola de Firestore">

Prueba de las reglas en el Rules Playground: otra cuenta no puede leer el recordatorio, el dueño sí.

| Otra cuenta | Dueño |
|:---:|:---:|
| <img src="docs/actividad4/07_reglas_denegado.jpg" width="400" alt="Lectura denegada"> | <img src="docs/actividad4/08_reglas_permitido.jpg" width="400" alt="Lectura permitida"> |

## Tecnologías

- Kotlin y Jetpack Compose (Material 3, Navigation Compose)
- ViewModel, StateFlow y Coroutines
- Room para los recordatorios y DataStore para las preferencias
- WorkManager para sincronizar en segundo plano
- Firebase Authentication y Cloud Firestore
- minSdk 26, targetSdk y compileSdk 37

## Cómo funciona

La pantalla siempre lee los datos de Room. Cuando se crea o se edita un recordatorio, primero se guarda en Room como pendiente y después WorkManager lo manda a Firestore cuando hay internet. Por eso la app se puede usar sin conexión.

```
Pantalla (Compose) -> ViewModel -> Repositorio -> Room
                                       |
                                       v
                                  WorkManager -> Firestore (users/{uid}/reminders/{id})
```

- Las pantallas no llaman a Firebase: eso queda en la capa de datos.
- Cada recordatorio tiene un id fijo (UUID) que también es el id en Firestore, así si un envío se repite no se crea un duplicado.
- Cada documento tiene un número de versión. Si dos dispositivos cambian lo mismo, la app lo marca como conflicto y en la pantalla **Conflictos** se elige qué versión dejar.

## Seguridad

- Para entrar hay que iniciar sesión con correo y contraseña (Firebase Authentication). La app no guarda la contraseña.
- Las reglas de Firestore ([`firestore.rules`](firestore.rules)) solo dejan leer y escribir los recordatorios propios.
- En el teléfono, las consultas de Room filtran por usuario, así que si cambia la cuenta no se ven los datos de la anterior.
- Si la cuenta se inhabilita o se borra, al abrir la app se cierra la sesión.
- Los datos de la firma no están en el repositorio.

## Pruebas

- Unitarias: `./gradlew testDebugUnitTest`
- Instrumentadas (con emulador): `./gradlew connectedDebugAndroidTest`
- Reglas de Firestore con el emulador de Firebase: `.\firestore-tests\correr.ps1` (necesita Node.js)

## Cómo ejecutarla

Se necesita Android Studio con el SDK 37 y un emulador o un celular.

```bash
git clone https://github.com/aleoviedo071298/recordatorios-app.git
```

1. Abrir la carpeta en Android Studio y esperar que sincronice Gradle.
2. Ejecutar la configuración `app`.

Opcional: para usar el emulador de Firebase en vez del proyecto real, ver [`gradle.properties.example`](gradle.properties.example).

### Versión release

1. Crear un keystore fuera del repositorio (la carpeta `keystore/` está en el `.gitignore`).
2. Copiar [`keystore.properties.example`](keystore.properties.example) como `keystore.properties` y completar los datos.
3. Ejecutar:

```bash
./gradlew assembleRelease bundleRelease
```

El APK queda en `app/build/outputs/apk/release/` y el AAB en `app/build/outputs/bundle/release/`.

---

**Alejandro Oviedo** · [LinkedIn](https://www.linkedin.com/in/aleoviedo071298/) · [GitHub](https://github.com/aleoviedo071298)
