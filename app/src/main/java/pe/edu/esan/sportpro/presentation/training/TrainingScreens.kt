package pe.edu.esan.sportpro.presentation.training

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.EventNote
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.Attendance
import pe.edu.esan.sportpro.data.model.AttendanceStatus
import pe.edu.esan.sportpro.data.model.EXERCISE_CATEGORIES
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.Training
import pe.edu.esan.sportpro.data.model.TrainingStatus
import pe.edu.esan.sportpro.data.model.attendanceWindowEnd
import pe.edu.esan.sportpro.data.model.durationText
import pe.edu.esan.sportpro.data.model.toDeadlineText
import pe.edu.esan.sportpro.data.model.toMatchDateText
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.totalMinutes
import pe.edu.esan.sportpro.presentation.components.ConfirmDialog
import pe.edu.esan.sportpro.presentation.components.DateVisualTransformation
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.OptionsDialog
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SecondaryButton
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.TimeVisualTransformation
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.presentation.components.rememberNow
import pe.edu.esan.sportpro.ui.theme.BordeSuave
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.CoralTexto
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.Tarjeta
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave
import pe.edu.esan.sportpro.ui.theme.Turquesa

// US-005 · "Entrenamientos": próximas y anteriores. El DT crea sesiones y abre la biblioteca; el ADM filtra por equipo
// (solo lectura); el apoderado y el jugador ven las sesiones de los equipos de sus jugadores.
@Composable
fun TrainingListScreen(
    viewModel: TrainingViewModel,
    onBack: () -> Unit,
    onNewTraining: () -> Unit,
    onOpenTraining: (Training) -> Unit,
    onOpenLibrary: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val now by rememberNow()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Entrenamientos")
        Spacer(Modifier.height(8.dp))
        Subtitle(
            when {
                state.isAdmin -> "Sesiones de todos los equipos. Las prepara el DT de cada equipo."
                state.isFamily -> "Aquí ves cuándo y dónde entrena tu equipo y la asistencia de tus jugadores."
                else -> "Arma tus sesiones con ejercicios de la biblioteca y marca la asistencia con un toque."
            }
        )
        Spacer(Modifier.height(16.dp))
        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)

        if (state.noTeam) {
            InfoBox { Text("No tienes un equipo asignado. Pide ayuda a la administración.", color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            Spacer(Modifier.height(12.dp))
        } else if (state.isCoach) {
            Spacer(Modifier.height(8.dp))
            PrimaryButton("+ Nueva sesión", onNewTraining)
        }
        if (state.canUseLibrary) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Biblioteca de ejercicios", onOpenLibrary)
        }

        // ADM: filtro por equipo
        if (state.isAdmin && state.activeTeams.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            ) {
                SelectablePill("Todos", selected = state.adminTeamFilter.isEmpty()) { viewModel.setAdminTeamFilter("") }
                state.activeTeams.forEach { team ->
                    SelectablePill(team.name, selected = state.adminTeamFilter == team.id) { viewModel.setAdminTeamFilter(team.id) }
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        val upcoming = state.upcoming(now)
        val past = state.past(now)
        if (state.isFamily && state.myPlayersLoaded && state.myPlayers.isEmpty()) {
            Subtitle("Aún no tienes jugadores vinculados en la academia.")
            return@SportProScreen
        }
        if (upcoming.isEmpty() && past.isEmpty()) {
            if (state.loadError == null && state.trainingsByTeam.isEmpty() && !state.noTeam) {
                LoadingBox()
            } else {
                Subtitle(if (state.isCoach) "Aún no hay sesiones. Crea la primera con “+ Nueva sesión”." else "Aún no hay sesiones de entrenamiento.")
            }
            return@SportProScreen
        }
        val showTeam = state.isAdmin || state.trainings.map { it.teamId }.distinct().size > 1
        if (upcoming.isNotEmpty()) {
            SectionLabel("Próximas")
            Spacer(Modifier.height(10.dp))
            upcoming.forEach { training ->
                TrainingCard(training, showTeam) { onOpenTraining(training) }
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
        if (past.isNotEmpty()) {
            SectionLabel("Anteriores y canceladas")
            Spacer(Modifier.height(10.dp))
            past.forEach { training ->
                TrainingCard(training, showTeam) { onOpenTraining(training) }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

// Tarjeta de una sesión: fecha, hora, lugar, duración total y estado
@Composable
private fun TrainingCard(training: Training, showTeam: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (training.isCancelled) 0.6f else 1f)
            .clip(RoundedCornerShape(22.dp))
            .background(Tarjeta)
            .clickable(onClickLabel = "Ver sesión", role = Role.Button, onClick = onClick)
            .padding(16.dp)
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(SuperficieSuave),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Outlined.EventNote, contentDescription = null, tint = Turquesa)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                training.startsAt?.let { "${it.toMatchDateText()} · ${it.toMatchTimeText()}" }.orEmpty(),
                fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal
            )
            if (showTeam) Text(training.teamName, color = TextoSecundario, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(training.place, color = TextoSecundario, fontSize = 14.sp)
            Text("${training.exercises.size} ejercicios · ${durationText(training.totalMinutes)}", color = TextoSecundario, fontSize = 14.sp)
        }
        if (training.isCancelled) {
            Spacer(Modifier.width(8.dp))
            StatusChip(TrainingStatus.label(training.status), CoralSuave, CoralTexto)
        }
    }
}

// US-005 · "Nueva sesión" / "Editar sesión" (DT): fecha, hora, lugar, objetivo y ejercicios ORDENADOS de la biblioteca.
// La duración total se calcula sola.
@Composable
fun TrainingFormScreen(viewModel: TrainingViewModel, onBack: () -> Unit, onSaved: (String) -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val form = state.form
    val errors = state.formErrors
    var picking by remember { mutableStateOf(false) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(if (form.id.isEmpty()) "Nueva sesión" else "Editar sesión")
        Spacer(Modifier.height(8.dp))
        Subtitle(
            if (form.id.isEmpty()) "Tu equipo recibirá un aviso con la fecha, la hora y el lugar."
            else "Si cambias la fecha, la hora o el lugar, avisamos al equipo."
        )
        Spacer(Modifier.height(16.dp))

        SportProCard {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SportProTextField(
                    value = form.date,
                    onValueChange = { viewModel.onFormChange(form.copy(date = it.filter(Char::isDigit).take(8))) },
                    label = "Fecha",
                    placeholder = "DD/MM/AAAA",
                    error = errors.date,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = DateVisualTransformation(),
                    modifier = Modifier.weight(1.3f)
                )
                SportProTextField(
                    value = form.time,
                    onValueChange = { viewModel.onFormChange(form.copy(time = it.filter(Char::isDigit).take(4))) },
                    label = "Hora",
                    placeholder = "HH:MM",
                    error = errors.time,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = TimeVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
            }
            SportProTextField(
                value = form.place,
                onValueChange = { viewModel.onFormChange(form.copy(place = it)) },
                label = "Lugar",
                placeholder = "Cancha 2 de la academia",
                error = errors.place
            )
            SportProTextField(
                value = form.objective,
                onValueChange = { viewModel.onFormChange(form.copy(objective = it)) },
                label = "Objetivo de la sesión",
                placeholder = "Mejorar el pase corto",
                error = errors.objective
            )
        }

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel("Ejercicios")
            Spacer(Modifier.weight(1f))
            Text("Total: ${durationText(totalMinutes(form.exercises))}", fontWeight = FontWeight.Black, fontSize = 15.sp, color = Turquesa)
        }
        Spacer(Modifier.height(10.dp))
        if (form.exercises.isEmpty()) {
            Subtitle("Agrega los ejercicios en el orden en que se harán.")
        } else {
            SportProCard {
                form.exercises.forEachIndexed { index, exercise ->
                    if (index > 0) HorizontalDivider(color = BordeSuave)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}.", fontWeight = FontWeight.Black, color = TextoSecundario, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(exercise.name, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextoPrincipal)
                            Text(durationText(exercise.durationMin), color = TextoSecundario, fontSize = 13.sp)
                        }
                        IconButton(onClick = { viewModel.moveExercise(index, -1) }, enabled = index > 0) {
                            Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Subir ${exercise.name}")
                        }
                        IconButton(onClick = { viewModel.moveExercise(index, 1) }, enabled = index < form.exercises.lastIndex) {
                            Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Bajar ${exercise.name}")
                        }
                        IconButton(onClick = { viewModel.removeExercise(index) }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Quitar ${exercise.name}", tint = ErrorTexto)
                        }
                    }
                }
            }
        }
        errors.exercises?.let {
            Spacer(Modifier.height(8.dp))
            ErrorBox(it)
        }
        Spacer(Modifier.height(12.dp))
        SecondaryButton("+ Agregar ejercicio", onClick = { picking = true })

        Messages(state.errorMessage, null)
        Spacer(Modifier.height(20.dp))
        PrimaryButton(if (form.id.isEmpty()) "Crear sesión" else "Guardar cambios", onClick = { viewModel.saveTraining(onSaved) }, loading = state.saving)
        Spacer(Modifier.height(12.dp))
    }

    if (picking) {
        ExercisePickerDialog(viewModel, onDismiss = { picking = false })
    }
}

// Elegir un ejercicio ACTIVO de la biblioteca (por categoría)
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExercisePickerDialog(viewModel: TrainingViewModel, onDismiss: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    var category by remember { mutableStateOf("") }
    OptionsDialog(title = "Agregar ejercicio", onDismiss = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectablePill("Todos", selected = category.isEmpty()) { category = "" }
                EXERCISE_CATEGORIES.forEach { c -> SelectablePill(c, selected = category == c) { category = c } }
            }
            val options = state.pickableExercises.filter { category.isEmpty() || it.category == category }
            if (options.isEmpty()) {
                Text("No hay ejercicios activos. Créalos en la biblioteca.", color = TextoSecundario, fontSize = 14.sp)
            }
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                options.forEach { exercise ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClickLabel = "Agregar", role = Role.Button) {
                                viewModel.addExercise(exercise)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(exercise.name, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextoPrincipal)
                            Text("${exercise.category} · ${durationText(exercise.durationMin)}", color = TextoSecundario, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

// US-005 · Detalle de la sesión: datos, ejercicios en orden con la duración total y asistencia.
// - DT del equipo: Presente / Tardanza / Ausente / Justificado con un toque (dentro de la ventana); sin conexión
//   queda "Pendiente de sincronizar". Antes del inicio: editar o cancelar.
// - ADM: ve la asistencia de todos (solo lectura).
// - Apoderado / jugador: solo la de SUS jugadores.
@Composable
fun TrainingDetailScreen(viewModel: TrainingViewModel, onBack: () -> Unit, onEdit: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val now by rememberNow()
    val training = state.selected
    var confirmCancel by remember { mutableStateOf(false) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        if (training == null) {
            state.loadError?.let { ErrorBox(it) } ?: LoadingBox()
            return@SportProScreen
        }
        Title("Sesión de entrenamiento")
        Spacer(Modifier.height(8.dp))
        Subtitle(training.teamName)
        Spacer(Modifier.height(16.dp))
        Messages(state.errorMessage, state.infoMessage)
        state.loadError?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBox(it)
        }
        Spacer(Modifier.height(12.dp))

        SportProCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    training.startsAt?.let { "${it.toMatchDateText()} · ${it.toMatchTimeText()}" }.orEmpty(),
                    fontWeight = FontWeight.Black, fontSize = 18.sp, color = TextoPrincipal, modifier = Modifier.weight(1f)
                )
                if (training.isCancelled) StatusChip(TrainingStatus.label(training.status), CoralSuave, CoralTexto)
            }
            Text("Lugar: ${training.place}", color = TextoPrincipal, fontSize = 15.sp)
            Text("Objetivo: ${training.objective}", color = TextoPrincipal, fontSize = 15.sp)
            Text("Duración total: ${durationText(training.totalMinutes)}", fontWeight = FontWeight.Bold, color = Turquesa, fontSize = 15.sp)
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("Ejercicios en orden")
        Spacer(Modifier.height(10.dp))
        SportProCard {
            training.exercises.forEachIndexed { index, exercise ->
                if (index > 0) HorizontalDivider(color = BordeSuave)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}.", fontWeight = FontWeight.Black, color = TextoSecundario, modifier = Modifier.width(28.dp))
                    Text(exercise.name, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = TextoPrincipal, modifier = Modifier.weight(1f))
                    Text(durationText(exercise.durationMin), color = TextoSecundario, fontSize = 14.sp)
                }
            }
        }

        // DT del equipo, antes del inicio: editar o cancelar
        if (state.isCoachOf(training) && training.isOpen(now)) {
            Spacer(Modifier.height(16.dp))
            PrimaryButton("Editar sesión", onEdit)
            Spacer(Modifier.height(10.dp))
            TextLink("Cancelar sesión", color = ErrorTexto) { confirmCancel = true }
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel(if (state.isFamily) "Asistencia de tus jugadores" else "Asistencia")
        Spacer(Modifier.height(10.dp))
        AttendanceSection(state, training, now, onMark = viewModel::mark)
        Spacer(Modifier.height(12.dp))
    }

    if (confirmCancel) {
        ConfirmDialog(
            title = "¿Cancelar la sesión?",
            text = "Avisaremos al equipo. La sesión no se borra y no se puede volver a activar.",
            confirmText = "Cancelar sesión",
            onDismiss = { confirmCancel = false },
            onConfirm = {
                confirmCancel = false
                viewModel.cancelTraining()
            }
        )
    }
}

@Composable
private fun AttendanceSection(state: TrainingUiState, training: Training, now: Long, onMark: (Player, String) -> Unit) {
    val canMark = state.isCoachOf(training) && training.canMarkAttendance(now)
    when {
        training.isCancelled -> {
            Subtitle("La sesión fue cancelada: no tiene asistencia.")
            return
        }
        !training.hasStarted(now) -> Subtitle(
            if (state.isCoachOf(training)) "Podrás marcar la asistencia desde la hora de inicio hasta 48 horas después."
            else "La asistencia se registra el día de la sesión."
        )
        canMark -> {
            training.startsAt?.let {
                Text("Puedes marcar hasta el ${attendanceWindowEnd(it).toDeadlineText()}.", color = TextoSecundario, fontSize = 14.sp)
            }
            if (!state.online) {
                Spacer(Modifier.height(8.dp))
                InfoBox {
                    Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = Turquesa)
                    Text("Sin conexión: la asistencia se guarda en tu teléfono y se envía sola al volver la conexión.",
                        color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        state.isCoachOf(training) -> {
            Subtitle("Ya pasó el plazo para marcar la asistencia (48 horas desde el inicio).")
            Spacer(Modifier.height(10.dp))
        }
    }
    val players = state.playersOf(training)
    if (players.isEmpty()) {
        if (training.hasStarted(now)) Subtitle(if (state.isFamily) "No hay jugadores tuyos en este equipo." else "Aún no hay jugadores en el plantel.")
        return
    }
    if (!training.hasStarted(now)) return
    SportProCard {
        players.forEachIndexed { index, player ->
            if (index > 0) HorizontalDivider(color = BordeSuave)
            AttendanceRow(player, state.attendanceOf(player.id), canMark) { status -> onMark(player, status) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendanceRow(player: Player, attendance: Attendance?, canMark: Boolean, onMark: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(player.shortName, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal, modifier = Modifier.weight(1f))
            if (attendance?.pending == true) StatusChip("Pendiente de sincronizar", CoralSuave, CoralTexto)
        }
        if (canMark) {
            // Un solo toque por estado; el elegido queda resaltado
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AttendanceStatus.ALL.forEach { status ->
                    val selected = attendance?.status == status
                    SelectablePill(
                        AttendanceStatus.label(status),
                        selected = selected,
                        modifier = Modifier.semantics {
                            this.selected = selected
                            contentDescription = "${player.shortName}: ${AttendanceStatus.label(status)}"
                        }
                    ) { onMark(status) }
                }
            }
        } else {
            Text(
                AttendanceStatus.label(attendance?.status.orEmpty()),
                color = if (attendance == null) TextoSecundario else TextoSobreSuave,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
