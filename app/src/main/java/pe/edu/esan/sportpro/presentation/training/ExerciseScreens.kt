package pe.edu.esan.sportpro.presentation.training

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.EXERCISE_CATEGORIES
import pe.edu.esan.sportpro.data.model.Exercise
import pe.edu.esan.sportpro.data.model.durationText
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave

// US-005 (RN-006) · Biblioteca de ejercicios de la academia (DT y ADM). Reutilizables en cualquier sesión.
// El ADM edita todos; el DT solo los que él creó. Nunca se borran: se desactivan.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseLibraryScreen(
    viewModel: TrainingViewModel,
    onBack: () -> Unit,
    onNewExercise: () -> Unit,
    onEditExercise: (Exercise) -> Unit
) {
    val state by viewModel.uiState.collectAsState()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Biblioteca de ejercicios")
        Spacer(Modifier.height(8.dp))
        Subtitle("Ejercicios de toda la academia, listos para usar en cualquier sesión.")
        Spacer(Modifier.height(16.dp))
        state.loadErrors["biblioteca"]?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(8.dp))
        PrimaryButton("+ Nuevo ejercicio", onNewExercise)
        Spacer(Modifier.height(16.dp))

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectablePill("Todas", selected = state.categoryFilter.isEmpty()) { viewModel.setCategoryFilter("") }
            EXERCISE_CATEGORIES.forEach { c ->
                SelectablePill(c, selected = state.categoryFilter == c) { viewModel.setCategoryFilter(c) }
            }
        }
        Spacer(Modifier.height(8.dp))
        TextLink(if (state.showInactive) "Ocultar desactivados" else "Ver también los desactivados", onClick = viewModel::toggleShowInactive)
        Spacer(Modifier.height(12.dp))

        val exercises = state.visibleExercises
        if (exercises.isEmpty()) {
            if (state.exercises.isEmpty() && state.loadErrors["biblioteca"] == null) {
                Subtitle("Aún no hay ejercicios. Crea el primero con “+ Nuevo ejercicio”.")
            } else {
                Subtitle("No hay ejercicios en esta categoría.")
            }
            return@SportProScreen
        }
        exercises.forEach { exercise ->
            ExerciseCard(
                exercise = exercise,
                canEdit = exercise.canEdit(state.profile),
                onEdit = { onEditExercise(exercise) },
                onToggleActive = { viewModel.setExerciseActive(exercise, !exercise.active) }
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun ExerciseCard(exercise: Exercise, canEdit: Boolean, onEdit: () -> Unit, onToggleActive: () -> Unit) {
    SportProCard(Modifier.alpha(if (exercise.active) 1f else 0.6f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(exercise.name, fontWeight = FontWeight.Black, fontSize = 17.sp, color = TextoPrincipal, modifier = Modifier.weight(1f))
            StatusChip(exercise.category, SuperficieSuave, TextoSobreSuave)
        }
        Text("Duración estimada: ${durationText(exercise.durationMin)}", fontWeight = FontWeight.Bold, color = TextoPrincipal, fontSize = 14.sp)
        Text("Objetivo: ${exercise.objective}", color = TextoPrincipal, fontSize = 14.sp)
        Text(exercise.description, color = TextoSecundario, fontSize = 14.sp)
        if (exercise.materials.isNotBlank()) Text("Materiales: ${exercise.materials}", color = TextoSecundario, fontSize = 14.sp)
        if (exercise.createdByName.isNotBlank()) Text("Creado por ${exercise.createdByName}", color = TextoSecundario, fontSize = 12.sp)
        if (!exercise.active) Text("Desactivado: no aparece al armar sesiones.", color = TextoSecundario, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (canEdit) {
            Row {
                if (exercise.active) TextLink("Editar", onClick = onEdit)
                TextLink(if (exercise.active) "Desactivar" else "Reactivar", color = if (exercise.active) ErrorTexto else TextoPrincipal, onClick = onToggleActive)
            }
        }
    }
}

// US-005 · "Nuevo ejercicio" / "Editar ejercicio"
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseFormScreen(viewModel: TrainingViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val form = state.exerciseForm
    val errors = state.exerciseErrors

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(if (form.id.isEmpty()) "Nuevo ejercicio" else "Editar ejercicio")
        Spacer(Modifier.height(8.dp))
        Subtitle("Quedará en la biblioteca para que cualquier DT de la academia lo use.")
        Spacer(Modifier.height(16.dp))

        SportProCard {
            SportProTextField(
                value = form.name,
                onValueChange = { viewModel.onExerciseFormChange(form.copy(name = it)) },
                label = "Nombre",
                placeholder = "Rondo 4 contra 2",
                error = errors.name
            )
            SportProTextField(
                value = form.objective,
                onValueChange = { viewModel.onExerciseFormChange(form.copy(objective = it)) },
                label = "Objetivo",
                placeholder = "Mejorar el pase bajo presión",
                error = errors.objective
            )
            SportProTextField(
                value = form.description,
                onValueChange = { viewModel.onExerciseFormChange(form.copy(description = it)) },
                label = "Descripción",
                placeholder = "Cómo se organiza y se hace",
                error = errors.description,
                minLines = 3
            )
            SportProTextField(
                value = form.durationMin,
                onValueChange = { viewModel.onExerciseFormChange(form.copy(durationMin = it.filter(Char::isDigit).take(3))) },
                label = "Duración estimada (minutos)",
                placeholder = "15",
                error = errors.durationMin,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
            Text("Categoría", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextoPrincipal)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EXERCISE_CATEGORIES.forEach { c ->
                    SelectablePill(c, selected = form.category == c) { viewModel.onExerciseFormChange(form.copy(category = c)) }
                }
            }
            SportProTextField(
                value = form.materials,
                onValueChange = { viewModel.onExerciseFormChange(form.copy(materials = it)) },
                label = "Materiales (opcional)",
                placeholder = "Conos, petos y 2 balones",
                error = errors.materials
            )
        }
        Messages(state.errorMessage, null)
        Spacer(Modifier.height(20.dp))
        PrimaryButton(if (form.id.isEmpty()) "Guardar ejercicio" else "Guardar cambios", onClick = { viewModel.saveExercise(onSaved) }, loading = state.saving)
        Spacer(Modifier.height(12.dp))
    }
}
