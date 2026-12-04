package pe.edu.esan.sportpro.presentation.moderation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.ModerationAction
import pe.edu.esan.sportpro.data.model.ModerationLog
import pe.edu.esan.sportpro.data.model.ModerationOptions
import pe.edu.esan.sportpro.data.model.ReportCase
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.moderationOptions
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.ModerationRepository
import pe.edu.esan.sportpro.data.remote.ReportedContent

data class ModerationUiState(
    val profile: UserProfile? = null,
    val cases: List<ReportCase> = emptyList(),
    val loaded: Boolean = false,
    val loadError: String? = null,
    val blocks: List<CommunityBlock> = emptyList(),
    val names: Map<String, String> = emptyMap(),     // uid -> nombre (usuarios de la academia)
    // Caso abierto
    val selectedCaseId: String = "",
    val content: ReportedContent? = null,
    val contentError: String? = null,
    val logs: List<ModerationLog> = emptyList(),
    val blockReason: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val selectedCase: ReportCase? get() = cases.firstOrNull { it.id == selectedCaseId }

    fun isBlocked(uid: String): Boolean = blocks.any { it.uid == uid && it.active }

    // Qué botones se muestran en el caso abierto (las mismas condiciones que la regla)
    val options: ModerationOptions?
        get() {
            val case = selectedCase ?: return null
            val content = content ?: return null
            return moderationOptions(content.status, case.authorUid, profile?.uid.orEmpty(), isBlocked(case.authorUid))
        }
}

// US-013 · "Reportes" del ADM: bandeja de casos de su academia, acciones (restaurar, mantener oculto, eliminar,
// bloquear al autor) con registro, y la lista de bloqueados con "Quitar bloqueo". Sin IA (RN-020).
class ModerationViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(ModerationUiState())
    val uiState: StateFlow<ModerationUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var logsJob: Job? = null
    private var listeningUid = ""

    fun start(profile: UserProfile) {
        if (profile.uid.isEmpty() || profile.role != "ADM") return
        if (profile.uid == listeningUid) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        listeningUid = profile.uid
        _uiState.value = ModerationUiState(profile = profile)
        jobs = listOf(
            viewModelScope.launch {
                ModerationRepository.casesFlow(profile.academyId).collect { result ->
                    _uiState.update { state ->
                        result.fold(
                            onSuccess = { state.copy(cases = it, loaded = true, loadError = null) },
                            onFailure = { state.copy(loaded = true, loadError = it.message) }
                        )
                    }
                }
            },
            viewModelScope.launch {
                ModerationRepository.activeBlocksFlow(profile.academyId).collect { result ->
                    result.onSuccess { blocks -> _uiState.update { it.copy(blocks = blocks) } }
                }
            },
            viewModelScope.launch {
                AcademyRepository.membersFlow(profile.academyId).collect { result ->
                    result.onSuccess { users -> _uiState.update { it.copy(names = users.associate { u -> u.uid to u.name }) } }
                }
            }
        )
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        logsJob?.cancel()
        logsJob = null
        listeningUid = ""
        _uiState.value = ModerationUiState()
    }

    fun clearMessages() = _uiState.update { it.copy(errorMessage = null, infoMessage = null) }

    // ---------------------------------------------------------------- Caso

    fun openCase(caseId: String) {
        logsJob?.cancel()
        _uiState.update { it.copy(selectedCaseId = caseId, content = null, contentError = null, logs = emptyList(), blockReason = "") }
        reloadContent()
        logsJob = viewModelScope.launch {
            ModerationRepository.caseActionsFlow(caseId).collect { result ->
                result.onSuccess { logs -> _uiState.update { it.copy(logs = logs) } }
            }
        }
    }

    // El contenido y los motivos se leen una vez al abrir el caso (y otra vez después de cada acción)
    private fun reloadContent() {
        val case = _uiState.value.selectedCase ?: return
        viewModelScope.launch {
            ModerationRepository.reportedContent(case).fold(
                onSuccess = { content -> _uiState.update { it.copy(content = content, contentError = null) } },
                onFailure = { e -> _uiState.update { it.copy(contentError = e.message) } }
            )
        }
    }

    fun onBlockReason(text: String) = _uiState.update { it.copy(blockReason = text) }

    fun act(action: String) {
        val state = _uiState.value
        val profile = state.profile ?: return
        val case = state.selectedCase ?: return
        _uiState.update { it.copy(isSaving = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            ModerationRepository.act(case, action, state.blockReason, profile).fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(isSaving = false, blockReason = "",
                            infoMessage = "¡Listo! ${ModerationAction.labelOf(action)}. La acción quedó registrada.")
                    }
                    reloadContent()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    // ---------------------------------------------------------------- Bloqueados

    fun unblock(block: CommunityBlock) {
        val profile = _uiState.value.profile ?: return
        _uiState.update { it.copy(isSaving = true, errorMessage = null, infoMessage = null) }
        viewModelScope.launch {
            ModerationRepository.unblock(block.uid, block.academyId, profile).fold(
                onSuccess = { _uiState.update { it.copy(isSaving = false, infoMessage = "¡Listo! Quitamos el bloqueo. Quedó registrado.") } },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }
}
