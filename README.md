# SportPro

App Android para la gestión de academias de fútbol (Desarrollo de Soluciones Móviles – ESAN 2026-02).

- Kotlin + Jetpack Compose (Material 3), MVVM con ViewModel + StateFlow, Navigation Compose con menú lateral.
- Firebase (plan gratuito Spark): Authentication, Cloud Firestore (con caché sin conexión y listeners en tiempo real),
  Cloud Messaging (push enviados desde la consola), y Firebase AI Logic con **Gemini Developer API**, App Check y
  Remote Config (US-015).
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
  apoderado, las de sus jugadores. Cada jugador muestra además su % de asistencia a entrenamientos (US-005) en las
  mismas fechas del filtro.
- **US-005 · Entrenamientos y asistencia:** biblioteca de ejercicios de la academia (nombre, objetivo, descripción,
  duración, categoría Técnica/Táctica/Física/Portero y materiales; se desactivan, nunca se borran; el DT edita los que
  creó y el ADM todos). Sesiones del DT con fecha, hora, lugar, objetivo y ejercicios ordenados; la duración total se
  calcula sola (no se guarda). Al crearla, cambiar su horario o lugar o cancelarla, el equipo recibe un aviso (los
  menores, a través de sus apoderados). Asistencia con un toque (Presente, Tardanza, Ausente, Justificado) solo por el
  DT del equipo, desde la hora de inicio hasta 48 horas después; funciona sin conexión ("Pendiente de sincronizar").
  Historial por jugador con el % de cada mes: % = (Presente + Tardanza) / (Presente + Tardanza + Ausente); Justificado
  no cuenta; sin registros o todo Justificado = "Sin datos".
- **US-012 · Anuncios y notificaciones:** el DT publica a su equipo o a toda la academia; el ADM además por categoría.
  Cada destinatario (DT, ADM, jugadores mayores y apoderados de los menores) recibe un aviso en su bandeja en tiempo
  real; al tocarlo se abre el anuncio, la sesión o el partido. Avisos de nueva sesión, cambio y cancelación, y de
  "resumen publicado" (US-015). Push con **Firebase Cloud Messaging** enviados desde la consola (el envío automático
  necesita Cloud Functions, que no está en el plan gratuito). Los textos de los avisos nunca llevan datos sensibles.
- **US-013 · Comunidad y moderación:** feed en dos pestañas, **"Mi academia"** (las de mi academia) y **"Pública"** (las
  públicas de todas las academias), de 20 en 20 y con academia, rol y nombre del autor. Publicaciones de texto
  (máx. 1 000 caracteres, visibilidad 'Academia' o 'Pública'), comentarios (máx. 500) y un "Me gusta" por persona. No se
  aceptan celulares ni correos. El autor edita (marca "editado") o elimina lo suyo. Cualquiera reporta una vez por
  contenido con un motivo; con 3 reportes se oculta. El ADM de la academia del autor tiene "Reportes" (restaurar,
  mantener oculto, eliminar, bloquear y quitar el bloqueo) y cada acción queda registrada. Además, el DT puede
  compartir el resumen publicado de un partido (US-015), solo en 'Mi academia'.
- **US-014 · Avisos de pruebas:** el ADM o el DT de una academia **verificada** publica avisos con título, categoría,
  posiciones, fecha y hora, lugar, ciudad, distrito, requisitos, contacto institucional y vigencia. Todos ven los
  vigentes y los filtran por categoría, posición, fechas y ciudad o distrito. Se pueden reportar.
- **US-015 · Resumen del partido con IA:** en un partido Finalizado, el DT del equipo toca "Resumen con IA" (detalle
  del partido) y genera un borrador con Gemini (máximo 5 por partido, "Generaciones: 2 de 5"). La app marca
  "No respaldado" y "Omisión", muestra la cronología para comparar, deja editar el texto con identificadores
  ("Jugador #7") con vista previa con nombres y, al "Aprobar y publicar", pide la evaluación (utilidad 1–5, omisiones,
  errores o información inventada, correcciones). El resumen publicado aparece como "Resumen del partido" en el
  detalle y en la vista "En vivo" para los miembros de la academia, con nombres cortos y la etiqueta "Desactualizado"
  si un evento cambió después. El ADM ve borradores y evaluaciones sin editar. Al publicarlo, la familia de los
  jugadores activos del equipo recibe el aviso "Ya está el resumen del partido" (si falla, "Reintentar avisos"), y el
  DT puede "Compartir en la comunidad" (solo 'Mi academia', sin nombres ni dorsales). **Pendiente:** probarla en un
  teléfono real con App Check (token de depuración).
- **US-004 · Registro simulado de mensualidades:** el ADM elige un equipo y un mes (el anterior, el actual o los 2
  siguientes) y toca "Generar mensualidades" con el monto referencial en soles (S/, hasta 5 000) y la fecha de
  vencimiento: se crea una mensualidad Pendiente por cada jugador activo que aún no la tiene (generar dos veces no
  duplica ni da error). Luego la marca como "Pagada" con la fecha (no futura) y el medio (efectivo, transferencia u
  otro). **No hay pagos reales ni pasarela de pago** (RN-023). "Vencida" se calcula al mostrar (pendiente y con la fecha
  de vencimiento ya pasada). El apoderado ve las de sus jugadores y el jugador mayor, las suyas. El DT no tiene acceso.
- **US-016 · Privacidad y permisos por rol:** las reglas de Firestore aplican la matriz de permisos (ver "Matriz de
  permisos"). En el perfil del jugador, cada uno de los 8 datos privados muestra un candado con "Lo ven el DT del
  equipo, la administración y la familia". **Pendiente:** probar las reglas con Firebase Emulator Suite (criterio 4).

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
  REEMPLAZADO en el mismo lote); compartirlo en la comunidad se conectó al unir la US-013 (ver más abajo).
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

## US-013 y US-014: decisiones y límites
- **Usuario verificado (RN-017):** correo verificado en Firebase Auth (`request.auth.token.email_verified`) y cuenta
  activa en una academia. Los menores no tienen cuenta, así que no participan.
- **Nada se borra:** eliminar = `status 'ELIMINADO'` con el texto vacío. Único borrado físico: quitar un "Me gusta".
- **Celular o correo:** la app y la regla usan el **mismo patrón** (`CONTACT_PATTERN` / `communityContactPattern`).
  Detecta celulares de 9 dígitos que empiezan con 9 (con espacios, puntos o guiones, y con +51) y correos
  `algo@algo.dominio`. No detecta números escritos con palabras ni correos con "arroba".
- **Reportes:** un documento por persona y contenido (`reportCases/{caso}/reports/{uid}`) y un solo contador
  (`reportCount`, en el contenido), sumado en una transacción. Restaurar pone el contador en 0, pero quien ya reportó no
  puede volver a reportar ese contenido.
- **Bloqueo:** `communityBlocks/{uid}` con `active` (nunca se borra) y su registro en `communityBlocks/{uid}/actions`.
  Solo lo leen la persona bloqueada (ve el motivo) y el ADM. La persona bloqueada puede leer, reportar y eliminar lo
  suyo, pero no publicar, comentar, reaccionar, editar ni publicar avisos.
- **Academia verificada (RN-018):** campo `verified` de `academies/{id}`. Lo cambia **solo** el equipo de SportPro desde
  la consola: Firestore Database → `academies` → documento de la academia → campo `verified` → `true` → Actualizar.
- **Contacto del aviso:** se copia el `institutionalEmail` de la academia al publicar (la regla lo compara). Límite: si
  la academia cambia su correo después, los avisos ya publicados conservan el correo antiguo.
- **Vigencia:** la consulta de la app pide solo los avisos `VISIBLE` con `validUntil` mayor que "ahora + 5 minutos", y
  la app vuelve a filtrar en el teléfono. Así se cumple que un aviso vencido deja de mostrarse (criterio 3). La regla
  de lectura NO compara con `request.time`, para que un teléfono con el reloj atrasado no reciba "permiso denegado".
  Límite: un aviso vencido (pero visible) se puede leer si alguien conoce su ID. Un aviso que vence en los próximos
  5 minutos ya no aparece.
- **Límite · moderación de comentarios:** un comentario lo modera el ADM de la academia de **quien comenta**. Si alguien
  de otra academia comenta en una publicación 'Pública' de tu academia, tu ADM no puede restaurarlo, eliminarlo ni
  bloquear a esa persona: solo se oculta con 3 reportes, hasta que lo revise el ADM de su academia.
- **Límite · `reportCases`:** quien reporta necesita consultar el caso por su ID dentro de la transacción, así que
  cualquier usuario verificado puede leer un caso si conoce su ID (`POST_…`, `COMMENT_…`, `AVISO_…`). El caso solo
  tiene el tipo de contenido, la academia y el nombre del autor, y las fechas: no revela quién reportó ni el motivo
  (eso está en `reports/{uid}`, que solo lee su autor y el ADM). Listar los casos sigue siendo solo para el ADM.
- **Me gusta en el feed:** para saber si ya di "Me gusta", la app lee mi documento `likes/{uid}` de cada publicación
  de la página (20 lecturas más por página).
- **Resumen con IA en la comunidad (US-015):** en la pantalla del resumen PUBLICADO, solo el DT del equipo ve
  "Compartir en la comunidad". Crea una publicación `kind 'RESUMEN_PARTIDO'` con visibilidad **siempre 'Academia'**
  (nunca 'Pública': ninguna información de partidos sale de la academia), con ID fijo `RESUMEN_{matchId}_{n}` (una
  sola vez por resumen) y con "un jugador de [equipo]" / "un jugador del rival" en lugar de "Jugador #7" / "Rival #7"
  (sin nombres ni dorsales). Puede tener hasta 5 200 caracteres (el resumen tiene hasta 5 000). La regla exige que
  quien publica sea el DT del equipo del partido y que ese resumen esté PUBLICADO. Si ya se compartió, la regla lo
  rechaza y la app dice dónde encontrarlo. Estas publicaciones **no se editan**: su autor solo puede eliminarlas.
  Una publicación de texto normal no puede usar un ID `RESUMEN_…` (la regla lo impide).
- **Límite aceptado · resumen compartido eliminado:** si el autor o el ADM eliminan el resumen compartido, ese número
  de resumen ya no se puede volver a compartir (el documento sigue existiendo como ELIMINADO). Sí se puede compartir
  uno nuevo después de generar y publicar otra versión (dentro del límite de 5).

## US-004 y US-016: decisiones y límites
- **Mensualidades:** `fees/{playerId}_{AAAA-MM}` con `academyId`, `teamId`, `playerId`, `playerName` (nombre corto),
  `period`, `amount`, `dueDate`, `status` (PENDIENTE o PAGADA), `paidAt`, `paidMethod`, `paidBy`, `createdBy`,
  `createdAt` y `updatedAt`. El ID fijo evita duplicados.
- **Generar:** exige conexión. La app lee antes en el servidor las mensualidades de la academia en ese mes
  (`academyId` + `period`, también las de jugadores trasladados) y crea solo las que faltan, en lotes de **9** (las reglas
  permiten 20 lecturas por lote; con 9, aunque la lectura del perfil no se comparta: 9 jugadores + 9 perfiles = 18).
  Las mensualidades y las fechas ("hoy", vencimiento y pago) usan la hora de Lima (`ZONA_LIMA`). La regla no usa `exists()`: un `set()` sobre
  una mensualidad que ya existe cuenta como edición y se rechaza.
- **Lectura:** el ADM consulta siempre con `academyId`; la familia, una vez por jugador con `where playerId == X`
  (la regla revisa al jugador real con `isFamily`). El DT no tiene ninguna regla de lectura (RN-015).
- **Fechas:** el vencimiento y la fecha de pago se guardan como el inicio del día en la zona del teléfono. "Vencida" se
  decide por día: hoy es posterior al día de vencimiento.
- **Límites aceptados (US-004):** las mensualidades nunca se borran y el monto no se edita (un error de tipeo no se
  corrige); tampoco se "des-marca" un pago.
- **US-016, criterios 1 y 2:** se revisaron las reglas actuales y ya se cumplen (ver la matriz). Los compañeros no leen
  el perfil de otro jugador (solo ven nombres cortos y datos deportivos en convocatorias, alineación y eventos); los
  datos de jugadores y partidos solo los leen los miembros de la academia; en la comunidad solo hay publicaciones y
  avisos (el resumen compartido no lleva nombres ni dorsales) y los menores no tienen cuenta, así que no participan.
- **US-016, criterio 4 (PENDIENTE):** las reglas no se probaron con Firebase Emulator Suite (decisión de Freddy del
  05/12, por falta de tiempo). No hay `firebase.json` ni pruebas de reglas en el repositorio.

## Matriz de permisos (según `firestore.rules`)
"Familia" = los apoderados del jugador o el propio jugador mayor de edad, con la cuenta activa. "Miembros" = cualquier
usuario activo de la academia. Nada se borra (salvo quitar un "Me gusta" y el token de FCM al cerrar sesión).

| Colección | Leen | Escriben |
|---|---|---|
| `users/{uid}` | La propia persona y el ADM de su academia | La propia persona (registro y verificación); el ADM (estado y equipo del DT) |
| `users/{uid}/fcmTokens` | Solo su dueño | Solo su dueño |
| `invitations/{código}` | Quien conoce el código (uno); el ADM y el DT listan los suyos | ADM (DT), DT o ADM (PAD/JUG); se gastan al registrarse |
| `academies`, `teams`, `eventTypes` | Miembros | ADM |
| `academies/{a}/members` | DT y ADM | Cada uno su ficha; el ADM al (des)activar cuentas |
| `academies/{a}/exercises` | DT y ADM | DT y ADM (el DT edita solo los suyos) |
| `players/{id}` (datos deportivos) | ADM, DT del equipo y familia (los compañeros NO) | ADM y DT del equipo; la familia solo `hasEmergencyContact` |
| `players/{id}/private/data` | ADM, DT del equipo y familia | DT/ADM la fecha de nacimiento; la familia contacto, emergencia, foto y datos físicos |
| `players/{id}/history` | ADM y DT del equipo | ADM y DT del equipo |
| `matches`, `events`, `lineup` | Miembros | DT del equipo y operadores |
| `eventNotes`, `eventHistory` | DT del equipo, operadores y ADM | DT del equipo y operadores |
| `callups` | DT del equipo y ADM; la familia, la de su jugador | DT convoca; la familia responde |
| `callupReasons` | DT del equipo; quien respondió, la suya | Quien responde |
| `summaries` | BORRADOR: DT del equipo y ADM; PUBLICADO: miembros | DT del equipo |
| `summaryDrafts`, `summaryReviews` | DT del equipo y ADM | DT del equipo |
| `trainings` | Miembros | DT del equipo |
| `trainings/{t}/attendance` | DT del equipo y ADM; la familia, la de su jugador | DT del equipo |
| `fees` (US-004) | ADM; la familia, las de su jugador; **el DT no** | ADM (generar y marcar como pagada) |
| `announcements` | Sus destinatarios y el ADM | DT (su equipo o la academia) y ADM |
| `notifications` | Solo su destinatario | Quien hace la acción, para el destinatario real |
| `communityPosts`, `comments`, `likes` | Usuarios verificados (mayores de edad): 'Mi academia' o 'Pública' | Usuarios verificados no bloqueados |
| `trialNotices` | Usuarios verificados | ADM y DT de una academia verificada |
| `reportCases`, `communityBlocks` | ADM de la academia (quien reporta: un caso por ID) | Quien reporta; el ADM modera y bloquea |

## Librerías de Firebase
Todas sin versión propia: las controla el **Firebase BoM 34.19.0** (`app/build.gradle.kts`).
- `firebase-auth`, `firebase-firestore`
- `firebase-messaging` (US-012): recibe los push. El token de cada teléfono se guarda en `users/{uid}/fcmTokens/{token}`
  al iniciar sesión y se borra al cerrar sesión.
- `firebase-ai`, `firebase-config`, `firebase-appcheck-playintegrity` y `firebase-appcheck-debug` (solo debug): US-015.

## Probar un push desde la consola (US-012)
1. Instala la versión de depuración, inicia sesión y toca **Activar avisos** en el inicio (Android 13+ pide permiso).
2. En Logcat filtra por `SportProPush`: aparece "Token de FCM de este teléfono (solo para pruebas): …". Cópialo.
3. Consola de Firebase → **Messaging** (Mensajería) → **Crear tu primera campaña** → **Mensajes de Firebase
   Notifications** → escribe un título y un texto (sin datos sensibles).
4. Toca **Enviar mensaje de prueba**, pega el token, toca **+** y luego **Probar**.
5. Con la app cerrada o en segundo plano, Android muestra el push solo; con la app abierta, la app lo muestra.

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

Al unir US-015 con main (03/12) se agregó en `communityPosts`:
- Un `allow create` nuevo para `kind 'RESUMEN_PARTIDO'` (ver "Resumen con IA en la comunidad"). Lee el perfil, el
  bloqueo, el partido, el equipo y el resumen (5 de 10).
- En "Editar" (autor), la condición `resource.data.kind == 'TEXTO'`: un resumen compartido no se edita; su autor solo
  lo puede pasar a ELIMINADO (con el texto vacío), como cualquier publicación.

US-004 agregó `fees/{feeId}`: solo el ADM crea (Pendiente, jugador activo de ese equipo, ID `playerId_AAAA-MM`,
monto mayor que 0 y hasta 5 000) y marca como pagada (de Pendiente a Pagada, con fecha no futura y medio
EFECTIVO / TRANSFERENCIA / OTRO). Leen el ADM y la familia del jugador; el DT no.

Nada se borra.

## Índices de Firestore
La consulta del ADM "Correcciones y anulaciones" (US-009) necesita un índice compuesto de **grupo de colecciones**:
1. Consola de Firebase → **Firestore Database** → pestaña **Índices** → **Compuestos** → **Crear índice**.
2. ID de la colección: `eventHistory` · Alcance de la consulta: **Grupo de colecciones**.
3. Campos: `academyId` **Ascendente** y `changedAt` **Descendente**. Toca **Crear** y espera a que diga "Habilitado".

También puedes abrir la pantalla como ADM: si falta el índice, en Logcat (filtro `SportPro`) aparece el enlace para
crearlo directamente.

La asistencia de la US-005 necesita **dos** índices compuestos más, también de **grupo de colecciones**
(ID de la colección: `attendance`):

| Para qué | Campos |
|---|---|
| Asistencia del equipo (DT y ADM: Estadísticas y perfil del jugador) | `academyId` Ascendente · `teamId` Ascendente · `trainingStartsAt` Descendente |
| Historial de UN jugador (apoderado y jugador mayor) | `playerId` Ascendente · `trainingStartsAt` Descendente |

Si falta alguno, la pantalla muestra un error y en Logcat (filtro `SportPro`) aparece el enlace para crearlo.
Los anuncios (`recipientUids` array-contains) y las sesiones (`academyId` + `teamId`) no necesitan índices compuestos.

US-013 y US-014 necesitan estos índices compuestos (alcance **Colección**, salvo que se indique otra cosa):

| Colección | Campos | Para |
|---|---|---|
| `communityPosts` | `academyId` ↑, `status` ↑, `createdAt` ↓ | Feed "Mi academia" |
| `communityPosts` | `visibility` ↑, `status` ↑, `createdAt` ↓ | Feed "Pública" |
| `comments` | `status` ↑, `createdAt` ↑ | Comentarios de una publicación |
| `trialNotices` | `status` ↑, `validUntil` ↑ | Avisos vigentes |
| `reportCases` | `academyId` ↑, `lastReportAt` ↓ | Bandeja "Reportes" del ADM |

Los bloqueos activos (`communityBlocks` con `academyId` y `active`) solo usan igualdades: no necesitan índice compuesto.

Las mensualidades de la US-004 **no necesitan índice**: el ADM consulta con dos igualdades (`academyId` + `period`) y
la familia con una (`playerId`), sin `orderBy`; el orden se hace en el teléfono.

## Pruebas unitarias
Las funciones de estadísticas, marcador y corrección (en `data/model`) tienen pruebas JUnit en `app/src/test`
(`StatsTest`). También las de la US-005 (`TrainingTest`: duración total, ventana de asistencia y % mensual), la US-012
(`AnnouncementTest`: destinatarios de un anuncio y textos de los avisos), la comunidad (`CommunityTest`:
celular/correo, límites de texto, reportes y moderación), los avisos de pruebas (`TrialNoticeTest`: vigencia,
formulario y filtros) y el resumen con IA de la US-015 (`SummaryTest`: entrada anónima, formato, "No respaldado",
"Omisión", reemplazo de nombres, "Desactualizado", destinatarios del aviso "resumen publicado" y texto para la
comunidad sin nombres ni dorsales) y las mensualidades de la US-004 (`FeeTest`: ID del mes, "Vencida" por día,
jugadores a generar sin duplicar, monto y fechas).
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
