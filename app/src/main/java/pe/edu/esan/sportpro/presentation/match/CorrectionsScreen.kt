package pe.edu.esan.sportpro.presentation.match

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.toShortDateText
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal

// US-009 · "Correcciones y anulaciones" (solo el ADM, solo lectura): las de los últimos 30 días en toda la academia,
// de la más nueva a la más antigua, con filtro por equipo. Desde el detalle de un partido se abre con ese partido.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CorrectionsScreen(viewModel: CorrectionsViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Correcciones y anulaciones")
        Spacer(Modifier.height(4.dp))
        Subtitle("Últimos 30 días · solo lectura")
        Spacer(Modifier.height(16.dp))

        if (state.profile != null && !state.isAdmin) {
            InfoBox {
                Text("Esta consulta es solo para la administración de la academia.", color = TextoPrincipal,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
            return@SportProScreen
        }

        // Un partido elegido desde su detalle
        state.matches[state.matchFilter]?.let { match ->
            Subtitle("Partido: ${match.teamName} vs ${match.rival}")
            TextLink("Ver todos los partidos", onClick = viewModel::clearMatchFilter)
            Spacer(Modifier.height(8.dp))
        }
        // Filtro por equipo (si hay más de uno)
        if (state.matchFilter.isEmpty() && state.teams.size > 1) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectablePill("Todos", selected = state.teamFilter.isEmpty()) { viewModel.selectTeam("") }
                state.teams.forEach { team ->
                    SelectablePill(team.teamName, selected = state.teamFilter == team.teamId) { viewModel.selectTeam(team.teamId) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        when {
            !state.loaded -> LoadingBox()
            state.visible.isEmpty() && state.loadErrors["correcciones"] == null ->
                Subtitle("No hay correcciones ni anulaciones en los últimos 30 días.")
            else -> state.visible.forEach { change ->
                val match = state.matches[change.matchId]
                val matchText = match?.let { m ->
                    " · ${m.teamName} vs ${m.rival}" + (m.startsAt?.let { " (${it.toShortDateText()})" } ?: "")
                }.orEmpty()
                EventChangeCard(change, title = "${change.typeName}$matchText")
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
