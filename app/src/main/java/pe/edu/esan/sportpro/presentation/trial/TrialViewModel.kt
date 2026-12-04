package pe.edu.esan.sportpro.presentation.trial

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.Academy
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.ReportContentType
import pe.edu.esan.sportpro.data.model.ReportReason
import pe.edu.esan.sportpro.data.model.TrialFilter
import pe.edu.esan.sportpro.data.model.TrialForm
import pe.edu.esan.sportpro.data.model.TrialFormErrors
import pe.edu.esan.sportpro.data.model.TrialNotice
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.blockedMessage
import pe.edu.esan.sportpro.data.model.filterTrials
import pe.edu.esan.sportpro.data.model.parseRangeDate
import pe.edu.esan.sportpro.data.model.validateTrialForm
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.CommunityRepository
import pe.edu.esan.sportpro.data.remote.ReportTarget
import pe.edu.esan.sportpro.data.remote.TrialNoticeRepository

// Filtros tal como se escriben (las fechas como dígitos DDMMAAAA)
data class TrialFilterForm(
    val category: String = "",
    val position: String = "",
    val from: String = "",
    val to: String = "",
    val location: String = ""
) {
    fun toFilter() = TrialFilter(
        category = category,
        position = position,
        from = parseRangeDate(from, endOfDay = false),
        to = parseRangeDate(to, endOfDay = true),
        location = location
    )
}

data class TrialUiState(
    val profile: UserProfile? = null,
    val academy: Academy? = null,
    val notices: List<TrialNotice> = emptyList(),
    val loaded: Boolean = false,
    val loadError: String? = null,
    val filterForm: TrialFilterForm = TrialFilterForm(),
    val now: Long = System.currentTimeMillis(),
    val block: CommunityBlock? = null,
    val form: TrialForm = TrialForm(),
    val formErrors: TrialFormErrors = TrialFormErrors(),
    val reportNoticeId: String = "",
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    // Avisos vigentes con los filtros aplicados (en el teléfono)
    val visible: List<TrialNotice> get() = filterTrials(notices, filterForm.toFilter(), now)

    val isBlocked: Boolean get() = block?.active == true

    // Publican el ADM o el DT de una academia verificada (y sin bloqueo en la comunidad)
    val isStaff: Boolean get() = profile?.role in listOf("ADM", "DT")
    val canPublish: Boolean get() = isStaff && academy?.verified == true && !isBlocked

    // Por qué no puede publicar (null = sí puede, o no es ADM/DT y no se le muestra el botón)
    val publishBlockedReason: String?
        get() = when {
            !isStaff -> null
            isBlocked -> block?.let { blockedMessage(it.reason) }
            academy == null -> null
            academy.verified != true ->
                "Tu academia aún no está verificada. El equipo de SportPro la verifica para que puedas publicar avisos de pruebas."
            else -> null
        }

    fun notice(id: String): TrialNotice? = notices.firstOrNull { it.id == id }
}

// US-014 · Avisos de pruebas: lista de vigentes con filtros, detalle, nuevo aviso (ADM/DT de academia verificada),
// retirar lo propio y reportar (US-013).
class TrialViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(TrialUiState())
    val uiState: StateFlow<TrialUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var listeningUid = ""

    fun start(profile: UserProfile) {
        if (profile.uid.isEmpty()) return
        if (profile.uid == listeningUid) {
            _uiState.update { it.copy(profile = profile, now = System.currentTimeMillis()) }
            return
        }
        stop()
        listeningUid = profile.uid
        _uiState.value = TrialUiState(profile = profile)
        val list = mutableListOf(
            viewModelScope.launch {
                TrialNoticeRepository.activeNoticesFlow().collect { result ->
                    _uiState.update { state ->
                        result.fold(
                            onSuccess = { state.copy(notices = it, loaded = true, loadError = null, now = System.currentTimeMillis()) },
                            onFailure = { state.copy(loaded = true, loadError = it.message) }
                        )
                    }
                }
            },
            viewModelScope.launch {
                CommunityRepository.myBlockFlow(profile.uid).collect { result ->
                    result.onSuccess { block -> _uiState.update { it.copy(block = block) } }
                }
            }
        )
        // Solo el ADM y el DT necesitan saber si su academia está verificada (y su correo institucional)
        if (profile.role in listOf("ADM", "DT")) {
            list += viewModelScope.launch {
                AcademyRepository.academyFlow(profile.academyId).collect { result ->
                    result.onSuccess { academy -> _uiState.update { it.copy(academy = academy) } }
                }
            }
        }
        jobs = list
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        listeningUid = ""
        _uiState.value = TrialUiState()
    }

    fun clearMessages() = _uiState.update { it.copy(errorMessage = null, infoMessage = null) }

    // ---------------------------------------------------------------- Filtros

    fun onFilterChange(form: TrialFilterForm) =
        _uiState.update { it.copy(filterForm = form, now = System.currentTimeMillis()) }

    fun clearFilters() = _uiState.update { it.copy(filterForm = TrialFilterForm()) }

    // ---------------------------------------------------------------- Nuevo aviso

    fun startNew() = _uiState.update { it.copy(form = TrialForm(), formErrors = TrialFormErrors(), errorMessage = null, infoMessage = null) }

    fun onFormChange(form: TrialForm) = _uiState.update { it.copy(form = form, formErrors = TrialFormErrors()) }

    fun publish(onSaved: () -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        val academy = state.academy
        if (!state.canPublish || academy == null) {
            _uiState.update { it.copy(errorMessage = state.publishBlockedReason ?: "Solo el ADM o el DT de una academia verificada publican avisos.") }
            return
        }
        val errors = validateTrialForm(state.form)
        if (errors.hasErrors) {
            _uiState.update { it.copy(formErrors = errors) }
            return
        }
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            TrialNoticeRepository.publish(state.form, academy, profile).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSaving = false, infoMessage = "¡Listo! Tu aviso de prueba ya está publicado.") }
                    onSaved()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    fun retire(notice: TrialNotice, onDone: () -> Unit) {
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            TrialNoticeRepository.retire(notice.id).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSaving = false, infoMessage = "Retiramos tu aviso.") }
                    onDone()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    // ---------------------------------------------------------------- Reportar (US-013)

    fun askReport(notice: TrialNotice) = _uiState.update { it.copy(reportNoticeId = notice.id) }

    fun dismissReport() = _uiState.update { it.copy(reportNoticeId = "") }

    fun report(reason: ReportReason) {
        val state = _uiState.value
        val profile = state.profile ?: return
        val noticeId = state.reportNoticeId.ifEmpty { return }
        _uiState.update { it.copy(reportNoticeId = "", isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            CommunityRepository.report(ReportTarget(ReportContentType.TRIAL, noticeId = noticeId), reason, profile.uid).fold(
                onSuccess = { _uiState.update { it.copy(isSaving = false, infoMessage = "Gracias por avisarnos. Revisaremos este contenido.") } },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }
}
