package pe.edu.esan.sportpro.data.model

import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Date

// US-014 · Avisos de pruebas: trialNotices/{noticeId}
// Solo el ADM o el DT de una academia VERIFICADA (academies/{id}.verified, lo marca SportPro en la consola) publica.
// El contacto es el correo institucional de la academia: los interesados escriben ahí y la app no guarda sus datos.
// Los ven los usuarios verificados de todas las academias mientras estén vigentes. Se pueden reportar (US-013).
data class TrialNotice(
    val id: String = "",
    val academyId: String = "",
    val academyName: String = "",
    val title: String = "",
    val category: String = "",
    val positions: List<String> = emptyList(),
    val trialAt: Date? = null,          // fecha y hora de la prueba
    val place: String = "",
    val city: String = "",
    val district: String = "",
    val requirements: String = "",
    val contactEmail: String = "",      // correo institucional de la academia (lo comprueba la regla)
    val validUntil: Date? = null,       // fecha de vigencia: después ya no se muestra
    val status: String = ContentStatus.VISIBLE,
    val reportCount: Int = 0,
    val createdBy: String = "",
    val createdByName: String = "",
    val createdByRole: String = "",
    val createdAt: Date? = null
) {
    // Vigente: visible y su vigencia aún no pasa
    fun isActiveAt(now: Long): Boolean =
        status == ContentStatus.VISIBLE && (validUntil?.time ?: 0L) > now
}

// ---------------------------------------------------------------- Límites (los mismos de la regla)

const val TRIAL_TITLE_MIN = 5
const val TRIAL_TITLE_MAX = 80
const val TRIAL_PLACE_MIN = 2
const val TRIAL_PLACE_MAX = 80
const val TRIAL_LOCATION_MIN = 2
const val TRIAL_LOCATION_MAX = 60
const val TRIAL_REQUIREMENTS_MIN = 3
const val TRIAL_REQUIREMENTS_MAX = 500
const val TRIAL_MAX_VALID_DAYS = 90L

// La consulta pide los avisos que vencen DESPUÉS de "ahora + este margen": así, aunque el reloj del teléfono esté un
// poco atrasado, no se muestra un aviso que ya venció (criterio 3; la regla de lectura no compara con la hora).
const val TRIAL_QUERY_MARGIN_MS = 5L * 60 * 1000

// ---------------------------------------------------------------- Formulario "Nuevo aviso"

data class TrialForm(
    val title: String = "",
    val category: String = "",
    val positions: Set<String> = emptySet(),
    val date: String = "",          // DDMMAAAA (solo dígitos; las barras son visuales)
    val time: String = "",          // HHMM
    val place: String = "",
    val city: String = "",
    val district: String = "",
    val requirements: String = "",
    val validDate: String = ""      // DDMMAAAA: vigente hasta ese día (como máximo, hasta la hora de la prueba)
)

data class TrialFormErrors(
    val title: String? = null,
    val category: String? = null,
    val positions: String? = null,
    val date: String? = null,
    val time: String? = null,
    val place: String? = null,
    val city: String? = null,
    val district: String? = null,
    val requirements: String? = null,
    val validDate: String? = null
) {
    val hasErrors: Boolean
        get() = listOf(title, category, positions, date, time, place, city, district, requirements, validDate)
            .any { it != null }
}

fun validateTrialForm(form: TrialForm, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): TrialFormErrors {
    val trialAt = trialStartsAt(form, zone)
    val validUntil = trialValidUntil(form, zone)
    val contactMessage = "No incluyas números de celular ni correos: el contacto es el correo de tu academia."
    return TrialFormErrors(
        title = when {
            form.title.trim().length !in TRIAL_TITLE_MIN..TRIAL_TITLE_MAX ->
                "Escribe un título de $TRIAL_TITLE_MIN a $TRIAL_TITLE_MAX caracteres."
            containsPhoneOrEmail(form.title) -> contactMessage
            else -> null
        },
        category = if (form.category !in TEAM_CATEGORIES) "Elige la categoría." else null,
        positions = if (form.positions.isEmpty() || !PLAYER_POSITIONS.containsAll(form.positions))
            "Elige al menos una posición." else null,
        date = if (parseTrialDate(form.date) == null) "Escribe una fecha válida (DD/MM/AAAA)." else null,
        time = when {
            parseTrialTime(form.time) == null -> "Escribe una hora válida (HH:MM, de 00:00 a 23:59)."
            trialAt != null && trialAt.time <= now -> "La prueba debe ser en el futuro."
            else -> null
        },
        place = when {
            form.place.trim().length !in TRIAL_PLACE_MIN..TRIAL_PLACE_MAX -> "Escribe el lugar de la prueba."
            containsPhoneOrEmail(form.place) -> contactMessage
            else -> null
        },
        city = when {
            form.city.trim().length !in TRIAL_LOCATION_MIN..TRIAL_LOCATION_MAX -> "Escribe la ciudad."
            containsPhoneOrEmail(form.city) -> contactMessage
            else -> null
        },
        district = when {
            form.district.trim().length !in TRIAL_LOCATION_MIN..TRIAL_LOCATION_MAX -> "Escribe el distrito."
            containsPhoneOrEmail(form.district) -> contactMessage
            else -> null
        },
        requirements = when {
            form.requirements.trim().length !in TRIAL_REQUIREMENTS_MIN..TRIAL_REQUIREMENTS_MAX ->
                "Escribe los requisitos (máximo $TRIAL_REQUIREMENTS_MAX caracteres)."
            containsPhoneOrEmail(form.requirements) -> contactMessage
            else -> null
        },
        validDate = when {
            parseTrialDate(form.validDate) == null -> "Escribe la fecha de vigencia (DD/MM/AAAA)."
            validUntil == null || validUntil.time <= now -> "La vigencia debe ser una fecha futura."
            trialAt != null && parseTrialDate(form.validDate)!!.isAfter(parseTrialDate(form.date)) ->
                "La vigencia no puede pasar la fecha de la prueba."
            // 1 minuto de margen para no chocar con la regla (máximo 90 días desde la hora del servidor)
            validUntil.time > now + TRIAL_MAX_VALID_DAYS * DAY_MS - 60_000 ->
                "La vigencia puede ser de hasta $TRIAL_MAX_VALID_DAYS días."
            else -> null
        }
    )
}

private const val DAY_MS = 24L * 60 * 60 * 1000

// Fecha y hora de la prueba (zona del teléfono)
fun trialStartsAt(form: TrialForm, zone: ZoneId = ZoneId.systemDefault()): Date? {
    val date = parseTrialDate(form.date) ?: return null
    val time = parseTrialTime(form.time) ?: return null
    return Date.from(LocalDateTime.of(date, time).atZone(zone).toInstant())
}

// Vigencia: hasta el final del día elegido, pero nunca después de la hora de la prueba (la regla lo exige)
fun trialValidUntil(form: TrialForm, zone: ZoneId = ZoneId.systemDefault()): Date? {
    val day = parseTrialDate(form.validDate) ?: return null
    val endOfDay = Date.from(day.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1))
    val trialAt = trialStartsAt(form, zone) ?: return endOfDay
    return if (endOfDay.after(trialAt)) trialAt else endOfDay
}

private fun parseTrialDate(digits: String): LocalDate? {
    if (!Regex("^\\d{8}$").matches(digits)) return null
    return try {
        LocalDate.parse(digits, DateTimeFormatter.ofPattern("ddMMuuuu").withResolverStyle(ResolverStyle.STRICT))
    } catch (_: Exception) {
        null
    }
}

private fun parseTrialTime(digits: String): LocalTime? {
    if (!Regex("^\\d{4}$").matches(digits)) return null
    val hour = digits.take(2).toInt()
    val minute = digits.takeLast(2).toInt()
    return if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null
}

// ---------------------------------------------------------------- Filtros (se aplican en la app)

// "" = sin filtro. from / to = rango de la FECHA DE LA PRUEBA. location busca en la ciudad o el distrito
// (sin importar mayúsculas ni tildes).
data class TrialFilter(
    val category: String = "",
    val position: String = "",
    val from: Date? = null,
    val to: Date? = null,
    val location: String = ""
) {
    val isEmpty: Boolean get() = category.isEmpty() && position.isEmpty() && from == null && to == null && location.isBlank()
}

// Avisos vigentes que cumplen los filtros, de la prueba más cercana a la más lejana
fun filterTrials(notices: List<TrialNotice>, filter: TrialFilter, now: Long): List<TrialNotice> {
    val place = normalizeForSearch(filter.location)
    return notices
        .filter { it.isActiveAt(now) }
        .filter { filter.category.isEmpty() || it.category == filter.category }
        .filter { filter.position.isEmpty() || filter.position in it.positions }
        .filter { notice ->
            val at = notice.trialAt?.time ?: return@filter false
            (filter.from == null || at >= filter.from.time) && (filter.to == null || at <= filter.to.time)
        }
        .filter {
            place.isEmpty() || normalizeForSearch(it.city).contains(place) || normalizeForSearch(it.district).contains(place)
        }
        .sortedBy { it.trialAt?.time ?: Long.MAX_VALUE }
}

private fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.trim(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
