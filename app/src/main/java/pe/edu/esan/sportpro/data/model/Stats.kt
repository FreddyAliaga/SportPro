package pe.edu.esan.sportpro.data.model

import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Date

// US-011 · Estadísticas por jugador y por equipo.
// Funciones PURAS (sin Firebase ni Android): se prueban con JUnit en app/src/test (StatsTest).
// Reglas de la historia:
// - Solo cuentan partidos FINALIZADOS y, dentro de ellos, solo eventos VIGENTES (un anulado no cuenta; uno
//   corregido cuenta con sus datos nuevos, porque la corrección actualiza el mismo evento).
// - El marcador de cada partido es scoreOf (el mismo de US-008 / US-010).
// - Goles del jugador = eventos vigentes que AFECTAN EL MARCADOR, de Nosotros y con ese jugador (así la tabla de
//   goleadores cuadra con el marcador aunque el ADM cree otro tipo que sume goles). Los goles del rival no suman
//   a ningún jugador. Tarjetas: tipos de fábrica 'tarjeta_amarilla' y 'tarjeta_roja'.
// - Partido jugado: titular en la alineación, o entró en un 'cambio' vigente de Nosotros.
// - Asistencia a entrenamientos (US-005): attendancePercentOf, con el MISMO rango de fechas del filtro (por la fecha
//   de la sesión). % = (Presente + Tardanza) / (Presente + Tardanza + Ausente); Justificado no cuenta.
//   null = "Sin datos" (sin registros o todos Justificado).

// Un partido con lo necesario para calcular: sus eventos y su alineación (null = no se armó)
data class MatchRecord(val match: Match, val events: List<MatchEvent>, val lineup: Lineup?)

// Rango de fechas (por la fecha del partido). null = sin límite.
data class DateRange(val from: Date? = null, val to: Date? = null) {
    fun contains(date: Date?): Boolean {
        if (from == null && to == null) return true
        if (date == null) return false
        return (from == null || !date.before(from)) && (to == null || !date.after(to))
    }

    companion object {
        val ALL = DateRange()

        // "Último mes": los últimos 30 días hasta ahora
        fun lastMonth(now: Long = System.currentTimeMillis()): DateRange =
            DateRange(from = Date(now - 30L * 24 * 60 * 60 * 1000), to = null)
    }
}

data class ScorerRow(val playerId: String, val playerName: String, val goals: Int)

data class TeamStats(
    val played: Int = 0,
    val won: Int = 0,
    val drawn: Int = 0,
    val lost: Int = 0,
    val goalsFor: Int = 0,
    val goalsAgainst: Int = 0,
    val scorers: List<ScorerRow> = emptyList()   // de más goles a menos
)

data class PlayerStats(
    val playerId: String = "",
    val played: Int = 0,
    val asStarter: Int = 0,
    val asSubstitute: Int = 0,       // entró por un 'cambio' (sin ser titular)
    val goals: Int = 0,
    val yellowCards: Int = 0,
    val redCards: Int = 0,
    val attendancePercent: Int? = null   // US-005: null = "Sin datos"
)

// US-005 · % de asistencia de un jugador en el rango (las sesiones canceladas no tienen asistencia)
fun attendancePercentOf(playerId: String, records: List<Attendance>, range: DateRange = DateRange.ALL): Int? =
    attendancePercent(records.filter { it.playerId == playerId && range.contains(it.trainingStartsAt) }.map { it.status })

const val YELLOW_CARD_EVENT_ID = "tarjeta_amarilla"
const val RED_CARD_EVENT_ID = "tarjeta_roja"

// Partidos que cuentan: finalizados y dentro del rango
fun countedRecords(records: List<MatchRecord>, range: DateRange = DateRange.ALL): List<MatchRecord> =
    records.filter { it.match.isFinished && range.contains(it.match.startsAt) }

// Gol de un jugador nuestro: vigente, afecta el marcador, de Nosotros y con jugador
private fun MatchEvent.isOurGoal(): Boolean =
    isValid && affectsScore && side == EventSide.LOCAL && playerId.isNotEmpty()

fun teamStatsOf(records: List<MatchRecord>, range: DateRange = DateRange.ALL): TeamStats {
    val counted = countedRecords(records, range)
    var won = 0
    var drawn = 0
    var lost = 0
    var goalsFor = 0
    var goalsAgainst = 0
    counted.forEach { record ->
        val score = scoreOf(record.events)   // solo eventos vigentes que afectan el marcador
        goalsFor += score.local
        goalsAgainst += score.rival
        when {
            score.local > score.rival -> won++
            score.local == score.rival -> drawn++
            else -> lost++
        }
    }
    // Goleadores: el nombre más reciente que tenga cada jugador
    val goals = counted.sortedBy { it.match.startsAt?.time ?: 0L }.flatMap { it.events }.filter { it.isOurGoal() }
    val names = goals.associate { it.playerId to it.playerName }
    val scorers = goals.groupingBy { it.playerId }.eachCount()
        .map { (id, count) -> ScorerRow(id, names[id].orEmpty(), count) }
        .sortedWith(compareByDescending<ScorerRow> { it.goals }.thenBy { it.playerName.lowercase() })
    return TeamStats(counted.size, won, drawn, lost, goalsFor, goalsAgainst, scorers)
}

fun playerStatsOf(playerId: String, records: List<MatchRecord>, range: DateRange = DateRange.ALL): PlayerStats {
    var asStarter = 0
    var asSubstitute = 0
    var goals = 0
    var yellow = 0
    var red = 0
    countedRecords(records, range).forEach { record ->
        val ours = record.events.filter { it.isValid && it.side == EventSide.LOCAL && it.playerId == playerId }
        val starter = record.lineup?.starters?.any { it.playerId == playerId } == true
        val entered = ours.any { it.typeId == CHANGE_EVENT_ID }
        if (starter) asStarter++ else if (entered) asSubstitute++
        goals += ours.count { it.isOurGoal() }
        yellow += ours.count { it.typeId == YELLOW_CARD_EVENT_ID }
        red += ours.count { it.typeId == RED_CARD_EVENT_ID }
    }
    return PlayerStats(
        playerId = playerId,
        played = asStarter + asSubstitute,
        asStarter = asStarter,
        asSubstitute = asSubstitute,
        goals = goals,
        yellowCards = yellow,
        redCards = red
    )
}

// Jugadores que aparecen en los partidos que cuentan (alineación o eventos de Nosotros), con su nombre corto.
// Sirve para listar a quien ya no está en el plantel (retirado o trasladado) pero jugó en ese rango.
fun playersInRecords(records: List<MatchRecord>, range: DateRange = DateRange.ALL): List<PlayerPick> {
    val names = linkedMapOf<String, String>()
    countedRecords(records, range).sortedBy { it.match.startsAt?.time ?: 0L }.forEach { record ->
        record.lineup?.starters?.forEach { names[it.playerId] = it.playerName }
        record.lineup?.substitutes?.forEach { names[it.playerId] = it.playerName }
        record.events.filter { it.isValid && it.side == EventSide.LOCAL }.forEach { event ->
            if (event.playerId.isNotEmpty()) names[event.playerId] = event.playerName
            if (event.playerOutId.isNotEmpty()) names[event.playerOutId] = event.playerOutName
        }
    }
    return names.filterKeys { it.isNotEmpty() }.map { (id, name) -> PlayerPick(id, name) }
}

// "Personalizado": fecha DDMMAAAA (solo dígitos) -> inicio del día (desde) o fin del día (hasta), en la zona del teléfono.
// null si la fecha no es válida.
fun parseRangeDate(digits: String, endOfDay: Boolean, zone: ZoneId = ZoneId.systemDefault()): Date? {
    if (!Regex("^\\d{8}$").matches(digits)) return null
    val date = try {
        LocalDate.parse(digits, DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(ResolverStyle.STRICT))
    } catch (_: Exception) {
        return null
    }
    val instant = if (endOfDay) date.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1)
    else date.atStartOfDay(zone).toInstant()
    return Date.from(instant)
}

// Error del rango personalizado (null si está bien)
fun validateCustomRange(fromDigits: String, toDigits: String): String? {
    val from = parseRangeDate(fromDigits, endOfDay = false)
    val to = parseRangeDate(toDigits, endOfDay = true)
    return when {
        from == null -> "Escribe la fecha de inicio (DD/MM/AAAA)."
        to == null -> "Escribe la fecha de fin (DD/MM/AAAA)."
        from.after(to) -> "La fecha de inicio debe ser anterior a la de fin."
        else -> null
    }
}
