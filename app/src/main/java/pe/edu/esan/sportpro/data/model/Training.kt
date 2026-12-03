package pe.edu.esan.sportpro.data.model

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// US-005 · Entrenamientos, biblioteca de ejercicios y asistencia.
// Funciones PURAS (sin Firebase ni Android): se prueban con JUnit en app/src/test (TrainingTest).

// ---------------------------------------------------------------- Biblioteca de ejercicios (RN-006)

// Ejercicio de la academia: academies/{academyId}/exercises/{exerciseId}
// Reutilizable en cualquier sesión de la academia. Nunca se borra: desactivar = active false.
// El DT edita solo los que él creó; el ADM edita todos.
data class Exercise(
    val id: String = "",
    val name: String = "",
    val objective: String = "",
    val description: String = "",
    val durationMin: Int = 10,           // duración estimada en minutos
    val category: String = EXERCISE_CATEGORIES.first(),
    val materials: String = "",
    val active: Boolean = true,
    val createdBy: String = "",
    val createdByName: String = ""
) {
    // ¿Puede editarlo? El ADM todos; el DT solo los que creó (la regla lo vuelve a revisar)
    fun canEdit(profile: UserProfile?): Boolean =
        profile != null && (profile.role == "ADM" || (profile.role == "DT" && profile.uid == createdBy))
}

val EXERCISE_CATEGORIES = listOf("Técnica", "Táctica", "Física", "Portero")

const val EXERCISE_NAME_MIN = 3
const val EXERCISE_NAME_MAX = 60
const val EXERCISE_TEXT_MAX = 300        // objetivo y materiales
const val EXERCISE_DESCRIPTION_MAX = 600
val EXERCISE_DURATION_RANGE = 1..120

// Datos que se escriben en "Nuevo ejercicio" / "Editar ejercicio" (la duración como texto mientras se escribe)
data class ExerciseForm(
    val id: String = "",               // "" = ejercicio nuevo
    val name: String = "",
    val objective: String = "",
    val description: String = "",
    val durationMin: String = "",
    val category: String = EXERCISE_CATEGORIES.first(),
    val materials: String = ""
)

data class ExerciseFormErrors(
    val name: String? = null,
    val objective: String? = null,
    val description: String? = null,
    val durationMin: String? = null,
    val materials: String? = null
) {
    val hasErrors: Boolean get() = listOf(name, objective, description, durationMin, materials).any { it != null }
}

fun validateExerciseForm(form: ExerciseForm): ExerciseFormErrors {
    val duration = form.durationMin.toIntOrNull()
    return ExerciseFormErrors(
        name = when {
            form.name.trim().length < EXERCISE_NAME_MIN -> "Escribe el nombre del ejercicio (mínimo $EXERCISE_NAME_MIN letras)."
            form.name.trim().length > EXERCISE_NAME_MAX -> "Máximo $EXERCISE_NAME_MAX caracteres."
            else -> null
        },
        objective = when {
            form.objective.isBlank() -> "Escribe el objetivo del ejercicio."
            form.objective.trim().length > EXERCISE_TEXT_MAX -> "Máximo $EXERCISE_TEXT_MAX caracteres."
            else -> null
        },
        description = when {
            form.description.isBlank() -> "Escribe cómo se hace el ejercicio."
            form.description.trim().length > EXERCISE_DESCRIPTION_MAX -> "Máximo $EXERCISE_DESCRIPTION_MAX caracteres."
            else -> null
        },
        durationMin = if (duration == null || duration !in EXERCISE_DURATION_RANGE)
            "Escribe los minutos (de ${EXERCISE_DURATION_RANGE.first} a ${EXERCISE_DURATION_RANGE.last})." else null,
        materials = if (form.materials.trim().length > EXERCISE_TEXT_MAX) "Máximo $EXERCISE_TEXT_MAX caracteres." else null
    )
}

fun Exercise.toForm() = ExerciseForm(
    id = id,
    name = name,
    objective = objective,
    description = description,
    durationMin = durationMin.toString(),
    category = category,
    materials = materials
)

// ---------------------------------------------------------------- Sesión de entrenamiento

// Sesión: trainings/{trainingId} (colección raíz, como matches). Nunca se borra: cancelar = status "CANCELADA".
// La lista de ejercicios está ORDENADA y lleva una copia del nombre y la duración (así la sesión no cambia si
// después se edita el ejercicio). La duración total NO se guarda: se calcula con totalMinutes.
data class Training(
    val id: String = "",
    val academyId: String = "",
    val teamId: String = "",
    val teamName: String = "",
    val startsAt: Date? = null,
    val place: String = "",
    val objective: String = "",
    val exercises: List<TrainingExercise> = emptyList(),
    val status: String = TrainingStatus.SCHEDULED,
    val createdBy: String = ""
) {
    val totalMinutes: Int get() = totalMinutes(exercises)

    val isCancelled: Boolean get() = status == TrainingStatus.CANCELLED

    fun hasStarted(now: Long = System.currentTimeMillis()): Boolean = (startsAt?.time ?: 0L) <= now

    // Se puede editar, cambiar horario o lugar, o cancelar: antes del inicio y sin cancelar
    fun isOpen(now: Long = System.currentTimeMillis()): Boolean = !isCancelled && !hasStarted(now)

    // ¿Se puede marcar asistencia ahora? Dentro de la ventana de RN-007 y si no está cancelada
    fun canMarkAttendance(now: Long = System.currentTimeMillis()): Boolean =
        !isCancelled && canMarkAttendance(startsAt, now)
}

data class TrainingExercise(
    val exerciseId: String = "",
    val name: String = "",
    val durationMin: Int = 0
)

object TrainingStatus {
    const val SCHEDULED = "PROGRAMADA"
    const val CANCELLED = "CANCELADA"

    fun label(status: String): String = when (status) {
        SCHEDULED -> "Programada"
        CANCELLED -> "Cancelada"
        else -> status
    }
}

const val TRAINING_EXERCISES_MAX = 20
const val TRAINING_OBJECTIVE_MIN = 3
const val TRAINING_OBJECTIVE_MAX = 200

// Duración total de la sesión: la suma de sus ejercicios (no se guarda en Firestore)
fun totalMinutes(exercises: List<TrainingExercise>): Int = exercises.sumOf { it.durationMin }

// "1 h 30 min", "45 min", "0 min"
fun durationText(minutes: Int): String = when {
    minutes >= 60 && minutes % 60 == 0 -> "${minutes / 60} h"
    minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
    else -> "$minutes min"
}

// Mueve un ejercicio una posición (arriba = -1, abajo = +1). Si no se puede, devuelve la misma lista.
fun <T> List<T>.moved(index: Int, delta: Int): List<T> {
    val target = index + delta
    if (index !in indices || target !in indices) return this
    return toMutableList().apply { add(target, removeAt(index)) }
}

// Datos que el DT escribe en "Nueva sesión" / "Editar sesión" (fecha y hora como dígitos, igual que MatchForm)
data class TrainingForm(
    val id: String = "",       // "" = sesión nueva
    val date: String = "",     // DDMMAAAA
    val time: String = "",     // HHMM
    val place: String = "",
    val objective: String = "",
    val exercises: List<TrainingExercise> = emptyList()
)

data class TrainingFormErrors(
    val date: String? = null,
    val time: String? = null,
    val place: String? = null,
    val objective: String? = null,
    val exercises: String? = null
) {
    val hasErrors: Boolean get() = listOf(date, time, place, objective, exercises).any { it != null }
}

fun validateTrainingForm(form: TrainingForm, now: Long = System.currentTimeMillis()): TrainingFormErrors {
    // Fecha, hora y lugar se validan igual que en un partido (US-006)
    val schedule = validateMatchForm(MatchForm(rival = "ok", date = form.date, time = form.time, place = form.place), now)
    return TrainingFormErrors(
        date = schedule.date,
        time = schedule.time,
        place = when {
            form.place.trim().length < PLACE_MIN -> "Escribe el lugar del entrenamiento."
            form.place.trim().length > PLACE_MAX -> "Máximo $PLACE_MAX caracteres."
            else -> null
        },
        objective = when {
            form.objective.trim().length < TRAINING_OBJECTIVE_MIN -> "Escribe el objetivo de la sesión."
            form.objective.trim().length > TRAINING_OBJECTIVE_MAX -> "Máximo $TRAINING_OBJECTIVE_MAX caracteres."
            else -> null
        },
        exercises = when {
            form.exercises.isEmpty() -> "Agrega al menos un ejercicio de la biblioteca."
            form.exercises.size > TRAINING_EXERCISES_MAX -> "Máximo $TRAINING_EXERCISES_MAX ejercicios por sesión."
            else -> null
        }
    )
}

fun trainingStartsAt(form: TrainingForm): Date? = matchStartsAt(MatchForm(date = form.date, time = form.time))

fun Training.toForm(): TrainingForm {
    val schedule = Match(startsAt = startsAt, place = place).toForm()
    return TrainingForm(id = id, date = schedule.date, time = schedule.time, place = place,
        objective = objective, exercises = exercises)
}

// ---------------------------------------------------------------- Asistencia (RN-007)

// Asistencia: trainings/{trainingId}/attendance/{playerId}. La marca SOLO el DT del equipo (el ADM consulta).
// Sin conexión: se guarda en el teléfono y se envía sola al recuperarla (US-005, criterio 3).
// PRIVACIDAD: no lleva guardianIds ni la cuenta del jugador: la familia la lee consultando por playerId y la regla
// revisa con el jugador real (isFamily). El apoderado y el jugador nunca piden la lista completa de una sesión.
data class Attendance(
    val trainingId: String = "",
    val playerId: String = "",
    val playerName: String = "",      // nombre corto "Mateo R."
    val academyId: String = "",
    val teamId: String = "",
    val trainingStartsAt: Date? = null,
    val status: String = "",
    val markedAt: Date? = null,
    val pending: Boolean = false      // true = guardada en el teléfono, aún no llega al servidor
)

object AttendanceStatus {
    const val PRESENT = "PRESENTE"
    const val LATE = "TARDANZA"
    const val ABSENT = "AUSENTE"
    const val EXCUSED = "JUSTIFICADO"

    val ALL = listOf(PRESENT, LATE, ABSENT, EXCUSED)

    fun label(status: String): String = when (status) {
        PRESENT -> "Presente"
        LATE -> "Tardanza"
        ABSENT -> "Ausente"
        EXCUSED -> "Justificado"
        else -> "Sin marcar"
    }
}

// Ventana de RN-007 (decisión de Freddy, 30/11): desde la hora de inicio hasta 48 horas después.
// Si se marcó sin conexión dentro de la ventana, el servidor la acepta hasta 7 días después del inicio.
const val ATTENDANCE_WINDOW_HOURS = 48L
const val ATTENDANCE_SYNC_DAYS = 7L
private const val HOUR_MILLIS = 60L * 60 * 1000

fun attendanceWindowEnd(startsAt: Date): Date = Date(startsAt.time + ATTENDANCE_WINDOW_HOURS * HOUR_MILLIS)

fun canMarkAttendance(startsAt: Date?, now: Long = System.currentTimeMillis()): Boolean =
    startsAt != null && now >= startsAt.time && now <= attendanceWindowEnd(startsAt).time

// ---------------------------------------------------------------- Porcentaje de asistencia

// Decisión de Freddy (30/11): % = (Presente + Tardanza) / (Presente + Tardanza + Ausente).
// Justificado queda FUERA del cálculo. Sin registros o todo Justificado = null ("Sin datos").
fun attendancePercent(statuses: List<String>): Int? {
    val attended = statuses.count { it == AttendanceStatus.PRESENT || it == AttendanceStatus.LATE }
    val absent = statuses.count { it == AttendanceStatus.ABSENT }
    val counted = attended + absent
    return if (counted == 0) null else (attended * 100.0 / counted).roundToInt()
}

fun attendancePercentText(percent: Int?): String = percent?.let { "$it %" } ?: "Sin datos"

// Un mes del historial de un jugador
data class MonthlyAttendance(
    val month: YearMonth,
    val percent: Int?,             // null = "Sin datos"
    val records: List<Attendance>  // de la sesión más reciente a la más antigua
)

// Historial agrupado por mes (el más reciente primero), con el % de cada mes, en la zona del teléfono
fun monthlyAttendance(records: List<Attendance>, zone: ZoneId = ZoneId.systemDefault()): List<MonthlyAttendance> =
    records.filter { it.trainingStartsAt != null }
        .groupBy { YearMonth.from(it.trainingStartsAt!!.toInstant().atZone(zone)) }
        .map { (month, list) ->
            MonthlyAttendance(
                month = month,
                percent = attendancePercent(list.map { it.status }),
                records = list.sortedByDescending { it.trainingStartsAt!!.time }
            )
        }
        .sortedByDescending { it.month }

private val SPANISH_PE = Locale.forLanguageTag("es-PE")

// "Noviembre 2026"
fun YearMonth.toMonthText(): String =
    LocalDate.of(year, month, 1).format(DateTimeFormatter.ofPattern("LLLL yyyy", SPANISH_PE))
        .replaceFirstChar { it.titlecase(SPANISH_PE) }
