package pe.edu.esan.sportpro.data.model

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Date
import java.util.Locale

// US-004 · Registro SIMULADO de mensualidades: fees/{playerId}_{AAAA-MM}
// No se integra ninguna pasarela de pago (RN-023): el ADM solo anota que se pagó, la fecha y el medio referencial.
// "Vencida" NO se guarda: se calcula al mostrar (feeDisplayStatus).
data class Fee(
    val id: String = "",
    val academyId: String = "",
    val teamId: String = "",
    val playerId: String = "",
    val playerName: String = "",   // nombre corto ("Mateo R.")
    val period: String = "",       // "AAAA-MM"
    val amount: Double = 0.0,      // monto referencial en soles
    val dueDate: Date? = null,     // inicio del día de vencimiento, en la hora de Lima
    val status: String = FeeStatus.PENDING,
    val paidAt: Date? = null,      // inicio del día del pago, en la hora de Lima
    val paidMethod: String = ""
)

// Valores del campo "status" (los que se guardan)
object FeeStatus {
    const val PENDING = "PENDIENTE"
    const val PAID = "PAGADA"
}

// Estado que se muestra (Vencida = pendiente y con la fecha de vencimiento ya pasada)
enum class FeeDisplayStatus(val label: String) {
    PENDING("Pendiente"),
    PAID("Pagada"),
    OVERDUE("Vencida")
}

// Medios referenciales de pago (clave guardada -> texto)
val FEE_METHODS = linkedMapOf(
    "EFECTIVO" to "Efectivo",
    "TRANSFERENCIA" to "Transferencia",
    "OTRO" to "Otro"
)

const val FEE_MAX_AMOUNT = 5000.0

// Lote de "Generar mensualidades" (las reglas permiten 20 lecturas por lote). 9 por si la lectura del perfil no se
// comparte entre los documentos del lote: 9 jugadores + 9 perfiles = 18 ≤ 20.
const val FEE_BATCH_SIZE = 9

// Las fechas de las mensualidades (hoy, vencimiento y pago) se calculan y se muestran con la hora de Lima,
// aunque el teléfono tenga otra zona horaria
val ZONA_LIMA: ZoneId = ZoneId.of("America/Lima")

// ---------------------------------------------------------------- Periodo e ID

// YearMonth(2026, 12) -> "2026-12"
fun periodOf(month: YearMonth): String = "%04d-%02d".format(Locale.US, month.year, month.monthValue)

// ID fijo por jugador y mes: así no se duplica (la regla también lo exige)
fun feeIdOf(playerId: String, period: String): String = "${playerId}_$period"

// Meses que el ADM puede elegir: el anterior, el actual y los 2 siguientes
fun selectableFeeMonths(today: LocalDate = LocalDate.now(ZONA_LIMA)): List<YearMonth> {
    val current = YearMonth.from(today)
    return (-1..2).map { current.plusMonths(it.toLong()) }
}

// ---------------------------------------------------------------- Estado mostrado

// Vencida se decide por DÍA: hoy es posterior al día de vencimiento y no hay pago
fun feeDisplayStatus(status: String, dueDay: LocalDate?, today: LocalDate): FeeDisplayStatus = when {
    status == FeeStatus.PAID -> FeeDisplayStatus.PAID
    dueDay != null && today.isAfter(dueDay) -> FeeDisplayStatus.OVERDUE
    else -> FeeDisplayStatus.PENDING
}

fun Fee.displayStatus(today: LocalDate = LocalDate.now(ZONA_LIMA), zone: ZoneId = ZONA_LIMA): FeeDisplayStatus =
    feeDisplayStatus(status, dueDate?.toInstant()?.atZone(zone)?.toLocalDate(), today)

// ---------------------------------------------------------------- Generar

// Jugadores a los que se les crea la mensualidad: solo ACTIVOS del equipo, sin repetir, y sin los que ya la tienen
// ese mes (existingFeeIds = IDs ya creados en la academia para ese periodo, también los de jugadores trasladados).
fun playersToGenerate(players: List<Player>, teamId: String, period: String, existingFeeIds: Set<String>): List<Player> =
    players.filter { it.active && it.teamId == teamId }
        .distinctBy { it.id }
        .filter { feeIdOf(it.id, period) !in existingFeeIds }

// Monto escrito ("80", "80.50" o "80,5") -> número; null si no es válido. Máximo 2 decimales.
fun parseFeeAmount(text: String): Double? {
    val clean = text.trim().replace(',', '.')
    if (!Regex("^\\d{1,4}(\\.\\d{1,2})?$").matches(clean)) return null
    return clean.toDoubleOrNull()
}

fun validateFeeAmount(text: String): String? {
    val amount = parseFeeAmount(text) ?: return "Escribe el monto en soles (por ejemplo 80 u 80.50)."
    return when {
        amount <= 0.0 -> "El monto debe ser mayor que cero."
        amount > FEE_MAX_AMOUNT -> "El monto no puede pasar de S/ 5 000."
        else -> null
    }
}

// Fecha DDMMAAAA (solo dígitos) -> LocalDate; null si no es válida
fun parseFeeDay(digits: String): LocalDate? {
    if (!Regex("^\\d{8}$").matches(digits)) return null
    return try {
        LocalDate.parse(digits, DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(ResolverStyle.STRICT))
    } catch (_: Exception) {
        null
    }
}

// El vencimiento debe estar cerca del mes elegido: desde 1 mes antes de su inicio hasta 1 mes después de su fin
fun validateFeeDueDate(digits: String, month: YearMonth): String? {
    val day = parseFeeDay(digits) ?: return "Escribe la fecha de vencimiento (DD/MM/AAAA)."
    val from = month.atDay(1).minusMonths(1)
    val to = month.atEndOfMonth().plusMonths(1)
    return if (day.isBefore(from) || day.isAfter(to)) "La fecha de vencimiento debe estar cerca de ${month.toMonthText()}."
    else null
}

// La fecha de pago no puede ser futura
fun validateFeePaidDate(digits: String, today: LocalDate = LocalDate.now(ZONA_LIMA)): String? {
    val day = parseFeeDay(digits) ?: return "Escribe la fecha de pago (DD/MM/AAAA)."
    return if (day.isAfter(today)) "La fecha de pago no puede ser futura." else null
}

// Día -> inicio de ese día en Lima (así "hoy" nunca queda en el futuro para la regla)
fun LocalDate.toStartOfDayDate(zone: ZoneId = ZONA_LIMA): Date = Date.from(atStartOfDay(zone).toInstant())

// Fecha guardada (vencimiento o pago) -> "10/12/2026" en la hora de Lima
fun Date.toFeeDateText(zone: ZoneId = ZONA_LIMA): String =
    toInstant().atZone(zone).toLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))

// Plurales de la pantalla del ADM
fun feesCreatedText(count: Int): String =
    if (count == 1) "¡Listo! Se generó 1 mensualidad." else "¡Listo! Se generaron $count mensualidades."

fun feesMissingText(count: Int): String =
    if (count == 1) "Falta 1 jugador activo por generar." else "Faltan $count jugadores activos por generar."

// 80.5 -> "S/ 80.50"
fun feeAmountText(amount: Double): String = "S/ %.2f".format(Locale.US, amount)

// "2026-12" -> "Diciembre 2026"
fun feePeriodText(period: String): String =
    try {
        YearMonth.parse(period).toMonthText()
    } catch (_: Exception) {
        period
    }
