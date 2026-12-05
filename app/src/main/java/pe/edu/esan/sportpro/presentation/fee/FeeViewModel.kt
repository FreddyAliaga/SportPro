package pe.edu.esan.sportpro.presentation.fee

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.FEE_METHODS
import pe.edu.esan.sportpro.data.model.Fee
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.Team
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.ZONA_LIMA
import pe.edu.esan.sportpro.data.model.categoryOrder
import pe.edu.esan.sportpro.data.model.feesCreatedText
import pe.edu.esan.sportpro.data.model.parseFeeAmount
import pe.edu.esan.sportpro.data.model.parseFeeDay
import pe.edu.esan.sportpro.data.model.periodOf
import pe.edu.esan.sportpro.data.model.playersToGenerate
import pe.edu.esan.sportpro.data.model.selectableFeeMonths
import pe.edu.esan.sportpro.data.model.validateFeeAmount
import pe.edu.esan.sportpro.data.model.validateFeeDueDate
import pe.edu.esan.sportpro.data.model.validateFeePaidDate
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.FeeRepository
import pe.edu.esan.sportpro.data.remote.PlayerRepository
import java.time.YearMonth

// US-004 · "Mensualidades" (registro SIMULADO, sin pagos reales):
// - ADM: elige equipo y mes, "Generar mensualidades" (monto y vencimiento) y "Marcar como pagada" (fecha y medio).
// - PAD: las de sus jugadores (una consulta por jugador). JUG mayor: las suyas (UserProfile.playerId).
// - El DT no tiene esta sección (y las reglas no le dejan leerlas).
data class FeeUiState(
    val profile: UserProfile? = null,
    // ADM
    val teams: List<Team> = emptyList(),
    val selectedTeamId: String = "",
    val months: List<YearMonth> = selectableFeeMonths(),
    val selectedMonth: YearMonth = YearMonth.now(ZONA_LIMA),
    val monthFees: List<Fee> = emptyList(),
    val teamPlayers: List<Player> = emptyList(),
    val teamPlayersLoaded: Boolean = false,   // ya llegó la primera lista de jugadores del equipo elegido
    // PAD y JUG: mensualidades por jugador (playerId -> lista) y nombres de sus jugadores
    val familyPlayers: List<Player> = emptyList(),
    val familyFees: Map<String, List<Fee>> = emptyMap(),
    // Formularios
    val generateAmount: String = "",
    val generateDueDate: String = "",       // dígitos DDMMAAAA
    val generateErrors: Pair<String?, String?> = null to null,
    val paidDate: String = "",              // dígitos DDMMAAAA
    val paidMethod: String = FEE_METHODS.keys.first(),
    val paidError: String? = null,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val loadErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val isAdm: Boolean get() = profile?.role == "ADM"
    val loadError: String? get() = loadErrors.values.firstOrNull()

    val activeTeams: List<Team>
        get() = teams.filter { it.active }.sortedWith(compareBy<Team> { categoryOrder(it.category) }.thenBy { it.name.lowercase() })

    // Mensualidades del equipo elegido en el mes (por nombre)
    val teamFees: List<Fee>
        get() = monthFees.filter { it.teamId == selectedTeamId }.sortedBy { it.playerName.lowercase() }

    // Cuántas faltan por generar (jugadores activos sin mensualidad ese mes en la academia)
    val missingCount: Int
        get() = playersToGenerate(teamPlayers, selectedTeamId, periodOf(selectedMonth), monthFees.map { it.id }.toSet()).size

    // PAD / JUG: todas, de la más reciente a la más antigua
    val familyList: List<Fee>
        get() = familyFees.values.flatten().sortedWith(compareByDescending<Fee> { it.period }.thenBy { it.playerName.lowercase() })
}

class FeeViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(FeeUiState())
    val uiState: StateFlow<FeeUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var monthJob: Job? = null
    private var playersJob: Job? = null
    private var familyFeeJobs: Map<String, Job> = emptyMap()
    private var startedUid = ""

    fun start(profile: UserProfile) {
        if (profile.academyId.isEmpty()) return
        if (profile.uid == startedUid) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        startedUid = profile.uid
        _uiState.value = FeeUiState(profile = profile)
        when (profile.role) {
            "ADM" -> {
                jobs = listOf(
                    viewModelScope.launch {
                        AcademyRepository.teamsFlow(profile.academyId).collect { result ->
                            result.fold(
                                onSuccess = { teams ->
                                    _uiState.update { it.copy(teams = teams, loadErrors = it.loadErrors - "equipos") }
                                    // Primer equipo activo por defecto
                                    val state = _uiState.value
                                    if (state.selectedTeamId.isEmpty() || state.activeTeams.none { it.id == state.selectedTeamId }) {
                                        state.activeTeams.firstOrNull()?.let { selectTeam(it.id) }
                                            ?: _uiState.update { it.copy(loaded = true) }
                                    }
                                },
                                onFailure = { e -> setLoadError("equipos", e, "No pudimos cargar los equipos.") }
                            )
                        }
                    }
                )
                listenMonth()
            }
            "PAD" -> jobs = listOf(
                viewModelScope.launch {
                    PlayerRepository.guardianPlayersFlow(profile.uid).collect { result ->
                        result.fold(
                            onSuccess = { players -> listenFamily(players) },
                            onFailure = { e -> setLoadError("jugadores", e, "No pudimos cargar a tus jugadores.") }
                        )
                    }
                }
            )
            "JUG" -> {
                // Jugador mayor: solo sus propias mensualidades
                if (profile.playerId.isEmpty()) {
                    _uiState.update { it.copy(loaded = true) }
                } else {
                    listenFamily(listOf(Player(id = profile.playerId, name = profile.name)))
                }
            }
            else -> _uiState.update { it.copy(loaded = true) }   // el DT no tiene acceso
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        monthJob?.cancel()
        monthJob = null
        playersJob?.cancel()
        playersJob = null
        familyFeeJobs.values.forEach { it.cancel() }
        familyFeeJobs = emptyMap()
        startedUid = ""
        _uiState.value = FeeUiState()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private fun setLoadError(key: String, e: Throwable, fallback: String) {
        _uiState.update { it.copy(loaded = true, loadErrors = it.loadErrors + (key to (e.message ?: fallback))) }
    }

    // ---------------------------------------------------------------- ADM

    fun selectTeam(teamId: String) {
        val profile = _uiState.value.profile ?: return
        _uiState.update {
            it.copy(selectedTeamId = teamId, teamPlayers = emptyList(), teamPlayersLoaded = false, errorMessage = null, infoMessage = null)
        }
        playersJob?.cancel()
        playersJob = viewModelScope.launch {
            PlayerRepository.teamPlayersFlow(profile.academyId, teamId).collect { result ->
                result.fold(
                    onSuccess = { players ->
                        _uiState.update { it.copy(teamPlayers = players, teamPlayersLoaded = true, loadErrors = it.loadErrors - "jugadores") }
                    },
                    onFailure = { e -> setLoadError("jugadores", e, "No pudimos cargar a los jugadores.") }
                )
            }
        }
    }

    fun selectMonth(month: YearMonth) {
        if (month == _uiState.value.selectedMonth) return
        _uiState.update { it.copy(selectedMonth = month, monthFees = emptyList(), errorMessage = null, infoMessage = null) }
        listenMonth()
    }

    // Mensualidades de la academia en el mes elegido (siempre filtrando por academyId)
    private fun listenMonth() {
        val profile = _uiState.value.profile ?: return
        monthJob?.cancel()
        monthJob = viewModelScope.launch {
            FeeRepository.academyMonthFeesFlow(profile.academyId, periodOf(_uiState.value.selectedMonth)).collect { result ->
                result.fold(
                    onSuccess = { fees -> _uiState.update { it.copy(monthFees = fees, loaded = true, loadErrors = it.loadErrors - "mensualidades") } },
                    onFailure = { e -> setLoadError("mensualidades", e, "No pudimos cargar las mensualidades.") }
                )
            }
        }
    }

    fun startGenerate() {
        _uiState.update { it.copy(generateAmount = "", generateDueDate = "", generateErrors = null to null, errorMessage = null, infoMessage = null) }
    }

    fun onGenerateChange(amount: String, dueDate: String) {
        _uiState.update { it.copy(generateAmount = amount, generateDueDate = dueDate, generateErrors = null to null) }
    }

    // "Generar mensualidades": al terminar (bien o con error) llama a onDone para cerrar el diálogo;
    // el resultado se muestra en la pantalla
    fun generate(onDone: () -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.saving) return
        val amountError = validateFeeAmount(state.generateAmount)
        val dueError = validateFeeDueDate(state.generateDueDate, state.selectedMonth)
        if (amountError != null || dueError != null) {
            _uiState.update { it.copy(generateErrors = amountError to dueError) }
            return
        }
        val amount = parseFeeAmount(state.generateAmount) ?: return
        val dueDay = parseFeeDay(state.generateDueDate) ?: return
        _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            val result = FeeRepository.generate(profile, state.selectedTeamId, state.selectedMonth, state.teamPlayers, amount, dueDay)
            _uiState.update { s ->
                result.fold(
                    onSuccess = { created ->
                        s.copy(
                            saving = false,
                            infoMessage = if (created == 0) "Todos los jugadores activos ya tienen su mensualidad de este mes."
                            else feesCreatedText(created)
                        )
                    },
                    // Los lotes anteriores al error ya quedaron guardados: volver a generar solo crea las que faltan
                    onFailure = {
                        s.copy(
                            saving = false,
                            errorMessage = "${it.message ?: "No se pudieron generar las mensualidades."} " +
                                "Si algunas ya se crearon, vuelve a tocar Generar: solo se crean las que faltan."
                        )
                    }
                )
            }
            onDone()
        }
    }

    fun startMarkPaid() {
        _uiState.update { it.copy(paidDate = "", paidMethod = FEE_METHODS.keys.first(), paidError = null, errorMessage = null, infoMessage = null) }
    }

    fun onPaidChange(date: String, method: String) {
        _uiState.update { it.copy(paidDate = date, paidMethod = method, paidError = null) }
    }

    fun markPaid(fee: Fee, onDone: () -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.saving) return
        val error = validateFeePaidDate(state.paidDate)
        if (error != null) {
            _uiState.update { it.copy(paidError = error) }
            return
        }
        val day = parseFeeDay(state.paidDate) ?: return
        _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            val result = FeeRepository.markPaid(fee.id, day, state.paidMethod, profile)
            _uiState.update { s ->
                result.fold(
                    onSuccess = { s.copy(saving = false, infoMessage = "Mensualidad de ${fee.playerName} marcada como pagada.") },
                    onFailure = { s.copy(saving = false, errorMessage = it.message) }
                )
            }
            onDone()
        }
    }

    // ---------------------------------------------------------------- PAD y JUG

    // Una consulta por jugador (where playerId == X): la regla revisa al jugador real
    private fun listenFamily(players: List<Player>) {
        val ids = players.map { it.id }.toSet()
        val removed = familyFeeJobs.keys - ids   // jugadores que ya no están en la lista
        familyFeeJobs.filterKeys { it !in ids }.values.forEach { it.cancel() }
        val kept = familyFeeJobs.filterKeys { it in ids }
        val newJobs = players.filter { it.id !in kept }.associate { player ->
            player.id to viewModelScope.launch {
                FeeRepository.playerFeesFlow(player.id).collect { result ->
                    result.fold(
                        onSuccess = { fees ->
                            _uiState.update {
                                it.copy(familyFees = it.familyFees + (player.id to fees), loaded = true, loadErrors = it.loadErrors - player.id)
                            }
                        },
                        onFailure = { e -> setLoadError(player.id, e, "No pudimos cargar las mensualidades.") }
                    )
                }
            }
        }
        familyFeeJobs = kept + newJobs
        _uiState.update { s ->
            s.copy(
                familyPlayers = players,
                familyFees = s.familyFees.filterKeys { it in ids },
                // El error de carga de un jugador que ya no está en la lista también se quita
                loadErrors = s.loadErrors - removed,
                loaded = s.loaded || players.isEmpty()
            )
        }
    }
}
