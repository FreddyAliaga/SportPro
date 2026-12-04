package pe.edu.esan.sportpro.presentation.announcement

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.ANNOUNCEMENT_MESSAGE_MAX
import pe.edu.esan.sportpro.data.model.ANNOUNCEMENT_TITLE_MAX
import pe.edu.esan.sportpro.data.model.Announcement
import pe.edu.esan.sportpro.data.model.AnnouncementScope
import pe.edu.esan.sportpro.data.model.toMatchDateText
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.Illustration
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.Tarjeta
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave
import pe.edu.esan.sportpro.ui.theme.Turquesa

// Aviso de privacidad del formulario (RN-016)
const val ANNOUNCEMENT_PRIVACY_NOTE = "No escribas datos de salud ni nombres de menores. El aviso solo mostrará el título."

// US-012 · "Anuncios": los que me llegaron (o publiqué). El ADM ve todos los de la academia.
@Composable
fun AnnouncementsScreen(
    viewModel: AnnouncementViewModel,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onOpen: (Announcement) -> Unit
) {
    val state by viewModel.uiState.collectAsState()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Anuncios")
        Spacer(Modifier.height(8.dp))
        Subtitle(if (state.canPublish) "Comparte novedades con tu equipo o con toda la academia." else "Las novedades de tu academia y tu equipo.")
        Spacer(Modifier.height(16.dp))
        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)
        if (state.canPublish) {
            Spacer(Modifier.height(8.dp))
            PrimaryButton("+ Nuevo anuncio", onNew)
        }
        Spacer(Modifier.height(20.dp))
        if (!state.loaded) {
            if (state.loadError == null) LoadingBox()
            return@SportProScreen
        }
        if (state.announcements.isEmpty()) {
            Illustration(icon = Icons.Outlined.Campaign, height = 160.dp)
            Spacer(Modifier.height(16.dp))
            Subtitle("Aún no hay anuncios.")
            return@SportProScreen
        }
        state.sorted.forEach { announcement ->
            AnnouncementCard(announcement) { onOpen(announcement) }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AnnouncementCard(announcement: Announcement, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Tarjeta)
            .clickable(onClickLabel = "Ver anuncio", role = Role.Button, onClick = onClick)
            .padding(16.dp)
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(SuperficieSuave),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.Campaign, contentDescription = null, tint = Turquesa)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(announcement.title, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal)
            Text("Para ${announcement.audienceText}", color = TextoSecundario, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Text(announcement.message, color = TextoSecundario, fontSize = 14.sp, maxLines = 2)
            announcement.createdAt?.let {
                Text("${announcement.createdByName} · ${it.toMatchDateText()} ${it.toMatchTimeText()}", color = TextoSecundario, fontSize = 12.sp)
            }
        }
    }
}

// US-012 · Detalle de un anuncio (se abre también al tocar su aviso en la bandeja)
@Composable
fun AnnouncementDetailScreen(viewModel: AnnouncementViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val announcement = state.selected

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        if (announcement == null) {
            state.loadErrors["anuncio"]?.let { ErrorBox(it) } ?: LoadingBox()
            return@SportProScreen
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(8.dp))
        StatusChip("Para ${announcement.audienceText}", SuperficieSuave, TextoSobreSuave)
        Spacer(Modifier.height(12.dp))
        Title(announcement.title)
        Spacer(Modifier.height(8.dp))
        announcement.createdAt?.let {
            Subtitle("${announcement.createdByName} · ${it.toMatchDateText()} a las ${it.toMatchTimeText()}")
        }
        Spacer(Modifier.height(16.dp))
        SportProCard {
            Text(announcement.message, color = TextoPrincipal, fontSize = 16.sp)
        }
    }
}

// US-012 · "Nuevo anuncio" (DT a su equipo o a toda la academia; ADM a un equipo, una categoría o toda la academia)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnnouncementFormScreen(viewModel: AnnouncementViewModel, onBack: () -> Unit, onPublished: (String) -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val form = state.form
    val errors = state.formErrors
    val isCoach = state.profile?.role == "DT"

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Nuevo anuncio")
        Spacer(Modifier.height(8.dp))
        Subtitle("Cada destinatario lo verá en su bandeja al instante. Los menores lo reciben a través de sus apoderados.")
        Spacer(Modifier.height(16.dp))

        SectionLabel("¿Para quién es?")
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.scopes.forEach { scope ->
                SelectablePill(
                    if (isCoach && scope == AnnouncementScope.TEAM) "Mi equipo" else AnnouncementScope.label(scope),
                    selected = form.scope == scope
                ) { viewModel.onFormChange(form.copy(scope = scope)) }
            }
        }
        // ADM: elige el equipo o la categoría
        if (!isCoach && form.scope == AnnouncementScope.TEAM) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.activeTeams.forEach { team ->
                    SelectablePill(team.name, selected = form.teamId == team.id) { viewModel.onFormChange(form.copy(teamId = team.id)) }
                }
            }
        }
        if (form.scope == AnnouncementScope.CATEGORY) {
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.categories.forEach { category ->
                    SelectablePill(category, selected = form.category == category) { viewModel.onFormChange(form.copy(category = category)) }
                }
            }
        }
        errors.target?.let {
            Spacer(Modifier.height(8.dp))
            ErrorBox(it)
        }

        Spacer(Modifier.height(16.dp))
        SportProCard {
            SportProTextField(
                value = form.title,
                onValueChange = { viewModel.onFormChange(form.copy(title = it.take(ANNOUNCEMENT_TITLE_MAX))) },
                label = "Título",
                placeholder = "Cambio de uniforme para el sábado",
                error = errors.title
            )
            SportProTextField(
                value = form.message,
                onValueChange = { viewModel.onFormChange(form.copy(message = it.take(ANNOUNCEMENT_MESSAGE_MAX))) },
                label = "Mensaje",
                placeholder = "Escribe aquí el anuncio",
                error = errors.message,
                minLines = 5
            )
            Text("${form.message.length}/$ANNOUNCEMENT_MESSAGE_MAX", color = TextoSecundario, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        InfoBox {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = Turquesa)
            Text(ANNOUNCEMENT_PRIVACY_NOTE, color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
        Messages(state.errorMessage, null)
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Publicar anuncio", onClick = { viewModel.publish(onPublished) }, loading = state.publishing)
        Spacer(Modifier.height(12.dp))
    }
}
