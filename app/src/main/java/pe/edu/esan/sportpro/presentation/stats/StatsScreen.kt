package pe.edu.esan.sportpro.presentation.stats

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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.PlayerStats
import pe.edu.esan.sportpro.data.model.TeamStats
import pe.edu.esan.sportpro.data.model.attendancePercentText
import pe.edu.esan.sportpro.presentation.components.DateVisualTransformation
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SectionLabel
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.BordeSuave
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario

// US-005: cómo se calcula el % de asistencia (decisión de Freddy)
const val ATTENDANCE_RULE_TEXT =
    "Asistencia: Presente y Tardanza cuentan como asistió; Justificado no se cuenta. Usa las mismas fechas del filtro."

// US-011 · "Estadísticas" (DT y ADM), "Mis estadísticas" (JUG mayor) y las de un jugador del apoderado.
// Solo partidos FINALIZADOS y eventos VIGENTES; filtro de fechas "Todo", "Último mes" y "Personalizado".
// US-005: cada jugador muestra su % de asistencia en las mismas fechas; PAD/JUG pueden abrir su historial.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(viewModel: StatsViewModel, onBack: () -> Unit, onAttendance: (String) -> Unit = {}) {
    val state by viewModel.uiState.collectAsState()
    val profile = state.profile
    val playerName = state.player?.shortName.orEmpty()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(
            when {
                profile?.role == "JUG" -> "Mis estadísticas"
                profile?.role == "PAD" && playerName.isNotEmpty() -> "Estadísticas de $playerName"
                else -> "Estadísticas"
            }
        )
        Spacer(Modifier.height(4.dp))
        Subtitle(
            if (state.teamName.isNotEmpty()) "${state.teamName} · solo partidos finalizados"
            else "Solo partidos finalizados"
        )
        Spacer(Modifier.height(16.dp))

        // DT sin equipo (por ejemplo, el ADM lo retiró del equipo mientras tenía la sesión abierta)
        if (state.noTeam) {
            InfoBox { Text("No tienes un equipo asignado.", color = TextoPrincipal, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            return@SportProScreen
        }

        // ADM: elige el equipo
        if (state.isAdmin && state.teams.isNotEmpty()) {
            SectionLabel("Equipo")
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.teams.forEach { team ->
                    SelectablePill(team.name, selected = team.id == state.teamId) { viewModel.selectTeam(team.id) }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        // Filtro de fechas
        SectionLabel("Fechas")
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectablePill("Todo", selected = state.rangeOption == StatsRange.ALL) { viewModel.selectRange(StatsRange.ALL) }
            SelectablePill("Último mes", selected = state.rangeOption == StatsRange.LAST_MONTH) { viewModel.selectRange(StatsRange.LAST_MONTH) }
            SelectablePill("Personalizado", selected = state.rangeOption == StatsRange.CUSTOM) { viewModel.selectRange(StatsRange.CUSTOM) }
        }
        if (state.rangeOption == StatsRange.CUSTOM) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SportProTextField(
                    value = state.fromText,
                    onValueChange = viewModel::onFromChange,
                    label = "Desde",
                    placeholder = "DD/MM/AAAA",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = DateVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
                SportProTextField(
                    value = state.toText,
                    onValueChange = viewModel::onToChange,
                    label = "Hasta",
                    placeholder = "DD/MM/AAAA",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    visualTransformation = DateVisualTransformation(),
                    modifier = Modifier.weight(1f)
                )
            }
            state.rangeError?.let {
                Spacer(Modifier.height(8.dp))
                ErrorBox(it)
            }
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Aplicar fechas", viewModel::applyCustomRange)
        }
        Spacer(Modifier.height(16.dp))

        // Pestañas
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.isPersonal) {
                SelectablePill(if (profile?.role == "JUG") "Mías" else playerName.ifEmpty { "Jugador" },
                    selected = state.tab == StatsTab.PLAYER) { viewModel.selectTab(StatsTab.PLAYER) }
                SelectablePill("Equipo", selected = state.tab == StatsTab.TEAM) { viewModel.selectTab(StatsTab.TEAM) }
            } else {
                SelectablePill("Equipo", selected = state.tab == StatsTab.TEAM) { viewModel.selectTab(StatsTab.TEAM) }
                SelectablePill("Jugadores", selected = state.tab == StatsTab.PLAYERS) { viewModel.selectTab(StatsTab.PLAYERS) }
            }
        }
        Spacer(Modifier.height(16.dp))

        state.loadError?.let {
            ErrorBox(it)
            Spacer(Modifier.height(12.dp))
        }
        if (state.loading || (!state.loaded && state.loadError == null)) {
            Subtitle("Calculando…")
            LoadingBox()
            return@SportProScreen
        }

        when (state.tab) {
            StatsTab.TEAM -> TeamStatsSection(state.teamStats)
            StatsTab.PLAYERS -> {
                val rows = state.playerRows
                if (rows.isEmpty()) Subtitle("Aún no hay jugadores en este equipo.")
                rows.forEach { row ->
                    PlayerStatsCard(row.player.playerName.ifEmpty { "Jugador" }, row.stats)
                    Spacer(Modifier.height(10.dp))
                }
            }
            StatsTab.PLAYER -> state.personalStats?.let { stats ->
                PlayerStatsCard(playerName.ifEmpty { "Jugador" }, stats)
                state.player?.let { player ->
                    Spacer(Modifier.height(4.dp))
                    TextLink("Ver historial de asistencia") { onAttendance(player.id) }
                }
            } ?: Subtitle("No encontramos al jugador.")
        }
        Spacer(Modifier.height(16.dp))
        TextLink("Actualizar", onClick = viewModel::load)
        Text(
            "Los eventos anulados no cuentan; los corregidos cuentan con sus datos nuevos.",
            color = TextoSecundario,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(4.dp))
        Text(ATTENDANCE_RULE_TEXT, color = TextoSecundario, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun TeamStatsSection(stats: TeamStats) {
    if (stats.played == 0) {
        Subtitle("Aún no hay partidos finalizados en estas fechas.")
        return
    }
    SportProCard {
        Row(Modifier.fillMaxWidth()) {
            StatNumber("Jugados", stats.played, Modifier.weight(1f))
            StatNumber("Ganados", stats.won, Modifier.weight(1f))
            StatNumber("Empatados", stats.drawn, Modifier.weight(1f))
            StatNumber("Perdidos", stats.lost, Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth()) {
            StatNumber("Goles a favor", stats.goalsFor, Modifier.weight(1f))
            StatNumber("Goles en contra", stats.goalsAgainst, Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(20.dp))
    SectionLabel("Goleadores")
    Spacer(Modifier.height(10.dp))
    if (stats.scorers.isEmpty()) {
        Subtitle("Aún no hay goles con jugador identificado.")
        return
    }
    SportProCard {
        stats.scorers.forEachIndexed { index, scorer ->
            if (index > 0) HorizontalDivider(color = BordeSuave)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("${index + 1}.", fontWeight = FontWeight.Black, fontSize = 16.sp, color = TextoSecundario, modifier = Modifier.width(32.dp))
                Text(scorer.playerName.ifEmpty { "Jugador" }, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                    color = TextoPrincipal, modifier = Modifier.weight(1f))
                Text(if (scorer.goals == 1) "1 gol" else "${scorer.goals} goles", fontWeight = FontWeight.Black,
                    fontSize = 16.sp, color = TextoPrincipal)
            }
        }
    }
}

@Composable
private fun PlayerStatsCard(name: String, stats: PlayerStats) {
    SportProCard {
        Text(name, fontWeight = FontWeight.Black, fontSize = 18.sp, color = TextoPrincipal)
        Text(
            "Partidos jugados: ${stats.played} (titular ${stats.asStarter} · ingresó ${stats.asSubstitute})",
            color = TextoSecundario,
            fontSize = 14.sp
        )
        Row(Modifier.fillMaxWidth()) {
            StatNumber("Goles", stats.goals, Modifier.weight(1f))
            StatNumber("Amarillas", stats.yellowCards, Modifier.weight(1f))
            StatNumber("Rojas", stats.redCards, Modifier.weight(1f))
        }
        // US-005: % de asistencia a entrenamientos en las mismas fechas
        Text(
            "Asistencia a entrenamientos: ${attendancePercentText(stats.attendancePercent)}",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            color = TextoPrincipal
        )
    }
}

// Número grande con su etiqueta (se lee como "Goles: 2")
@Composable
private fun StatNumber(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.clearAndSetSemantics { contentDescription = "$label: $value" }
    ) {
        Text(value.toString(), fontWeight = FontWeight.Black, fontSize = 28.sp, color = TextoPrincipal)
        Text(label, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = TextoSecundario, textAlign = TextAlign.Center, maxLines = 2)
    }
}
