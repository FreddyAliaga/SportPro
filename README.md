# SportPro

App Android para la gestión de academias de fútbol (Desarrollo de Soluciones Móviles – ESAN 2026-02).

- Kotlin + Jetpack Compose (Material 3), MVVM con ViewModel + StateFlow, Navigation Compose con menú lateral.
- Firebase (plan gratuito Spark): Authentication, Cloud Firestore (con caché sin conexión y listeners en tiempo real) y
  Cloud Messaging (push enviados desde la consola).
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
  real; al tocarlo se abre el anuncio, la sesión o el partido. Avisos de nueva sesión, cambio y cancelación; el de
  "resumen publicado" queda preparado para la US-015. Push con **Firebase Cloud Messaging** enviados desde la consola
  (el envío automático necesita Cloud Functions, que no está en el plan gratuito). Los textos de los avisos nunca
  llevan datos sensibles.
- **US-013 · Comunidad y moderación:** feed en dos pestañas, **"Mi academia"** (las de mi academia) y **"Pública"** (las
  públicas de todas las academias), de 20 en 20 y con academia, rol y nombre del autor. Publicaciones solo de texto
  (máx. 1 000 caracteres, visibilidad 'Academia' o 'Pública'), comentarios (máx. 500) y un "Me gusta" por persona. No se
  aceptan celulares ni correos. El autor edita (marca "editado") o elimina lo suyo. Cualquiera reporta una vez por
  contenido con un motivo; con 3 reportes se oculta. El ADM de la academia del autor tiene "Reportes" (restaurar,
  mantener oculto, eliminar, bloquear y quitar el bloqueo) y cada acción queda registrada. Sin IA.
- **US-014 · Avisos de pruebas:** el ADM o el DT de una academia **verificada** publica avisos con título, categoría,
  posiciones, fecha y hora, lugar, ciudad, distrito, requisitos, contacto institucional y vigencia. Todos ven los
  vigentes y los filtran por categoría, posición, fechas y ciudad o distrito. Se pueden reportar.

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
- **Resumen con IA en la comunidad (US-015):** se conectará después de unir esa rama. La comunidad ya tiene el campo
  `kind` (hoy la regla solo acepta `'TEXTO'`); se agregará `'RESUMEN_PARTIDO'` forzado a visibilidad 'Academia',
  publicado solo por el DT del equipo con el resumen `PUBLICADO`, y con "un jugador de [equipo]" en lugar de nombres
  o dorsales.

## Librerías de Firebase
Todas sin versión propia: las controla el **Firebase BoM 34.19.0** (`app/build.gradle.kts`).
- `firebase-auth`, `firebase-firestore`
- `firebase-messaging` (US-012): recibe los push. El token de cada teléfono se guarda en `users/{uid}/fcmTokens/{token}`
  al iniciar sesión y se borra al cerrar sesión.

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

## Pruebas unitarias
Las funciones de estadísticas, marcador y corrección (en `data/model`) tienen pruebas JUnit en `app/src/test`.
También las de la US-005 (`TrainingTest`: duración total, ventana de asistencia y % mensual), la US-012
(`AnnouncementTest`: destinatarios de un anuncio y textos de los avisos), la comunidad (`CommunityTest`:
celular/correo, límites de texto, reportes y moderación) y los avisos de pruebas (`TrialNoticeTest`: vigencia,
formulario y filtros).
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
