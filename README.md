# SportPro

App Android para la gestión de academias de fútbol (Desarrollo de Soluciones Móviles – ESAN 2026-02).

- Kotlin + Jetpack Compose (Material 3), MVVM con ViewModel + StateFlow, Navigation Compose con menú lateral.
- Firebase (plan gratuito Spark): Authentication y Cloud Firestore (con caché sin conexión y listeners en tiempo real),
  Firebase AI Logic con **Gemini Developer API**, App Check y Remote Config (US-015).
- minSdk 34 · targetSdk 37.

## Estructura
- `data/model` – modelos de datos y reglas de negocio (por ejemplo, el cálculo del marcador y del minuto)
- `data/remote` – acceso a Firebase (repositorios)
- `presentation/<módulo>` – pantallas y ViewModels
- `presentation/components` – componentes reutilizables con el estilo de SportPro
- `presentation/navigation` – navegación
- `ui/theme` – colores y tipografía (Nunito)

## Historias implementadas
- **US-001 · Registro e inicio de sesión por rol:** bienvenida, código de invitación, crear cuenta (con términos de uso
  y bloqueo de menores de 18), verificación de correo, iniciar sesión, recuperar contraseña e inicio según el rol.
- **US-002 · Academia y equipos:** registro de la academia por su ADM, equipos, usuarios e invitaciones de DT.
- **US-003 · Plantel y perfil del jugador:** jugadores (datos deportivos y privados), códigos para apoderados y
  jugadores mayores, historial de altas, traslados y retiros.
- **US-006 · Convocatoria y alineación:** partidos, convocatoria con respuestas en tiempo real y alineación.
- **US-007 · Catálogo de eventos:** catálogo configurable por academia (íconos y colores).
- **US-012 (base) · Notificaciones dentro de la app:** bandeja de avisos sin datos sensibles.
- **US-008 · Registro del partido en vivo:** operadores designados por el DT, cronómetro (iniciar, pausar, reanudar,
  finalizar), registro en tres toques, funciona sin conexión ("X eventos pendientes de sincronizar"), eventos
  pendientes de identificar, registrados tarde e inserción posterior.
- **US-010 · Marcador y cronología en tiempo real:** vista "En vivo" para todos los miembros, marcador calculado en
  cada teléfono, aviso "Sin conexión" con el último estado conocido y marcador en la lista de partidos.
- **US-009 · Corrección y anulación con trazabilidad:** desde la cronología de "Registrar partido" (DT y operadores) se
  corrige el minuto, el equipo, el jugador o dorsal y la observación, o se anula con motivo obligatorio. Nada se borra:
  cada cambio sube la versión del evento y queda en su historial (`eventHistory`) con autor, fecha y campos antes y
  después ("Ver historial"). Los anulados se ven tachados solo para el DT y los operadores y dejan de contar en el
  marcador. Si dos personas corrigen a la vez, la segunda ve "Tu corrección no se aplicó". Filtro "Pendientes de
  identificar (N)" y consulta del ADM "Correcciones y anulaciones" de los últimos 30 días. Necesitan conexión.
- **US-011 · Estadísticas:** por equipo (jugados, ganados, empatados, perdidos, goles a favor y en contra, goleadores) y
  por jugador (partidos como titular o ingresando por un cambio, goles y tarjetas), solo con eventos vigentes de
  partidos finalizados y con filtro de fechas. DT y ADM ven las de todo el equipo; el jugador mayor, las suyas; el
  apoderado, las de sus jugadores. La asistencia a entrenamientos se agregará con la US-005.
- **US-015 · Resumen del partido con IA:** en un partido Finalizado, el DT del equipo toca "Resumen con IA" (detalle
  del partido) y genera un borrador con Gemini (máximo 5 por partido, "Generaciones: 2 de 5"). La app marca
  "No respaldado" y "Omisión", muestra la cronología para comparar, deja editar el texto con identificadores
  ("Jugador #7") con vista previa con nombres y, al "Aprobar y publicar", pide la evaluación (utilidad 1–5, omisiones,
  errores o información inventada, correcciones). El resumen publicado aparece como "Resumen del partido" en el
  detalle y en la vista "En vivo" para los miembros de la academia, con nombres cortos y la etiqueta "Desactualizado"
  si un evento cambió después. El ADM ve borradores y evaluaciones sin editar.

## US-015 · Resumen con IA: cómo funciona y decisiones
- **Librerías nuevas** (sin versión propia: las controla el Firebase BoM 34.19.0): `firebase-ai`, `firebase-config`,
  `firebase-appcheck-playintegrity` (versión final) y `firebase-appcheck-debug` (solo `debugImplementation`). El
  proveedor de App Check se instala en `src/debug` (depuración) y `src/release` (Play Integrity), archivo
  `AppCheckSetup.kt`. **La app no tiene ninguna clave** de Gemini.
- **Modelo por defecto:** `gemini-3.8-flash` (flash estable de la Gemini Developer API, noviembre de 2026), temperatura
  baja y respuesta JSON con `responseSchema`. Plantilla del prompt versionada en la app (`SUMMARY_PROMPT_VERSION`);
  cada versión guarda el modelo y la versión de la plantilla. Tiempo límite: 30 s, con mensaje y reintento.
- **Privacidad:** a la IA solo van los nombres de los equipos, el marcador y los eventos VIGENTES con ids cortos
  (E1, E2…; la tabla con el id real queda en el teléfono), minuto, tipo, equipo y dorsal (en un 'cambio', también el
  dorsal del que sale). Nuestros jugadores van como "Jugador #7" y los del rival como "Rival #7". Nunca nombres,
  observaciones, `playerId`, `createdBy`, `createdByName` ni `academyId`. Los nombres cortos ("Mateo R.") se ponen
  solo al mostrar dentro de la academia, y salen del nombre corto del evento, nunca del nombre completo.
- **Nivel gratuito de Gemini:** tiene límites por minuto y por día. Si se alcanzan, la app dice "Por ahora se alcanzó
  el límite gratuito de la IA…". Además, en el nivel gratuito Google puede usar los datos enviados para mejorar sus
  productos: por eso nunca se envían nombres ni observaciones.
- **Decisiones de Freddy (30/11):** el resumen PUBLICADO lo lee cualquier miembro activo de la academia (igual que los
  eventos de la US-010; la app lo muestra en la vista de ese partido); el ADM lee borradores y evaluaciones sin
  editar; se puede generar otra versión y volver a publicar dentro del límite de 5 (el publicado anterior pasa a
  REEMPLAZADO en el mismo lote); publicar en la comunidad queda para la US-013.
- **Límites aceptados:**
  - Dorsal: se usa el dorsal ACTUAL del plantel. Un jugador sin dorsal, con un dorsal repetido o que ya no está en el
    plantel va como "Jugador s/n" y su nombre no se reemplaza.
  - El tipo de evento se envía con su nombre del catálogo (`typeName`, por ejemplo "Gol"), que escribe el ADM.
  - Solo cuenta como generación la que se guarda; una respuesta descartada por formato o un error no gastan una de
    las 5 (sí gastan cuota del nivel gratuito).
  - Las reglas no revisan uno por uno los hechos (no tienen bucles), solo su tipo y tamaño. Un máximo menor que 5
    desde Remote Config lo aplica la app. Que haya un solo PUBLICADO lo asegura la app; si hubiera dos, se muestra el
    último.
  - Las alertas y "Desactualizado" se calculan al mostrar (no se guardan).

### Pasos en la consola de Firebase (US-015), en este orden
1. **App Check → Apps:** registra la app Android "SportPro" con el proveedor **Play Integrity**. Pide la huella
   SHA-256 del certificado: en la terminal, `.\gradlew.bat signingReport` (copia la línea `SHA-256` de `debug`).
2. **Token de depuración de cada emulador:** abre la app en el emulador. En Logcat (busca `DebugAppCheckProvider`)
   aparece *"Enter this debug secret into the allow list in the Firebase Console…"* con un token. En **App Check → Apps
   → ⋮ (menú de SportPro) → Administrar tokens de depuración → Agregar token**, pégalo con un nombre (por ejemplo
   "Emulador Carlos"). Repite en el otro emulador. **El token nunca se sube al repositorio.**
3. **Aplicar App Check SOLO a Firebase AI Logic:** en **App Check → APIs**, elige **Firebase AI Logic** →
   **Aplicar (Enforce)**. No lo apliques a Firestore ni a Authentication (las demás historias no lo necesitan).
4. **Remote Config:** crea `summary_model` (texto, valor `gemini-3.8-flash`) y `summary_max_generations` (número,
   valor `5`) y toca **Publicar cambios**. La app vuelve a leerlos como mucho cada **60 s en debug** (para probar) y
   cada hora en la versión final (`BuildVariantSettings.kt` en `src/debug` y `src/release`); si no existen, usa esos
   mismos valores por defecto (el máximo siempre queda entre 1 y 5). Si escribes un modelo que no existe, la app dice
   "El modelo de IA configurado no existe o ya no está disponible…".

## Reglas de seguridad de Firestore
Las reglas viven en `firestore.rules`. Para publicarlas:
1. Abre la consola de Firebase → proyecto **sportpro-841f9** → **Firestore Database** → pestaña **Reglas**.
2. Borra todo el contenido del editor y pega el archivo `firestore.rules` **completo** (no solo una parte).
3. Toca **Publicar**. Si hay un error de sintaxis, la consola lo marca con la línea.
4. Espera un minuto antes de probar la app (las reglas tardan un poco en aplicarse).

US-015 agregó:
- `matches/{m}/summaries/{n}`: solo texto editable / aprobado, nombres cortos, estado y aprobación. n de 1 a 5, en
  orden; el borrador lo leen solo el DT del equipo y el ADM; el PUBLICADO lo leen los miembros de la academia; editar
  solo `text` en BORRADOR; aprobar en lote con la evaluación; REEMPLAZADO solo si otro queda PUBLICADO en el mismo lote.
- `matches/{m}/summaryDrafts/{n}`: lo que generó Gemini (entrada anónima, tabla E1 → evento, hechos, lectura, modelo y
  versión de la plantilla). Solo lo leen el DT del equipo y el ADM; se crea en la misma transacción que
  `summaries/{n}` y nunca se edita. Así, al publicar, la academia no puede leer lo que generó Gemini.
- `matches/{m}/summaryReviews/{n}`: evaluación, solo DT y ADM.

Nada se borra.

## Índices de Firestore
La consulta del ADM "Correcciones y anulaciones" (US-009) necesita un índice compuesto de **grupo de colecciones**:
1. Consola de Firebase → **Firestore Database** → pestaña **Índices** → **Compuestos** → **Crear índice**.
2. ID de la colección: `eventHistory` · Alcance de la consulta: **Grupo de colecciones**.
3. Campos: `academyId` **Ascendente** y `changedAt` **Descendente**. Toca **Crear** y espera a que diga "Habilitado".

También puedes abrir la pantalla como ADM: si falta el índice, en Logcat (filtro `SportPro`) aparece el enlace para
crearlo directamente.

## Pruebas unitarias
Las funciones de estadísticas, marcador y corrección (en `data/model`) tienen pruebas JUnit en `app/src/test`
(`StatsTest`). El resumen con IA (US-015) tiene `SummaryTest`: entrada anónima, formato, "No respaldado", "Omisión",
reemplazo de nombres y "Desactualizado".
Para correrlas, en la terminal de Android Studio:

```
gradlew testDebugUnitTest
```

(En Windows PowerShell: `.\gradlew.bat testDebugUnitTest`.) El resultado queda en
`app/build/reports/tests/testDebugUnitTest/index.html`.

## Trabajo en el repositorio
- Una rama por historia: `feature/US-XXX-descripcion`, con Pull Request hacia `main`.
- Solo Freddy Aliaga sube cambios a este repositorio. Después de unir un Pull Request, su rama se borra.
- Las historias y su avance están en el GitHub Project **"SportPro – Historias de Usuario"**.
