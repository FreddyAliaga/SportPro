package pe.edu.esan.sportpro.presentation.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.ReportReason
import pe.edu.esan.sportpro.data.model.initialsOf
import pe.edu.esan.sportpro.data.model.roleNameOf
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.toShortDateText
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InitialsBadge
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProDialog
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.CoralTexto
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave
import pe.edu.esan.sportpro.ui.theme.Turquesa
import java.util.Date

// Componentes de la comunidad (US-013) que también usan los avisos de pruebas (US-014)

// Cabecera del autor: iniciales, "Nombre", "Rol · Academia" y la fecha
@Composable
fun AuthorHeader(name: String, role: String, academyName: String, createdAt: Date?, edited: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        InitialsBadge(initialsOf(name), size = 42.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal)
            Text("${roleNameOf(role)} · $academyName", fontSize = 13.sp, color = TextoSecundario)
            val date = createdAt?.let { "${it.toShortDateText()} · ${it.toMatchTimeText()}" }.orEmpty()
            val mark = if (edited) "editado" else ""
            val line = listOf(date, mark).filter { it.isNotEmpty() }.joinToString(" · ")
            if (line.isNotEmpty()) Text(line, fontSize = 12.sp, color = TextoSecundario)
        }
    }
}

// Botón "Me gusta" con contador (área táctil de 44 dp)
@Composable
fun LikeButton(liked: Boolean, count: Int, enabled: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = if (liked) "Quitar Me gusta, $count Me gusta" else "Me gusta, $count Me gusta"
        }
    ) {
        Icon(
            if (liked) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
            contentDescription = null,
            tint = if (liked) Turquesa else TextoSobreSuave
        )
        TextLink(if (count > 0) "Me gusta · $count" else "Me gusta", color = if (enabled) Turquesa else TextoSecundario) {
            if (enabled) onClick()
        }
    }
}

// Aviso de bloqueo con el motivo (US-013 criterio 4: la persona bloqueada ve el motivo)
@Composable
fun BlockedBanner(text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Outlined.Block, contentDescription = null, tint = ErrorTexto)
        Column(Modifier.weight(1f)) { ErrorBox(text) }
    }
}

// Chip de visibilidad
@Composable
fun VisibilityChip(isPublic: Boolean) {
    if (isPublic) StatusChip("Pública", SuperficieSuave, Turquesa)
    else StatusChip("Mi academia", CoralSuave, CoralTexto)
}

// US-015: publicación con el resumen de un partido (compartida por el DT)
@Composable
fun MatchSummaryChip() {
    StatusChip("Resumen del partido", SuperficieSuave, Turquesa)
}

// "Reportar": elegir un motivo. Se reporta una sola vez por contenido.
@Composable
fun ReportDialog(onDismiss: () -> Unit, onReport: (ReportReason) -> Unit) {
    var selected by remember { mutableStateOf<ReportReason?>(null) }
    SportProDialog(
        title = "¿Por qué lo reportas?",
        confirmText = "Reportar",
        confirmColor = ErrorTexto,
        onConfirm = { selected?.let(onReport) },
        onDismiss = onDismiss
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Tu reporte es anónimo para quien publicó. Con 3 reportes el contenido se oculta hasta que la academia lo revise.",
                color = TextoSecundario,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(4.dp))
            ReportReason.entries.forEach { reason ->
                SelectablePill(reason.label, selected == reason, Modifier.fillMaxWidth()) { selected = reason }
            }
        }
    }
}
