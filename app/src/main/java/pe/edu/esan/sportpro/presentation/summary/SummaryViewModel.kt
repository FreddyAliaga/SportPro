package pe.edu.esan.sportpro.presentation.summary

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.AccountStatus
import pe.edu.esan.sportpro.data.model.GeneratedSummary
import pe.edu.esan.sportpro.data.model.Match
import pe.edu.esan.sportpro.data.model.MatchEvent
import pe.edu.esan.sportpro.data.model.MatchSummary
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.SUMMARY_PUBLISHED_MESSAGE
import pe.edu.esan.sportpro.data.model.SummaryAlert
import pe.edu.esan.sportpro.data.model.SummaryReview
import pe.edu.esan.sportpro.data.model.SummaryReviewForm
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.buildSummaryInput
import pe.edu.esan.sportpro.data.model.eventsFingerprint
import pe.edu.esan.sportpro.data.model.latestPublished
import pe.edu.esan.sportpro.data.model.nextSummaryNumber
import pe.edu.esan.sportpro.data.model.summaryLimitMessage
import pe.edu.esan.sportpro.data.model.uniqueDorsals
import pe.edu.esan.sportpro.data.model.validateSummaryReview
import pe.edu.esan.sportpro.data.model.validateSummaryText
import pe.edu.esan.sportpro.data.remote.ConnectionChecker
import pe.edu.esan.sportpro.data.remote.MatchEventRepository
import pe.edu.esan.sportpro.data.remote.MatchRepository
import pe.edu.esan.sportpro.data.remote.PlayerRepository
import pe.edu.esan.sportpro.data.remote.SummaryRepository

// US-015 · Resumen del partido con IA.
// - DT del equipo (partido Finalizado): genera (máx. 5), revisa las alertas junto a la cronología, edita el texto con
//   identificadores ("Jugador #7"), ve la vista previa con nombres y aprueba con la evaluación.
// - ADM: ve los borradores, los publicados y la evaluación, sin editar.
// - Familia, jugadores y demás miembros: solo el resumen PUBLICADO (tarjeta "Resumen del partido"), con nombres cortos
//   y la etiqueta 'Desactualizado' si un evento cambió después de aprobarlo.
data class SummaryUiState(
    val profile: UserProfile? = null,
    val matchId: String = "",
    val match: Match? = null,
    val events: List<MatchEvent> = emptyList(),
    val eventsLoaded: Boolean = false,
    val summaries: List<MatchSummary> = emptyList(),
    val summariesLoaded: Boolean = false,
    val generated: Map<String, GeneratedSummary> = emptyMap(), // número -> lo que generó Gemini (solo DT y ADM)
    val reviews: Map<String, SummaryReview> = emptyMap(),   // número del resumen -> evaluación (solo DT y ADM)
    val players: List<Player> = emptyList(),                // plantel del DT (dorsales)
    val playersLoaded: Boolean = false,
    val settings: SummaryRepository.Settings = SummaryRepository.Settings(),
    val online: Boolean = true,
    val selectedId: String = "",       // versión abierta ("" = la más nueva)
    val editText: String = "",         // texto del borrador que edita el DT (con identificadores)
    val textDirty: Boolean = false,    // tiene cambios sin guardar
    val showPreview: Boolean = false,  // "Vista previa con nombres"
    val generating: Boolean = false,
    val saving: Boolean = false,
    val approving: Boolean = false,    // formulario de evaluación abierto
    val reviewForm: SummaryReviewForm = SummaryReviewForm(),
    val reviewError: String? = null,
    val loadErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()

    // DT activo de ESE equipo (las reglas lo vuelven a revisar)
    val isDtOfTeam: Boolean
        get() = profile != null && match != null && profile.status == AccountStatus.ACTIVE &&
            profile.role == "DT" && profile.teamId == match.teamId && profile.academyId == match.academyId

    // ADM de la academia: solo consulta
    val isAdminOfAcademy: Boolean
        get() = profile != null && match != null && profile.role == "ADM" && profile.academyId == match.academyId

    // Ven borradores y evaluaciones: el DT del equipo y el ADM
    val canSeeDrafts: Boolean get() = isDtOfTeam || isAdminOfAcademy

    // "Generar resumen": solo el DT del equipo y con el partido Finalizado
    val canGenerate: Boolean get() = isDtOfTeam && match?.isFinished == true

    // Generaciones usadas (los resúmenes van del 1 al 5, en orden)
    val used: Int get() = nextSummaryNumber(summaries) - 1
    val remaining: Int get() = (settings.maxGenerations - used).coerceAtLeast(0)

    // De la más nueva a la más antigua
    val ordered: List<MatchSummary> get() = summaries.sortedByDescending { it.number }

    val selected: MatchSummary? get() = summaries.firstOrNull { it.id == selectedId } ?: ordered.firstOrNull()

    val published: MatchSummary? get() = latestPublished(summaries)

    // Versión generada por Gemini de la versión abierta (null mientras llega)
    val selectedGenerated: GeneratedSummary? get() = selected?.let { generated[it.id] }

    // M5 · Alertas del texto editado (dorsales y minutos que no existen en los eventos)
    val editAlerts: List<SummaryAlert> get() = selectedGenerated?.textAlerts(editText).orEmpty()

    val canEditSelected: Boolean get() = isDtOfTeam && match?.isFinished == true && selected?.isDraft == true
}

class SummaryViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(SummaryUiState())
    val uiState: StateFlow<SummaryUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var privateJobs: List<Job> = emptyList()
    private var summariesJob: Job? = null
    private var startedKey = ""

    // ---------- Inicio: partido, eventos y red. Los resúmenes, según el rol (se sabe al llegar el partido) ----------
    fun select(matchId: String, profile: UserProfile) {
        val key = "${profile.uid}/$matchId"
        if (key == startedKey && jobs.isNotEmpty()) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        startedKey = key
        _uiState.value = SummaryUiState(profile = profile, matchId = matchId)
        jobs = listOf(
            listen("partido", MatchRepository.matchFlow(matchId)) { s, match -> s.copy(match = match) },
            listen("eventos", MatchEventRepository.eventsFlow(matchId)) { s, events -> s.copy(events = events, eventsLoaded = true) },
            viewModelScope.launch {
                ConnectionChecker.onlineFlow().collect { online -> _uiState.update { it.copy(online = online) } }
            }
        )
    }

    fun stop() {
        (jobs + privateJobs).forEach { it.cancel() }
        summariesJob?.cancel()
        jobs = emptyList()
        privateJobs = emptyList()
        summariesJob = null
        startedKey = ""
        _uiState.value = SummaryUiState()
    }

    private fun <T> listen(source: String, flow: Flow<Result<T>>, onData: (SummaryUiState, T) -> SummaryUiState): Job =
        viewModelScope.launch {
            flow.collect { result ->
                _uiState.update { state ->
                    result.fold(
                        onSuccess = { onData(state, it).copy(loadErrors = state.loadErrors - source).withSelectedText() },
                        onFailure = {
                            state.copy(loadErrors = state.loadErrors + (source to (it.message ?: "No se pudo cargar la información.")))
                        }
                    )
                }
                if (source == "partido") syncSources()
            }
        }

    // DT y ADM escuchan todos los resúmenes y las evaluaciones; los demás, solo los publicados (lo exige la regla).
    // El DT además escucha su plantel (dorsales) y lee Remote Config (modelo y máximo).
    private fun syncSources() {
        val state = _uiState.value
        val match = state.match ?: return
        if (summariesJob == null) {
            summariesJob = if (state.canSeeDrafts) {
                listen("resúmenes", SummaryRepository.summariesFlow(match.id)) { s, list -> s.copy(summaries = list, summariesLoaded = true) }
            } else {
                listen("resúmenes", SummaryRepository.publishedFlow(match.id)) { s, list -> s.copy(summaries = list, summariesLoaded = true) }
            }
            if (state.canSeeDrafts) {
                privateJobs = privateJobs + listOf(
                    listen("versiones generadas", SummaryRepository.generatedFlow(match.id)) { s, list ->
                        s.copy(generated = list.associateBy { it.id })
                    },
                    listen("evaluaciones", SummaryRepository.reviewsFlow(match.id)) { s, list ->
                        s.copy(reviews = list.toMap())
                    }
                )
            }
            if (state.isDtOfTeam) {
                privateJobs = privateJobs + listOf(
                    listen("plantel", PlayerRepository.teamPlayersFlow(match.academyId, match.teamId)) { s, players ->
                        s.copy(players = players, playersLoaded = true)
                    },
                    viewModelScope.launch {
                        val settings = SummaryRepository.settings()
                        _uiState.update { it.copy(settings = settings) }
                    }
                )
            }
        }
    }

    // Si el DT no tiene cambios sin guardar, el cuadro de texto muestra el texto de la versión abierta
    private fun SummaryUiState.withSelectedText(): SummaryUiState {
        if (textDirty) return this
        val summary = selected ?: return copy(editText = "")
        return copy(editText = if (summary.isDraft) summary.text else summary.approvedText.ifEmpty { summary.text })
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ---------- Generar (DT del equipo, partido Finalizado) ----------

    fun generate() {
        val state = _uiState.value
        val match = state.match ?: return
        val profile = state.profile ?: return
        if (!state.canGenerate || state.generating) return
        if (state.remaining <= 0) {
            _uiState.update { it.copy(errorMessage = summaryLimitMessage(state.settings.maxGenerations), infoMessage = null) }
            return
        }
        if (!state.eventsLoaded || !state.playersLoaded || !state.summariesLoaded) {
            _uiState.update { it.copy(errorMessage = "Espera un momento: aún estamos cargando el partido.", infoMessage = null) }
            return
        }
        if (state.textDirty) {
            _uiState.update { it.copy(errorMessage = "Guarda o descarta los cambios del texto antes de generar otro.", infoMessage = null) }
            return
        }
        _uiState.update { it.copy(generating = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            // Entrada anónima: eventos VIGENTES con "Jugador #7" / "Rival #7" (nunca nombres ni observaciones)
            val prep = buildSummaryInput(match, state.events, uniqueDorsals(state.players))
            val result = SummaryRepository.generate(match, prep, nextSummaryNumber(state.summaries), state.settings, profile)
            _uiState.update { s ->
                result.fold(
                    onSuccess = { id ->
                        s.copy(
                            generating = false, selectedId = id, textDirty = false, showPreview = false,
                            infoMessage = "¡Listo! Revisa las alertas y compáralo con la cronología antes de aprobar."
                        ).withSelectedText()
                    },
                    onFailure = { s.copy(generating = false, errorMessage = it.message) }
                )
            }
        }
    }

    // ---------- Versiones, edición y vista previa ----------

    fun selectSummary(id: String) {
        _uiState.update {
            if (it.textDirty) it.copy(errorMessage = "Guarda o descarta los cambios del texto antes de cambiar de versión.")
            else it.copy(selectedId = id, showPreview = false, errorMessage = null, infoMessage = null).withSelectedText()
        }
    }

    fun onTextChange(text: String) {
        _uiState.update { it.copy(editText = text, textDirty = true, infoMessage = null) }
    }

    fun discardChanges() {
        _uiState.update { it.copy(textDirty = false).withSelectedText() }
    }

    fun togglePreview() {
        _uiState.update { it.copy(showPreview = !it.showPreview) }
    }

    fun saveText() {
        val state = _uiState.value
        val summary = state.selected ?: return
        if (!state.canEditSelected || state.saving) return
        validateSummaryText(state.editText)?.let { error ->
            _uiState.update { it.copy(errorMessage = error, infoMessage = null) }
            return
        }
        _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            val result = SummaryRepository.saveText(state.matchId, summary.id, state.editText)
            _uiState.update { s ->
                result.fold(
                    onSuccess = { s.copy(saving = false, textDirty = false, infoMessage = "Borrador guardado.") },
                    onFailure = { s.copy(saving = false, errorMessage = it.message) }
                )
            }
        }
    }

    // ---------- Aprobar y publicar (con la evaluación) ----------

    fun openApproval() {
        val state = _uiState.value
        if (!state.canEditSelected) return
        validateSummaryText(state.editText)?.let { error ->
            _uiState.update { it.copy(errorMessage = error, infoMessage = null) }
            return
        }
        _uiState.update { it.copy(approving = true, reviewForm = SummaryReviewForm(), reviewError = null, errorMessage = null, infoMessage = null) }
    }

    fun dismissApproval() {
        _uiState.update { it.copy(approving = false, reviewError = null) }
    }

    fun onReviewChange(form: SummaryReviewForm) {
        _uiState.update { it.copy(reviewForm = form, reviewError = null) }
    }

    fun approve() {
        val state = _uiState.value
        val summary = state.selected ?: return
        val profile = state.profile ?: return
        if (!state.canEditSelected || state.saving) return
        validateSummaryReview(state.reviewForm)?.let { error ->
            _uiState.update { it.copy(reviewError = error) }
            return
        }
        if (!state.eventsLoaded) {
            _uiState.update { it.copy(reviewError = "Espera un momento: aún estamos cargando los eventos.") }
            return
        }
        _uiState.update { it.copy(saving = true, reviewError = null) }
        viewModelScope.launch {
            val result = SummaryRepository.approve(
                matchId = state.matchId,
                summary = summary,
                text = state.editText,
                review = state.reviewForm,
                // Huella de los eventos al aprobar: si después cambian, se verá 'Desactualizado'
                eventsFingerprint = eventsFingerprint(state.events),
                previous = state.published,
                by = profile
            )
            _uiState.update { s ->
                result.fold(
                    onSuccess = { s.copy(saving = false, approving = false, textDirty = false, infoMessage = SUMMARY_PUBLISHED_MESSAGE) },
                    onFailure = { s.copy(saving = false, reviewError = it.message) }
                )
            }
        }
    }
}
