package pe.edu.esan.sportpro.presentation.announcement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.Announcement
import pe.edu.esan.sportpro.data.model.AnnouncementForm
import pe.edu.esan.sportpro.data.model.AnnouncementFormErrors
import pe.edu.esan.sportpro.data.model.AnnouncementScope
import pe.edu.esan.sportpro.data.model.NoticeRecipient
import pe.edu.esan.sportpro.data.model.StaffMember
import pe.edu.esan.sportpro.data.model.Team
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.announcementRecipients
import pe.edu.esan.sportpro.data.model.categoryOrder
import pe.edu.esan.sportpro.data.model.teamsInScope
import pe.edu.esan.sportpro.data.model.validateAnnouncementForm
import pe.edu.esan.sportpro.data.model.AccountStatus
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.AnnouncementRepository
import pe.edu.esan.sportpro.data.remote.PlayerRepository

// US-012 · "Anuncios": lista (los que me llegaron o publiqué; el ADM ve todos los de la academia), detalle y
// "Nuevo anuncio" (DT a su equipo o a toda la academia; ADM a un equipo, una categoría o toda la academia).
data class AnnouncementUiState(
    val profile: UserProfile? = null,
    val announcements: List<Announcement> = emptyList(),
    val loaded: Boolean = false,
    val teams: List<Team> = emptyList(),
    val selectedId: String = "",
    val single: Announcement? = null,          // el anuncio abierto desde un aviso (por si la lista aún no llega)
    val form: AnnouncementForm = AnnouncementForm(),
    val formErrors: AnnouncementFormErrors = AnnouncementFormErrors(),
    val publishing: Boolean = false,
    val loadErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()
    val canPublish: Boolean get() = profile?.role in listOf("DT", "ADM")
    val scopes: List<String> get() = AnnouncementScope.allowedFor(profile?.role.orEmpty())

    val sorted: List<Announcement>
        get() = announcements.sortedByDescending { it.createdAt?.time ?: Long.MAX_VALUE }

    val selected: Announcement? get() = announcements.firstOrNull { it.id == selectedId } ?: single?.takeIf { it.id == selectedId }

    val activeTeams: List<Team>
        get() = teams.filter { it.active }.sortedWith(compareBy<Team> { categoryOrder(it.category) }.thenBy { it.name.lowercase() })

    // Categorías que tienen al menos un equipo activo
    val categories: List<String> get() = activeTeams.map { it.category }.distinct()
}

class AnnouncementViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(AnnouncementUiState())
    val uiState: StateFlow<AnnouncementUiState> = _uiState.asStateFlow()

    private var jobs: List<Job> = emptyList()
    private var singleJob: Job? = null
    private var startedUid = ""

    fun start(profile: UserProfile) {
        if (profile.academyId.isEmpty()) return
        if (profile.uid == startedUid && jobs.isNotEmpty()) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        startedUid = profile.uid
        _uiState.value = AnnouncementUiState(profile = profile)
        val list = mutableListOf<Job>()
        list += viewModelScope.launch {
            val flow = if (profile.role == "ADM") AnnouncementRepository.academyAnnouncementsFlow(profile.academyId)
            else AnnouncementRepository.myAnnouncementsFlow(profile.uid)
            flow.collect { result ->
                _uiState.update { s ->
                    result.fold(
                        onSuccess = { s.copy(announcements = it, loaded = true, loadErrors = s.loadErrors - "anuncios") },
                        onFailure = { s.copy(loaded = true, loadErrors = s.loadErrors + ("anuncios" to (it.message ?: "No pudimos cargar los anuncios."))) }
                    )
                }
            }
        }
        if (profile.role in listOf("DT", "ADM")) {
            list += viewModelScope.launch {
                AcademyRepository.teamsFlow(profile.academyId).collect { result ->
                    result.onSuccess { teams -> _uiState.update { it.copy(teams = teams) } }
                }
            }
        }
        jobs = list
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        singleJob?.cancel()
        singleJob = null
        startedUid = ""
        _uiState.value = AnnouncementUiState()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // Abrir un anuncio (desde la lista o desde un aviso de la bandeja)
    fun select(announcementId: String) {
        if (announcementId.isEmpty()) return
        _uiState.update { it.copy(selectedId = announcementId) }
        singleJob?.cancel()
        singleJob = viewModelScope.launch {
            AnnouncementRepository.announcementFlow(announcementId).collect { result ->
                _uiState.update { s ->
                    result.fold(
                        onSuccess = { s.copy(single = it, loadErrors = s.loadErrors - "anuncio") },
                        onFailure = { s.copy(loadErrors = s.loadErrors + ("anuncio" to (it.message ?: "No pudimos abrir el anuncio."))) }
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------- Nuevo anuncio (DT o ADM)

    fun startNew() {
        val profile = _uiState.value.profile ?: return
        _uiState.update {
            it.copy(
                form = AnnouncementForm(
                    scope = AnnouncementScope.TEAM,
                    teamId = if (profile.role == "DT") profile.teamId else ""
                ),
                formErrors = AnnouncementFormErrors(),
                errorMessage = null,
                infoMessage = null
            )
        }
    }

    fun onFormChange(form: AnnouncementForm) {
        val profile = _uiState.value.profile
        // El DT solo publica a SU equipo (o a toda la academia)
        val fixed = if (profile?.role == "DT") form.copy(teamId = profile.teamId, category = "") else form
        _uiState.update { it.copy(form = fixed, formErrors = AnnouncementFormErrors()) }
    }

    // Publica y escribe un aviso por destinatario (sin datos sensibles: "Nuevo anuncio de <equipo>" + el título).
    // Publicar exige conexión. onDone recibe el ID del anuncio.
    fun publish(onDone: (String) -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.publishing) return
        val form = state.form
        val errors = validateAnnouncementForm(form, profile.role)
        if (errors.hasErrors) {
            _uiState.update { it.copy(formErrors = errors) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(publishing = true, errorMessage = null, infoMessage = null) }
            val team = state.teams.firstOrNull { it.id == form.teamId }
            val result = try {
                val recipients = recipientsFor(profile, form, state.teams)
                AnnouncementRepository.publish(profile, form, team, recipients)
            } catch (e: Exception) {
                Result.failure(Exception(e.message ?: "No pudimos preparar la lista de destinatarios."))
            }
            val published = result.getOrNull()
            _uiState.update {
                it.copy(
                    publishing = false,
                    errorMessage = result.exceptionOrNull()?.message
                        ?: published?.noticeError?.let { e -> "El anuncio se publicó, pero no pudimos avisar a todos: $e" },
                    infoMessage = if (published != null) "¡Listo! Publicamos el anuncio para ${published.announcement.audienceText}." else null
                )
            }
            published?.let { onDone(it.announcement.id) }
        }
    }

    // Destinatarios reales (US-012, criterio 2):
    // - Equipo / categoría: jugadores activos de esos equipos (mayores con cuenta y apoderados de los menores),
    //   el DT de cada equipo y el ADM. El ADM los saca de los perfiles de la academia; el DT, del directorio
    //   (members): ADM. (Límite: si un equipo tuviera otro DT, el DT que publica no lo ve; el ADM sí.)
    // - Toda la academia: todos los miembros activos del directorio (límite: solo quienes ya iniciaron sesión
    //   con la app actual aparecen en el directorio).
    private suspend fun recipientsFor(profile: UserProfile, form: AnnouncementForm, teams: List<Team>): List<NoticeRecipient> {
        val members = AcademyRepository.directoryFlow(profile.academyId).first().getOrThrow()
        if (form.scope == AnnouncementScope.ACADEMY) {
            return announcementRecipients(form.scope, emptySet(), emptyList(), emptyList(), members, profile.uid)
        }
        val scopeTeams = teamsInScope(form.scope, form.teamId, form.category, teams)
        if (scopeTeams.isEmpty()) throw IllegalStateException("No hay equipos activos en ese alcance.")
        val players = scopeTeams.flatMap { team ->
            PlayerRepository.teamPlayersFlow(profile.academyId, team.id).first().getOrThrow()
        }
        val staff = if (profile.role == "ADM") {
            AcademyRepository.membersFlow(profile.academyId).first().getOrThrow()
                .filter { it.role in listOf("DT", "ADM") }
                .map { StaffMember(it.uid, it.role, it.teamId, it.status == AccountStatus.ACTIVE) }
        } else {
            members.filter { it.role == "ADM" }.map { StaffMember(it.uid, it.role, "", it.isActive) }
        }
        return announcementRecipients(form.scope, scopeTeams.map { it.id }.toSet(), players, staff, members, profile.uid)
    }
}
