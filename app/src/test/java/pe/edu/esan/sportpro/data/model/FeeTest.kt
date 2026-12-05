package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

// US-004 · Pruebas de las funciones puras de mensualidades: ID del mes, estado mostrado (Vencida por día),
// jugadores a generar (solo activos, sin duplicar), monto y fechas. Datos ficticios.
// Se corren con: gradlew testDebugUnitTest
class FeeTest {

    private val zone = ZoneId.of("America/Lima")

    private fun player(id: String, teamId: String = "t1", active: Boolean = true) =
        Player(id = id, academyId = "a1", teamId = teamId, name = "Jugador $id", active = active)

    // ---------------------------------------------------------------- Periodo e ID

    @Test
    fun periodoEId_tienenFormatoFijo() {
        assertEquals("2026-03", periodOf(YearMonth.of(2026, 3)))
        assertEquals("p1_2026-12", feeIdOf("p1", periodOf(YearMonth.of(2026, 12))))
    }

    @Test
    fun mesesElegibles_anteriorActualYDosSiguientes() {
        val months = selectableFeeMonths(LocalDate.of(2026, 12, 5))
        assertEquals(
            listOf(YearMonth.of(2026, 11), YearMonth.of(2026, 12), YearMonth.of(2027, 1), YearMonth.of(2027, 2)),
            months
        )
    }

    // ---------------------------------------------------------------- Estado mostrado

    @Test
    fun estado_pendienteHastaElDiaDeVencimientoIncluido() {
        val due = LocalDate.of(2026, 12, 10)
        assertEquals(FeeDisplayStatus.PENDING, feeDisplayStatus(FeeStatus.PENDING, due, LocalDate.of(2026, 12, 9)))
        // El mismo día del vencimiento todavía NO está vencida
        assertEquals(FeeDisplayStatus.PENDING, feeDisplayStatus(FeeStatus.PENDING, due, due))
    }

    @Test
    fun estado_vencidaDesdeElDiaSiguienteSinPago() {
        val due = LocalDate.of(2026, 12, 10)
        assertEquals(FeeDisplayStatus.OVERDUE, feeDisplayStatus(FeeStatus.PENDING, due, LocalDate.of(2026, 12, 11)))
    }

    @Test
    fun estado_pagadaNuncaSeVence() {
        val due = LocalDate.of(2026, 12, 10)
        assertEquals(FeeDisplayStatus.PAID, feeDisplayStatus(FeeStatus.PAID, due, LocalDate.of(2027, 1, 30)))
    }

    @Test
    fun estado_seCalculaPorDiaEnLaZonaDelTelefono() {
        // Vence el 10/12 (inicio del día en Lima); a las 23:30 del 10/12 sigue Pendiente
        val fee = Fee(status = FeeStatus.PENDING, dueDate = LocalDate.of(2026, 12, 10).toStartOfDayDate(zone))
        assertEquals(FeeDisplayStatus.PENDING, fee.displayStatus(LocalDate.of(2026, 12, 10), zone))
        assertEquals(FeeDisplayStatus.OVERDUE, fee.displayStatus(LocalDate.of(2026, 12, 11), zone))
    }

    // ---------------------------------------------------------------- Generar

    @Test
    fun generar_soloActivosDelEquipoYSinDuplicar() {
        val players = listOf(
            player("p1"),
            player("p2", active = false),        // retirado
            player("p3", teamId = "t2"),         // de otro equipo
            player("p4"),
            player("p4")                         // repetido
        )
        val result = playersToGenerate(players, "t1", "2026-12", emptySet())
        assertEquals(listOf("p1", "p4"), result.map { it.id })
    }

    @Test
    fun generar_dosVecesNoDuplica() {
        val players = listOf(player("p1"), player("p4"))
        val existing = setOf(feeIdOf("p1", "2026-12"), feeIdOf("p4", "2026-12"))
        assertEquals(emptyList<Player>(), playersToGenerate(players, "t1", "2026-12", existing))
    }

    @Test
    fun generar_trasladadoQueYaTieneMensualidadDelMesNoSeRepite() {
        // p5 tuvo su mensualidad de diciembre en su equipo anterior: el ID es el mismo y no se vuelve a crear
        val players = listOf(player("p5"), player("p6"))
        val existing = setOf(feeIdOf("p5", "2026-12"))
        assertEquals(listOf("p6"), playersToGenerate(players, "t1", "2026-12", existing).map { it.id })
    }

    // ---------------------------------------------------------------- Monto y fechas

    @Test
    fun monto_aceptaEnterosYDecimales() {
        assertEquals(80.0, parseFeeAmount("80")!!, 0.001)
        assertEquals(80.5, parseFeeAmount("80,5")!!, 0.001)
        assertNull(validateFeeAmount("5000"))
        assertNull(validateFeeAmount("0.50"))
    }

    @Test
    fun monto_rechazaCeroNegativoExcesoYTexto() {
        assertNotNull(validateFeeAmount("0"))
        assertNotNull(validateFeeAmount("-10"))
        assertNotNull(validateFeeAmount("5000.01"))
        assertNotNull(validateFeeAmount("80.555"))
        assertNotNull(validateFeeAmount("ochenta"))
        assertNotNull(validateFeeAmount(""))
    }

    @Test
    fun vencimiento_cercaDelMesElegido() {
        val month = YearMonth.of(2026, 12)
        assertNull(validateFeeDueDate("10122026", month))
        assertNull(validateFeeDueDate("15012027", month))
        assertNotNull(validateFeeDueDate("15032027", month))
        assertNotNull(validateFeeDueDate("31022026", month))   // fecha inexistente
        assertNotNull(validateFeeDueDate("1012", month))       // incompleta
    }

    @Test
    fun fechaDePago_noPuedeSerFutura() {
        val today = LocalDate.of(2026, 12, 5)
        assertNull(validateFeePaidDate("05122026", today))
        assertNull(validateFeePaidDate("01112026", today))
        assertNotNull(validateFeePaidDate("06122026", today))
    }

    @Test
    fun textos_plurales() {
        assertEquals("¡Listo! Se generó 1 mensualidad.", feesCreatedText(1))
        assertEquals("¡Listo! Se generaron 3 mensualidades.", feesCreatedText(3))
        assertEquals("Falta 1 jugador activo por generar.", feesMissingText(1))
        assertEquals("Faltan 4 jugadores activos por generar.", feesMissingText(4))
    }

    @Test
    fun fechas_seMuestranConLaHoraDeLima() {
        // Inicio del 10/12 en Lima = 05:00 UTC del 10/12: se muestra 10/12 aunque el teléfono esté en otra zona
        val due = LocalDate.of(2026, 12, 10).toStartOfDayDate()
        assertEquals("10/12/2026", due.toFeeDateText())
        assertEquals(ZONA_LIMA, zone)
    }

    @Test
    fun textos_montoYPeriodo() {
        assertEquals("S/ 80.50", feeAmountText(80.5))
        assertEquals("Diciembre 2026", feePeriodText("2026-12"))
    }
}
