package pe.edu.esan.sportpro.data.model

import java.security.MessageDigest
import java.util.Date

// US-015 · Resumen del partido con IA: matches/{matchId}/summaries/{n} (texto, nombres, estado y aprobación) y
// matches/{matchId}/summaryDrafts/{n} (lo que generó Gemini; solo DT del equipo y ADM). n = 1 a 5.
// Funciones PURAS (sin Firebase ni Android): se prueban con JUnit en app/src/test (SummaryTest).
//
// PRIVACIDAD (RN-020, RN-021): al modelo de IA solo van los nombres de los equipos, el marcador y los eventos
// VIGENTES con un id corto (E1, E2…), minuto, tipo, equipo y dorsal. Nuestros jugadores van como "Jugador #7" y los
// del rival como "Rival #7"; nunca nombres, observaciones, playerId, createdBy, createdByName ni academyId.
// La tabla E1 -> id real del evento se queda en el teléfono (y en el borrador, para comparar con la cronología).
// Riesgo aceptado: el tipo va con su nombre del catálogo (typeName, por ejemplo "Gol"), que escribe el ADM.
//
// Dorsales: salen del plantel ACTUAL (Player.dorsal). Límite aceptado: si el dorsal cambió después del partido, se
// usa el actual. Un jugador sin dorsal, que ya no está en el plantel o que comparte su dorsal con otro, va como
// "Jugador s/n" (así nunca se le atribuye a otra persona) y su nombre nunca se reemplaza.
//
// Lo que se guarda y lo que se envía siempre lleva identificadores ("Jugador #7"); los nombres cortos ("Mateo R.")
// solo se ponen AL MOSTRAR dentro de la academia (withNames). Las alertas también se calculan al mostrar.

const val SUMMARY_PROMPT_VERSION = 1                  // sube cuando cambia la plantilla del prompt
const val SUMMARY_DEFAULT_MODEL = "gemini-3.8-flash"  // modelo flash estable de la Gemini Developer API (nov. 2026)
const val SUMMARY_MAX_GENERATIONS = 5                 // máximo por partido (Remote Config solo puede bajarlo)
const val SUMMARY_TIMEOUT_MS = 30_000L                // RN-022: si no responde en 30 s, se avisa y se reintenta
const val SUMMARY_TEXT_MAX = 5_000                    // texto editado / aprobado (la regla tiene el mismo límite)
const val SUMMARY_REVIEW_TEXT_MAX = 500               // cada campo de la evaluación
const val SUMMARY_FACTS_MAX = 60                      // hechos de una respuesta (la regla tiene el mismo límite)

const val NO_NUMBER_PLAYER = "Jugador s/n"
const val NO_NUMBER_RIVAL = "Rival s/n"

// Mensajes de la historia
const val SUMMARY_FAILED_MESSAGE = "No pudimos generar el resumen. Revisa tu conexión e inténtalo de nuevo."
const val SUMMARY_BAD_FORMAT_MESSAGE = "La respuesta no tenía el formato esperado y se descartó. Puedes generar otra."
const val SUMMARY_PUBLISHED_MESSAGE = "¡Resumen publicado!"
fun summaryLimitMessage(max: Int) = "Ya usaste las $max generaciones de este partido."

object SummaryStatus {
    const val DRAFT = "BORRADOR"
    const val PUBLISHED = "PUBLICADO"
    const val REPLACED = "REEMPLAZADO"   // había uno publicado y el DT publicó otro más nuevo

    fun label(status: String): String = when (status) {
        DRAFT -> "Borrador"
        PUBLISHED -> "Publicado"
        REPLACED -> "Reemplazado"
        else -> status
    }
}

// ---------------------------------------------------------------- Entrada anónima

// Un evento tal como lo ve el modelo. team = "Nosotros" / "Rival" / "Sin equipo".
// dorsal: el de nuestro jugador (o el que entra, en un 'cambio') o el del rival; dorsalOut: el que sale en un 'cambio'.
data class SummaryEvent(
    val ref: String = "",
    val minute: Int = 1,
    val type: String = "",
    val team: String = "",
    val dorsal: Int? = null,
    val dorsalOut: Int? = null,
    val affectsScore: Boolean = false
)

data class SummaryInput(
    val teamName: String = "",
    val rivalName: String = "",
    val scoreOurs: Int = 0,
    val scoreRival: Int = 0,
    val events: List<SummaryEvent> = emptyList()
)

// Lo que se arma en el teléfono antes de llamar al modelo:
// refs = E1 -> id real del evento; names = "Jugador #7" -> "Mateo R." (nombre corto del evento)
data class SummaryPrep(
    val input: SummaryInput,
    val refs: Map<String, String>,
    val names: Map<String, String>
)

fun playerLabel(dorsal: Int?): String = dorsal?.let { "Jugador #$it" } ?: NO_NUMBER_PLAYER
fun rivalLabel(dorsal: Int?): String = dorsal?.let { "Rival #$it" } ?: NO_NUMBER_RIVAL

// Dorsal de cada jugador del plantel, SOLO si nadie más lo tiene (un dorsal repetido no identifica a nadie)
fun uniqueDorsals(players: List<Player>): Map<String, Int> {
    val withDorsal = players.filter { it.dorsal != null }
    val repeated = withDorsal.groupingBy { it.dorsal }.eachCount().filterValues { it > 1 }.keys
    return withDorsal.filter { it.dorsal !in repeated }.associate { it.id to it.dorsal!! }
}

// Entrada para el modelo: eventos VIGENTES (sin 'inicio' ni 'fin'), en orden cronológico, con ids E1, E2…
// Un evento corregido va con sus datos nuevos (la corrección actualiza el mismo documento); un anulado no va.
fun buildSummaryInput(match: Match, events: List<MatchEvent>, dorsals: Map<String, Int>): SummaryPrep {
    val score = scoreOf(events)
    val refs = linkedMapOf<String, String>()
    val names = linkedMapOf<String, String>()
    val summaryEvents = timelineOf(events, newestFirst = false)
        .filter { it.isValid && it.typeId != START_EVENT_ID && it.typeId != END_EVENT_ID }
        .mapIndexed { index, event ->
            val ref = "E${index + 1}"
            refs[ref] = event.id
            val local = event.side == EventSide.LOCAL
            val dorsal = when (event.side) {
                EventSide.LOCAL -> dorsals[event.playerId]
                EventSide.RIVAL -> event.rivalNumber
                else -> null
            }
            val dorsalOut = if (local && event.typeId == CHANGE_EVENT_ID) dorsals[event.playerOutId] else null
            // Nombres cortos del EVENTO (nunca el nombre completo del jugador)
            if (local && dorsal != null && event.playerName.isNotEmpty()) {
                names.putIfAbsent(playerLabel(dorsal), event.playerName.take(PLAYER_SHORT_NAME_MAX))
            }
            if (dorsalOut != null && event.playerOutName.isNotEmpty()) {
                names.putIfAbsent(playerLabel(dorsalOut), event.playerOutName.take(PLAYER_SHORT_NAME_MAX))
            }
            SummaryEvent(
                ref = ref,
                minute = event.minute,
                type = event.typeName,
                team = EventSide.label(event.side),
                dorsal = dorsal,
                dorsalOut = dorsalOut,
                affectsScore = event.affectsScore
            )
        }
    val input = SummaryInput(
        teamName = match.teamName,
        rivalName = match.rival,
        scoreOurs = score.local,
        scoreRival = score.rival,
        events = summaryEvents
    )
    return SummaryPrep(input, refs, names)
}

// La entrada en JSON (lo único del partido que recibe el modelo)
fun SummaryInput.toJson(): String = SummaryJson.write(
    linkedMapOf(
        "equipo" to teamName,
        "rival" to rivalName,
        "marcadorFinal" to linkedMapOf("nosotros" to scoreOurs, "rival" to scoreRival),
        "eventos" to events.map { e ->
            linkedMapOf<String, Any?>(
                "eventId" to e.ref,
                "minuto" to e.minute,
                "tipo" to e.type,
                "equipo" to e.team,
                "dorsal" to e.dorsal
            ).apply {
                if (e.dorsalOut != null) put("dorsalSale", e.dorsalOut)
                put("afectaMarcador", e.affectsScore)
            }
        }
    )
)

// ---------------------------------------------------------------- Plantilla del prompt (versionada)

// Versión 1. Si cambia el texto, sube SUMMARY_PROMPT_VERSION (cada generación guarda la versión que usó).
fun summaryPrompt(input: SummaryInput): String = """
Eres el asistente de una academia de fútbol formativo. Escribe en español, con un tono cercano y familiar,
y con lenguaje neutro de género (por ejemplo "el equipo", "cada jugador", "la defensa"; nunca "los chicos").
Usa SOLO los datos de la entrada. No inventes jugadores, minutos, eventos ni resultados.

Responde con un objeto JSON con dos campos: "hechos" y "lectura".
1. "hechos": un hecho por cada evento importante. Incluye SIEMPRE todos los eventos con "afectaMarcador": true.
   En cada hecho copia EXACTAMENTE "eventId", "minuto", "tipo", "equipo" y "dorsal" del evento
   (en un cambio, "dorsal" es el del jugador que entra). En "texto" escribe una frase corta.
2. "lectura": de 2 a 4 frases sobre el partido que mencionen el marcador final.
3. En "texto" y en "lectura", nombra a nuestros jugadores SOLO como "Jugador #N" y a los del rival SOLO como
   "Rival #N" (N = su dorsal), o "Jugador s/n" / "Rival s/n" si el dorsal es null.
4. Escribe los minutos SOLO con el formato 23' (número y apóstrofo). No uses el apóstrofo ni "#" para otros números.
   El marcador se escribe así: 1-1.

Entrada:
${input.toJson()}
""".trimIndent()

// ---------------------------------------------------------------- Respuesta del modelo

data class SummaryFact(
    val ref: String = "",       // "eventId" de la respuesta (E1, E2…)
    val minute: Int = 0,
    val type: String = "",
    val team: String = "",
    val dorsal: Int? = null,
    val text: String = ""
)

data class SummaryDraft(val facts: List<SummaryFact>, val reading: String)

// Lee la respuesta con el formato {"hechos":[...],"lectura":"..."}. null = no cumple el formato (se descarta).
fun parseSummaryResponse(raw: String): SummaryDraft? {
    // Por si el modelo envuelve el JSON en ```json … ```
    val text = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
    val root = SummaryJson.parse(text).getOrNull() as? Map<*, *> ?: return null
    val reading = (root["lectura"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val list = root["hechos"] as? List<*> ?: return null
    if (list.size > SUMMARY_FACTS_MAX) return null
    val facts = list.map { item ->
        val fact = item as? Map<*, *> ?: return null
        SummaryFact(
            ref = (fact["eventId"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null,
            minute = (fact["minuto"] as? Double)?.toWholeInt() ?: return null,
            type = (fact["tipo"] as? String)?.trim() ?: return null,
            team = (fact["equipo"] as? String)?.trim() ?: return null,
            dorsal = when (val d = fact["dorsal"]) {
                null -> null
                is Double -> d.toWholeInt() ?: return null
                else -> return null
            },
            text = (fact["texto"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        )
    }
    val draft = SummaryDraft(facts, reading)
    return if (draft.toText().length > SUMMARY_TEXT_MAX) null else draft
}

private fun Double.toWholeInt(): Int? = if (this % 1.0 == 0.0 && this in 0.0..999.0) toInt() else null

// Texto editable del borrador: un hecho por línea y luego la lectura (con identificadores)
fun SummaryDraft.toText(): String =
    (facts.map { "• ${it.text.trim()}" } + listOf("", reading.trim())).joinToString("\n").trim()

// ---------------------------------------------------------------- Verificación (RN-021)

enum class SummaryAlertKind(val label: String) {
    NOT_SUPPORTED("No respaldado"),
    OMISSION("Omisión")
}

// ref = evento de la entrada (E1…) al que se refiere la alerta, si hay uno
data class SummaryAlert(val kind: SummaryAlertKind, val message: String, val ref: String? = null)

// Patrones de identificadores y minutos (con borde: "#7" no es "#70" y "1-1" no es un minuto)
private val PLAYER_TAG = Regex("""(?<![\p{L}\d])Jugador #(\d+)(?!\d)""", RegexOption.IGNORE_CASE)
private val RIVAL_TAG = Regex("""(?<![\p{L}\d])Rival #(\d+)(?!\d)""", RegexOption.IGNORE_CASE)
private val MINUTE_TAG = Regex("""(?<![\d#.,])(\d{1,3})['’](?!\d)""")

// Hechos: 'No respaldado' si su evento no existe o no coincide en minuto, tipo, equipo y dorsal.
// 'Omisión': evento vigente que afecta el marcador y no aparece en ningún hecho.
fun verifyFacts(input: SummaryInput, facts: List<SummaryFact>): List<SummaryAlert> = buildList {
    val byRef = input.events.associateBy { it.ref }
    facts.forEach { fact ->
        val event = byRef[fact.ref]
        if (event == null) {
            add(SummaryAlert(SummaryAlertKind.NOT_SUPPORTED, "El hecho «${fact.text}» habla de un evento que no existe (${fact.ref})."))
            return@forEach
        }
        val wrong = buildList {
            if (fact.minute != event.minute) add("minuto")
            if (!fact.type.equals(event.type.trim(), ignoreCase = true)) add("tipo")
            if (!fact.team.equals(event.team, ignoreCase = true)) add("equipo")
            if (fact.dorsal != event.dorsal && (event.dorsalOut == null || fact.dorsal != event.dorsalOut)) add("dorsal")
        }
        if (wrong.isNotEmpty()) {
            add(SummaryAlert(
                SummaryAlertKind.NOT_SUPPORTED,
                "El hecho «${fact.text}» no coincide con el evento en: ${wrong.joinToString(", ")}.",
                fact.ref
            ))
        }
    }
    val mentioned = facts.map { it.ref }.toSet()
    input.events.filter { it.affectsScore && it.ref !in mentioned }.forEach { event ->
        add(SummaryAlert(
            SummaryAlertKind.OMISSION,
            "Falta «${event.type}» de ${event.team} en el ${event.minute}' (${whoLabel(event)}).",
            event.ref
        ))
    }
}

private fun whoLabel(event: SummaryEvent): String =
    if (event.team == EventSide.label(EventSide.RIVAL)) rivalLabel(event.dorsal) else playerLabel(event.dorsal)

// Texto libre (lectura, texto de cada hecho o texto editado por el DT): 'No respaldado' todo "Jugador #N",
// "Rival #N" o minuto N' que no exista en los eventos.
fun verifyText(input: SummaryInput, text: String): List<SummaryAlert> {
    val ours = input.events.filter { it.team == EventSide.label(EventSide.LOCAL) }
        .flatMap { listOfNotNull(it.dorsal, it.dorsalOut) }.toSet()
    val rival = input.events.filter { it.team == EventSide.label(EventSide.RIVAL) }.mapNotNull { it.dorsal }.toSet()
    val minutes = input.events.map { it.minute }.toSet()
    val alerts = mutableListOf<SummaryAlert>()
    PLAYER_TAG.findAll(text).map { it.groupValues[1].toInt() }.distinct().filter { it !in ours }.forEach {
        alerts += SummaryAlert(SummaryAlertKind.NOT_SUPPORTED, "«Jugador #$it» no aparece en los eventos.")
    }
    RIVAL_TAG.findAll(text).map { it.groupValues[1].toInt() }.distinct().filter { it !in rival }.forEach {
        alerts += SummaryAlert(SummaryAlertKind.NOT_SUPPORTED, "«Rival #$it» no aparece en los eventos.")
    }
    MINUTE_TAG.findAll(text).map { it.groupValues[1].toInt() }.distinct().filter { it !in minutes }.forEach {
        alerts += SummaryAlert(SummaryAlertKind.NOT_SUPPORTED, "No hay ningún evento en el minuto $it'.")
    }
    return alerts
}

// Todas las alertas de la versión generada: hechos, texto de cada hecho y lectura (sin repetir)
fun verifySummary(input: SummaryInput, draft: SummaryDraft): List<SummaryAlert> =
    (verifyFacts(input, draft.facts) +
        draft.facts.flatMap { verifyText(input, it.text) } +
        verifyText(input, draft.reading)).distinct()

// ---------------------------------------------------------------- Nombres (solo al mostrar)

// "Jugador #7" -> "Mateo R." con el mapa del resumen. "Jugador s/n", "Rival #7" y los dorsales sin nombre no cambian.
fun withNames(text: String, names: Map<String, String>): String =
    PLAYER_TAG.replace(text) { match ->
        names[playerLabel(match.groupValues[1].toInt())] ?: match.value
    }

// ---------------------------------------------------------------- Compartir en la comunidad (US-013)

// "Jugador #7", "Rival #7", "Jugador s/n" y "Rival s/n" (con borde: "#7" no es "#70")
private val ANY_PLAYER_TAG = Regex(
    """(?<![\p{L}\d])(jugador|rival)\s*(#\s*\d+(?!\d)|s/n(?![\p{L}\d]))""",
    RegexOption.IGNORE_CASE
)

// Texto de la publicación 'RESUMEN_PARTIDO': un título con los equipos y el marcador, y el resumen aprobado con
// "un jugador de <equipo>" / "un jugador del rival" en lugar de cada identificador (sin nombres ni dorsales).
// Al inicio de una frase va con mayúscula ("Un jugador…"). La app lo revisa además con el filtro de celular o correo.
fun communitySummaryText(teamName: String, rivalName: String, score: Score, summaryText: String): String {
    val body = ANY_PLAYER_TAG.replace(summaryText.trim()) { match ->
        val rival = match.groupValues[1].equals("rival", ignoreCase = true)
        val phrase = if (rival) "un jugador del rival" else "un jugador de $teamName"
        if (startsSentence(summaryText.trim(), match.range.first)) phrase.replaceFirstChar { it.uppercase() } else phrase
    }
    return "Resumen del partido: $teamName vs $rivalName (${score.local}-${score.rival})\n\n$body"
}

// true si en esa posición empieza una frase: inicio del texto, o antes solo hay espacios después de . ! ? • o salto
private fun startsSentence(text: String, index: Int): Boolean {
    val before = text.substring(0, index).trimEnd(' ', '\t')
    return before.isEmpty() || before.last() in ".!?•\n"
}

// Error del texto a compartir (null = se puede): mismo límite y filtro de contacto que la regla
fun validateSummaryPostText(text: String): String? = when {
    text.isBlank() -> "El resumen no tiene texto."
    text.trim().length > SUMMARY_POST_TEXT_MAX -> "El resumen es demasiado largo para la comunidad."
    containsPhoneOrEmail(text) -> "El resumen tiene un número de celular o un correo y no se puede compartir en la comunidad."
    else -> null
}

// ---------------------------------------------------------------- Aviso "Resumen publicado" (US-012)

// Quién recibe el aviso: la familia de cada jugador ACTIVO del equipo (apoderados de los menores; el jugador mayor con
// cuenta), sin repetir personas (un apoderado con dos hijos recibe uno). Misma lógica que la regla (summaryNotice).
fun summaryNoticeRecipients(players: List<Player>, teamId: String): List<NoticeRecipient> =
    players.filter { it.active && it.teamId == teamId }.flatMap { recipientsOf(it) }.distinctBy { it.uid }

// ---------------------------------------------------------------- Desactualizado

// Huella de los eventos: id, versión y estado de cada uno. Cambia si se corrige, anula o inserta un evento.
fun eventsFingerprint(events: List<MatchEvent>): String {
    val raw = events.sortedBy { it.id }.joinToString("|") { "${it.id}:${it.version}:${it.status}" }
    return MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        .joinToString("") { "%02x".format(it) }
}

// ---------------------------------------------------------------- Documentos del resumen

// matches/{matchId}/summaries/{n}: solo el texto editable / aprobado (con identificadores), el mapa de nombres cortos,
// el estado y los datos de aprobación. Lo leen: el DT del equipo y el ADM (todos); los demás miembros de la academia,
// solo PUBLICADO. Lo que generó Gemini NO va aquí (va en summaryDrafts/{n}), así la academia no lo puede leer.
data class MatchSummary(
    val id: String = "",
    val number: Int = 0,
    val status: String = SummaryStatus.DRAFT,
    val names: Map<String, String> = emptyMap(),
    val text: String = "",
    val createdBy: String = "",
    val createdAt: Date? = null,
    val updatedAt: Date? = null,
    val approvedText: String = "",
    val approvedBy: String = "",
    val approvedAt: Date? = null,
    val eventsFingerprint: String = "",
    val replacedAt: Date? = null
) {
    val isDraft: Boolean get() = status == SummaryStatus.DRAFT
    val isPublished: Boolean get() = status == SummaryStatus.PUBLISHED

    // 'Desactualizado': algún evento cambió después de la aprobación (se calcula al mostrar)
    fun isOutdated(events: List<MatchEvent>): Boolean =
        isPublished && eventsFingerprint.isNotEmpty() && eventsFingerprint != eventsFingerprint(events)
}

// matches/{matchId}/summaryDrafts/{n}: la versión GENERADA por Gemini (entrada anónima, tabla E1 -> evento, hechos,
// lectura, modelo y versión de la plantilla). Solo la leen el DT del equipo y el ADM; nunca cambia ni se borra.
// Las alertas no se guardan: se calculan al mostrar con alerts().
data class GeneratedSummary(
    val id: String = "",
    val number: Int = 0,
    val input: SummaryInput = SummaryInput(),
    val refs: Map<String, String> = emptyMap(),
    val facts: List<SummaryFact> = emptyList(),
    val reading: String = "",
    val model: String = "",
    val promptVersion: Int = 0,
    val createdBy: String = "",
    val createdAt: Date? = null
) {
    val draft: SummaryDraft get() = SummaryDraft(facts, reading)

    // Alertas de la versión generada
    fun alerts(): List<SummaryAlert> = verifySummary(input, draft)

    // Alertas del texto que editó el DT (M5)
    fun textAlerts(text: String): List<SummaryAlert> = verifyText(input, text)

    // Id real del evento de una alerta (para resaltarlo en la cronología)
    fun eventIdOf(ref: String?): String? = ref?.let { refs[it] }
}

fun nextSummaryNumber(summaries: List<MatchSummary>): Int = (summaries.maxOfOrNull { it.number } ?: 0) + 1

fun latestPublished(summaries: List<MatchSummary>): MatchSummary? =
    summaries.filter { it.isPublished }.maxByOrNull { it.number }

// Máximo de generaciones: el de Remote Config, siempre entre 1 y 5
fun effectiveMaxGenerations(remote: Long): Int = remote.coerceIn(1L, SUMMARY_MAX_GENERATIONS.toLong()).toInt()

// ---------------------------------------------------------------- Evaluación del DT (sección 8.7)

// matches/{matchId}/summaryReviews/{n}: APARTE para que la familia no la vea (solo DT del equipo y ADM)
data class SummaryReview(
    val usefulness: Int = 0,        // 1 a 5
    val omissions: String = "",
    val errors: String = "",        // errores o información inventada
    val corrections: String = "",
    val reviewedBy: String = "",
    val reviewedAt: Date? = null
)

data class SummaryReviewForm(
    val usefulness: Int? = null,
    val omissions: String = "",
    val errors: String = "",
    val corrections: String = ""
)

// Error del texto a aprobar (null si está bien)
fun validateSummaryText(text: String): String? = when {
    text.isBlank() -> "Escribe el texto del resumen."
    text.trim().length > SUMMARY_TEXT_MAX -> "El resumen tiene como máximo $SUMMARY_TEXT_MAX caracteres."
    else -> null
}

// Error de la evaluación (null si está bien). La utilidad es obligatoria.
fun validateSummaryReview(form: SummaryReviewForm): String? = when {
    form.usefulness == null || form.usefulness !in 1..5 -> "Elige qué tan útil fue el resumen (de 1 a 5)."
    listOf(form.omissions, form.errors, form.corrections).any { it.trim().length > SUMMARY_REVIEW_TEXT_MAX } ->
        "Cada respuesta tiene como máximo $SUMMARY_REVIEW_TEXT_MAX caracteres."
    else -> null
}
