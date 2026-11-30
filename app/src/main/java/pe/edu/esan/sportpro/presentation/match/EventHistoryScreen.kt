package pe.edu.esan.sportpro.presentation.match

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
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.toShortDateText
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TurquesaOscuro

// US-009 · "Ver historial" de un evento: el registro (versión 1) y cada corrección o anulación, con su autor,
// fecha y hora, qué cambió (antes → después) y el motivo si se anuló.
// PRIVACIDAD: solo el DT del equipo, los operadores y el ADM (las reglas no dejan leerlo a nadie más).
// El texto de la observación no está en el historial: solo se indica "Se cambió la observación".
@Composable
fun EventHistoryScreen(viewModel: LiveMatchViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val event = state.historyEvent

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Historial")
        Spacer(Modifier.height(4.dp))
        if (event == null) {
            Spacer(Modifier.height(16.dp))
            val error = state.loadErrors["eventos"] ?: state.loadErrors["partido"]
            if (error != null) ErrorBox(error) else LoadingBox()
            return@SportProScreen
        }
        Subtitle("${event.typeName} · minuto ${event.minute}'")
        Spacer(Modifier.height(16.dp))

        if (state.match != null && !state.canSeeNotes) {
            InfoBox {
                Text(
                    "El historial solo lo ven el DT del equipo, los operadores y la administración.",
                    color = TextoPrincipal,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            return@SportProScreen
        }

        SectionLabel("Versiones")
        Spacer(Modifier.height(10.dp))
        // Versión 1: el registro original
        SportProCard {
            StatusChip("Registro · versión 1", SuperficieSuave, TurquesaOscuro)
            val whenText = event.createdAt?.let { "${it.toShortDateText()} a las ${it.toMatchTimeText()}" } ?: "Enviando…"
            Text("${event.createdByName.ifBlank { "Alguien del equipo" }} · $whenText", color = TextoSecundario, fontSize = 14.sp)
        }
        Spacer(Modifier.height(10.dp))

        val error = state.loadErrors["historial"]
        when {
            error != null -> ErrorBox(error)
            !state.historyLoaded -> LoadingBox()
            state.history.isEmpty() -> Subtitle("Este evento no tiene correcciones ni anulaciones.")
            else -> state.history.sortedBy { it.version }.forEach { change ->
                EventChangeCard(change)
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
