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

## Pruebas unitarias
Las funciones de estadísticas, marcador y corrección (en `data/model`) tienen pruebas JUnit en `app/src/test`.
También las de la US-005 (`TrainingTest`: duración total, ventana de asistencia y % mensual) y la US-012
(`AnnouncementTest`: destinatarios de un anuncio y textos de los avisos).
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
