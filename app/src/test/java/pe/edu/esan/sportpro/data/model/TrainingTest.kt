package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Date

// US-005 · Pruebas de las funciones puras de entrenamientos: duración total, ventana de RN-007 y % de asistencia
// (mensual y en Estadísticas). Datos ficticios. Se corren con: gradlew testDebugUnitTest
class TrainingTest {

    private val zone = ZoneId.of("America/Lima")
    private val hour = 60L * 60 * 1000

    private fun day(year: Int, month: Int, dayOfMonth: Int, h: Int = 16): Date =
        Date.from(LocalDate.of(year, month, dayOfMonth).atTime(h, 0).atZone(zone).toInstant())

    private fun record(playerId: String, status: String, date: Date) =
        Attendance(trainingId = "t-${date.time}", playerId = playerId, playerName = "Mateo R.", trainingStartsAt = date, status = status)

    // ---------------------------------------------------------------- Duración total

    @Test
    fun duracionTotal_sumaLosEjerciciosEnOrden() {
        val exercises = listOf(
            TrainingExercise("e1", "Calentamiento", 15),
            TrainingExercise("e2", "Rondo 4 contra 2", 20),
            TrainingExercise("e3", "Partido reducido", 25)
        )
        assertEquals(60, totalMinutes(exercises))
        assertEquals(60, Training(exercises = exercises).totalMinutes)
        assertEquals(0, totalMinutes(emptyList()))
    }

    @Test
    fun duracionTexto_horasYMinutos() {
        assertEquals("45 min", durationText(45))
        assertEquals("1 h", durationText(60))
        assertEquals("1 h 30 min", durationText(90))
    }

    @Test
    fun mover_ejercicio_arribaYAbajo_sinSalirseDeLaLista() {
        val list = listOf("a", "b", "c")
        assertEquals(listOf("b", "a", "c"), list.moved(1, -1))
        assertEquals(listOf("a", "c", "b"), list.moved(1, 1))
        assertEquals(list, list.moved(0, -1))   // el primero no sube
        assertEquals(list, list.moved(2, 1))    // el último no baja
    }

    // ---------------------------------------------------------------- Ventana de RN-007

    @Test
    fun ventana_desdeElInicioHasta48Horas() {
        val start = day(2026, 12, 5)
        assertFalse(canMarkAttendance(start, start.time - 1))                 // antes del inicio: no
        assertTrue(canMarkAttendance(start, start.time))                      // justo al empezar: sí
        assertTrue(canMarkAttendance(start, start.time + 47 * hour))
        assertTrue(canMarkAttendance(start, start.time + 48 * hour))          // hasta 48 h exactas
        assertFalse(canMarkAttendance(start, start.time + 48 * hour + 1))     // después: no
        assertFalse(canMarkAttendance(null, start.time))
    }

    @Test
    fun ventana_sesionCancelada_noSeMarca() {
        val start = day(2026, 12, 5)
        val cancelled = Training(startsAt = start, status = TrainingStatus.CANCELLED)
        assertFalse(cancelled.canMarkAttendance(start.time + hour))
        assertTrue(cancelled.copy(status = TrainingStatus.SCHEDULED).canMarkAttendance(start.time + hour))
    }

    @Test
    fun sesion_soloSeEditaAntesDelInicioYSinCancelar() {
        val start = day(2026, 12, 5)
        val training = Training(startsAt = start)
        assertTrue(training.isOpen(start.time - 1))
        assertFalse(training.isOpen(start.time))
        assertFalse(training.copy(status = TrainingStatus.CANCELLED).isOpen(start.time - hour))
    }

    // ---------------------------------------------------------------- % de asistencia

    @Test
    fun porcentaje_tardanzaCuentaComoAsistio_justificadoNoCuenta() {
        val statuses = listOf(
            AttendanceStatus.PRESENT, AttendanceStatus.LATE, AttendanceStatus.ABSENT, AttendanceStatus.EXCUSED
        )
        // (1 + 1) / (1 + 1 + 1) = 66,6 % -> 67 %
        assertEquals(67, attendancePercent(statuses))
    }

    @Test
    fun porcentaje_sinRegistrosOTodoJustificado_esSinDatos() {
        assertNull(attendancePercent(emptyList()))
        assertNull(attendancePercent(listOf(AttendanceStatus.EXCUSED, AttendanceStatus.EXCUSED)))
        assertEquals("Sin datos", attendancePercentText(null))
        assertEquals("100 %", attendancePercentText(attendancePercent(listOf(AttendanceStatus.PRESENT))))
        assertEquals(0, attendancePercent(listOf(AttendanceStatus.ABSENT, AttendanceStatus.EXCUSED)))
    }

    @Test
    fun porcentajeMensual_agrupaPorMes_elMasRecientePrimero() {
        val records = listOf(
            record("mateo", AttendanceStatus.PRESENT, day(2026, 11, 3)),
            record("mateo", AttendanceStatus.ABSENT, day(2026, 11, 10)),
            record("mateo", AttendanceStatus.LATE, day(2026, 12, 1)),
            record("mateo", AttendanceStatus.EXCUSED, day(2026, 12, 3))
        )
        val months = monthlyAttendance(records, zone)
        assertEquals(listOf(YearMonth.of(2026, 12), YearMonth.of(2026, 11)), months.map { it.month })
        assertEquals(100, months[0].percent)   // Tardanza = asistió; Justificado fuera
        assertEquals(50, months[1].percent)
        // dentro del mes, la sesión más reciente primero
        assertEquals(day(2026, 12, 3), months[0].records.first().trainingStartsAt)
    }

    @Test
    fun porcentajeMensual_mesSoloConJustificado_esSinDatos() {
        val months = monthlyAttendance(listOf(record("mateo", AttendanceStatus.EXCUSED, day(2026, 11, 3))), zone)
        assertEquals(1, months.size)
        assertNull(months[0].percent)
    }

    @Test
    fun estadisticas_porcentaje_usaElMismoRangoYSoloEseJugador() {
        val records = listOf(
            record("mateo", AttendanceStatus.PRESENT, day(2026, 10, 20)),
            record("mateo", AttendanceStatus.ABSENT, day(2026, 11, 10)),
            record("mateo", AttendanceStatus.PRESENT, day(2026, 11, 12)),
            record("lucia", AttendanceStatus.ABSENT, day(2026, 11, 12))
        )
        assertEquals(67, attendancePercentOf("mateo", records))   // todo: 2 de 3
        val november = DateRange(day(2026, 11, 1, 0), day(2026, 11, 30, 23))
        assertEquals(50, attendancePercentOf("mateo", records, november))
        assertEquals(0, attendancePercentOf("lucia", records, november))
        assertNull(attendancePercentOf("pedro", records))
    }

    // ---------------------------------------------------------------- Formularios

    @Test
    fun formularioDeSesion_pideAlMenosUnEjercicio() {
        val future = System.currentTimeMillis() + 48 * hour
        val local = Date(future).toInstant().atZone(ZoneId.systemDefault())
        val form = TrainingForm(
            date = "%02d%02d%04d".format(local.dayOfMonth, local.monthValue, local.year),
            time = "%02d%02d".format(local.hour, local.minute),
            place = "Cancha 2",
            objective = "Pase corto"
        )
        assertEquals("Agrega al menos un ejercicio de la biblioteca.", validateTrainingForm(form).exercises)
        assertFalse(validateTrainingForm(form.copy(exercises = listOf(TrainingExercise("e1", "Rondo", 20)))).hasErrors)
    }

    @Test
    fun formularioDeEjercicio_duracionEntre1y120() {
        val ok = ExerciseForm(name = "Rondo 4 contra 2", objective = "Pase", description = "En un cuadrado", durationMin = "20")
        assertFalse(validateExerciseForm(ok).hasErrors)
        assertTrue(validateExerciseForm(ok.copy(durationMin = "0")).hasErrors)
        assertTrue(validateExerciseForm(ok.copy(durationMin = "121")).hasErrors)
        assertTrue(validateExerciseForm(ok.copy(name = "Ro")).hasErrors)
    }
}
