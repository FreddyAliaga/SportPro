package pe.edu.esan.sportpro.presentation.match

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.CHANGE_EVENT_ID
import pe.edu.esan.sportpro.data.model.CHANGE_NEEDS_CONNECTION_MESSAGE
import pe.edu.esan.sportpro.data.model.CORRECTION_CONFLICT_MESSAGE
import pe.edu.esan.sportpro.data.model.EventChange
import pe.edu.esan.sportpro.data.model.FINISHED_ONLY_DT_MESSAGE
import pe.edu.esan.sportpro.data.model.VOID_REASON_MAX
import pe.edu.esan.sportpro.data.model.pendingIdentificationEvents
import pe.edu.esan.sportpro.data.model.toCorrectionDraft
import pe.edu.esan.sportpro.data.model.validateCorrection
import pe.edu.esan.sportpro.data.model.validateVoidReason
import pe.edu.esan.sportpro.data.model.Callup
import pe.edu.esan.sportpro.data.model.CallupResponse
import pe.edu.esan.sportpro.data.model.DOUBLE_TAP_WINDOW_MS
import pe.edu.esan.sportpro.data.model.EMPTY_CATALOG_MESSAGE
import pe.edu.esan.sportpro.data.model.END_EVENT_ID
import pe.edu.esan.sportpro.data.model.EVENT_MINUTE_MAX
import pe.edu.esan.sportpro.data.model.EVENT_MINUTE_MIN
import pe.edu.esan.sportpro.data.model.EVENT_NOTE_MAX
import pe.edu.esan.sportpro.data.model.EventDraft
import pe.edu.esan.sportpro.data.model.EventSide
import pe.edu.esan.sportpro.data.model.EventType
import pe.edu.esan.sportpro.data.model.FieldPlayers
import pe.edu.esan.sportpro.data.model.Lineup
import pe.edu.esan.sportpro.data.model.Match
import pe.edu.esan.sportpro.data.model.MatchEvent
import pe.edu.esan.sportpro.data.model.PlayerPick
import pe.edu.esan.sportpro.data.model.RIVAL_NUMBER_MAX
import pe.edu.esan.sportpro.data.model.START_EVENT_ID
import pe.edu.esan.sportpro.data.model.Score
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.fieldPlayersOf
import pe.edu.esan.sportpro.data.model.pendingCount
import pe.edu.esan.sportpro.data.model.scoreOf
import pe.edu.esan.sportpro.data.model.timelineOf
import pe.edu.esan.sportpro.data.model.validateEventDraft
import pe.edu.esan.sportpro.data.remote.ConnectionChecker
import pe.edu.esan.sportpro.data.remote.EventTypeRepository
import pe.edu.esan.sportpro.data.remote.MatchEventRepository
import pe.edu.esan.sportpro.data.remote.MatchRepository

// Pasos para registrar un evento (máximo tres toques obligatorios: tipo, equipo y jugador)
enum class RecordStep { TEAM, PLAYER, PLAYER_OUT, RIVAL_NUMBER, CONFIRM }

// Estado del partido en vivo: registro (US-008, DT y operadores) y vista en vivo (US-010, todos los miembros)
data class LiveMatchUiState(
    val profile: UserProfile? = null,
    val matchId: String = "",
    val match: Match? = null,
    val events: List<MatchEvent> = emptyList(),
    val eventsLoaded: Boolean = false,
    val types: List<EventType> = emptyList(),
    val lineup: Lineup? = null,
    val callups: List<Callup> = emptyList(),      // solo DT y ADM (las reglas no dejan a los demás)
    val notes: Map<String, String> = emptyMap(),  // eventId -> observación (solo DT, operadores y ADM)
    val online: Boolean = true,                   // "Sin conexión" (no bloquea nada)
    // Registro de un evento
    val draft: EventDraft? = null,
    val step: RecordStep? = null,
    val minuteText: String = "",                  // minuto editable (paso opcional)
    val showDetails: Boolean = false,             // "Cambiar minuto u observación"
    val rivalNumberText: String = "",
    val insertMode: Boolean = false,              // después del 'fin': "Insertar evento omitido"
    val confirmRepeat: EventType? = null,         // "¿Registrar otra vez «Gol»?" (mismo tipo en menos de 3 s)
    val confirmFinish: Boolean = false,
    // US-009 · Corrección y anulación (DT del equipo y operadores)
    val actionsFor: MatchEvent? = null,           // hoja "Corregir / Anular / Ver historial" del evento tocado
    val editing: MatchEvent? = null,              // evento que se corrige (el borrador `draft` es la corrección)
    val noteBefore: String = "",                  // observación que tenía al abrir la corrección
    val voiding: MatchEvent? = null,              // diálogo "¿Anular «Gol»?"
    val voidReason: String = "",
    val voidError: String? = null,
    val changing: Boolean = false,                // se está guardando una corrección o anulación (con conexión)
    val pendingFilter: Boolean = false,           // "Pendientes de identificar (N)"
    val historyEventId: String = "",              // "Ver historial"
    val history: List<EventChange> = emptyList(),
    val historyLoaded: Boolean = false,
    val loadErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()

    val isCorrecting: Boolean get() = editing != null && draft != null

    // US-009 · Corregir o anular: el DT del equipo siempre; un operador, solo con el partido NO finalizado
    val canChangeEvents: Boolean get() = match?.canChangeEvents(profile) == true

    // US-009 · Eventos vigentes a los que les falta el jugador o el dorsal
    val pendingIdentification: List<MatchEvent> get() = pendingIdentificationEvents(events)

    // Cronología de "Registrar partido": todos (los anulados, tachados), o solo los pendientes de identificar
    val recordTimeline: List<MatchEvent>
        get() = if (pendingFilter) timelineOf(pendingIdentification) else timeline

    // US-009 · Vista "En vivo": los anulados NO aparecen (solo los ve tachados el DT/operador al registrar)
    val watchTimeline: List<MatchEvent> get() = timeline.filter { !it.isVoided }

    val historyEvent: MatchEvent? get() = events.firstOrNull { it.id == historyEventId }

    // Puede registrar: el DT del equipo o un operador designado (RN-010)
    val canRecord: Boolean get() = match?.canRecord(profile) == true

    // PRIVACIDAD: la observación solo la ven el DT del equipo, los operadores y el ADM
    val canSeeNotes: Boolean
        get() = canRecord || (profile?.role == "ADM" && profile.academyId == match?.academyId)

    // RN-012: marcador calculado en este teléfono con los eventos vigentes
    val score: Score get() = scoreOf(events)
    val timeline: List<MatchEvent> get() = timelineOf(events)
    val pending: Int get() = pendingCount(events)

    // Botones del catálogo: tipos ACTIVOS, en el orden de la academia, sin 'inicio' ni 'fin' (van arriba)
    val catalogButtons: List<EventType>
        get() = types.filter { it.active && it.id != START_EVENT_ID && it.id != END_EVENT_ID }.sortedBy { it.order }

    // Solo el DT del equipo y el ADM pueden leer la lista de convocados (reglas de la US-006)
    val canListCallups: Boolean
        get() = canRecord && profile != null && match != null &&
            ((profile.role == "DT" && profile.teamId == match.teamId) || profile.role == "ADM")

    // Operador que no es DT ni ADM y el partido no tiene alineación: no hay jugadores que mostrarle
    val lineupMissingForOperator: Boolean
        get() = lineup == null && !canListCallups

    // Nuestros jugadores para elegir: en cancha y en la banca según la alineación y los cambios.
    // Sin alineación: los convocados que confirmaron (solo los ve el DT o el ADM).
    val fieldPlayers: FieldPlayers
        get() = lineup?.let { fieldPlayersOf(it, events) }
            ?: FieldPlayers(
                onField = callups.filter { it.response == CallupResponse.CONFIRMED }
                    .map { PlayerPick(it.playerId, it.playerName) }.sortedBy { it.playerName.lowercase() },
                bench = emptyList()
            )
}

class LiveMatchViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(LiveMatchUiState())
    val uiState: StateFlow<LiveMatchUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var notesJob: Job? = null
    private var callupsJob: Job? = null
    private var historyJob: Job? = null
    private var startedKey = ""

    // Doble toque: último tipo registrado y cuándo
    private var lastTypeId = ""
    private var lastSavedAt = 0L

    // ---------- Inicio: escucha el partido, sus eventos, el catálogo, la alineación y la red ----------
    fun select(matchId: String, profile: UserProfile) {
        val key = "${profile.uid}/$matchId"
        if (key == startedKey && jobs.isNotEmpty()) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        startedKey = key
        _uiState.value = LiveMatchUiState(profile = profile, matchId = matchId)
        jobs = listOf(
            listen("partido", MatchRepository.matchFlow(matchId)) { state, match -> state.copy(match = match) },
            listen("eventos", MatchEventRepository.eventsFlow(matchId)) { state, events -> state.copy(events = events, eventsLoaded = true) },
            listen("catálogo", EventTypeRepository.eventTypesFlow(profile.academyId)) { state, types -> state.copy(types = types) },
            listen("alineación", MatchRepository.lineupFlow(matchId)) { state, lineup -> state.copy(lineup = lineup) },
            viewModelScope.launch {
                ConnectionChecker.onlineFlow().collect { online ->
                    // Al volver la señal se borran los avisos de conexión (los demás errores se quedan)
                    _uiState.update { (if (online) it.withoutConnectionMessages() else it).copy(online = online) }
                }
            }
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        notesJob?.cancel()
        notesJob = null
        callupsJob?.cancel()
        callupsJob = null
        historyJob?.cancel()
        historyJob = null
        startedKey = ""
        lastTypeId = ""
        lastSavedAt = 0L
        _uiState.value = LiveMatchUiState()
    }

    // Escucha una fuente; su error se guarda (o se quita) solo con su propia clave
    private fun <T> listen(source: String, flow: Flow<Result<T>>, onData: (LiveMatchUiState, T) -> LiveMatchUiState): Job =
        viewModelScope.launch {
            flow.collect { result ->
                _uiState.update { state ->
                    result.fold(
                        onSuccess = { onData(state, it).copy(loadErrors = state.loadErrors - source) },
                        onFailure = {
                            state.copy(loadErrors = state.loadErrors + (source to (it.message ?: "No se pudo cargar la información.")))
                        }
                    )
                }
                if (source == "partido") syncPrivateSources()
            }
        }

    // Las observaciones y los convocados se escuchan SOLO si las reglas lo permiten (se sabe al llegar el partido)
    private fun syncPrivateSources() {
        val state = _uiState.value
        val matchId = state.matchId
        if (state.canSeeNotes && notesJob == null) {
            notesJob = listen("observaciones", MatchEventRepository.notesFlow(matchId)) { s, notes ->
                s.copy(notes = notes.associate { it.eventId to it.note })
            }
        } else if (!state.canSeeNotes && notesJob != null) {
            notesJob?.cancel()
            notesJob = null
            _uiState.update { it.copy(notes = emptyMap(), loadErrors = it.loadErrors - "observaciones") }
        }
        if (state.canListCallups && callupsJob == null) {
            callupsJob = listen("convocados", MatchRepository.callupsFlow(matchId)) { s, callups -> s.copy(callups = callups) }
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // Quita solo el aviso "el cronómetro necesita conexión". Un rechazo del servidor no se borra aquí.
    private fun LiveMatchUiState.withoutClockMessage(): LiveMatchUiState =
        if (errorMessage == MatchEventRepository.CLOCK_NEEDS_CONNECTION_MESSAGE) copy(errorMessage = null) else this

    // Al volver la señal: quita los dos avisos de conexión (cronómetro y "corregir o anular").
    // Un rechazo del servidor u otro error no se borra aquí.
    private fun LiveMatchUiState.withoutConnectionMessages(): LiveMatchUiState =
        if (errorMessage == MatchEventRepository.CLOCK_NEEDS_CONNECTION_MESSAGE ||
            errorMessage == CHANGE_NEEDS_CONNECTION_MESSAGE
        ) copy(errorMessage = null) else this

    // Si el servidor rechaza una escritura (al instante o al reconectar)
    private val onRejected: (String) -> Unit = { message ->
        _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
    }

    // ---------- Cronómetro (DT u operador) ----------

    // "Iniciar partido": evento 'inicio' + En curso + cronómetro, en un solo lote
    fun startMatch() {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        if (!state.canRecord || match.hasLiveData) return
        val startType = state.types.firstOrNull { it.id == START_EVENT_ID }
            ?: return _uiState.update { it.copy(errorMessage = EMPTY_CATALOG_MESSAGE) }
        val result = MatchEventRepository.startMatch(match, startType, profile, MatchEventRepository.newEventId(), onRejected)
        _uiState.update {
            it.copy(
                errorMessage = result.exceptionOrNull()?.message,
                infoMessage = if (result.isSuccess) "¡Empezó el partido! El cronómetro ya corre." else null
            )
        }
    }

    fun pauseClock() {
        val state = _uiState.value
        val match = state.match ?: return
        if (!state.canRecord || !match.isLive || !match.clockRunning) return
        val result = MatchEventRepository.pauseClock(match, onRejected)
        _uiState.update { it.copy(errorMessage = result.exceptionOrNull()?.message, infoMessage = null) }
    }

    fun resumeClock() {
        val state = _uiState.value
        val match = state.match ?: return
        if (!state.canRecord || !match.isLive || match.clockRunning) return
        val result = MatchEventRepository.resumeClock(match, onRejected)
        _uiState.update { it.copy(errorMessage = result.exceptionOrNull()?.message, infoMessage = null) }
    }

    fun askFinish() {
        if (_uiState.value.match?.isLive == true) _uiState.update { it.withoutClockMessage().copy(confirmFinish = true) }
    }

    fun dismissFinish() {
        _uiState.update { it.copy(confirmFinish = false) }
    }

    // "Finalizar": evento 'fin' + Finalizado + cronómetro detenido, en un solo lote
    fun finishMatch() {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        _uiState.update { it.copy(confirmFinish = false) }
        if (!state.canRecord || !match.isLive) return
        val endType = state.types.firstOrNull { it.id == END_EVENT_ID }
            ?: return _uiState.update { it.copy(errorMessage = EMPTY_CATALOG_MESSAGE) }
        val result = MatchEventRepository.finishMatch(match, endType, profile, MatchEventRepository.newEventId(), onRejected)
        _uiState.update {
            it.copy(
                draft = if (result.isSuccess) null else it.draft,
                step = if (result.isSuccess) null else it.step,
                errorMessage = result.exceptionOrNull()?.message,
                infoMessage = if (result.isSuccess) "Partido finalizado. Si olvidaste algo, usa “Insertar evento omitido”." else null
            )
        }
    }

    // ---------- Registrar un evento ----------

    // Después del 'fin': mostrar u ocultar el catálogo para insertar un evento omitido
    fun toggleInsertMode() {
        _uiState.update { it.withoutClockMessage().copy(insertMode = !it.insertMode, draft = null, step = null, editing = null) }
    }

    // Toque 1: el tipo. Si es el mismo tipo de hace menos de 3 s, primero se pregunta (doble toque).
    fun onTypeTapped(type: EventType) {
        val state = _uiState.value
        val match = state.match ?: return
        if (!state.canRecord) return
        if (!(match.isLive || (match.isFinished && state.insertMode))) return
        if (type.id == lastTypeId && System.currentTimeMillis() - lastSavedAt < DOUBLE_TAP_WINDOW_MS) {
            _uiState.update { it.withoutClockMessage().copy(confirmRepeat = type) }
            return
        }
        beginDraft(type)
    }

    fun confirmRepeat() {
        val type = _uiState.value.confirmRepeat ?: return
        _uiState.update { it.copy(confirmRepeat = null) }
        beginDraft(type)
    }

    fun dismissRepeat() {
        _uiState.update { it.copy(confirmRepeat = null) }
    }

    private fun beginDraft(type: EventType) {
        val state = _uiState.value
        val match = state.match ?: return
        val minute = match.currentMinute().coerceIn(EVENT_MINUTE_MIN, EVENT_MINUTE_MAX)
        val draft = EventDraft(type = type, minute = minute, proposedMinute = minute, postInsert = match.isFinished)
        _uiState.update {
            it.copy(
                draft = draft,
                editing = null,
                step = if (type.requiresTeam || type.requiresPlayer || type.affectsScore) RecordStep.TEAM else RecordStep.CONFIRM,
                minuteText = minute.toString(),
                showDetails = false,
                rivalNumberText = "",
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    fun cancelDraft() {
        _uiState.update {
            it.withoutClockMessage().copy(draft = null, step = null, showDetails = false, editing = null, noteBefore = "")
        }
    }

    // Toque 2: el equipo. En TODOS los tipos con equipo se pide después el jugador o el dorsal; si el tipo no exige
    // jugador, "Sin identificar" o "Sin dorsal" lo guardan sin la etiqueta "Pendiente de identificar".
    // US-009: al corregir, si el equipo CAMBIA se limpia el jugador o el dorsal anterior y se pide el nuevo.
    fun onTeamChosen(side: String) {
        val state = _uiState.value
        val draft = state.draft ?: return
        val updated = if (side == draft.side) draft else draft.copy(
            side = side, playerId = "", playerName = "", rivalNumber = null, playerOutId = "", playerOutName = ""
        )
        if (side == EventSide.LOCAL) {
            _uiState.update { it.withoutClockMessage().copy(draft = updated, step = RecordStep.PLAYER) }
        } else {
            _uiState.update {
                it.withoutClockMessage().copy(
                    draft = updated,
                    step = RecordStep.RIVAL_NUMBER,
                    rivalNumberText = updated.rivalNumber?.toString().orEmpty()
                )
            }
        }
    }

    // Toque 3: el jugador (null = "Sin identificar"). En un 'cambio' es el que ENTRA y después se pide el que sale.
    // US-009: al corregir no se guarda aquí: se vuelve al resumen para tocar "Guardar corrección".
    fun onPlayerChosen(pick: PlayerPick?) {
        val state = _uiState.value
        val draft = state.draft ?: return
        val updated = draft.copy(playerId = pick?.playerId.orEmpty(), playerName = pick?.playerName.orEmpty())
        when {
            draft.type.id == CHANGE_EVENT_ID ->
                _uiState.update { it.withoutClockMessage().copy(draft = updated, step = RecordStep.PLAYER_OUT) }
            state.isCorrecting -> _uiState.update { it.withoutClockMessage().copy(draft = updated, step = RecordStep.CONFIRM) }
            else -> save(updated)
        }
    }

    // 'Cambio': el jugador que SALE (null = "Sin identificar")
    fun onPlayerOutChosen(pick: PlayerPick?) {
        val state = _uiState.value
        val draft = state.draft ?: return
        val updated = draft.copy(playerOutId = pick?.playerId.orEmpty(), playerOutName = pick?.playerName.orEmpty())
        if (state.isCorrecting) _uiState.update { it.withoutClockMessage().copy(draft = updated, step = RecordStep.CONFIRM) }
        else save(updated)
    }

    // Teclado del dorsal del rival (1–99)
    fun onRivalDigit(digit: Int) {
        _uiState.update { current ->
            val state = current.withoutClockMessage()
            val next = (state.rivalNumberText + digit).trimStart('0')
            if (next.isEmpty() || next.toInt() > RIVAL_NUMBER_MAX) state else state.copy(rivalNumberText = next)
        }
    }

    fun onRivalBackspace() {
        _uiState.update { it.withoutClockMessage().copy(rivalNumberText = it.rivalNumberText.dropLast(1)) }
    }

    // Guardar con el dorsal escrito, o sin dorsal (withNumber = false). Al corregir, vuelve al resumen.
    fun onRivalNumberDone(withNumber: Boolean) {
        val state = _uiState.value
        val draft = state.draft ?: return
        val updated = draft.copy(rivalNumber = if (withNumber) state.rivalNumberText.toIntOrNull() else null)
        if (state.isCorrecting) _uiState.update { it.withoutClockMessage().copy(draft = updated, step = RecordStep.CONFIRM) }
        else save(updated)
    }

    // Paso final OPCIONAL: minuto y observación (no cuenta como toque obligatorio)
    fun toggleDetails() {
        _uiState.update { it.withoutClockMessage().copy(showDetails = !it.showDetails) }
    }

    fun onMinuteChange(text: String) {
        _uiState.update { it.copy(minuteText = text.filter { c -> c.isDigit() }.take(3), errorMessage = null) }
    }

    fun onNoteChange(text: String) {
        _uiState.update { state ->
            state.draft?.let { state.withoutClockMessage().copy(draft = it.copy(note = text.take(EVENT_NOTE_MAX))) } ?: state
        }
    }

    // Botón "Guardar" (tipos sin equipo, o después de ajustar los detalles) o "Guardar corrección" (US-009)
    fun saveCurrent() {
        val state = _uiState.value
        val draft = state.draft ?: return
        if (state.isCorrecting) saveCorrection(draft) else save(draft)
    }

    // ---------- US-009 · Corrección y anulación (DT del equipo y operadores; necesitan conexión) ----------

    // Tocar un evento de la cronología: hoja con "Corregir", "Anular" y "Ver historial" ('inicio' y 'fin' no)
    fun onEventTapped(event: MatchEvent) {
        val state = _uiState.value
        if (!state.canRecord || event.typeId == START_EVENT_ID || event.typeId == END_EVENT_ID) return
        _uiState.update { it.withoutClockMessage().copy(actionsFor = event) }
    }

    fun dismissActions() {
        _uiState.update { it.copy(actionsFor = null) }
    }

    // Un evento se puede cambiar si quien lo intenta puede (con el partido finalizado, solo el DT), si llegó al
    // servidor y si hay conexión (la transacción compara la versión)
    private fun changeBlockedReason(event: MatchEvent): String? = when {
        !_uiState.value.canChangeEvents -> FINISHED_ONLY_DT_MESSAGE
        event.hasPendingWrites -> "Este evento aún no llega al servidor. Espera a que se sincronice para corregirlo o anularlo."
        !_uiState.value.online || !ConnectionChecker.isOnline() -> CHANGE_NEEDS_CONNECTION_MESSAGE
        else -> null
    }

    // "Corregir": los mismos pasos del registro, con los datos actuales. Si estaba "Pendiente de identificar",
    // empieza directo en el jugador (o el dorsal); si no, en el resumen con el minuto y la observación a la vista.
    fun startCorrection() {
        val state = _uiState.value
        val event = state.actionsFor ?: return
        _uiState.update { it.copy(actionsFor = null) }
        if (!state.canRecord || !event.canBeChanged) return
        changeBlockedReason(event)?.let { message ->
            _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
            return
        }
        val note = state.notes[event.id].orEmpty()
        val draft = event.toCorrectionDraft(state.types.firstOrNull { it.id == event.typeId }, note)
        val step = when {
            !event.pendingIdentification -> RecordStep.CONFIRM
            event.side == EventSide.LOCAL -> RecordStep.PLAYER
            event.side == EventSide.RIVAL -> RecordStep.RIVAL_NUMBER
            else -> RecordStep.CONFIRM
        }
        _uiState.update {
            it.copy(
                draft = draft,
                editing = event,
                noteBefore = note,
                step = step,
                minuteText = event.minute.toString(),
                showDetails = true,
                rivalNumberText = event.rivalNumber?.toString().orEmpty(),
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    // En el resumen de la corrección: volver a elegir equipo y jugador (en un 'cambio', solo los jugadores:
    // el equipo de un cambio siempre es Nosotros)
    fun changeWho() {
        val state = _uiState.value
        val draft = state.draft ?: return
        val step = when {
            draft.type.id == CHANGE_EVENT_ID || !draft.type.requiresTeam ->
                if (draft.side == EventSide.LOCAL) RecordStep.PLAYER else RecordStep.CONFIRM
            else -> RecordStep.TEAM
        }
        _uiState.update { it.withoutClockMessage().copy(step = step) }
    }

    private fun saveCorrection(draft: EventDraft) {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        val original = state.editing ?: return
        if (state.changing) return
        // El partido pudo finalizar mientras un operador tenía la corrección abierta
        if (!state.canChangeEvents) {
            _uiState.update { it.copy(draft = null, step = null, editing = null, showDetails = false,
                errorMessage = FINISHED_ONLY_DT_MESSAGE, infoMessage = null) }
            return
        }
        val withMinute = draft.copy(minute = state.minuteText.toIntOrNull() ?: 0)
        validateCorrection(original, withMinute, state.noteBefore)?.let { error ->
            _uiState.update { it.copy(draft = withMinute, showDetails = true, errorMessage = error, infoMessage = null) }
            return
        }
        _uiState.update { it.copy(draft = withMinute, changing = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            val result = MatchEventRepository.correctEvent(match, original, withMinute, profile)
            val message = result.exceptionOrNull()?.message
            // Si alguien más lo cambió, se cierra el formulario: hay que abrirlo de nuevo con los datos nuevos
            val close = result.isSuccess || message == CORRECTION_CONFLICT_MESSAGE
            _uiState.update {
                it.copy(
                    changing = false,
                    draft = if (close) null else it.draft,
                    step = if (close) null else it.step,
                    editing = if (close) null else it.editing,
                    showDetails = if (close) false else it.showDetails,
                    errorMessage = message,
                    infoMessage = if (result.isSuccess) "Se corrigió: ${original.typeName}." else null
                )
            }
        }
    }

    // "Anular": pide el motivo y confirma
    fun askVoid() {
        val state = _uiState.value
        val event = state.actionsFor ?: return
        _uiState.update { it.copy(actionsFor = null) }
        if (!state.canRecord || !event.canBeChanged) return
        changeBlockedReason(event)?.let { message ->
            _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
            return
        }
        _uiState.update { it.copy(voiding = event, voidReason = "", voidError = null, errorMessage = null, infoMessage = null) }
    }

    fun onVoidReasonChange(text: String) {
        _uiState.update { it.copy(voidReason = text.take(VOID_REASON_MAX), voidError = null) }
    }

    fun dismissVoid() {
        if (_uiState.value.changing) return
        _uiState.update { it.copy(voiding = null, voidReason = "", voidError = null) }
    }

    fun confirmVoid() {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        val event = state.voiding ?: return
        if (state.changing) return
        if (!state.canChangeEvents) {
            _uiState.update { it.copy(voiding = null, voidReason = "", errorMessage = FINISHED_ONLY_DT_MESSAGE, infoMessage = null) }
            return
        }
        validateVoidReason(state.voidReason)?.let { error ->
            _uiState.update { it.copy(voidError = error) }
            return
        }
        _uiState.update { it.copy(changing = true, voidError = null) }
        viewModelScope.launch {
            val result = MatchEventRepository.voidEvent(match, event, state.voidReason, profile)
            _uiState.update {
                it.copy(
                    changing = false,
                    voiding = null,
                    voidReason = "",
                    errorMessage = result.exceptionOrNull()?.message,
                    infoMessage = when {
                        result.isFailure -> null
                        event.affectsScore -> "Se anuló: ${event.typeName}. Ya no cuenta en el marcador."
                        else -> "Se anuló: ${event.typeName}."
                    }
                )
            }
        }
    }

    // "Pendientes de identificar (N)": muestra solo esos en la cronología
    fun togglePendingFilter() {
        _uiState.update { it.copy(pendingFilter = !it.pendingFilter) }
    }

    // "Ver historial": escucha el historial del evento (DT, operadores y ADM)
    fun openHistory(eventId: String) {
        val state = _uiState.value
        if (eventId.isEmpty() || state.matchId.isEmpty()) return
        if (eventId == state.historyEventId && historyJob != null) return
        historyJob?.cancel()
        _uiState.update {
            it.copy(actionsFor = null, historyEventId = eventId, history = emptyList(), historyLoaded = false,
                loadErrors = it.loadErrors - "historial")
        }
        historyJob = listen("historial", MatchEventRepository.historyFlow(state.matchId, eventId)) { s, changes ->
            s.copy(history = changes, historyLoaded = true)
        }
    }

    fun closeHistory() {
        historyJob?.cancel()
        historyJob = null
        _uiState.update {
            it.copy(historyEventId = "", history = emptyList(), historyLoaded = false, loadErrors = it.loadErrors - "historial")
        }
    }

    // Guarda el evento. Funciona sin conexión: queda en la caché y se envía solo al reconectar.
    private fun save(draft: EventDraft) {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        if (!state.canRecord) return
        val withMinute = draft.copy(minute = state.minuteText.toIntOrNull() ?: 0)
        validateEventDraft(withMinute)?.let { error ->
            _uiState.update { it.copy(draft = withMinute, showDetails = true, errorMessage = error, infoMessage = null) }
            return
        }
        val result = MatchEventRepository.recordEvent(
            match = match,
            draft = withMinute,
            by = profile,
            eventId = MatchEventRepository.newEventId(),
            onRejected = onRejected
        )
        if (result.isSuccess) {
            lastTypeId = draft.type.id
            lastSavedAt = System.currentTimeMillis()
        }
        _uiState.update {
            it.copy(
                draft = if (result.isSuccess) null else withMinute,
                step = if (result.isSuccess) null else it.step,
                showDetails = false,
                errorMessage = result.exceptionOrNull()?.message,
                infoMessage = if (result.isSuccess) {
                    // Textos neutros: el nombre del tipo puede ser femenino o masculino, y el ADM puede crear otros
                    if (it.online) "Se registró: ${draft.type.name}."
                    else "Se guardó en el teléfono: ${draft.type.name}. Se enviará al recuperar la conexión."
                } else null
            )
        }
    }
}
