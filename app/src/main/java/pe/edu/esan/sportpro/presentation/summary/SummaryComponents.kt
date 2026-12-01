package pe.edu.esan.sportpro.presentation.summary

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.SummaryStatus
import pe.edu.esan.sportpro.data.model.withNames
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.Tarjeta
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.Turquesa

// US-015 · Tarjeta "Resumen del partido" (detalle del partido y vista "En vivo"), para todos los miembros de la
// academia cuando hay un resumen PUBLICADO. Los identificadores ("Jugador #7") se cambian por nombres cortos
// ("Mateo R.") solo aquí, al mostrar. 'Desactualizado' se calcula al mostrar con la huella de los eventos.
@Composable
fun PublishedSummaryCard(viewModel: SummaryViewModel) {
    val state by viewModel.uiState.collectAsState()
    val summary = state.published ?: return
    if (state.match?.isFinished != true) return
    Spacer(Modifier.height(16.dp))
    SportProCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Resumen del partido",
                color = TextoPrincipal,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            if (state.eventsLoaded && summary.isOutdated(state.events)) {
                Spacer(Modifier.width(8.dp))
                StatusChip("Desactualizado", CoralSuave, ErrorTexto)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            withNames(summary.approvedText, summary.names),
            color = TextoPrincipal,
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(Modifier.height(10.dp))
        Text(
            if (state.eventsLoaded && summary.isOutdated(state.events))
                "Algún evento cambió después de publicar este resumen. Revisa la cronología."
            else "Resumen hecho con IA y revisado por el DT del equipo.",
            color = TextoSecundario,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

// Etiqueta de estado de una versión del resumen
@Composable
fun SummaryStatusChip(status: String) {
    when (status) {
        SummaryStatus.PUBLISHED -> StatusChip(SummaryStatus.label(status), Turquesa, Tarjeta)
        SummaryStatus.DRAFT -> StatusChip(SummaryStatus.label(status), SuperficieSuave, TextoPrincipal)
        else -> StatusChip(SummaryStatus.label(status), SuperficieSuave, TextoSecundario)
    }
}
