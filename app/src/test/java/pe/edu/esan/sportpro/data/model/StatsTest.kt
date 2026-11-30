package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

// US-011 · Pruebas de las estadísticas (y del marcador y la corrección que usan, US-008 / US-009).
// Datos ficticios. Se corren con: gradlew testDebugUnitTest
class StatsTest {

    // ---------------------------------------------------------------- Datos de prueba

    private val zone = ZoneId.of("America/Lima")

    private fun day(year: Int, month: Int, dayOfMonth: Int): Date =
        Date.from(LocalDate.of(year, month, dayOfMonth).atTime(16, 0).atZone(zone).toInstant())

    private fun match(id: String, status: String = MatchStatus.FINISHED, date: Date = day(2026, 11, 7)) =
        Match(id = id, teamId = "t1", teamName = "Sub-12", rival = "Real Centro", startsAt = date, status = status)

    private fun goal(id: String, side: String, playerId: String = "", playerName: String = "", status: String = EventStatus.VALID) =
        MatchEvent(id = id, typeId = "gol", typeName = "Gol", affectsScore = true, side = side,
            playerId = playerId, playerName = playerName, status = status)

    private fun card(id: String, typeId: String, playerId: String) =
        MatchEvent(id = id, typeId = typeId, typeName = "Tarjeta", side = EventSide.LOCAL, playerId = playerId, playerName = "J")

    private fun change(id: String, inId: String, outId: String) =
        MatchEvent(id = id, typeId = CHANGE_EVENT_ID, typeName = "Cambio", side = EventSide.LOCAL,
            playerId = inId, playerName = "Entra", playerOutId = outId, playerOutName = "Sale")

    private val lineup = Lineup(
        starters = listOf(LineupStarter("ana", "Ana P.", "Portero"), LineupStarter("beto", "Beto R.", "Delantero")),
        substitutes = listOf(LineupSubstitute("carla", "Carla S."), LineupSubstitute("dani", "Dani T."))
    )

    // Partido ficticio vs Real Centro, finalizado 2–1 (dos goles de Beto, uno del rival)
    private fun realCentro(events: List<MatchEvent>? = null) = MatchRecord(
        match = match("m1"),
        events = events ?: listOf(
            goal("g1", EventSide.LOCAL, "beto", "Beto R."),
            goal("g2", EventSide.RIVAL),
            goal("g3", EventSide.LOCAL, "beto", "Beto R.")
        ),
        lineup = lineup
    )

    // ---------------------------------------------------------------- Equipo

    @Test
    fun victoria_cuentaGolesAFavorYEnContra() {
        val stats = teamStatsOf(listOf(realCentro()))
        assertEquals(1, stats.played)
        assertEquals(1, stats.won)
        assertEquals(0, stats.drawn)
        assertEquals(0, stats.lost)
        assertEquals(2, stats.goalsFor)
        assertEquals(1, stats.goalsAgainst)
        assertEquals(listOf(ScorerRow("beto", "Beto R.", 2)), stats.scorers)
    }

    @Test
    fun golAnulado_noCuenta_yElPartidoPasaAEmpate() {
        val events = listOf(
            goal("g1", EventSide.LOCAL, "beto", "Beto R."),
            goal("g2", EventSide.RIVAL),
            goal("g3", EventSide.LOCAL, "beto", "Beto R.", status = EventStatus.VOIDED)
        )
        val stats = teamStatsOf(listOf(realCentro(events)))
        assertEquals(0, stats.won)
        assertEquals(1, stats.drawn)
        assertEquals(1, stats.goalsFor)
        assertEquals(1, stats.scorers.single().goals)
        assertEquals(1, playerStatsOf("beto", listOf(realCentro(events))).goals)
    }

    @Test
    fun derrota() {
        val events = listOf(goal("g1", EventSide.RIVAL), goal("g2", EventSide.RIVAL), goal("g3", EventSide.LOCAL))
        val stats = teamStatsOf(listOf(MatchRecord(match("m2"), events, lineup)))
        assertEquals(1, stats.lost)
        assertEquals(1, stats.goalsFor)
        assertEquals(2, stats.goalsAgainst)
    }

    @Test
    fun empateSinGoles() {
        val stats = teamStatsOf(listOf(MatchRecord(match("m3"), emptyList(), lineup)))
        assertEquals(1, stats.played)
        assertEquals(1, stats.drawn)
    }

    @Test
    fun partidoNoFinalizado_noCuenta() {
        val records = listOf(
            realCentro(),
            MatchRecord(match("m2", status = MatchStatus.LIVE), listOf(goal("x", EventSide.LOCAL, "beto", "Beto R.")), lineup),
            MatchRecord(match("m3", status = MatchStatus.CANCELLED), emptyList(), lineup)
        )
        val stats = teamStatsOf(records)
        assertEquals(1, stats.played)
        assertEquals(2, stats.goalsFor)
        assertEquals(2, playerStatsOf("beto", records).goals)
        assertEquals(1, playerStatsOf("beto", records).played)
    }

    @Test
    fun golDelRival_noSumaANingunJugador() {
        val stats = teamStatsOf(listOf(realCentro()))
        assertTrue(stats.scorers.none { it.playerId.isEmpty() })
        assertEquals(2, stats.scorers.sumOf { it.goals })
    }

    @Test
    fun golPendienteDeIdentificar_cuentaParaElEquipoPeroNoParaUnJugador() {
        val events = listOf(goal("g1", EventSide.LOCAL), goal("g2", EventSide.LOCAL, "beto", "Beto R."))
        val stats = teamStatsOf(listOf(realCentro(events)))
        assertEquals(2, stats.goalsFor)
        assertEquals(1, stats.scorers.sumOf { it.goals })
    }

    // ---------------------------------------------------------------- Jugador

    @Test
    fun golCorregido_cuentaConElJugadorNuevo() {
        // Corrección (US-009): el mismo evento queda con otro jugador y versión 2
        val corrected = goal("g1", EventSide.LOCAL, "carla", "Carla S.").copy(version = 2)
        val events = listOf(corrected, goal("g2", EventSide.RIVAL), goal("g3", EventSide.LOCAL, "beto", "Beto R."))
        val records = listOf(realCentro(events))
        assertEquals(1, playerStatsOf("beto", records).goals)
        assertEquals(1, playerStatsOf("carla", records).goals)
    }

    @Test
    fun titular_vs_ingresoPorCambio() {
        val events = listOf(change("c1", inId = "carla", outId = "beto"))
        val records = listOf(MatchRecord(match("m1"), events, lineup))
        val beto = playerStatsOf("beto", records)
        val carla = playerStatsOf("carla", records)
        val dani = playerStatsOf("dani", records)
        assertEquals(1, beto.played)
        assertEquals(1, beto.asStarter)
        assertEquals(0, beto.asSubstitute)
        assertEquals(1, carla.played)
        assertEquals(0, carla.asStarter)
        assertEquals(1, carla.asSubstitute)
        // Suplente que no entró: no jugó
        assertEquals(0, dani.played)
    }

    @Test
    fun cambioAnulado_noCuentaComoPartidoJugado() {
        val events = listOf(change("c1", inId = "carla", outId = "beto").copy(status = EventStatus.VOIDED))
        assertEquals(0, playerStatsOf("carla", listOf(MatchRecord(match("m1"), events, lineup))).played)
    }

    @Test
    fun tarjetas_soloVigentes() {
        val events = listOf(
            card("y1", YELLOW_CARD_EVENT_ID, "beto"),
            card("y2", YELLOW_CARD_EVENT_ID, "beto").copy(status = EventStatus.VOIDED),
            card("r1", RED_CARD_EVENT_ID, "beto")
        )
        val stats = playerStatsOf("beto", listOf(MatchRecord(match("m1"), events, lineup)))
        assertEquals(1, stats.yellowCards)
        assertEquals(1, stats.redCards)
        // La asistencia depende de la US-005
        assertNull(stats.attendancePercent)
    }

    // ---------------------------------------------------------------- Rango de fechas

    @Test
    fun rangoDeFechas_filtraPorLaFechaDelPartido() {
        val records = listOf(
            MatchRecord(match("oct", date = day(2026, 10, 10)), listOf(goal("a", EventSide.LOCAL, "beto", "Beto R.")), lineup),
            MatchRecord(match("nov", date = day(2026, 11, 7)), listOf(goal("b", EventSide.RIVAL)), lineup)
        )
        val november = DateRange(
            from = parseRangeDate("01112026", endOfDay = false, zone = zone),
            to = parseRangeDate("30112026", endOfDay = true, zone = zone)
        )
        val stats = teamStatsOf(records, november)
        assertEquals(1, stats.played)
        assertEquals(1, stats.lost)
        assertEquals(0, playerStatsOf("beto", records, november).goals)
        assertEquals(2, teamStatsOf(records).played)
    }

    @Test
    fun rangoDeFechas_incluyeElUltimoDiaCompleto() {
        val to = parseRangeDate("07112026", endOfDay = true, zone = zone)
        assertNotNull(to)
        assertTrue(DateRange(to = to).contains(day(2026, 11, 7)))
        assertFalse(DateRange(to = to).contains(day(2026, 11, 8)))
    }

    @Test
    fun rangoPersonalizado_validaLasFechas() {
        assertNull(validateCustomRange("01112026", "30112026"))
        assertEquals("La fecha de inicio debe ser anterior a la de fin.", validateCustomRange("30112026", "01112026"))
        assertEquals("Escribe la fecha de inicio (DD/MM/AAAA).", validateCustomRange("31022026", "01032026"))
    }

    // ---------------------------------------------------------------- US-009: corrección

    @Test
    fun correccion_alCambiarDeNosotrosARival_noGuardaElJugador() {
        val type = EventType("gol", "Gol", affectsScore = true, requiresPlayer = true, requiresTeam = true)
        val draft = EventDraft(type = type, side = EventSide.RIVAL, playerId = "beto", playerName = "Beto R.", rivalNumber = 7, minute = 30)
        val fields = draft.fields()
        assertEquals("", fields.playerId)
        assertEquals(7, fields.rivalNumber)
        assertFalse(pendingIdentificationOf(type.requiresPlayer, type.id, fields))
        assertTrue(pendingIdentificationOf(type.requiresPlayer, type.id, fields.copy(rivalNumber = null)))
    }

    @Test
    fun correccion_deNosotrosARival_cambiaElMarcador() {
        // 2–1 a favor; se corrige un gol de Beto: era del rival (#9). Queda 1–2.
        val corrected = goal("g1", EventSide.RIVAL).copy(rivalNumber = 9, version = 2)
        val events = listOf(corrected, goal("g2", EventSide.RIVAL), goal("g3", EventSide.LOCAL, "beto", "Beto R."))
        assertEquals(Score(local = 1, rival = 2), scoreOf(events))
        val stats = teamStatsOf(listOf(realCentro(events)))
        assertEquals(1, stats.lost)
        assertEquals(1, stats.goalsFor)
        assertEquals(2, stats.goalsAgainst)
        assertEquals(1, playerStatsOf("beto", listOf(realCentro(events))).goals)
    }

    @Test
    fun tipoDelAdmQueAfectaElMarcador_cuentaComoGol() {
        val penaltyGoal = MatchEvent(id = "p1", typeId = "gol_de_penal", typeName = "Gol de penal", affectsScore = true,
            side = EventSide.LOCAL, playerId = "carla", playerName = "Carla S.")
        val records = listOf(realCentro(realCentro().events + penaltyGoal))
        assertEquals(3, teamStatsOf(records).goalsFor)
        assertEquals(1, playerStatsOf("carla", records).goals)
        assertEquals(ScorerRow("beto", "Beto R.", 2), teamStatsOf(records).scorers.first())
    }

    @Test
    fun partidoSinAlineacion_cuentaParaElEquipo_ySoloJuegaQuienEntroPorCambio() {
        val events = listOf(goal("g1", EventSide.LOCAL, "beto", "Beto R."), change("c1", inId = "carla", outId = "ana"))
        val records = listOf(MatchRecord(match("m9"), events, lineup = null))
        assertEquals(1, teamStatsOf(records).won)
        val beto = playerStatsOf("beto", records)
        assertEquals(1, beto.goals)
        assertEquals(0, beto.played)       // sin alineación nadie es titular (límite conocido)
        assertEquals(1, playerStatsOf("carla", records).asSubstitute)
    }

    @Test
    fun ultimoMes_incluyeLosUltimos30Dias() {
        val now = day(2026, 11, 12).time
        val range = DateRange.lastMonth(now)
        val dayMs = 24L * 60 * 60 * 1000
        assertTrue(range.contains(Date(now - 10 * dayMs)))
        assertTrue(range.contains(Date(now)))
        assertFalse(range.contains(Date(now - 40 * dayMs)))
        assertFalse(range.contains(null))
        assertTrue(DateRange.ALL.contains(null))
    }

    @Test
    fun tipoFueraDelCatalogo_alQuitarElJugadorQuedaPendiente() {
        val event = goal("g1", EventSide.LOCAL, "beto", "Beto R.").copy(typeId = "tipo_viejo", affectsScore = false)
        val draft = event.toCorrectionDraft(catalogType = null, note = "").copy(playerId = "", playerName = "")
        assertTrue(draft.type.requiresPlayer)
        assertTrue(pendingIdentificationOf(draft.type.requiresPlayer, draft.type.id, draft.fields()))
    }

    @Test
    fun conElPartidoFinalizado_soloElDtCorrige() {
        val dt = UserProfile(uid = "dt", role = "DT", academyId = "a1", teamId = "t1", status = AccountStatus.ACTIVE)
        val operator = UserProfile(uid = "op", role = "PAD", academyId = "a1", teamId = "t1", status = AccountStatus.ACTIVE)
        val live = match("m1", status = MatchStatus.LIVE).copy(academyId = "a1", operatorIds = listOf("op"))
        val finished = live.copy(status = MatchStatus.FINISHED)
        assertTrue(live.canChangeEvents(operator))
        assertFalse(finished.canChangeEvents(operator))
        assertTrue(finished.canChangeEvents(dt))
        // Las inserciones posteriores (US-008) no cambian: el operador sigue pudiendo registrar
        assertTrue(finished.canRecord(operator))
    }

    @Test
    fun correccion_sinCambios_seRechaza() {
        val event = goal("g1", EventSide.LOCAL, "beto", "Beto R.").copy(minute = 12)
        val draft = event.toCorrectionDraft(null, note = "")
        assertEquals("No cambiaste nada.", validateCorrection(event, draft, noteBefore = ""))
        assertNull(validateCorrection(event, draft.copy(minute = 14), noteBefore = ""))
        // Solo espacios de más en la observación no es un cambio
        assertEquals("No cambiaste nada.", validateCorrection(event, draft.copy(note = "Remate cruzado "), noteBefore = " Remate cruzado"))
        assertEquals("Escribe el motivo de la anulación.", validateVoidReason("  "))
    }
}
