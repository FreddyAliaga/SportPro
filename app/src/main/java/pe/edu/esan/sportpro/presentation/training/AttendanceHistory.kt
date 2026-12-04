package pe.edu.esan.sportpro.presentation.training

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.Attendance
import pe.edu.esan.sportpro.data.model.AttendanceStatus
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.attendancePercent
import pe.edu.esan.sportpro.data.model.attendancePercentText
import pe.edu.esan.sportpro.data.model.monthlyAttendance
import pe.edu.esan.sportpro.data.model.toMatchDateText
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.toMonthText
import pe.edu.esan.sportpro.data.remote.PlayerRepository
import pe.edu.esan.sportpro.data.remote.TrainingRepository
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.BordeSuave
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.CoralTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave
import pe.edu.esan.sportpro.ui.theme.Turquesa

// US-005 (criterio 4) · Historial de asistencia de UN jugador con su estado y el % de cada mes.
// - Jugador mayor: el suyo. Apoderado: el de sus jugadores. DT y ADM: el de cualquier jugador del equipo.
// - La familia consulta con where playerId == ... (la regla revisa con el jugador real); DT y ADM usan el historial
//   del equipo (límite aceptado: cuenta el equipo ACTUAL del jugador, como las estadísticas).
data class AttendanceHistoryUiState(
    val player: Player? = null,
    val records: List<Attendance> = emptyList(),
    val loaded: Boolean = false,
    val loadError: String? = null
)

class AttendanceHistoryViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(AttendanceHistoryUiState())
    val uiState: StateFlow<AttendanceHistoryUiState> = _uiState.asStateFlow()

    private var playerJob: Job? = null
    private var recordsJob: Job? = null
    private var startedKey = ""
    private var recordsTeamId = ""

    fun start(profile: UserProfile, playerId: String) {
        val key = "${profile.uid}/$playerId"
        if (key == startedKey && playerJob != null) return
        stop()
        startedKey = key
        playerJob = viewModelScope.launch {
            PlayerRepository.playerFlow(playerId).collect { result ->
                result.fold(
                    onSuccess = { player ->
                        _uiState.update { it.copy(player = player) }
                        listenRecords(profile, player)
                    },
                    onFailure = { e -> _uiState.update { it.copy(loadError = e.message, loaded = true) } }
                )
            }
        }
        // La familia no depende del equipo: se escucha de inmediato
        if (profile.role in listOf("PAD", "JUG")) listenRecords(profile, null, playerId)
    }

    private fun listenRecords(profile: UserProfile, player: Player?, familyPlayerId: String = "") {
        val family = profile.role in listOf("PAD", "JUG")
        if (family && recordsJob != null) return
        if (!family) {
            val teamId = player?.teamId.orEmpty()
            if (teamId.isEmpty() || (teamId == recordsTeamId && recordsJob != null)) return
            recordsTeamId = teamId
            recordsJob?.cancel()
        }
        val playerId = player?.id ?: familyPlayerId
        recordsJob = viewModelScope.launch {
            val flow = if (family) TrainingRepository.playerAttendanceFlow(playerId)
            else TrainingRepository.teamAttendanceFlow(profile.academyId, recordsTeamId)
            flow.collect { result ->
                _uiState.update { state ->
                    result.fold(
                        onSuccess = { list -> state.copy(records = list.filter { it.playerId == playerId }, loaded = true, loadError = null) },
                        onFailure = { e -> state.copy(loaded = true, loadError = e.message ?: "No pudimos cargar la asistencia.") }
                    )
                }
            }
        }
    }

    fun stop() {
        playerJob?.cancel()
        playerJob = null
        recordsJob?.cancel()
        recordsJob = null
        startedKey = ""
        recordsTeamId = ""
        _uiState.value = AttendanceHistoryUiState()
    }
}

@Composable
fun AttendanceHistoryScreen(viewModel: AttendanceHistoryViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val name = state.player?.shortName.orEmpty()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(if (name.isEmpty()) "Asistencia" else "Asistencia de $name")
        Spacer(Modifier.height(8.dp))
        Subtitle("Presente y Tardanza cuentan como asistió; Justificado no se cuenta en el porcentaje.")
        Spacer(Modifier.height(16.dp))
        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        if (!state.loaded) {
            if (state.loadError == null) LoadingBox()
            return@SportProScreen
        }
        if (state.records.isEmpty()) {
            Subtitle("Aún no hay asistencia registrada.")
            return@SportProScreen
        }
        SportProCard {
            Text("Total", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextoSecundario)
            Text(
                attendancePercentText(attendancePercent(state.records.map { it.status })),
                fontWeight = FontWeight.Black, fontSize = 30.sp, color = Turquesa
            )
            Text("${state.records.size} sesiones registradas", color = TextoSecundario, fontSize = 14.sp)
        }
        Spacer(Modifier.height(20.dp))
        monthlyAttendance(state.records).forEach { month ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel(month.month.toMonthText())
                Spacer(Modifier.weight(1f))
                Text(attendancePercentText(month.percent), fontWeight = FontWeight.Black, fontSize = 16.sp, color = Turquesa)
            }
            Spacer(Modifier.height(8.dp))
            SportProCard {
                month.records.forEachIndexed { index, record ->
                    if (index > 0) HorizontalDivider(color = BordeSuave)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            record.trainingStartsAt?.let { "${it.toMatchDateText()} · ${it.toMatchTimeText()}" }.orEmpty(),
                            color = TextoPrincipal, fontSize = 14.sp, modifier = Modifier.weight(1f)
                        )
                        val absent = record.status == AttendanceStatus.ABSENT
                        StatusChip(
                            AttendanceStatus.label(record.status),
                            if (absent) CoralSuave else SuperficieSuave,
                            if (absent) CoralTexto else TextoSobreSuave
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
