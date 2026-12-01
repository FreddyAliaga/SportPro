# SportPro – Guía para agentes (Claude Code)

App Android de gestión de academias de fútbol. Proyecto del curso **Desarrollo de Soluciones Móviles – ESAN 2026-02** (docente: Luis Chang).
Responsable de este repositorio: **Freddy Aliaga** (FreddyAliaga). Equipo: Leopoldo (krackdian), Osmar (deigu0), Orlando (JavierYuen1).
**Solo Freddy sube cambios a este repositorio** (los compañeros ya no son colaboradores).

## Cómo trabajar con Freddy
- Freddy está aprendiendo Android y Git. **Responde en español, con palabras simples y paso a paso.**
- **Explica qué vas a cambiar y por qué antes de hacerlo.** Cambios pequeños y revisables.
- **No hagas commit, push ni Pull Request sin que Freddy lo pida.** Los commits deben salir a nombre de Freddy (su Git local).
- Si un cambio afecta a otra historia de usuario, dilo en vez de hacerlo.

## Stack (igual que el profesor; NO actualizar versiones sin pedirlo)
- Kotlin 2.2.10 · AGP 9.4.0 · Gradle 9.6.0 · Java 11 · compileSdk/targetSdk 37 · **minSdk 34**
- Jetpack Compose (BoM 2026.02.01) + Material 3 + material-icons-extended · Navigation Compose 2.10.1 · Coil 2.7.0
- lifecycle-viewmodel-compose 2.11.0
- Firebase BoM 34.19.0: firebase-auth, firebase-firestore · plugin google-services 4.5.0
- US-015 (sin versión propia, por el BoM): firebase-ai, firebase-config, firebase-appcheck-playintegrity y
  firebase-appcheck-debug (solo `debugImplementation`; proveedor en `src/debug` y `src/release`, `AppCheckSetup.kt`)
- Versiones en `gradle/libs.versions.toml`.

## Arquitectura (MVVM, lo exige el curso)
- `data/model` → modelos (data class)
- `data/remote` → acceso a Firebase (objetos/repositorios con `suspend` + `await()` y `Result`), como `FirebaseAuthManager` del profesor
- `presentation/<módulo>` → pantallas Compose + su `ViewModel` con `StateFlow` (`MutableStateFlow` privado, `asStateFlow()` público, `viewModelScope`)
- `presentation/components` → componentes reutilizables con el estilo de SportPro
- `presentation/navigation` → `AppNavGraph` con rutas string (estilo del profesor) y Navigation Drawer para pantallas con sesión
- `ui/theme` → colores y tipografía
- **No** lanzar corrutinas con `CoroutineScope(Dispatchers.Main)` dentro de composables: usar el ViewModel.
- Excepciones acordadas (US-008), escritas con `set()`/`WriteBatch` **sin esperar al servidor** (sin `await()`):
  - Los **eventos** del partido (sin transacción ni `ConnectionChecker`) para que funcionen sin conexión. Toda lectura y
    escritura de eventos pasa por `data/remote/MatchEventRepository.kt`.
  - El **cronómetro** (iniciar, pausar, reanudar, finalizar) va en el mismo repositorio, pero **sí exige conexión**
    (`ConnectionChecker`), porque la regla lo compara con la hora del servidor.
  - `AcademyRepository.publishMyMemberEntry`: cada usuario activo publica su ficha del directorio
    `academies/{id}/members/{uid}` (nombre, rol y estado) al iniciar sesión; si no hay conexión se envía después.
- El marcador (`scoreOf`) y el minuto (`Match.currentMinute`) están en `data/model` para que los usen US-009 y US-011.
- US-009: **corregir y anular** eventos SÍ exige conexión y usa **transacción** (`MatchEventRepository.correctEvent` /
  `voidEvent`): lee la versión del evento y, si cambió desde que se abrió el formulario, no se aplica ("Tu corrección
  no se aplicó…"). Corregir = mismo documento con `version + 1`; anular = `status "ANULADO"` (nunca se borra ni se
  "des-anula"). En la misma transacción se crea `matches/{m}/events/{e}/eventHistory/{version}` (autor, hora del
  servidor, `before`/`after` con los 7 campos y `noteChanged`, sin el texto de la observación). Se llama
  `eventHistory` (no `history`) para no mezclarse con `players/{id}/history` en `collectionGroup`.
  `late` y `postInsert` no cambian al corregir. En un 'cambio' no se cambia el equipo.
  Quién corrige o anula (`canChangeEvents`, en reglas y en `Match`): el DT del equipo siempre; un operador solo
  mientras el partido NO está FINALIZADO. Las inserciones posteriores (US-008) siguen con `canRecord`.
  La regla no acepta correcciones vacías (debe cambiar un campo o la observación).
- US-011: las estadísticas se calculan con funciones puras en `data/model/Stats.kt` (`teamStatsOf`, `playerStatsOf`),
  con pruebas JUnit en `app/src/test` (`gradlew testDebugUnitTest`). Goles del jugador = eventos VIGENTES que afectan
  el marcador, de Nosotros y con ese jugador. La asistencia (US-005) queda en `attendancePercent = null`.
- US-015: lógica pura en `data/model/Summary.kt` (+ `SummaryJson.kt`), pruebas en `SummaryTest`; acceso en
  `data/remote/SummaryRepository.kt` (Firebase AI Logic con Gemini Developer API, modelo por defecto
  `gemini-3.8-flash`, temperatura baja, JSON con `responseSchema`, 30 s, exige conexión; Remote Config
  `summary_model` y `summary_max_generations` con `coerceIn(1, 5)`); pantallas en `presentation/summary`.
  - Al modelo solo van equipos, marcador y eventos VIGENTES con ids cortos E1, E2… (tabla en el teléfono), minuto,
    tipo (`typeName`, riesgo aceptado), equipo, dorsal y `dorsalSale` en 'cambio'. Nunca nombres, observaciones,
    `playerId`, `createdBy`, `createdByName` ni `academyId`.
  - Identificadores "Jugador #7" / "Rival #7" / minutos "23'"; verificación y reemplazo solo con esos patrones y borde
    de palabra. "Jugador s/n" (sin dorsal, dorsal repetido o fuera del plantel actual) nunca se reemplaza. Los nombres
    del mapa `names` salen del nombre corto del evento.
  - Firestore: `matches/{m}/summaries/{n}` (n 1..5 en orden; BORRADOR → PUBLICADO → REEMPLAZADO; SOLO texto,
    `names`, estado y aprobación), `matches/{m}/summaryDrafts/{n}` (lo que generó Gemini: entrada, refs, hechos,
    lectura, modelo y plantilla; solo DT del equipo y ADM; se crea en la misma transacción que summaries/{n};
    update/delete false; decisión de Freddy para que la academia no lea lo generado) y
    `matches/{m}/summaryReviews/{n}` (evaluación, solo DT y ADM). Aprobar = un lote (resumen + evaluación + anterior
    REEMPLAZADO). Alertas y 'Desactualizado' (huella SHA-256 de id:versión:estado de los eventos) se calculan al mostrar.
  - Remote Config: intervalo de 60 s en debug y 1 h en release (`BuildVariantSettings.kt` en src/debug y src/release,
    sin buildConfig). Modelo inexistente (404) → mensaje propio, distinto del de conexión.
  - Decisiones de Freddy (30/11): PUBLICADO lo lee cualquier miembro activo de la academia; ADM lee borradores y
    evaluación sin editar; se puede regenerar y volver a publicar dentro del límite de 5; comunidad → US-013.
  - Límites aceptados: dorsal actual del plantel; solo cuenta la generación guardada (las descartadas gastan cuota de
    Gemini); las reglas no revisan cada hecho; el máximo menor de Remote Config lo aplica la app; un solo PUBLICADO lo
    asegura la app. App Check con "Aplicar" SOLO en Firebase AI Logic; el token de depuración nunca va al repo.
- Límites conocidos de US-009 / US-011 (aceptados, plan Spark):
  - Las reglas de US-010 dejan leer los eventos a todos los miembros de la academia (también los anulados).
    Ocultar los anulados y el historial a la familia y limitar las estadísticas individuales (el apoderado solo ve
    las de sus jugadores) lo hace la app. `eventHistory` y `eventNotes` sí están cerrados por las reglas.
  - `noteChanged` del historial no lo verifica del todo la regla (solo que la observación se escribió en la misma
    operación cuando ningún campo cambió).
  - Las estadísticas de PAD/JUG usan el **equipo actual** del jugador: tras un traslado no se cuentan sus partidos
    con el equipo anterior.
  - "Partido jugado" exige ser titular o entrar por un 'cambio': en un partido sin alineación, un jugador que no
    entró por cambio no suma partido jugado (sus goles y tarjetas sí cuentan).

## Firebase: SOLO plan gratuito (Spark) – restricción del profesor
- Proyecto `sportpro-841f9`. Firestore en `southamerica-east1`, **modo producción** con reglas en `firestore.rules` (se publican desde la consola).
- **Disponible:** Authentication (correo/contraseña), Firestore (offline + listeners), FCM (recepción y envíos desde consola), App Check, Remote Config, Firebase AI Logic con **Gemini Developer API**.
- **NO disponible (no proponer):** Cloud Functions, Cloud Storage, Gemini de Agent Platform/Vertex, cualquier cosa que requiera Blaze.
- Alternativas acordadas: notificaciones como **bandeja dentro de la app** (la escribe la app que realiza la acción) + FCM con envíos desde la consola; moderación con contador de reportes en transacción (3 reportes = oculto); **fotos comprimidas (máx. 150 KB) en Firestore**; comunidad **solo texto**; el marcador lo calcula cada dispositivo a partir de los eventos vigentes.

## Privacidad y permisos (lo exige el curso)
- **Solo personas de 18 años o más tienen cuenta.** Los jugadores menores de 18 **no tienen cuenta**: el DT crea su perfil y su apoderado (PAD) lo gestiona y responde por ellos. Toda notificación dirigida a un menor la recibe su apoderado.
- Matriz de permisos por rol (sección 2.6 del documento de requisitos v3.0). Datos privados del jugador en `players/{id}/private/data`. El DT no ve mensualidades.
- Ninguna información de jugadores ni de partidos sale de la academia; la comunidad solo ve publicaciones y avisos. Los menores no participan en la comunidad.
- Notificaciones **sin datos sensibles**. Al modelo de IA **nunca** se envían nombres ni observaciones: los jugadores van como "Jugador #7" / "Rival #7".
- Eventos de partido: **nunca se borran físicamente** (correcciones con versión e historial).
- Al registrarse se acepta una casilla de **términos de uso** (no hay proceso de consentimiento ni derechos ARCO: se retiraron en la simplificación v3.0).
- Usar siempre **datos ficticios** para pruebas.

## Diseño (Opción G "Turquesa familiar")
- Primario `#0E6B6F`, fondo `#F2F8F8`, tarjetas blancas, superficie suave `#DDF0EF`, acento coral `#FF7A59` (solo decorativo), error `#C2410C`.
- Tipografía Nunito (res/font). Botones tipo píldora de 58 dp, tarjetas muy redondeadas (22–32 dp), áreas táctiles ≥ 44 dp.
- Tono cercano y familiar en español ("¡Hola!", "¡Te encontramos!").
- Usar los componentes de `presentation/components` en lugar de crear estilos nuevos.

## Git
- Una rama por historia: `feature/US-XXX-descripcion`. Pull Request hacia `main`; solo Freddy sube y une los cambios.
- Después de unir un Pull Request, **su rama se borra** (en GitHub y en local).
- Mensajes de commit en español, claros: "US-001: valida código de invitación".
- No subir `.idea/`, `local.properties` ni claves. `google-services.json` sí va en el repo (como hace el profesor).

## Historias de usuario (documento de requisitos v3.0, simplificado)
16 historias (US-001 a US-016, 71 puntos). Cada comportamiento vive en una sola historia; las demás la citan con "(US-XXX)".
Están como issues #1 a #16 en el GitHub Project **"SportPro – Historias de Usuario"**.
- Freddy: US-001 Registro e inicio de sesión · US-002 Academia y equipos · US-003 Plantel y perfil · US-008 Registro del partido en vivo · US-009 Corrección y anulación con trazabilidad · US-015 Resumen con IA.
- Leopoldo: US-005 Entrenamientos y asistencia · US-010 Tiempo real · US-013 Comunidad y moderación.
- Orlando: US-007 Catálogo de eventos · US-012 Anuncios y notificaciones · US-016 Privacidad y permisos.
- La US-002 (partiendo del trabajo de Leopoldo) y la US-003 las desarrolla Freddy (acordado en octubre 2026).
- Osmar: US-004 Mensualidades · US-006 Convocatoria y alineación · US-011 Estadísticas · US-014 Avisos de pruebas.

### Estado de las historias (noviembre 2026)
- **Hechas:** US-001, US-002, US-003, US-006, US-007, base de US-012 (bandeja de notificaciones en la app),
  US-008 (registro en vivo, operadores, sin conexión), US-010 (marcador y cronología en tiempo real),
  US-009 (corrección y anulación con historial) y US-011 (estadísticas; la asistencia llega con US-005).
- **En curso:** US-015 (resumen con IA) en `feature/US-015-resumen-ia`; publicar en la comunidad queda para US-013.
- **Pendientes:** US-004, US-005, US-012 (anuncios), US-013, US-014, US-016.

## Índices de Firestore (se crean en la consola)
- Grupo de colecciones `eventHistory`: `academyId` ascendente + `changedAt` descendente (consulta del ADM
  "Correcciones y anulaciones", US-009). Ver README.

## Datos de prueba en Firestore
- Los códigos de invitación se crean desde la app: los de DT, el ADM en "Usuarios e invitaciones" (US-002); los PAD/JUG,
  el DT o el ADM en el perfil del jugador ("Nuevo jugador" → "Invitar apoderado" / "Invitar jugador", US-003).
- Campos de un código: academyId, academyName, teamId, teamName, city, role, playerId?, playerName?, invitedByName, used, usedBy?, usedAt?, expiresAt?, status? ("ANULADO" lo invalida).
- Directorio `academies/{id}/members/{uid}` (US-008): cada usuario aparece al iniciar sesión con la app actual;
  solo guarda nombre, rol y estado.

## Agente revisor
Si te piden **revisar**, no edites archivos: compara la rama con `main` (`git diff main...HEAD`) y entrega una lista de problemas ordenada de más grave a menos grave, revisando criterios de aceptación de la historia, privacidad, reglas de Firestore, estilo del profesor (versiones, carpetas, MVVM), manejo de errores y textos en español.
