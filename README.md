# SportPro

App Android para la gestión de academias de fútbol (Desarrollo de Soluciones Móviles – ESAN 2026-02).

- Kotlin + Jetpack Compose (Material 3), MVVM con ViewModel + StateFlow, Navigation Compose con menú lateral.
- Firebase (plan gratuito Spark): Authentication y Cloud Firestore (con caché sin conexión y listeners en tiempo real).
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

## Pruebas unitarias
Las funciones de estadísticas, marcador y corrección (en `data/model`) tienen pruebas JUnit en `app/src/test`.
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
