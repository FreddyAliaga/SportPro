package pe.edu.esan.sportpro.presentation.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.Attendance
import pe.edu.esan.sportpro.data.model.DateRange
import pe.edu.esan.sportpro.data.model.attendancePercentOf
import pe.edu.esan.sportpro.data.model.MatchRecord
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.PlayerPick
import pe.edu.esan.sportpro.data.model.PlayerStats
import pe.edu.esan.sportpro.data.model.Team
import pe.edu.esan.sportpro.data.model.TeamStats
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.parseRangeDate
import pe.edu.esan.sportpro.data.model.playerStatsOf
import pe.edu.esan.sportpro.data.model.playersInRecords
import pe.edu.esan.sportpro.data.model.teamStatsOf
import pe.edu.esan.sportpro.data.model.validateCustomRange
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.MatchEventRepository
import pe.edu.esan.sportpro.data.remote.MatchRepository
import pe.edu.esan.sportpro.data.remote.PlayerRepository
import pe.edu.esan.sportpro.data.remote.TrainingRepository

// Filtro de fechas sencillo
enum class StatsRange { ALL, LAST_MONTH, CUSTOM }

// Pestañas: DT y ADM ven "Equipo" y "Jugadores"; el apoderado y el jugador mayor, "su jugador" y "Equipo"
enum class StatsTab { TEAM, PLAYERS, PLAYER }

// Una fila de la pestaña "Jugadores"
data class PlayerStatsRow(val player: PlayerPick, val stats: PlayerStats)

// US-011 · Estadísticas (RN-015: solo dentro de la academia).
// - DT: su equipo (Equipo + Jugadores). ADM: elige el equipo (Equipo + Jugadores).
// - JUG mayor: "Mis estadísticas" (las suyas + las del equipo).
// - PAD: las de SU jugador (desde "Mis jugadores" → jugador → "Estadísticas") + las del equipo.
// PRIVACIDAD: el apoderado y el jugador no ven la pestaña "Jugadores" (individuales de otros); nombres cortos.
// Nota: las reglas de la US-010 ya dejan leer los eventos a todo miembro de la academia; que cada uno vea solo
// las individuales que le tocan lo controla esta pantalla.
data class StatsUiState(
    val profile: UserProfile? = null,
    val personalPlayerId: String = "",        // PAD/JUG: el jugador del que se ven las individuales
    val player: Player? = null,               // ese jugador (para su equipo y su nombre corto)
    val teams: List<Team> = emptyList(),
    val teamId: String = "",
    val roster: List<Player> = emptyList(),   // DT y ADM: plantel del equipo (para listar a todos)
    val records: List<MatchRecord> = emptyList(),
    // US-005: asistencia a entrenamientos (DT y ADM: la del equipo; PAD/JUG: la de su jugador)
    val attendance: List<Attendance> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val rangeOption: StatsRange = StatsRange.ALL,
    val appliedRange: DateRange = DateRange.ALL,
    val fromText: String = "",                // DDMMAAAA (las barras son visuales)
    val toText: String = "",
    val rangeError: String? = null,
    val tab: StatsTab = StatsTab.TEAM,
    val loadErrors: Map<String, String> = emptyMap()
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()

    val isPersonal: Boolean get() = profile?.role in listOf("PAD", "JUG")
    val isAdmin: Boolean get() = profile?.role == "ADM"

    // DT al que el ADM dejó sin equipo
    val noTeam: Boolean get() = profile?.role == "DT" && teamId.isEmpty()

    val teamName: String get() = teams.firstOrNull { it.id == teamId }?.name.orEmpty()

    val teamStats: TeamStats get() = teamStatsOf(records, appliedRange)

    val personalStats: PlayerStats? get() =
        if (personalPlayerId.isEmpty()) null else statsOf(personalPlayerId)

    // Plantel activo + quien jugó en el rango aunque ya no esté (retirado o trasladado)
    val playerRows: List<PlayerStatsRow>
        get() {
            val picks = linkedMapOf<String, String>()
            roster.filter { it.active }.forEach { picks[it.id] = it.shortName }
            playersInRecords(records, appliedRange).forEach { picks.putIfAbsent(it.playerId, it.playerName) }
            return picks.map { (id, name) -> PlayerStatsRow(PlayerPick(id, name), statsOf(id)) }
                .sortedWith(compareByDescending<PlayerStatsRow> { it.stats.played }.thenBy { it.player.playerName.lowercase() })
        }

    // Partidos (US-011) + % de asistencia con el MISMO rango de fechas (US-005)
    private fun statsOf(playerId: String): PlayerStats =
        playerStatsOf(playerId, records, appliedRange)
            .copy(attendancePercent = attendancePercentOf(playerId, attendance, appliedRange))
}

class StatsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(StatsUiState())
    val uiState: StateFlow<StatsUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var rosterJob: Job? = null
    private var attendanceJob: Job? = null
    private var loadJob: Job? = null
    private var startedKey = ""

    // playerId: el jugador del apoderado ("" para DT, ADM y JUG; el JUG usa el suyo)
    // refresh: true al volver a ENTRAR a la pantalla (no al girar el teléfono)
    fun start(profile: UserProfile, playerId: String = "", refresh: Boolean = false) {
        val personalId = when (profile.role) {
            "JUG" -> profile.playerId
            "PAD" -> playerId
            else -> ""
        }
        val key = "${profile.uid}/$personalId"
        if (key == startedKey && jobs.isNotEmpty()) {
            // El ADM trasladó al DT (el perfil de la sesión se escucha en tiempo real): se pasa al equipo
            // nuevo. selectTeam ya recalcula; se conservan el filtro de fechas y la pestaña.
            val state = _uiState.value
            if (profile.role == "DT" && profile.teamId != state.teamId) {
                _uiState.update { it.copy(profile = profile) }
                if (profile.teamId.isNotEmpty()) selectTeam(profile.teamId) else clearTeam()
                return
            }
            // Misma persona: se recalcula como "Actualizar" sin reiniciar nada (se conservan el filtro
            // de fechas, la pestaña, el equipo elegido y los listeners que ya están activos)
            if (refresh) load()
            return
        }
        stop()
        startedKey = key
        _uiState.value = StatsUiState(
            profile = profile,
            personalPlayerId = personalId,
            teamId = if (profile.role == "DT") profile.teamId else "",
            tab = if (personalId.isNotEmpty()) StatsTab.PLAYER else StatsTab.TEAM
        )
        val list = mutableListOf(
            listen("equipos", AcademyRepository.teamsFlow(profile.academyId)) { state, teams ->
                state.copy(teams = teams.sortedBy { it.name.lowercase() })
            }
        )
        if (personalId.isNotEmpty()) {
            // El equipo del jugador sale de su perfil (también si lo trasladaron)
            list += listen("jugador", PlayerRepository.playerFlow(personalId)) { state, player -> state.copy(player = player) }
            // US-005: su historial de asistencia (la regla revisa que sea su apoderado o él mismo)
            list += listen("asistencia", TrainingRepository.playerAttendanceFlow(personalId)) { state, attendance ->
                state.copy(attendance = attendance)
            }
        }
        jobs = list
        if (profile.role == "DT") selectTeam(profile.teamId)
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        rosterJob?.cancel()
        rosterJob = null
        attendanceJob?.cancel()
        attendanceJob = null
        loadJob?.cancel()
        loadJob = null
        startedKey = ""
        _uiState.value = StatsUiState()
    }

    private fun <T> listen(source: String, flow: Flow<Result<T>>, onData: (StatsUiState, T) -> StatsUiState): Job =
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
                afterData()
            }
        }

    // Cuando llegan los equipos (ADM) o el jugador (PAD/JUG) se elige el equipo a calcular
    private fun afterData() {
        val state = _uiState.value
        when {
            state.isPersonal -> state.player?.teamId?.takeIf { it.isNotEmpty() && it != state.teamId }?.let { selectTeam(it) }
            state.isAdmin && state.teamId.isEmpty() ->
                (state.teams.firstOrNull { it.active } ?: state.teams.firstOrNull())?.let { selectTeam(it.id) }
        }
    }

    // ADM: elegir otro equipo. También se usa al empezar.
    fun selectTeam(teamId: String) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (teamId.isEmpty()) return
        if (teamId == state.teamId && (state.loading || state.loaded)) return
        _uiState.update {
            it.copy(teamId = teamId, records = emptyList(), roster = emptyList(), loaded = false,
                attendance = if (state.isPersonal) it.attendance else emptyList())
        }
        // DT y ADM listan el plantel; el apoderado y el jugador no lo necesitan (ni lo pueden leer)
        rosterJob?.cancel()
        attendanceJob?.cancel()
        rosterJob = if (!state.isPersonal) {
            listen("plantel", PlayerRepository.teamPlayersFlow(profile.academyId, teamId)) { s, players -> s.copy(roster = players) }
        } else null
        // US-005: asistencia del equipo (DT y ADM)
        attendanceJob = if (!state.isPersonal) {
            listen("asistencia", TrainingRepository.teamAttendanceFlow(profile.academyId, teamId)) { s, attendance ->
                if (s.teamId == teamId) s.copy(attendance = attendance) else s
            }
        } else null
        load()
    }

    // DT sin equipo asignado: se vacía la pantalla (muestra "No tienes un equipo asignado")
    private fun clearTeam() {
        rosterJob?.cancel()
        rosterJob = null
        attendanceJob?.cancel()
        attendanceJob = null
        loadJob?.cancel()
        loadJob = null
        _uiState.update {
            it.copy(
                teamId = "", records = emptyList(), roster = emptyList(), attendance = emptyList(),
                loading = false, loaded = false,
                loadErrors = it.loadErrors - "partidos" - "plantel" - "asistencia"
            )
        }
    }

    // "Actualizar" (también al elegir equipo): partidos finalizados del equipo + sus eventos y alineación
    fun load() {
        val state = _uiState.value
        val profile = state.profile ?: return
        val teamId = state.teamId.ifEmpty { return }
        loadJob?.cancel()
        _uiState.update { it.copy(loading = true, loadErrors = it.loadErrors - "partidos") }
        loadJob = viewModelScope.launch {
            val result = try {
                val matches = MatchRepository.finishedTeamMatches(profile.academyId, teamId).getOrThrow()
                val records = coroutineScope {
                    matches.map { match ->
                        async {
                            MatchRecord(
                                match = match,
                                events = MatchEventRepository.events(match.id).getOrThrow(),
                                lineup = MatchRepository.lineup(match.id).getOrThrow()
                            )
                        }
                    }.awaitAll()
                }
                Result.success(records)
            } catch (e: CancellationException) {
                throw e   // un cálculo cancelado (otro "Actualizar", salir y entrar) no es un error
            } catch (e: Exception) {
                Result.failure(e)
            }
            // Si este cálculo ya fue reemplazado por otro, no guarda nada (ni números ni errores)
            if (!isActive) return@launch
            _uiState.update {
                if (it.teamId != teamId) it   // mientras tanto se eligió otro equipo
                else result.fold(
                    onSuccess = { records ->
                        it.copy(records = records, loading = false, loaded = true, loadErrors = it.loadErrors - "partidos")
                    },
                    onFailure = { e ->
                        it.copy(
                            loading = false,
                            loaded = true,
                            loadErrors = it.loadErrors + ("partidos" to (e.message ?: "No pudimos calcular las estadísticas."))
                        )
                    }
                )
            }
        }
    }

    fun selectTab(tab: StatsTab) {
        _uiState.update { it.copy(tab = tab) }
    }

    fun selectRange(option: StatsRange) {
        _uiState.update {
            when (option) {
                StatsRange.ALL -> it.copy(rangeOption = option, appliedRange = DateRange.ALL, rangeError = null)
                StatsRange.LAST_MONTH -> it.copy(rangeOption = option, appliedRange = DateRange.lastMonth(), rangeError = null)
                StatsRange.CUSTOM -> it.copy(rangeOption = option, rangeError = null)
            }
        }
    }

    fun onFromChange(text: String) {
        _uiState.update { it.copy(fromText = text.filter(Char::isDigit).take(8), rangeError = null) }
    }

    fun onToChange(text: String) {
        _uiState.update { it.copy(toText = text.filter(Char::isDigit).take(8), rangeError = null) }
    }

    // "Aplicar" el rango personalizado
    fun applyCustomRange() {
        val state = _uiState.value
        validateCustomRange(state.fromText, state.toText)?.let { error ->
            _uiState.update { it.copy(rangeError = error) }
            return
        }
        _uiState.update {
            it.copy(
                appliedRange = DateRange(
                    from = parseRangeDate(state.fromText, endOfDay = false),
                    to = parseRangeDate(state.toText, endOfDay = true)
                ),
                rangeError = null
            )
        }
    }
}
