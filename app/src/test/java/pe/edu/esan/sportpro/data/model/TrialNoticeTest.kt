package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

// US-014 · Pruebas de los avisos de pruebas: vigencia, validación del formulario y filtros.
// Datos ficticios. Se corren con: gradlew testDebugUnitTest
class TrialNoticeTest {

    private val zone = ZoneId.of("America/Lima")
    private val today = LocalDate.of(2026, 12, 1)
    private val now = today.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

    private fun day(date: LocalDate, hour: Int = 9): Date = Date.from(date.atTime(hour, 0).atZone(zone).toInstant())
    private fun digits(date: LocalDate) = date.format(DateTimeFormatter.ofPattern("ddMMyyyy"))

    private fun notice(
        id: String,
        category: String = "Sub-12",
        positions: List<String> = listOf("Portero"),
        trialAt: Date = day(today.plusDays(10)),
        validUntil: Date = day(today.plusDays(9)),
        city: String = "Lima",
        district: String = "Surco",
        status: String = ContentStatus.VISIBLE
    ) = TrialNotice(id = id, category = category, positions = positions, trialAt = trialAt, validUntil = validUntil,
        city = city, district = district, status = status)

    private val validForm = TrialForm(
        title = "Prueba de porteros Sub-12",
        category = "Sub-12",
        positions = setOf("Portero"),
        date = digits(today.plusDays(10)),
        time = "0930",
        place = "Cancha Los Cóndores",
        city = "Lima",
        district = "Surco",
        requirements = "Nacidos en 2014 o 2015, traer DNI y zapatillas.",
        validDate = digits(today.plusDays(8))
    )

    // ---------------------------------------------------------------- Vigencia

    @Test
    fun avisoVencidoNoEstaVigente() {
        assertTrue(notice("a", validUntil = Date(now + 1)).isActiveAt(now))
        assertFalse(notice("b", validUntil = Date(now)).isActiveAt(now))
        assertFalse(notice("c", validUntil = Date(now - 1)).isActiveAt(now))
        assertFalse(notice("d", status = ContentStatus.HIDDEN).isActiveAt(now))
        assertFalse(notice("e", status = ContentStatus.DELETED).isActiveAt(now))
    }

    @Test
    fun vigenciaNuncaPasaLaHoraDeLaPrueba() {
        // Vigente "hasta el día de la prueba": se corta a la hora de la prueba (09:30)
        val sameDay = validForm.copy(validDate = validForm.date)
        assertEquals(trialStartsAt(sameDay, zone), trialValidUntil(sameDay, zone))
        // Un día antes: hasta el final de ese día
        val until = trialValidUntil(validForm, zone)!!
        assertEquals(today.plusDays(9).atStartOfDay(zone).toInstant().toEpochMilli() - 1, until.time)
    }

    // ---------------------------------------------------------------- Formulario

    @Test
    fun formularioCompletoNoTieneErrores() {
        assertFalse(validateTrialForm(validForm, now, zone).hasErrors)
    }

    @Test
    fun formularioRevisaCamposObligatorios() {
        val errors = validateTrialForm(TrialForm(), now, zone)
        assertNotNull(errors.title)
        assertNotNull(errors.category)
        assertNotNull(errors.positions)
        assertNotNull(errors.date)
        assertNotNull(errors.time)
        assertNotNull(errors.place)
        assertNotNull(errors.city)
        assertNotNull(errors.district)
        assertNotNull(errors.requirements)
        assertNotNull(errors.validDate)
    }

    @Test
    fun formularioRechazaVigenciaInvalida() {
        // después de la prueba
        assertNotNull(validateTrialForm(validForm.copy(validDate = digits(today.plusDays(11))), now, zone).validDate)
        // en el pasado
        assertNotNull(validateTrialForm(validForm.copy(validDate = digits(today.minusDays(1))), now, zone).validDate)
        // más de 90 días
        val far = validForm.copy(date = digits(today.plusDays(120)), validDate = digits(today.plusDays(100)))
        assertNotNull(validateTrialForm(far, now, zone).validDate)
        // prueba en el pasado
        assertNotNull(validateTrialForm(validForm.copy(date = digits(today.minusDays(2))), now, zone).time)
    }

    @Test
    fun formularioRechazaCelularOCorreo() {
        val form = validForm.copy(requirements = "Confirmar al 987654321", place = "Escribir a info@club.pe")
        val errors = validateTrialForm(form, now, zone)
        assertNotNull(errors.requirements)
        assertNotNull(errors.place)
        assertNull(errors.title)

        // También en ciudad y distrito (mismo patrón que la regla)
        val location = validateTrialForm(validForm.copy(city = "Lima 987654321", district = "x@club.pe"), now, zone)
        assertNotNull(location.city)
        assertNotNull(location.district)
    }

    // ---------------------------------------------------------------- Filtros

    private val notices = listOf(
        notice("porteros", category = "Sub-12", positions = listOf("Portero"), trialAt = day(today.plusDays(5)), city = "Lima", district = "San Juan de Lurigancho"),
        notice("delanteros", category = "Sub-15", positions = listOf("Delantero", "Extremo"), trialAt = day(today.plusDays(20)), validUntil = day(today.plusDays(19)), city = "Arequipa", district = "Cayma"),
        notice("vencido", validUntil = Date(now - 1)),
        notice("oculto", status = ContentStatus.HIDDEN)
    )

    @Test
    fun sinFiltrosMuestraSoloVigentesOrdenados() {
        assertEquals(listOf("porteros", "delanteros"), filterTrials(notices, TrialFilter(), now).map { it.id })
    }

    @Test
    fun filtraPorCategoriaYPosicion() {
        assertEquals(listOf("delanteros"), filterTrials(notices, TrialFilter(category = "Sub-15"), now).map { it.id })
        assertEquals(listOf("delanteros"), filterTrials(notices, TrialFilter(position = "Extremo"), now).map { it.id })
        assertTrue(filterTrials(notices, TrialFilter(category = "Sub-12", position = "Extremo"), now).isEmpty())
    }

    @Test
    fun filtraPorRangoDeFechas() {
        val from = Date.from(today.plusDays(10).atStartOfDay(zone).toInstant())
        val to = Date.from(today.plusDays(30).atStartOfDay(zone).toInstant())
        assertEquals(listOf("delanteros"), filterTrials(notices, TrialFilter(from = from, to = to), now).map { it.id })
        assertEquals(listOf("porteros"), filterTrials(notices, TrialFilter(to = from), now).map { it.id })
    }

    @Test
    fun filtraPorCiudadODistritoSinTildes() {
        assertEquals(listOf("delanteros"), filterTrials(notices, TrialFilter(location = "arequipa"), now).map { it.id })
        assertEquals(listOf("porteros"), filterTrials(notices, TrialFilter(location = "lurigancho"), now).map { it.id })
        assertEquals(listOf("delanteros"), filterTrials(notices, TrialFilter(location = "CÁYMA"), now).map { it.id })
    }
}
