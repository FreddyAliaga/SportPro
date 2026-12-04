package pe.edu.esan.sportpro.presentation.summary

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.END_EVENT_ID
import pe.edu.esan.sportpro.data.model.EventSide
import pe.edu.esan.sportpro.data.model.GeneratedSummary
import pe.edu.esan.sportpro.data.model.MatchSummary
import pe.edu.esan.sportpro.data.model.START_EVENT_ID
import pe.edu.esan.sportpro.data.model.SUMMARY_REVIEW_TEXT_MAX
import pe.edu.esan.sportpro.data.model.SummaryAlert
import pe.edu.esan.sportpro.data.model.SummaryReview
import pe.edu.esan.sportpro.data.model.SummaryStatus
import pe.edu.esan.sportpro.data.model.timelineOf
import pe.edu.esan.sportpro.data.model.withNames
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SecondaryButton
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProDialog
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.presentation.match.OfflineBanner
import pe.edu.esan.sportpro.ui.theme.BordeSuave
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario

// US-015 · "Resumen con IA" (solo el DT del equipo, con el partido Finalizado; el ADM lo ve sin editar).
// Muestra el contador de generaciones, el borrador con las alertas resaltadas ('No respaldado' / 'Omisión'),
// la cronología para comparar, la edición del texto con identificadores y la vista previa con nombres,
// y "Aprobar y publicar" con la evaluación del DT.
@Composable
fun SummaryScreen(viewModel: SummaryViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val match = state.match

    if (state.approving) ApprovalDialog(state, viewModel)
    state.sharePreview?.let { ShareDialog(it, state.sharing, viewModel) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Resumen con IA")

        if (match == null) {
            Spacer(Modifier.height(16.dp))
            state.loadErrors["partido"]?.let { ErrorBox(it) } ?: LoadingBox()
            return@SportProScreen
        }
        Spacer(Modifier.height(4.dp))
        Subtitle("${match.teamName} vs ${match.rival}")
        Spacer(Modifier.height(16.dp))

        // Solo el DT del equipo y el ADM entran aquí (las reglas tampoco dejan leer los borradores a nadie más)
        if (!state.canSeeDrafts) {
            ErrorBox("Solo el DT del equipo puede preparar el resumen con IA.")
            return@SportProScreen
        }
        if (!match.isFinished) {
            Subtitle("El resumen se prepara cuando el partido está Finalizado.")
            return@SportProScreen
        }
        if (!state.online) {
            OfflineBanner()
            Spacer(Modifier.height(10.dp))
        }

        if (state.canGenerate) GenerateSection(state, viewModel::generate)
        else Subtitle("Vista de solo lectura: el DT del equipo genera, edita y aprueba el resumen.")

        state.loadError?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBox(it)
        }
        Messages(state.errorMessage, state.infoMessage)
        // US-012: el resumen ya está publicado; solo faltan los avisos a las familias
        if (state.noticesPendingNumber != null) {
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                "Reintentar avisos",
                viewModel::retryNotices,
                enabled = state.online,
                loading = state.sendingNotices
            )
        }

        if (!state.summariesLoaded) {
            Spacer(Modifier.height(16.dp))
            LoadingBox()
            return@SportProScreen
        }
        val summary = state.selected
        if (summary == null) {
            Spacer(Modifier.height(16.dp))
            Subtitle(if (state.canGenerate) "Aún no hay resúmenes. Toca «Generar resumen» para preparar el primero." else "Aún no hay resúmenes.")
            return@SportProScreen
        }

        // Versiones (de la más nueva a la más antigua)
        Spacer(Modifier.height(20.dp))
        SectionLabel("Versiones")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.ordered.forEach { s ->
                SelectablePill("${s.number} · ${SummaryStatus.label(s.status)}", s.id == summary.id) { viewModel.selectSummary(s.id) }
            }
        }

        Spacer(Modifier.height(16.dp))
        SummaryDetail(state, summary, viewModel)

        // Cronología para comparar, con los eventos de las alertas resaltados
        Spacer(Modifier.height(24.dp))
        SectionLabel("Cronología del partido")
        Spacer(Modifier.height(4.dp))
        Text(
            "Compara el resumen con lo registrado. Los eventos con alertas están resaltados.",
            color = TextoSecundario,
            style = MaterialTheme.typography.bodyMedium
        )
        Spacer(Modifier.height(10.dp))
        if (!state.eventsLoaded) LoadingBox() else SummaryTimeline(state, state.generated[summary.id])
        Spacer(Modifier.height(12.dp))
    }
}

// Contador, privacidad y botón "Generar resumen"
@Composable
private fun GenerateSection(state: SummaryUiState, onGenerate: () -> Unit) {
    InfoBox {
        Text(
            "A la IA solo enviamos los equipos, el marcador y los eventos con dorsales (por ejemplo «Jugador #7»). " +
                "Nunca nombres ni observaciones.",
            color = TextoPrincipal,
            fontSize = 14.sp
        )
    }
    Spacer(Modifier.height(12.dp))
    Text(
        "Generaciones: ${state.used} de ${state.settings.maxGenerations}",
        color = TextoPrincipal,
        fontWeight = FontWeight.Bold,
        fontSize = 15.sp
    )
    Spacer(Modifier.height(10.dp))
    val loaded = state.eventsLoaded && state.playersLoaded && state.summariesLoaded
    PrimaryButton(
        text = if (state.used == 0) "Generar resumen" else "Generar otra versión",
        onClick = onGenerate,
        enabled = loaded && state.remaining > 0 && !state.textDirty,
        loading = state.generating
    )
    when {
        state.generating -> {
            Spacer(Modifier.height(8.dp))
            Subtitle("Generando… puede tardar hasta 30 segundos.")
        }
        state.remaining <= 0 -> {
            Spacer(Modifier.height(8.dp))
            Subtitle("Ya usaste las ${state.settings.maxGenerations} generaciones de este partido.")
        }
    }
}

// Una versión: estado, alertas, versión generada, edición o texto aprobado, y la evaluación (DT y ADM)
@Composable
private fun SummaryDetail(state: SummaryUiState, summary: MatchSummary, viewModel: SummaryViewModel) {
    SportProCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Versión ${summary.number}",
                color = TextoPrincipal,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 17.sp,
                modifier = Modifier.weight(1f)
            )
            SummaryStatusChip(summary.status)
        }
        if (summary.isPublished && state.eventsLoaded && summary.isOutdated(state.events)) {
            Spacer(Modifier.height(8.dp))
            ErrorBox("Desactualizado: algún evento cambió después de publicarlo. Puedes generar otra versión.")
        }

        // Versión generada por Gemini (documento aparte summaryDrafts/{n}: solo DT del equipo y ADM)
        val generated = state.generated[summary.id]
        if (generated == null) {
            Spacer(Modifier.height(14.dp))
            state.loadErrors["versiones generadas"]?.let { ErrorBox(it) } ?: LoadingBox()
        } else {
            Spacer(Modifier.height(4.dp))
            Text(
                "Modelo ${generated.model} · plantilla v${generated.promptVersion}",
                color = TextoSecundario,
                style = MaterialTheme.typography.bodyMedium
            )

            // Alertas de la versión generada (se calculan al mostrar)
            Spacer(Modifier.height(14.dp))
            AlertList("Alertas de la versión generada", generated.alerts())

            // Versión generada (no cambia)
            Spacer(Modifier.height(14.dp))
            Text("Versión generada", color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Spacer(Modifier.height(6.dp))
            generated.facts.forEach { fact ->
                Text("• ${fact.text}", color = TextoPrincipal, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(generated.reading, color = TextoPrincipal, style = MaterialTheme.typography.bodyMedium)
        }
    }

    Spacer(Modifier.height(16.dp))
    if (state.canEditSelected) {
        // Edición con identificadores; la app pone los nombres solo al mostrar
        SportProTextField(
            value = state.editText,
            onValueChange = viewModel::onTextChange,
            label = "Texto del resumen",
            placeholder = "Usa «Jugador #7» y «Rival #7»: los nombres se ponen solos.",
            minLines = 6
        )
        Spacer(Modifier.height(10.dp))
        AlertList("Alertas del texto editado", state.editAlerts)
        Spacer(Modifier.height(10.dp))
        SelectablePill("Vista previa con nombres", state.showPreview, onClick = viewModel::togglePreview)
        if (state.showPreview) {
            Spacer(Modifier.height(10.dp))
            SportProCard {
                Text(withNames(state.editText, summary.names), color = TextoPrincipal, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.height(16.dp))
        SecondaryButton("Guardar borrador", viewModel::saveText, enabled = state.textDirty && !state.saving)
        if (state.textDirty) {
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Descartar cambios", viewModel::discardChanges, enabled = !state.saving)
        }
        Spacer(Modifier.height(12.dp))
        PrimaryButton("Aprobar y publicar", viewModel::openApproval, enabled = !state.saving && state.online)
    } else {
        // Borrador visto por el ADM, o una versión ya publicada / reemplazada
        val text = if (summary.isDraft) summary.text else summary.approvedText
        if (text.isNotBlank()) {
            SportProCard {
                Text(
                    if (summary.isDraft) "Borrador (con nombres)" else "Texto aprobado (con nombres)",
                    color = TextoPrincipal,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(withNames(text, summary.names), color = TextoPrincipal, style = MaterialTheme.typography.bodyLarge)
            }
        }
        // US-013: solo el DT del equipo comparte la versión PUBLICADA, siempre en 'Mi academia'
        if (state.canShareSelected) {
            Spacer(Modifier.height(12.dp))
            val shared = summary.number in state.sharedNumbers
            SecondaryButton(
                if (shared) "Compartido en la comunidad ✓" else "Compartir en la comunidad",
                viewModel::openShare,
                enabled = !shared && !state.sharing && state.online
            )
        }
        state.reviews[summary.id]?.let {
            Spacer(Modifier.height(12.dp))
            ReviewCard(it)
        }
    }
}

// "Compartir en la comunidad": muestra el texto tal como saldrá (sin nombres ni dorsales) antes de publicarlo
@Composable
private fun ShareDialog(text: String, sharing: Boolean, viewModel: SummaryViewModel) {
    SportProDialog(
        title = "Compartir en la comunidad",
        confirmText = if (sharing) "Compartiendo…" else "Compartir",
        onConfirm = viewModel::confirmShare,
        onDismiss = viewModel::dismissShare,
        dismissOnOutsideTap = false
    ) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
            Text(
                "Se publicará solo en «Mi academia», sin nombres ni dorsales. Se comparte una sola vez y después " +
                    "no se puede editar (sí eliminar).",
                color = TextoPrincipal,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))
            SportProCard {
                Text(text, color = TextoPrincipal, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

// Lista de alertas resaltadas ('No respaldado' / 'Omisión')
@Composable
private fun AlertList(title: String, alerts: List<SummaryAlert>) {
    if (alerts.isEmpty()) {
        InfoBox {
            Text("$title: ninguna. Todo coincide con los eventos.", color = TextoPrincipal, fontSize = 14.sp)
        }
        return
    }
    Text("$title (${alerts.size})", color = ErrorTexto, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    Spacer(Modifier.height(6.dp))
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        alerts.forEach { alert ->
            Text(
                "${alert.kind.label}${alert.ref?.let { " · $it" } ?: ""}: ${alert.message}",
                color = ErrorTexto,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(CoralSuave)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
    }
}

// Cronología con los ids cortos de la entrada (E1, E2…) para comparar con los hechos.
// Se muestran los eventos vigentes (sin 'inicio' ni 'fin'); los nuevos después de generar dicen "nuevo".
@Composable
private fun SummaryTimeline(state: SummaryUiState, generated: GeneratedSummary?) {
    val refOf = generated?.refs.orEmpty().entries.associate { (ref, eventId) -> eventId to ref }
    val alerted = generated?.alerts().orEmpty().mapNotNull { generated?.eventIdOf(it.ref) }.toSet()
    val rows = timelineOf(state.events, newestFirst = false)
        .filter { it.isValid && it.typeId != START_EVENT_ID && it.typeId != END_EVENT_ID }
    if (rows.isEmpty()) {
        Subtitle("No hay eventos vigentes.")
        return
    }
    SportProCard {
        rows.forEachIndexed { index, event ->
            if (index > 0) HorizontalDivider(color = BordeSuave)
            val highlighted = event.id in alerted
            Text(
                listOfNotNull(
                    refOf[event.id] ?: "nuevo",
                    "${event.minute}'",
                    event.typeName,
                    EventSide.label(event.side).takeIf { event.side != EventSide.NONE },
                    event.whoText().ifEmpty { null }
                ).joinToString(" · "),
                color = if (highlighted) ErrorTexto else TextoPrincipal,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .background(if (highlighted) CoralSuave else Color.Transparent)
                    .padding(vertical = 12.dp, horizontal = 4.dp)
            )
        }
    }
}

// Evaluación del DT (la ven el DT del equipo y el ADM; nunca la familia)
@Composable
private fun ReviewCard(review: SummaryReview) {
    SportProCard {
        Text("Evaluación del DT", color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        Text("Utilidad: ${review.usefulness} de 5", color = TextoPrincipal, style = MaterialTheme.typography.bodyMedium)
        listOf(
            "Omisiones" to review.omissions,
            "Errores o información inventada" to review.errors,
            "Correcciones" to review.corrections
        ).forEach { (label, value) ->
            Spacer(Modifier.height(4.dp))
            Text("$label: ${value.ifBlank { "—" }}", color = TextoPrincipal, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// "Aprobar y publicar": evaluación obligatoria (sección 8.7) y aviso si el texto editado tiene alertas (M5)
@Composable
private fun ApprovalDialog(state: SummaryUiState, viewModel: SummaryViewModel) {
    val form = state.reviewForm
    SportProDialog(
        title = "Aprobar y publicar",
        confirmText = if (state.saving) "Publicando…" else "Publicar",
        onConfirm = viewModel::approve,
        onDismiss = viewModel::dismissApproval,
        dismissOnOutsideTap = false
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                "Al publicarlo, el resumen lo podrá ver toda la academia (no solo tu equipo): jugadores, apoderados, " +
                    "DT y administración, con los nombres cortos. Avisaremos a las familias de tu equipo. " +
                    "Antes, cuéntanos qué tal estuvo.",
                color = TextoPrincipal,
                style = MaterialTheme.typography.bodyMedium
            )
            if (state.editAlerts.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                ErrorBox("El texto tiene ${state.editAlerts.size} alerta(s) sin resolver. Revísalas antes de publicar.")
            }
            Spacer(Modifier.height(12.dp))
            Text("¿Qué tan útil fue? (obligatorio)", color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { n ->
                    SelectablePill("$n", form.usefulness == n) { viewModel.onReviewChange(form.copy(usefulness = n)) }
                }
            }
            Spacer(Modifier.height(10.dp))
            SportProTextField(
                value = form.omissions,
                onValueChange = { viewModel.onReviewChange(form.copy(omissions = it.take(SUMMARY_REVIEW_TEXT_MAX))) },
                label = "Omisiones",
                placeholder = "¿Faltó algo importante?",
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            SportProTextField(
                value = form.errors,
                onValueChange = { viewModel.onReviewChange(form.copy(errors = it.take(SUMMARY_REVIEW_TEXT_MAX))) },
                label = "Errores o información inventada",
                placeholder = "¿Dijo algo que no pasó?",
                minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            SportProTextField(
                value = form.corrections,
                onValueChange = { viewModel.onReviewChange(form.copy(corrections = it.take(SUMMARY_REVIEW_TEXT_MAX))) },
                label = "Correcciones",
                placeholder = "¿Qué cambiaste en el texto?",
                minLines = 2
            )
            state.reviewError?.let {
                Spacer(Modifier.height(10.dp))
                ErrorBox(it)
            }
        }
    }
}
