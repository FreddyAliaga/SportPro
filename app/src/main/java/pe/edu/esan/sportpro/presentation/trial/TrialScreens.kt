package pe.edu.esan.sportpro.presentation.trial

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.PLAYER_POSITIONS
import pe.edu.esan.sportpro.data.model.TEAM_CATEGORIES
import pe.edu.esan.sportpro.data.model.TRIAL_REQUIREMENTS_MAX
import pe.edu.esan.sportpro.data.model.TrialNotice
import pe.edu.esan.sportpro.data.model.roleNameOf
import pe.edu.esan.sportpro.data.model.toDeadlineText
import pe.edu.esan.sportpro.data.model.toMatchDateText
import pe.edu.esan.sportpro.data.model.toMatchTimeText
import pe.edu.esan.sportpro.data.model.validateCustomRange
import pe.edu.esan.sportpro.presentation.community.BlockedBanner
import pe.edu.esan.sportpro.presentation.community.ReportDialog
import pe.edu.esan.sportpro.presentation.components.ConfirmDialog
import pe.edu.esan.sportpro.presentation.components.DateVisualTransformation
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
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.TimeVisualTransformation
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.Turquesa

// US-014 · Avisos de pruebas: solo los vigentes, con filtros por categoría, posición, fechas y ciudad o distrito.
@Composable
fun TrialListScreen(
    viewModel: TrialViewModel,
    onBack: () -> Unit,
    onNew: () -> Unit,
    onOpen: (TrialNotice) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val filter = state.filterForm
    var showFilters by remember { mutableStateOf(false) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Avisos de pruebas")
        Spacer(Modifier.height(8.dp))
        Subtitle("Pruebas abiertas de academias verificadas. Para postular, escribe al correo de la academia.")
        Spacer(Modifier.height(16.dp))

        if (state.isStaff) {
            val reason = state.publishBlockedReason
            if (reason != null) {
                InfoBox { Text(reason, color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
            } else if (state.canPublish) {
                PrimaryButton("Nuevo aviso", onNew)
            }
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(8.dp))

        // Filtros
        Row(Modifier.fillMaxWidth()) {
            TextLink(if (showFilters) "Ocultar filtros" else "Filtrar") { showFilters = !showFilters }
            Spacer(Modifier.weight(1f))
            if (!filter.toFilter().isEmpty) TextLink("Quitar filtros", color = TextoSecundario, onClick = viewModel::clearFilters)
        }
        if (showFilters) {
            SportProCard {
                SectionLabel("Categoría")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePill("Todas", filter.category.isEmpty()) { viewModel.onFilterChange(filter.copy(category = "")) }
                    TEAM_CATEGORIES.forEach { category ->
                        SelectablePill(category, filter.category == category) { viewModel.onFilterChange(filter.copy(category = category)) }
                    }
                }
                SectionLabel("Posición")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectablePill("Todas", filter.position.isEmpty()) { viewModel.onFilterChange(filter.copy(position = "")) }
                    PLAYER_POSITIONS.forEach { position ->
                        SelectablePill(position, filter.position == position) { viewModel.onFilterChange(filter.copy(position = position)) }
                    }
                }
                SectionLabel("Fecha de la prueba")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SportProTextField(
                        value = filter.from,
                        onValueChange = { viewModel.onFilterChange(filter.copy(from = it.filter(Char::isDigit).take(8))) },
                        label = "Desde",
                        placeholder = "DD/MM/AAAA",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = DateVisualTransformation(),
                        modifier = Modifier.weight(1f)
                    )
                    SportProTextField(
                        value = filter.to,
                        onValueChange = { viewModel.onFilterChange(filter.copy(to = it.filter(Char::isDigit).take(8))) },
                        label = "Hasta",
                        placeholder = "DD/MM/AAAA",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = DateVisualTransformation(),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (filter.from.length == 8 && filter.to.length == 8) {
                    validateCustomRange(filter.from, filter.to)?.let { Text(it, color = ErrorTexto, fontWeight = FontWeight.Bold) }
                }
                SportProTextField(
                    value = filter.location,
                    onValueChange = { viewModel.onFilterChange(filter.copy(location = it.take(60))) },
                    label = "Ciudad o distrito",
                    placeholder = "Ej. Lima o Surco"
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        if (!state.loaded) {
            if (state.loadError == null) LoadingBox()
            return@SportProScreen
        }
        val notices = state.visible
        if (notices.isEmpty()) {
            Illustration(icon = Icons.Outlined.Campaign, height = 160.dp)
            Spacer(Modifier.height(16.dp))
            Subtitle(if (state.notices.isEmpty()) "Por ahora no hay pruebas abiertas." else "No hay pruebas con esos filtros.")
            return@SportProScreen
        }
        notices.forEach { notice ->
            TrialCard(notice) { onOpen(notice) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TrialCard(notice: TrialNotice, onClick: () -> Unit) {
    SportProCard(Modifier.clickable(onClickLabel = "Ver aviso", role = Role.Button, onClick = onClick)) {
        Row {
            StatusChip(notice.category, SuperficieSuave, Turquesa)
        }
        Text(notice.title, fontWeight = FontWeight.Black, fontSize = 18.sp, color = TextoPrincipal)
        Text(notice.academyName, fontWeight = FontWeight.Bold, color = TextoSecundario)
        notice.trialAt?.let {
            Text("${it.toMatchDateText()} · ${it.toMatchTimeText()}", color = TextoPrincipal)
        }
        Text("${notice.district}, ${notice.city}", color = TextoSecundario, fontSize = 14.sp)
        Text(notice.positions.joinToString(" · "), color = TextoSecundario, fontSize = 14.sp)
    }
}

// Detalle de un aviso: la academia que lo publica y su contacto institucional (la app no guarda datos de los
// interesados). Se puede reportar (US-013); quien lo publicó puede retirarlo.
@Composable
fun TrialDetailScreen(viewModel: TrialViewModel, noticeId: String, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val notice = state.notice(noticeId)
    var retiring by remember { mutableStateOf(false) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(8.dp))
        if (notice == null || !notice.isActiveAt(System.currentTimeMillis())) {
            if (!state.loaded) LoadingBox() else ErrorBox("Este aviso ya no está vigente.")
            return@SportProScreen
        }
        Title(notice.title)
        Spacer(Modifier.height(8.dp))
        Subtitle(notice.academyName)
        Spacer(Modifier.height(16.dp))
        SportProCard {
            DetailRow("Categoría", notice.category)
            DetailRow("Posiciones", notice.positions.joinToString(", "))
            notice.trialAt?.let { DetailRow("Fecha y hora", "${it.toMatchDateText()} · ${it.toMatchTimeText()}") }
            DetailRow("Lugar", notice.place)
            DetailRow("Ciudad y distrito", "${notice.district}, ${notice.city}")
            DetailRow("Requisitos", notice.requirements)
            notice.validUntil?.let { DetailRow("Vigente hasta", it.toDeadlineText()) }
            DetailRow("Publicado por", "${notice.createdByName} (${roleNameOf(notice.createdByRole)})")
        }
        Spacer(Modifier.height(12.dp))
        InfoBox {
            Text(
                "¿Te interesa? Escribe al correo institucional de la academia: ${notice.contactEmail}. " +
                    "SportPro no guarda tus datos.",
                color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp
            )
        }
        Spacer(Modifier.height(12.dp))
        if (notice.createdBy == state.profile?.uid) {
            TextLink("Retirar aviso", color = ErrorTexto) { retiring = true }
        } else {
            TextLink("Reportar", color = TextoSecundario) { viewModel.askReport(notice) }
        }
    }

    if (retiring && notice != null) {
        ConfirmDialog(
            title = "¿Retirar este aviso?",
            text = "Dejará de verse en la lista de pruebas. No se puede deshacer.",
            confirmText = "Retirar",
            onDismiss = { retiring = false },
            onConfirm = {
                retiring = false
                viewModel.retire(notice, onDone = onBack)
            }
        )
    }
    if (state.reportNoticeId.isNotEmpty()) {
        ReportDialog(onDismiss = viewModel::dismissReport, onReport = viewModel::report)
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Text(label.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = TextoSecundario)
    Text(value, color = TextoPrincipal, style = MaterialTheme.typography.bodyLarge)
}

// "Nuevo aviso de prueba": ADM o DT de una academia verificada. Todos los campos son obligatorios (RN-018).
@Composable
fun TrialFormScreen(viewModel: TrialViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val form = state.form
    val errors = state.formErrors

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Nuevo aviso de prueba")
        Spacer(Modifier.height(8.dp))
        Subtitle("Lo verán las familias y academias de SportPro hasta la fecha de vigencia.")
        Spacer(Modifier.height(16.dp))

        if (state.isBlocked) {
            state.block?.let { BlockedBanner(pe.edu.esan.sportpro.data.model.blockedMessage(it.reason)) }
            Spacer(Modifier.height(12.dp))
        }

        SportProCard {
            SportProTextField(
                value = form.title,
                onValueChange = { viewModel.onFormChange(form.copy(title = it.take(80))) },
                label = "Título",
                placeholder = "Ej. Prueba de porteros Sub-12",
                error = errors.title
            )
            SectionLabel("Categoría")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TEAM_CATEGORIES.forEach { category ->
                    SelectablePill(category, form.category == category) { viewModel.onFormChange(form.copy(category = category)) }
                }
            }
            errors.category?.let { Text(it, color = ErrorTexto, fontWeight = FontWeight.Bold) }
            SectionLabel("Posiciones")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PLAYER_POSITIONS.forEach { position ->
                    val selected = position in form.positions
                    SelectablePill(position, selected) {
                        viewModel.onFormChange(form.copy(positions = if (selected) form.positions - position else form.positions + position))
                    }
                }
            }
            errors.positions?.let { Text(it, color = ErrorTexto, fontWeight = FontWeight.Bold) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SportProTextField(
                    value = form.date,
                    onValueChange = { viewModel.onFormChange(form.copy(date = it.filter(Char::isDigit).take(8))) },
                    label = "Fecha de la prueba",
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
                onValueChange = { viewModel.onFormChange(form.copy(place = it.take(80))) },
                label = "Lugar",
                placeholder = "Ej. Cancha principal de la academia",
                error = errors.place
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SportProTextField(
                    value = form.city,
                    onValueChange = { viewModel.onFormChange(form.copy(city = it.take(60))) },
                    label = "Ciudad",
                    error = errors.city,
                    modifier = Modifier.weight(1f)
                )
                SportProTextField(
                    value = form.district,
                    onValueChange = { viewModel.onFormChange(form.copy(district = it.take(60))) },
                    label = "Distrito",
                    error = errors.district,
                    modifier = Modifier.weight(1f)
                )
            }
            SportProTextField(
                value = form.requirements,
                onValueChange = { viewModel.onFormChange(form.copy(requirements = it.take(TRIAL_REQUIREMENTS_MAX))) },
                label = "Requisitos",
                placeholder = "Ej. Años de nacimiento, qué traer…",
                error = errors.requirements,
                minLines = 3
            )
            SportProTextField(
                value = form.validDate,
                onValueChange = { viewModel.onFormChange(form.copy(validDate = it.filter(Char::isDigit).take(8))) },
                label = "Vigente hasta",
                placeholder = "DD/MM/AAAA",
                error = errors.validDate,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = DateVisualTransformation()
            )
            state.academy?.let {
                InfoBox {
                    Text(
                        "Contacto: ${it.institutionalEmail} (el correo institucional de tu academia).",
                        color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp
                    )
                }
            }
        }
        Messages(state.errorMessage, null)
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Publicar aviso", onClick = { viewModel.publish(onSaved) }, enabled = state.canPublish, loading = state.isSaving)
    }
}
