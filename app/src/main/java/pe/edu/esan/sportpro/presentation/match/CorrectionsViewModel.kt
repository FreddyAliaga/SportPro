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
import pe.edu.esan.sportpro.data.model.EventChange
import pe.edu.esan.sportpro.data.model.Match
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.remote.MatchEventRepository
import pe.edu.esan.sportpro.data.remote.MatchRepository
import java.util.Date

// Un equipo para el filtro (sale de los partidos de la academia: no hace falta otra lectura)
data class TeamOption(val teamId: String, val teamName: String)

// US-009 · "Correcciones y anulaciones" del ADM (últimos 30 días, solo lectura)
data class CorrectionsUiState(
    val profile: UserProfile? = null,
    val changes: List<EventChange> = emptyList(),
    val loaded: Boolean = false,
    val matches: Map<String, Match> = emptyMap(),   // para mostrar "vs Real Centro (07/11)"
    val teamFilter: String = "",                    // "" = todos los equipos
    val matchFilter: String = "",                   // "" = todos los partidos (desde el detalle: uno)
    val loadErrors: Map<String, String> = emptyMap()
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()

    val isAdmin: Boolean get() = profile?.role == "ADM"

    val teams: List<TeamOption>
        get() = matches.values.map { TeamOption(it.teamId, it.teamName) }.distinctBy { it.teamId }
            .sortedBy { it.teamName.lowercase() }

    val visible: List<EventChange>
        get() = changes.filter {
            (teamFilter.isEmpty() || it.teamId == teamFilter) && (matchFilter.isEmpty() || it.matchId == matchFilter)
        }
}

class CorrectionsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CorrectionsUiState())
    val uiState: StateFlow<CorrectionsUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var startedUid = ""

    // matchId = "" muestra todos; desde el detalle de un partido, solo los de ese partido
    fun start(profile: UserProfile, matchId: String) {
        _uiState.update { it.copy(matchFilter = matchId) }
        if (profile.uid == startedUid && jobs.isNotEmpty()) return
        stop()
        startedUid = profile.uid
        _uiState.value = CorrectionsUiState(profile = profile, matchFilter = matchId)
        if (profile.role != "ADM") return   // solo el ADM (las reglas tampoco dejan a nadie más)
        val since = Date(System.currentTimeMillis() - DAYS_30_MS)
        jobs = listOf(
            listen("correcciones", MatchEventRepository.academyChangesFlow(profile.academyId, since)) { state, changes ->
                state.copy(changes = changes, loaded = true)
            },
            listen("partidos", MatchRepository.academyMatchesFlow(profile.academyId)) { state, matches ->
                state.copy(matches = matches.associateBy { it.id })
            }
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        startedUid = ""
        _uiState.value = CorrectionsUiState()
    }

    fun selectTeam(teamId: String) {
        _uiState.update { it.copy(teamFilter = teamId) }
    }

    fun clearMatchFilter() {
        _uiState.update { it.copy(matchFilter = "") }
    }

    private fun <T> listen(source: String, flow: Flow<Result<T>>, onData: (CorrectionsUiState, T) -> CorrectionsUiState): Job =
        viewModelScope.launch {
            flow.collect { result ->
                _uiState.update { state ->
                    result.fold(
                        onSuccess = { onData(state, it).copy(loadErrors = state.loadErrors - source) },
                        onFailure = {
                            state.copy(
                                loaded = if (source == "correcciones") true else state.loaded,
                                loadErrors = state.loadErrors + (source to (it.message ?: "No se pudo cargar la información."))
                            )
                        }
                    )
                }
            }
        }

    private companion object {
        const val DAYS_30_MS = 30L * 24 * 60 * 60 * 1000
    }
}
