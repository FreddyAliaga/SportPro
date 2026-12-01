package pe.edu.esan.sportpro.presentation.training

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.Attendance
import pe.edu.esan.sportpro.data.model.EXERCISE_CATEGORIES
import pe.edu.esan.sportpro.data.model.Exercise
import pe.edu.esan.sportpro.data.model.ExerciseForm
import pe.edu.esan.sportpro.data.model.ExerciseFormErrors
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.TRAINING_EXERCISES_MAX
import pe.edu.esan.sportpro.data.model.Team
import pe.edu.esan.sportpro.data.model.Training
import pe.edu.esan.sportpro.data.model.TrainingExercise
import pe.edu.esan.sportpro.data.model.TrainingForm
import pe.edu.esan.sportpro.data.model.TrainingFormErrors
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.categoryOrder
import pe.edu.esan.sportpro.data.model.moved
import pe.edu.esan.sportpro.data.model.recipientsOf
import pe.edu.esan.sportpro.data.model.toForm
import pe.edu.esan.sportpro.data.model.trainingCancelledNotice
import pe.edu.esan.sportpro.data.model.trainingChangedNotice
import pe.edu.esan.sportpro.data.model.trainingNewNotice
import pe.edu.esan.sportpro.data.model.trainingStartsAt
import pe.edu.esan.sportpro.data.model.validateExerciseForm
import pe.edu.esan.sportpro.data.model.validateTrainingForm
import pe.edu.esan.sportpro.data.model.NotificationDraft
import pe.edu.esan.sportpro.data.remote.AcademyRepository
import pe.edu.esan.sportpro.data.remote.ConnectionChecker
import pe.edu.esan.sportpro.data.remote.NotificationRepository
import pe.edu.esan.sportpro.data.remote.PlayerRepository
import pe.edu.esan.sportpro.data.remote.TrainingRepository

// US-005 · Estado de "Entrenamientos" y "Biblioteca de ejercicios".
// - DT: las sesiones de su equipo; crea, edita, cancela y marca asistencia (solo él). Biblioteca: crea y edita las suyas.
// - ADM: todas las sesiones de la academia (solo lectura, con la asistencia completa) y la biblioteca (edita todas).
// - PAD / JUG: las sesiones de los equipos de sus jugadores y SOLO la asistencia de sus jugadores (leída por ID).
data class TrainingUiState(
    val profile: UserProfile? = null,
    val teams: List<Team> = emptyList(),
    val trainingsByTeam: Map<String, List<Training>> = emptyMap(),   // teamId -> sesiones ("*" = toda la academia)
    val myPlayers: List<Player> = emptyList(),                       // PAD/JUG: sus jugadores
    val myPlayersLoaded: Boolean = false,
    val teamPlayers: Map<String, List<Player>> = emptyMap(),         // DT/ADM: plantel por equipo
    val exercises: List<Exercise> = emptyList(),
    val adminTeamFilter: String = "",                                // ADM: "" = todos los equipos
    // Detalle
    val selectedId: String = "",
    val sessionAttendance: List<Attendance> = emptyList(),           // DT/ADM: toda la sesión
    val familyAttendance: Map<String, Attendance?> = emptyMap(),     // PAD/JUG: playerId -> su asistencia
    val online: Boolean = true,
    // Formulario de sesión
    val form: TrainingForm = TrainingForm(),
    val formErrors: TrainingFormErrors = TrainingFormErrors(),
    val previousStart: java.util.Date? = null,                       // fecha antes de editar (para el aviso)
    // Biblioteca
    val exerciseForm: ExerciseForm = ExerciseForm(),
    val exerciseErrors: ExerciseFormErrors = ExerciseFormErrors(),
    val categoryFilter: String = "",                                 // "" = todas
    val showInactive: Boolean = false,
    val saving: Boolean = false,
    val loadErrors: Map<String, String> = emptyMap(),
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val loadError: String? get() = loadErrors.values.firstOrNull()
    val role: String get() = profile?.role.orEmpty()
    val isCoach: Boolean get() = role == "DT"
    val isAdmin: Boolean get() = role == "ADM"
    val isFamily: Boolean get() = role in listOf("PAD", "JUG")
    val canUseLibrary: Boolean get() = isCoach || isAdmin
    val noTeam: Boolean get() = isCoach && profile?.teamId.isNullOrEmpty()

    // Todas las sesiones visibles (sin repetir), filtradas por equipo para el ADM
    val trainings: List<Training>
        get() = trainingsByTeam.values.flatten().distinctBy { it.id }
            .filter { !isAdmin || adminTeamFilter.isEmpty() || it.teamId == adminTeamFilter }

    fun upcoming(now: Long): List<Training> =
        trainings.filter { !it.hasStarted(now) && !it.isCancelled }.sortedBy { it.startsAt?.time ?: Long.MAX_VALUE }

    fun past(now: Long): List<Training> =
        trainings.filter { it.hasStarted(now) || it.isCancelled }.sortedByDescending { it.startsAt?.time ?: 0L }

    val selected: Training? get() = trainings.firstOrNull { it.id == selectedId }
        ?: trainingsByTeam.values.flatten().firstOrNull { it.id == selectedId }

    // DT del equipo de esa sesión (solo él la edita y marca asistencia)
    fun isCoachOf(training: Training?): Boolean =
        training != null && isCoach && profile?.teamId == training.teamId

    // Jugadores de la sesión: DT/ADM el plantel activo del equipo; PAD/JUG sus jugadores de ese equipo
    fun playersOf(training: Training): List<Player> =
        if (isFamily) myPlayers.filter { it.teamId == training.teamId }
        else teamPlayers[training.teamId].orEmpty().filter { it.active }.sortedBy { it.name.lowercase() }

    fun attendanceOf(playerId: String): Attendance? =
        if (isFamily) familyAttendance[playerId] else sessionAttendance.firstOrNull { it.playerId == playerId }

    // Biblioteca: activos (o todos) por categoría y nombre
    val visibleExercises: List<Exercise>
        get() = exercises.filter { (showInactive || it.active) && (categoryFilter.isEmpty() || it.category == categoryFilter) }
            .sortedWith(compareBy<Exercise> { EXERCISE_CATEGORIES.indexOf(it.category) }.thenBy { it.name.lowercase() })

    // Ejercicios que se pueden agregar a una sesión (activos)
    val pickableExercises: List<Exercise>
        get() = exercises.filter { it.active }
            .sortedWith(compareBy<Exercise> { EXERCISE_CATEGORIES.indexOf(it.category) }.thenBy { it.name.lowercase() })

    val activeTeams: List<Team>
        get() = teams.filter { it.active }.sortedWith(compareBy<Team> { categoryOrder(it.category) }.thenBy { it.name.lowercase() })
}

class TrainingViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(TrainingUiState())
    val uiState: StateFlow<TrainingUiState> = _uiState.asStateFlow()

    private var baseJobs: List<Job> = emptyList()
    private val teamJobs = mutableMapOf<String, Job>()          // sesiones por equipo (PAD/JUG)
    private val rosterJobs = mutableMapOf<String, Job>()        // plantel por equipo (DT/ADM)
    private var detailJobs: List<Job> = emptyList()
    private var startedUid = ""

    // ---------------------------------------------------------------- Inicio

    fun start(profile: UserProfile) {
        if (profile.academyId.isEmpty()) return
        if (profile.uid == startedUid && baseJobs.isNotEmpty()) {
            // El ADM trasladó al DT: se vuelve a empezar con su equipo nuevo
            if (profile.role == "DT" && profile.teamId != _uiState.value.profile?.teamId) {
                stop()
            } else {
                _uiState.update { it.copy(profile = profile) }
                return
            }
        }
        stop()
        startedUid = profile.uid
        _uiState.value = TrainingUiState(profile = profile)
        val jobs = mutableListOf<Job>()
        jobs += viewModelScope.launch {
            ConnectionChecker.onlineFlow().collect { online -> _uiState.update { it.copy(online = online) } }
        }
        when (profile.role) {
            "DT" -> if (profile.teamId.isNotEmpty()) {
                jobs += listen("sesiones", TrainingRepository.teamTrainingsFlow(profile.academyId, profile.teamId)) { s, list ->
                    s.copy(trainingsByTeam = mapOf(profile.teamId to list))
                }
                listenRoster(profile.teamId)
            }
            "ADM" -> {
                jobs += listen("equipos", AcademyRepository.teamsFlow(profile.academyId)) { s, teams -> s.copy(teams = teams) }
                jobs += listen("sesiones", TrainingRepository.academyTrainingsFlow(profile.academyId)) { s, list ->
                    s.copy(trainingsByTeam = mapOf("*" to list))
                }
            }
            "PAD", "JUG" -> jobs += viewModelScope.launch {
                // Apoderado: sus hijos. Jugador mayor: su propio perfil, como una lista de uno.
                val flow: Flow<Result<List<Player>>> = when {
                    profile.role == "PAD" -> PlayerRepository.guardianPlayersFlow(profile.uid)
                    profile.playerId.isNotEmpty() -> PlayerRepository.playerFlow(profile.playerId).map { r -> r.map { listOf(it) } }
                    else -> flowOf(Result.success(emptyList()))
                }
                flow.collect { result ->
                    val before = _uiState.value.myPlayers.map { it.id to it.teamId }
                    _uiState.update { s ->
                        s.withResult("jugadores", result) { copy(myPlayers = it.filter { p -> p.active }, myPlayersLoaded = true) }
                    }
                    syncFamilyTeams()
                    // Si ya hay una sesión abierta (por ejemplo, desde un aviso), se escucha la asistencia de sus jugadores
                    val now = _uiState.value
                    if (now.selectedId.isNotEmpty() && now.myPlayers.map { it.id to it.teamId } != before) select(now.selectedId, force = true)
                }
            }
        }
        if (profile.role in listOf("DT", "ADM")) {
            jobs += listen("biblioteca", TrainingRepository.exercisesFlow(profile.academyId)) { s, list -> s.copy(exercises = list) }
        }
        baseJobs = jobs
    }

    fun stop() {
        baseJobs.forEach { it.cancel() }
        baseJobs = emptyList()
        teamJobs.values.forEach { it.cancel() }
        teamJobs.clear()
        rosterJobs.values.forEach { it.cancel() }
        rosterJobs.clear()
        detailJobs.forEach { it.cancel() }
        detailJobs = emptyList()
        startedUid = ""
        _uiState.value = TrainingUiState()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    private fun <T> TrainingUiState.withResult(source: String, result: Result<T>, onData: TrainingUiState.(T) -> TrainingUiState) =
        result.fold(
            onSuccess = { onData(it).copy(loadErrors = loadErrors - source) },
            onFailure = { copy(loadErrors = loadErrors + (source to (it.message ?: "No se pudo cargar la información."))) }
        )

    private fun <T> listen(source: String, flow: Flow<Result<T>>, onData: (TrainingUiState, T) -> TrainingUiState): Job =
        viewModelScope.launch {
            flow.collect { result -> _uiState.update { s -> s.withResult(source, result) { onData(this, it) } } }
        }

    // PAD/JUG: sesiones de cada equipo de sus jugadores
    private fun syncFamilyTeams() {
        val state = _uiState.value
        val academyId = state.profile?.academyId ?: return
        val teamIds = state.myPlayers.map { it.teamId }.filter { it.isNotEmpty() }.toSet()
        (teamJobs.keys - teamIds).forEach { id ->
            teamJobs.remove(id)?.cancel()
            _uiState.update { it.copy(trainingsByTeam = it.trainingsByTeam - id) }
        }
        (teamIds - teamJobs.keys).forEach { teamId ->
            teamJobs[teamId] = listen("sesiones", TrainingRepository.teamTrainingsFlow(academyId, teamId)) { s, list ->
                s.copy(trainingsByTeam = s.trainingsByTeam + (teamId to list))
            }
        }
    }

    // DT/ADM: plantel de un equipo (para la asistencia y los avisos)
    private fun listenRoster(teamId: String) {
        val academyId = _uiState.value.profile?.academyId ?: return
        if (teamId.isEmpty() || teamId in rosterJobs) return
        rosterJobs[teamId] = listen("plantel", PlayerRepository.teamPlayersFlow(academyId, teamId)) { s, players ->
            s.copy(teamPlayers = s.teamPlayers + (teamId to players))
        }
    }

    fun setAdminTeamFilter(teamId: String) {
        _uiState.update { it.copy(adminTeamFilter = teamId) }
    }

    // ---------------------------------------------------------------- Detalle y asistencia

    // force = volver a escuchar (por ejemplo, llegaron los jugadores del apoderado después de abrir el aviso)
    fun select(trainingId: String, force: Boolean = false) {
        val state = _uiState.value
        if (trainingId.isEmpty()) return
        if (!force && trainingId == state.selectedId && detailJobs.isNotEmpty()) return
        detailJobs.forEach { it.cancel() }
        _uiState.update { it.copy(selectedId = trainingId, sessionAttendance = emptyList(), familyAttendance = emptyMap()) }
        val jobs = mutableListOf<Job>()
        if (state.isFamily) {
            // Solo la asistencia de SUS jugadores, leída por ID (nunca la lista completa de la sesión)
            val training = state.selected ?: state.trainingsByTeam.values.flatten().firstOrNull { it.id == trainingId }
            state.myPlayers.filter { training == null || it.teamId == training.teamId }.forEach { player ->
                jobs += listen("asistencia", TrainingRepository.playerSessionAttendanceFlow(trainingId, player.id)) { s, a ->
                    s.copy(familyAttendance = s.familyAttendance + (player.id to a))
                }
            }
        } else {
            jobs += listen("asistencia", TrainingRepository.sessionAttendanceFlow(trainingId)) { s, list ->
                s.copy(sessionAttendance = list)
            }
            // ADM: el plantel del equipo de la sesión
            (state.selected ?: state.trainingsByTeam.values.flatten().firstOrNull { it.id == trainingId })?.let { listenRoster(it.teamId) }
        }
        detailJobs = jobs
    }

    // Un toque: Presente, Tardanza, Ausente o Justificado. Solo el DT del equipo, dentro de la ventana de RN-007 y
    // con la sesión no cancelada. Funciona sin conexión: queda "Pendiente de sincronizar" hasta que llegue.
    fun mark(player: Player, status: String) {
        val state = _uiState.value
        val profile = state.profile ?: return
        val training = state.selected ?: return
        if (!state.isCoachOf(training)) return
        if (!training.canMarkAttendance()) {
            _uiState.update {
                it.copy(errorMessage = "La asistencia se marca desde la hora de inicio hasta 48 horas después.", infoMessage = null)
            }
            return
        }
        TrainingRepository.markAttendance(training, player, status, profile) { message ->
            _uiState.update { it.copy(errorMessage = message, infoMessage = null) }
        }.exceptionOrNull()?.let { e -> _uiState.update { it.copy(errorMessage = e.message, infoMessage = null) } }
    }

    // ---------------------------------------------------------------- Nueva sesión / editar / cancelar (DT)

    fun startNewTraining() {
        _uiState.update { it.copy(form = TrainingForm(), formErrors = TrainingFormErrors(), previousStart = null, errorMessage = null, infoMessage = null) }
    }

    fun startEditTraining() {
        val training = _uiState.value.selected ?: return
        _uiState.update {
            it.copy(form = training.toForm(), formErrors = TrainingFormErrors(), previousStart = training.startsAt,
                errorMessage = null, infoMessage = null)
        }
    }

    fun onFormChange(form: TrainingForm) {
        _uiState.update { it.copy(form = form, formErrors = TrainingFormErrors()) }
    }

    fun addExercise(exercise: Exercise) {
        _uiState.update { state ->
            if (state.form.exercises.size >= TRAINING_EXERCISES_MAX) {
                state.copy(formErrors = state.formErrors.copy(exercises = "Máximo $TRAINING_EXERCISES_MAX ejercicios por sesión."))
            } else {
                state.copy(
                    form = state.form.copy(exercises = state.form.exercises + TrainingExercise(exercise.id, exercise.name, exercise.durationMin)),
                    formErrors = state.formErrors.copy(exercises = null)
                )
            }
        }
    }

    fun moveExercise(index: Int, delta: Int) {
        _uiState.update { it.copy(form = it.form.copy(exercises = it.form.exercises.moved(index, delta))) }
    }

    fun removeExercise(index: Int) {
        _uiState.update { it.copy(form = it.form.copy(exercises = it.form.exercises.filterIndexed { i, _ -> i != index })) }
    }

    // Guarda y avisa al equipo (al jugador mayor o a los apoderados de cada menor). Editar solo avisa si cambió
    // el horario o el lugar. onDone recibe el ID de la sesión.
    fun saveTraining(onDone: (String) -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.saving) return
        val errors = validateTrainingForm(state.form)
        if (errors.hasErrors) {
            _uiState.update { it.copy(formErrors = errors) }
            return
        }
        val form = state.form
        val editing = state.selected?.takeIf { form.id.isNotEmpty() && it.id == form.id }
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
            if (editing == null) {
                val result = TrainingRepository.createTraining(profile, form)
                val training = result.getOrNull()
                val noticeError = training?.let { notifyTeam(it, trainingNewNotice(it)) }
                _uiState.update {
                    it.copy(
                        saving = false,
                        errorMessage = result.exceptionOrNull()?.message ?: noticeError,
                        infoMessage = if (training != null) "¡Listo! Creamos la sesión y avisamos al equipo." else null
                    )
                }
                training?.let { onDone(it.id) }
            } else {
                val newStart = trainingStartsAt(form)
                val scheduleChanged = newStart != editing.startsAt || form.place.trim() != editing.place
                val result = TrainingRepository.updateTraining(editing.id, form)
                val changedAt = result.getOrNull()
                val noticeError = if (changedAt != null && scheduleChanged) {
                    val updated = editing.copy(startsAt = newStart, place = form.place.trim())
                    notifyTeam(updated, trainingChangedNotice(updated, state.previousStart ?: editing.startsAt ?: java.util.Date(), changedAt))
                } else null
                _uiState.update {
                    it.copy(
                        saving = false,
                        errorMessage = result.exceptionOrNull()?.message ?: noticeError,
                        infoMessage = when {
                            changedAt == null -> null
                            scheduleChanged -> "Guardamos los cambios y avisamos al equipo del nuevo horario o lugar."
                            else -> "Guardamos los cambios."
                        }
                    )
                }
                if (changedAt != null) onDone(editing.id)
            }
        }
    }

    fun cancelTraining() {
        val state = _uiState.value
        val training = state.selected ?: return
        if (state.saving) return
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
            val result = TrainingRepository.cancelTraining(training.id)
            val noticeError = if (result.isSuccess) notifyTeam(training, trainingCancelledNotice(training)) else null
            _uiState.update {
                it.copy(
                    saving = false,
                    errorMessage = result.exceptionOrNull()?.message ?: noticeError,
                    infoMessage = if (result.isSuccess) "Cancelamos la sesión y avisamos al equipo." else null
                )
            }
        }
    }

    // Aviso al jugador mayor o a los apoderados de cada menor ACTIVO del equipo (sin asistencia ni nombres).
    // Devuelve el mensaje de error (o null si se avisó a todos).
    private suspend fun notifyTeam(training: Training, draft: NotificationDraft): String? {
        val profile = _uiState.value.profile ?: return null
        val recipients = _uiState.value.teamPlayers[training.teamId].orEmpty().filter { it.active }.flatMap { recipientsOf(it) }
        if (recipients.isEmpty()) return null
        return NotificationRepository.send(profile.academyId, recipients, draft, profile, NotificationRepository.CHUNK_TRAINING)
            .exceptionOrNull()?.let { "La sesión se guardó, pero no pudimos avisar a todas las familias: ${it.message}" }
    }

    // ---------------------------------------------------------------- Biblioteca (DT y ADM)

    fun setCategoryFilter(category: String) {
        _uiState.update { it.copy(categoryFilter = category) }
    }

    fun toggleShowInactive() {
        _uiState.update { it.copy(showInactive = !it.showInactive) }
    }

    fun startNewExercise() {
        _uiState.update { it.copy(exerciseForm = ExerciseForm(), exerciseErrors = ExerciseFormErrors(), errorMessage = null, infoMessage = null) }
    }

    fun startEditExercise(exercise: Exercise) {
        _uiState.update { it.copy(exerciseForm = exercise.toForm(), exerciseErrors = ExerciseFormErrors(), errorMessage = null, infoMessage = null) }
    }

    fun onExerciseFormChange(form: ExerciseForm) {
        _uiState.update { it.copy(exerciseForm = form, exerciseErrors = ExerciseFormErrors()) }
    }

    fun saveExercise(onDone: () -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.saving) return
        val errors = validateExerciseForm(state.exerciseForm)
        if (errors.hasErrors) {
            _uiState.update { it.copy(exerciseErrors = errors) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null, infoMessage = null) }
            val result = TrainingRepository.saveExercise(profile.academyId, state.exerciseForm, profile)
            _uiState.update {
                it.copy(
                    saving = false,
                    errorMessage = result.exceptionOrNull()?.message,
                    infoMessage = if (result.isSuccess) "¡Listo! El ejercicio quedó en la biblioteca." else null
                )
            }
            if (result.isSuccess) onDone()
        }
    }

    fun setExerciseActive(exercise: Exercise, active: Boolean) {
        val profile = _uiState.value.profile ?: return
        viewModelScope.launch {
            val result = TrainingRepository.setExerciseActive(profile.academyId, exercise.id, active)
            _uiState.update {
                it.copy(
                    errorMessage = result.exceptionOrNull()?.message,
                    infoMessage = if (result.isSuccess) {
                        if (active) "Reactivamos \"${exercise.name}\"." else "Desactivamos \"${exercise.name}\". Las sesiones que ya lo tienen no cambian."
                    } else null
                )
            }
        }
    }
}
