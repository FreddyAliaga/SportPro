package pe.edu.esan.sportpro.data.model

import java.util.Date

// US-008 · Evento del partido: matches/{matchId}/events/{eventId}
// - El ID es un UUID creado en el teléfono y se escribe con set(): un reintento no lo duplica (RN-013).
// - Copia nombre, ícono, color y "afecta el marcador" del tipo (RN-011): si el catálogo cambia después,
//   el evento se sigue viendo igual y el marcador no cambia.
// - Nunca se borra físicamente (RN-012). US-009: corregir actualiza el MISMO documento con version + 1 y anular
//   lo deja con status "ANULADO". Cada cambio queda en matches/{matchId}/events/{eventId}/eventHistory/{version}.
// PRIVACIDAD: lo leen todos los miembros de la academia, por eso el jugador va con nombre corto ("Mateo R.")
// y la observación NO va aquí: va aparte en matches/{matchId}/eventNotes/{eventId} (solo DT, operadores y ADM).
data class MatchEvent(
    val id: String = "",
    val typeId: String = "",
    val typeName: String = "",
    val typeIcon: String = "",
    val typeColor: String = "",
    val affectsScore: Boolean = false,
    val minute: Int = 1,
    val side: String = EventSide.NONE,
    val playerId: String = "",           // "" = sin jugador (o es del rival)
    val playerName: String = "",         // nombre corto
    val rivalNumber: Int? = null,        // dorsal del rival (1–99); null = sin dorsal
    val playerOutId: String = "",        // solo 'cambio': jugador que sale
    val playerOutName: String = "",
    val hasNote: Boolean = false,        // tiene observación (en eventNotes)
    val pendingIdentification: Boolean = false,   // el tipo pide jugador y no se eligió
    val late: Boolean = false,           // el usuario bajó el minuto propuesto por el cronómetro
    val postInsert: Boolean = false,     // registrado después del 'fin' (evento omitido)
    val status: String = EventStatus.VALID,
    val version: Int = 1,
    val createdBy: String = "",
    val createdByName: String = "",
    val createdAt: Date? = null,         // hora del servidor (estimada mientras no se sincroniza)
    val clientCreatedAt: Date? = null,   // hora del teléfono (ordena bien aunque no haya conexión)
    val hasPendingWrites: Boolean = false // solo en el teléfono: aún no llega al servidor
) {
    val isValid: Boolean get() = status == EventStatus.VALID

    // US-009 · Anulado: deja de contar en el marcador y solo se ve (tachado) en la vista del DT y los operadores
    val isVoided: Boolean get() = status == EventStatus.VOIDED

    // US-009 · Tuvo al menos una corrección (etiqueta "Corregido", solo para el DT y los operadores)
    val isCorrected: Boolean get() = version > 1

    // US-009 · Se puede corregir o anular: vigente y que no sea 'inicio' ni 'fin'
    val canBeChanged: Boolean get() = isValid && typeId != START_EVENT_ID && typeId != END_EVENT_ID

    // Quién aparece en la cronología: "Mateo R.", "Rival #7", "Sin identificar"…
    fun whoText(): String = fields().whoText(typeId, pendingIdentification)

    // US-009 · Los 7 campos que se pueden corregir
    fun fields(): EventFields = EventFields(minute, side, playerId, playerName, rivalNumber, playerOutId, playerOutName)
}

object EventSide {
    const val LOCAL = "LOCAL"   // nuestro equipo
    const val RIVAL = "RIVAL"
    const val NONE = ""         // el tipo no pide equipo (por ejemplo, 'inicio' y 'fin')

    fun label(side: String): String = when (side) {
        LOCAL -> "Nosotros"
        RIVAL -> "Rival"
        else -> "Sin equipo"
    }
}

object EventStatus {
    const val VALID = "VIGENTE"
    const val VOIDED = "ANULADO"   // US-009 (RN-012): nunca se borra; deja de contar
}

// US-009 · Los 7 campos de un evento que se pueden corregir. El historial guarda los 7 completos antes y después
// (la regla de Firestore los compara con el evento real); la pantalla muestra solo los que cambiaron.
data class EventFields(
    val minute: Int = EVENT_MINUTE_MIN,
    val side: String = EventSide.NONE,
    val playerId: String = "",
    val playerName: String = "",
    val rivalNumber: Int? = null,
    val playerOutId: String = "",
    val playerOutName: String = ""
) {
    // "Mateo R.", "Entra Mateo R. · Sale Luis P.", "Rival #7", "Sin identificar"…
    fun whoText(typeId: String, pending: Boolean = false): String = when {
        typeId == CHANGE_EVENT_ID && side == EventSide.LOCAL ->
            "Entra ${playerName.ifEmpty { "sin identificar" }} · Sale ${playerOutName.ifEmpty { "sin identificar" }}"
        playerName.isNotEmpty() -> playerName
        side == EventSide.RIVAL -> rivalNumber?.let { "Rival #$it" } ?: "Rival"
        pending -> "Sin identificar"
        else -> ""
    }
}

// "Pendiente de identificar": el tipo pide jugador y no se eligió (en un 'cambio', falta quien entra o quien sale;
// en el rival, falta el dorsal). Lo usan el registro (US-008) y la corrección (US-009).
fun pendingIdentificationOf(requiresPlayer: Boolean, typeId: String, fields: EventFields): Boolean =
    requiresPlayer && when (fields.side) {
        EventSide.LOCAL -> fields.playerId.isEmpty() || (typeId == CHANGE_EVENT_ID && fields.playerOutId.isEmpty())
        EventSide.RIVAL -> fields.rivalNumber == null
        else -> true
    }

// US-009 · Entrada del historial: matches/{matchId}/events/{eventId}/eventHistory/{version}
// PRIVACIDAD: el texto de la observación NO va aquí (solo el indicador noteChanged).
// La leen el DT del equipo, los operadores y el ADM (este último, también en "Correcciones y anulaciones").
data class EventChange(
    val id: String = "",
    val version: Int = 0,
    val action: String = ChangeAction.CORRECTION,
    val changedBy: String = "",
    val changedByName: String = "",
    val changedAt: Date? = null,
    val academyId: String = "",
    val teamId: String = "",
    val matchId: String = "",
    val eventId: String = "",
    val typeId: String = "",
    val typeName: String = "",
    val reason: String = "",            // motivo (obligatorio al anular)
    val noteChanged: Boolean = false,
    val before: EventFields = EventFields(),
    val after: EventFields = EventFields()
) {
    val isVoid: Boolean get() = action == ChangeAction.VOID

    // Qué cambió, por partes (la pantalla dibuja la flecha): Minuto 12' → 14', Jugador Mateo R. → Rival #7…
    fun changeLines(): List<ChangeLine> = buildList {
        if (isVoid) return@buildList
        if (before.minute != after.minute) add(ChangeLine("Minuto", "${before.minute}'", "${after.minute}'"))
        if (before.side != after.side) add(ChangeLine("Equipo", EventSide.label(before.side), EventSide.label(after.side)))
        // En el historial, un jugador de Nosotros que falta se lee "Sin identificar"
        val whoBefore = before.whoText(typeId, pending = before.side == EventSide.LOCAL).ifEmpty { "—" }
        val whoAfter = after.whoText(typeId, pending = after.side == EventSide.LOCAL).ifEmpty { "—" }
        if (whoBefore != whoAfter) add(ChangeLine("Jugador", whoBefore, whoAfter))
        if (noteChanged) add(ChangeLine("Se cambió la observación."))
    }
}

// Una línea de "qué cambió": campo, valor anterior y valor nuevo.
// Sin valores (before y after vacíos) es una frase suelta, como "Se cambió la observación."
data class ChangeLine(val field: String, val before: String = "", val after: String = "") {
    val hasValues: Boolean get() = before.isNotEmpty() || after.isNotEmpty()
}

object ChangeAction {
    const val CORRECTION = "CORRECCION"
    const val VOID = "ANULACION"

    fun label(action: String): String = if (action == VOID) "Anulación" else "Corrección"
}

// Observación de un evento: matches/{matchId}/eventNotes/{eventId}. Solo la leen el DT, los operadores y el ADM.
data class EventNote(
    val eventId: String = "",
    val note: String = "",
    val createdBy: String = ""
)

// Lo que el operador eligió antes de tocar "Guardar"
data class EventDraft(
    val type: EventType,
    val side: String = EventSide.NONE,
    val playerId: String = "",
    val playerName: String = "",
    val rivalNumber: Int? = null,
    val playerOutId: String = "",
    val playerOutName: String = "",
    val minute: Int = EVENT_MINUTE_MIN,
    // Minuto que propuso el cronómetro al empezar el registro. Si el usuario lo BAJA, queda "Registrado tarde".
    val proposedMinute: Int = EVENT_MINUTE_MIN,
    val note: String = "",
    val postInsert: Boolean = false
)

// Campos que se guardan según el tipo (los mismos que valida firestore.rules):
// equipo solo si el tipo lo pide; jugador (nombre corto) solo de Nosotros; dorsal solo del rival;
// jugador que sale solo en un 'cambio'.
fun EventDraft.fields(): EventFields {
    val savedSide = if (type.requiresTeam || type.requiresPlayer || type.affectsScore) side else EventSide.NONE
    val local = savedSide == EventSide.LOCAL
    val inId = if (local) playerId else ""
    val outId = if (local && type.id == CHANGE_EVENT_ID) playerOutId else ""
    return EventFields(
        minute = minute,
        side = savedSide,
        playerId = inId,
        playerName = if (inId.isNotEmpty()) playerName.take(PLAYER_SHORT_NAME_MAX) else "",
        rivalNumber = if (savedSide == EventSide.RIVAL) rivalNumber else null,
        playerOutId = outId,
        playerOutName = if (outId.isNotEmpty()) playerOutName.take(PLAYER_SHORT_NAME_MAX) else ""
    )
}

// US-009 · Borrador de corrección con los datos actuales del evento.
// type = el del catálogo, pero con "pide equipo" y "afecta el marcador" del EVENTO (si el ADM cambió el catálogo
// después, el evento se corrige igual: la regla no deja agregarle ni quitarle el equipo).
// Si el tipo NO está en el catálogo (por ejemplo, el catálogo no cargó), se decide de forma conservadora que
// "pide jugador" cuando el evento ya estaba pendiente o tenía jugador, jugador que sale o dorsal: así, si al
// corregir se le quita, queda "Pendiente de identificar" en lugar de perderse sin aviso.
fun MatchEvent.toCorrectionDraft(catalogType: EventType?, note: String): EventDraft {
    val identified = playerId.isNotEmpty() || playerOutId.isNotEmpty() || rivalNumber != null
    val type = (catalogType ?: EventType(id = typeId, name = typeName, icon = typeIcon, color = typeColor,
        requiresPlayer = pendingIdentification || identified)).copy(
        name = typeName,
        affectsScore = affectsScore,
        requiresTeam = side != EventSide.NONE
    )
    return EventDraft(
        type = type,
        side = side,
        playerId = playerId,
        playerName = playerName,
        rivalNumber = rivalNumber,
        playerOutId = playerOutId,
        playerOutName = playerOutName,
        minute = minute,
        proposedMinute = minute,
        note = note,
        postInsert = postInsert
    )
}

// Marcador: Nosotros x – y Rival
data class Score(val local: Int = 0, val rival: Int = 0)

const val START_EVENT_ID = "inicio"
const val END_EVENT_ID = "fin"
const val CHANGE_EVENT_ID = "cambio"
const val EVENT_MINUTE_MIN = 1
const val EVENT_MINUTE_MAX = 130
const val EVENT_NOTE_MAX = 140
const val RIVAL_NUMBER_MIN = 1
const val RIVAL_NUMBER_MAX = 99
const val MAX_OPERATORS = 5
const val PLAYER_SHORT_NAME_MAX = 30
const val VOID_REASON_MAX = 140

// US-009 · Mensajes de la corrección
const val CORRECTION_CONFLICT_MESSAGE =
    "Tu corrección no se aplicó: alguien más cambió este evento. Revisa y vuelve a intentarlo."
const val CHANGE_NEEDS_CONNECTION_MESSAGE = "Para corregir o anular se necesita conexión."
const val FINISHED_ONLY_DT_MESSAGE =
    "El partido ya finalizó: ahora solo el DT del equipo puede corregir o anular eventos."
const val DOUBLE_TAP_WINDOW_MS = 3_000L     // mismo tipo en menos de 3 s: se pide confirmación

// RN-012 · Marcador calculado en cada dispositivo: suma, por equipo, de los eventos VIGENTES
// que afectan el marcador. (Lo usan US-008, US-010, US-009 y US-011.)
fun scoreOf(events: List<MatchEvent>): Score {
    val counted = events.filter { it.isValid && it.affectsScore }
    return Score(
        local = counted.count { it.side == EventSide.LOCAL },
        rival = counted.count { it.side == EventSide.RIVAL }
    )
}

// Cronología: por minuto y, dentro del mismo minuto, por hora del teléfono.
// newestFirst = true pone los más nuevos arriba (pantalla de registro y vista en vivo).
fun timelineOf(events: List<MatchEvent>, newestFirst: Boolean = true): List<MatchEvent> {
    val ascending = events.sortedWith(
        compareBy<MatchEvent>({ it.minute }, { it.clientCreatedAt?.time ?: it.createdAt?.time ?: 0L }, { it.id })
    )
    return if (newestFirst) ascending.reversed() else ascending
}

// Un jugador para elegir al registrar (nombre corto)
data class PlayerPick(val playerId: String, val playerName: String)

// Jugadores en cancha y en la banca: la alineación + los 'cambio' VIGENTES de nuestro equipo, en orden.
// (El que sale pasa a la banca y el que entra pasa a la cancha.)
data class FieldPlayers(val onField: List<PlayerPick>, val bench: List<PlayerPick>)

fun fieldPlayersOf(lineup: Lineup, events: List<MatchEvent>): FieldPlayers {
    val names = (lineup.starters.map { it.playerId to it.playerName } + lineup.substitutes.map { it.playerId to it.playerName })
        .toMap().toMutableMap()
    val onField = lineup.starters.map { it.playerId }.toMutableList()
    val bench = lineup.substitutes.map { it.playerId }.toMutableList()
    timelineOf(events, newestFirst = false)
        .filter { it.isValid && it.typeId == CHANGE_EVENT_ID && it.side == EventSide.LOCAL }
        .forEach { change ->
            if (change.playerOutId.isNotEmpty() && onField.remove(change.playerOutId)) {
                bench.add(change.playerOutId)
                names.putIfAbsent(change.playerOutId, change.playerOutName)
            }
            if (change.playerId.isNotEmpty()) {
                bench.remove(change.playerId)
                if (change.playerId !in onField) onField.add(change.playerId)
                names.putIfAbsent(change.playerId, change.playerName)
            }
        }
    fun picks(ids: List<String>) = ids.distinct().map { PlayerPick(it, names[it].orEmpty()) }.sortedBy { it.playerName.lowercase() }
    return FieldPlayers(picks(onField), picks(bench.filter { it !in onField }))
}

// Eventos que aún no llegan al servidor ("X eventos pendientes de sincronizar")
fun pendingCount(events: List<MatchEvent>): Int = events.count { it.hasPendingWrites }

// Error del borrador (null si se puede guardar). La regla de Firestore lo vuelve a revisar.
fun validateEventDraft(draft: EventDraft): String? = when {
    draft.minute !in EVENT_MINUTE_MIN..EVENT_MINUTE_MAX -> "El minuto debe estar entre $EVENT_MINUTE_MIN y $EVENT_MINUTE_MAX."
    draft.note.trim().length > EVENT_NOTE_MAX -> "La observación tiene como máximo $EVENT_NOTE_MAX caracteres."
    draft.rivalNumber != null && draft.rivalNumber !in RIVAL_NUMBER_MIN..RIVAL_NUMBER_MAX ->
        "El dorsal debe estar entre $RIVAL_NUMBER_MIN y $RIVAL_NUMBER_MAX."
    draft.type.requiresTeam && draft.side !in listOf(EventSide.LOCAL, EventSide.RIVAL) -> "Elige el equipo."
    else -> null
}

// US-009 · Error de la corrección (null si se puede guardar). noteBefore = observación actual.
fun validateCorrection(original: MatchEvent, draft: EventDraft, noteBefore: String): String? =
    validateEventDraft(draft) ?: when {
        !original.canBeChanged -> "Este evento ya no se puede corregir."
        original.typeId == CHANGE_EVENT_ID && draft.side != original.side -> "En un cambio no se puede cambiar el equipo."
        draft.fields() == original.fields() && draft.note.trim() == noteBefore.trim() -> "No cambiaste nada."
        else -> null
    }

// US-009 · Error del motivo de anulación (null si está bien)
fun validateVoidReason(reason: String): String? = when {
    reason.isBlank() -> "Escribe el motivo de la anulación."
    reason.trim().length > VOID_REASON_MAX -> "El motivo tiene como máximo $VOID_REASON_MAX caracteres."
    else -> null
}

// US-009 · "Pendientes de identificar (N)": vigentes a los que les falta el jugador o el dorsal
fun pendingIdentificationEvents(events: List<MatchEvent>): List<MatchEvent> =
    events.filter { it.isValid && it.pendingIdentification }
