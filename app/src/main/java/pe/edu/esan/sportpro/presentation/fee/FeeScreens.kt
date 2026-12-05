package pe.edu.esan.sportpro.presentation.fee

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.FEE_METHODS
import pe.edu.esan.sportpro.data.model.Fee
import pe.edu.esan.sportpro.data.model.FeeDisplayStatus
import pe.edu.esan.sportpro.data.model.displayStatus
import pe.edu.esan.sportpro.data.model.feeAmountText
import pe.edu.esan.sportpro.data.model.feePeriodText
import pe.edu.esan.sportpro.data.model.toFeeDateText
import pe.edu.esan.sportpro.data.model.feesMissingText
import pe.edu.esan.sportpro.data.model.toMonthText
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
import pe.edu.esan.sportpro.presentation.components.SportProDialog
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.StatusChip
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.Borde
import pe.edu.esan.sportpro.ui.theme.CoralSuave
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.SuperficieSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.TextoSobreSuave
import pe.edu.esan.sportpro.ui.theme.Turquesa

// RN-023: texto visible en la pantalla (no hay pasarela de pago)
const val FEE_SIMULATED_NOTE =
    "Registro simulado: aquí no se realizan pagos reales. La administración anota los pagos que recibe."

// US-004 · "Mensualidades": el ADM genera y marca pagos; la familia (PAD y JUG mayor) solo consulta.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeesScreen(viewModel: FeeViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    var showGenerate by remember { mutableStateOf(false) }
    var feeToPay by remember { mutableStateOf<Fee?>(null) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(if (state.profile?.role == "JUG") "Mis mensualidades" else "Mensualidades")
        Spacer(Modifier.height(8.dp))
        Subtitle(
            when (state.profile?.role) {
                "ADM" -> "Genera las mensualidades del mes y anota los pagos."
                "PAD" -> "Las mensualidades de tus jugadores."
                else -> "El estado de tus mensualidades."
            }
        )
        Spacer(Modifier.height(16.dp))
        InfoBox {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = Turquesa)
            Text(FEE_SIMULATED_NOTE, color = TextoSobreSuave, fontSize = 14.sp)
        }
        state.loadError?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBox(it)
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(16.dp))

        if (state.isAdm) {
            AdmSection(
                state = state,
                onTeam = viewModel::selectTeam,
                onMonth = viewModel::selectMonth,
                onGenerate = {
                    viewModel.startGenerate()
                    showGenerate = true
                },
                onPay = { fee ->
                    viewModel.startMarkPaid()
                    feeToPay = fee
                }
            )
        } else {
            FamilySection(state)
        }
    }

    if (showGenerate) {
        GenerateDialog(
            state = state,
            onChange = viewModel::onGenerateChange,
            onConfirm = { viewModel.generate { showGenerate = false } },
            onDismiss = { if (!state.saving) showGenerate = false }
        )
    }
    feeToPay?.let { fee ->
        MarkPaidDialog(
            fee = fee,
            state = state,
            onChange = viewModel::onPaidChange,
            onConfirm = { viewModel.markPaid(fee) { feeToPay = null } },
            onDismiss = { if (!state.saving) feeToPay = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdmSection(
    state: FeeUiState,
    onTeam: (String) -> Unit,
    onMonth: (java.time.YearMonth) -> Unit,
    onGenerate: () -> Unit,
    onPay: (Fee) -> Unit
) {
    if (!state.loaded) {
        if (state.loadError == null) LoadingBox()
        return
    }
    if (state.activeTeams.isEmpty()) {
        Subtitle("Primero crea un equipo en \"Academia y equipos\".")
        return
    }
    SectionLabel("Equipo")
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.activeTeams.forEach { team ->
            SelectablePill(team.name, selected = team.id == state.selectedTeamId) { onTeam(team.id) }
        }
    }
    Spacer(Modifier.height(16.dp))
    SectionLabel("Mes")
    Spacer(Modifier.height(10.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.months.forEach { month ->
            SelectablePill(month.toMonthText(), selected = month == state.selectedMonth) { onMonth(month) }
        }
    }
    Spacer(Modifier.height(16.dp))
    // Hasta que llegue la primera lista de jugadores del equipo no se sabe cuántas faltan
    if (!state.teamPlayersLoaded) {
        if (state.loadErrors["jugadores"] == null) LoadingBox()
        return
    }
    Text(
        if (state.missingCount == 0) "Todos los jugadores activos de este equipo ya tienen su mensualidad de ${state.selectedMonth.toMonthText()}."
        else feesMissingText(state.missingCount),
        color = TextoSecundario,
        fontSize = 14.sp
    )
    Spacer(Modifier.height(10.dp))
    PrimaryButton("Generar mensualidades", onGenerate, enabled = state.missingCount > 0 && !state.saving, loading = state.saving)
    Spacer(Modifier.height(20.dp))
    if (state.teamFees.isEmpty()) {
        Illustration(icon = Icons.Outlined.Payments, height = 140.dp)
        Spacer(Modifier.height(12.dp))
        Subtitle("Aún no hay mensualidades de este equipo en ${state.selectedMonth.toMonthText()}.")
        return
    }
    state.teamFees.forEach { fee ->
        FeeCard(fee, showPeriod = false, onPay = { onPay(fee) })
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun FamilySection(state: FeeUiState) {
    if (!state.loaded) {
        if (state.loadError == null) LoadingBox()
        return
    }
    val fees = state.familyList
    if (fees.isEmpty()) {
        Illustration(icon = Icons.Outlined.Payments, height = 160.dp)
        Spacer(Modifier.height(16.dp))
        Subtitle("Aún no hay mensualidades registradas.")
        return
    }
    fees.forEach { fee ->
        FeeCard(fee, showPeriod = true, onPay = null)
        Spacer(Modifier.height(10.dp))
    }
}

// Tarjeta de una mensualidad: jugador, mes, monto, vencimiento y estado (Vencida se calcula al mostrar)
@Composable
private fun FeeCard(fee: Fee, showPeriod: Boolean, onPay: (() -> Unit)?) {
    val status = fee.displayStatus()
    SportProCard {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(fee.playerName, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal)
                if (showPeriod) Text(feePeriodText(fee.period), color = TextoSecundario, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(feeAmountText(fee.amount), color = TextoPrincipal, fontSize = 15.sp)
                fee.dueDate?.let { Text("Vence el ${it.toFeeDateText()}", color = TextoSecundario, fontSize = 13.sp) }
                if (status == FeeDisplayStatus.PAID) {
                    val method = FEE_METHODS[fee.paidMethod] ?: fee.paidMethod
                    Text(
                        listOfNotNull(fee.paidAt?.let { "Pagada el ${it.toFeeDateText()}" }, method.ifEmpty { null }).joinToString(" · "),
                        color = TextoSecundario,
                        fontSize = 13.sp
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            FeeStatusChip(status)
        }
        if (onPay != null && status != FeeDisplayStatus.PAID) {
            TextLink("Marcar como pagada", onClick = onPay)
        }
    }
}

@Composable
private fun FeeStatusChip(status: FeeDisplayStatus) {
    when (status) {
        FeeDisplayStatus.PAID -> StatusChip(status.label, SuperficieSuave, Turquesa)
        FeeDisplayStatus.OVERDUE -> StatusChip(status.label, CoralSuave, ErrorTexto)
        FeeDisplayStatus.PENDING -> StatusChip(status.label, Borde, TextoSobreSuave)
    }
}

@Composable
private fun GenerateDialog(
    state: FeeUiState,
    onChange: (String, String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val teamName = state.activeTeams.firstOrNull { it.id == state.selectedTeamId }?.name.orEmpty()
    SportProDialog(
        title = "Generar mensualidades",
        confirmText = if (state.saving) "Generando…" else "Generar",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        dismissOnOutsideTap = !state.saving
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "$teamName · ${state.selectedMonth.toMonthText()}. Se crea una mensualidad Pendiente para cada jugador " +
                    "activo que aún no la tiene.",
                color = TextoPrincipal,
                fontSize = 14.sp
            )
            SportProTextField(
                value = state.generateAmount,
                onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(7), state.generateDueDate) },
                label = "Monto referencial (S/)",
                placeholder = "80.00",
                error = state.generateErrors.first,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            )
            SportProTextField(
                value = state.generateDueDate,
                // Solo se guardan los dígitos; las barras las pone DateVisualTransformation
                onValueChange = { onChange(state.generateAmount, it.filter(Char::isDigit).take(8)) },
                label = "Fecha de vencimiento",
                placeholder = "DD/MM/AAAA",
                error = state.generateErrors.second,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = DateVisualTransformation()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkPaidDialog(
    fee: Fee,
    state: FeeUiState,
    onChange: (String, String) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    SportProDialog(
        title = "Marcar como pagada",
        confirmText = if (state.saving) "Guardando…" else "Guardar",
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        dismissOnOutsideTap = !state.saving
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                "${fee.playerName} · ${feePeriodText(fee.period)} · ${feeAmountText(fee.amount)}. Solo se anota el pago: " +
                    "no se cobra nada desde la app.",
                color = TextoPrincipal,
                fontSize = 14.sp
            )
            SportProTextField(
                value = state.paidDate,
                onValueChange = { onChange(it.filter(Char::isDigit).take(8), state.paidMethod) },
                label = "Fecha de pago",
                placeholder = "DD/MM/AAAA",
                error = state.paidError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = DateVisualTransformation()
            )
            Text("Medio de pago", color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FEE_METHODS.forEach { (key, label) ->
                    SelectablePill(label, selected = key == state.paidMethod) { onChange(state.paidDate, key) }
                }
            }
        }
    }
}
