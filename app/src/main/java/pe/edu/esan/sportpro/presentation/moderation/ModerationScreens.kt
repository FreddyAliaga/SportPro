package pe.edu.esan.sportpro.presentation.moderation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.ContentStatus
import pe.edu.esan.sportpro.data.model.MODERATION_REASON_MAX
import pe.edu.esan.sportpro.data.model.ModerationAction
import pe.edu.esan.sportpro.data.model.ReportCase
import pe.edu.esan.sportpro.data.model.ReportContentType
import pe.edu.esan.sportpro.data.model.ReportReason
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.toShortDateText
import pe.edu.esan.sportpro.presentation.components.ConfirmDialog
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.Illustration
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SecondaryButton
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.CoralTexto
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.Turquesa
import java.util.Date

private fun typeName(type: String) = when (type) {
    ReportContentType.POST -> "Publicación"
    ReportContentType.COMMENT -> "Comentario"
    ReportContentType.TRIAL -> "Aviso de prueba"
    else -> type
}

private fun Date.shortText() = "${toShortDateText()} · ${toMatchTimeText()}"

// US-013 · "Reportes" del ADM: contenidos reportados de autores de su academia y personas bloqueadas.
@Composable
fun ModerationScreen(viewModel: ModerationViewModel, onBack: () -> Unit, onOpenCase: (ReportCase) -> Unit) {
    val state by viewModel.uiState.collectAsState()
    var unblocking by remember { mutableStateOf<CommunityBlock?>(null) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Reportes")
        Spacer(Modifier.height(8.dp))
        Subtitle("Contenido de personas de tu academia que fue reportado. Tú decides qué hacer; cada acción queda registrada.")
        Spacer(Modifier.height(12.dp))
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(12.dp))

        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        if (!state.loaded) {
            if (state.loadError == null) LoadingBox()
            return@SportProScreen
        }

        SectionLabel("Contenido reportado")
        Spacer(Modifier.height(10.dp))
        if (state.cases.isEmpty()) {
            Illustration(icon = Icons.Outlined.Flag, height = 140.dp)
            Spacer(Modifier.height(12.dp))
            Subtitle("¡Todo en orden! No hay reportes.")
        }
        state.cases.forEach { case ->
            SportProCard(Modifier.clickable(onClickLabel = "Revisar reporte", role = Role.Button) { onOpenCase(case) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusChip(typeName(case.contentType), SuperficieSuave, Turquesa)
                    Spacer(Modifier.weight(1f))
                    if (case.lastAction.isEmpty()) StatusChip("Por revisar", CoralSuave, CoralTexto)
                    else Text(ModerationAction.labelOf(case.lastAction), fontSize = 13.sp, color = TextoSecundario)
                }
                Text("De ${case.authorName}", fontWeight = FontWeight.ExtraBold, color = TextoPrincipal)
                case.lastReportAt?.let { Text("Último reporte: ${it.shortText()}", fontSize = 13.sp, color = TextoSecundario) }
            }
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel("Personas bloqueadas")
        Spacer(Modifier.height(10.dp))
        if (state.blocks.isEmpty()) Subtitle("No hay bloqueos activos en tu academia.")
        state.blocks.forEach { block ->
            SportProCard {
                Text(state.names[block.uid] ?: "Usuario de tu academia", fontWeight = FontWeight.ExtraBold, color = TextoPrincipal)
                Text("Motivo: ${block.reason}", color = TextoSecundario)
                TextLink("Quitar bloqueo") { unblocking = block }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    unblocking?.let { block ->
        ConfirmDialog(
            title = "¿Quitar el bloqueo?",
            text = "${state.names[block.uid] ?: "Esta persona"} podrá volver a publicar, comentar y reaccionar. Quedará registrado.",
            confirmText = "Quitar bloqueo",
            onDismiss = { unblocking = null },
            onConfirm = {
                unblocking = null
                viewModel.unblock(block)
            }
        )
    }
}

// Un caso: el contenido, los motivos (nunca quién reportó), las acciones y su registro
@Composable
fun ReportCaseScreen(viewModel: ModerationViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val case = state.selectedCase
    var confirming by remember { mutableStateOf<String?>(null) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        if (case == null) {
            if (!state.loaded) LoadingBox() else ErrorBox("No encontramos este reporte.")
            return@SportProScreen
        }
        Title(typeName(case.contentType))
        Spacer(Modifier.height(8.dp))
        Subtitle("De ${case.authorName}" + if (case.authorUid == state.profile?.uid) " (tú)" else "")
        Spacer(Modifier.height(12.dp))
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(12.dp))

        state.contentError?.let { ErrorBox(it) }
        val content = state.content
        if (content == null) {
            if (state.contentError == null) LoadingBox()
            return@SportProScreen
        }

        SportProCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when (content.status) {
                    ContentStatus.HIDDEN -> StatusChip("Oculto", CoralSuave, CoralTexto)
                    ContentStatus.DELETED -> StatusChip("Eliminado", CoralSuave, ErrorTexto)
                    else -> StatusChip("Visible", SuperficieSuave, Turquesa)
                }
                Spacer(Modifier.weight(1f))
                Text("${content.reportCount} reporte(s)", fontSize = 13.sp, color = TextoSecundario)
            }
            Text(
                content.text.ifBlank { "(sin texto: fue eliminado)" },
                color = TextoPrincipal,
                style = MaterialTheme.typography.bodyLarge
            )
            if (content.reasons.isNotEmpty()) {
                SectionLabel("Motivos")
                content.reasons.groupingBy { it }.eachCount().forEach { (code, count) ->
                    Text("• ${ReportReason.labelOf(code)} ($count)", color = TextoPrincipal)
                }
            }
        }

        val options = state.options
        if (options != null) {
            Spacer(Modifier.height(16.dp))
            if (case.authorUid == state.profile?.uid) {
                InfoBox {
                    Text("Es tu propio contenido: no puedes restaurarlo ni bloquearte, solo eliminarlo.",
                        color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (options.canRestore) PrimaryButton("Restaurar", { confirming = ModerationAction.RESTORE }, loading = state.isSaving)
                if (options.canKeepHidden) SecondaryButton("Mantener oculto", { confirming = ModerationAction.KEEP_HIDDEN }, enabled = !state.isSaving)
                if (options.canDelete) SecondaryButton("Eliminar", { confirming = ModerationAction.DELETE }, enabled = !state.isSaving)
            }
            if (options.canBlock) {
                Spacer(Modifier.height(16.dp))
                SportProCard {
                    Text("Bloquear a ${case.authorName}", fontWeight = FontWeight.ExtraBold, color = TextoPrincipal)
                    Text(
                        "No podrá publicar, comentar ni reaccionar. Verá el motivo que escribas (no digas quién reportó).",
                        color = TextoSecundario, fontSize = 14.sp
                    )
                    SportProTextField(
                        value = state.blockReason,
                        onValueChange = { viewModel.onBlockReason(it.take(MODERATION_REASON_MAX)) },
                        label = "Motivo del bloqueo",
                        placeholder = "Ej. Publicaciones ofensivas repetidas",
                        minLines = 2
                    )
                    TextLink("Bloquear", color = ErrorTexto) { confirming = ModerationAction.BLOCK }
                }
            } else if (state.isBlocked(case.authorUid)) {
                Spacer(Modifier.height(12.dp))
                Subtitle("${case.authorName} ya tiene un bloqueo activo en la comunidad.")
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("Registro")
        Spacer(Modifier.height(8.dp))
        if (state.logs.isEmpty()) Subtitle("Aún no hay acciones.")
        state.logs.forEach { log ->
            Text(
                "${log.at?.shortText().orEmpty()} · ${ModerationAction.labelOf(log.action)} · ${log.byName}" +
                    if (log.reason.isNotEmpty()) " · Motivo: ${log.reason}" else "",
                color = TextoPrincipal, fontSize = 14.sp
            )
            Spacer(Modifier.height(6.dp))
        }
    }

    confirming?.let { action ->
        ConfirmDialog(
            title = when (action) {
                ModerationAction.RESTORE -> "¿Restaurar este contenido?"
                ModerationAction.KEEP_HIDDEN -> "¿Mantenerlo oculto?"
                ModerationAction.DELETE -> "¿Eliminar este contenido?"
                else -> "¿Bloquear a ${case?.authorName.orEmpty()}?"
            },
            text = when (action) {
                ModerationAction.RESTORE -> "Volverá a verse y su contador de reportes vuelve a cero."
                ModerationAction.KEEP_HIDDEN -> "Seguirá oculto. Quedará registrado que lo revisaste."
                ModerationAction.DELETE -> "Se borrará su texto y no se podrá deshacer."
                else -> "No podrá publicar, comentar ni reaccionar hasta que quites el bloqueo."
            },
            confirmText = "Confirmar",
            onDismiss = { confirming = null },
            onConfirm = {
                confirming = null
                viewModel.act(action)
            }
        )
    }
}
