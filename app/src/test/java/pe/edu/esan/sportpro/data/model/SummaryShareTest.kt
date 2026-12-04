package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// US-015 al unir con main: destinatarios del aviso "Resumen publicado" (US-012) y texto para compartir el resumen en
// la comunidad (US-013) sin nombres ni dorsales. Datos ficticios. Se corren con: gradlew testDebugUnitTest
class SummaryShareTest {

    // ---------------------------------------------------------------- Aviso "Resumen publicado"

    @Test
    fun avisoLlegaALosApoderadosDelMenorYAlJugadorMayor() {
        val players = listOf(
            Player(id = "p1", teamId = "t1", isMinor = true, guardianIds = listOf("padA", "padB")),
            Player(id = "p2", teamId = "t1", isMinor = false, userId = "jugMayor")
        )
        val recipients = summaryNoticeRecipients(players, "t1")
        assertEquals(
            listOf(NoticeRecipient("padA", "p1"), NoticeRecipient("padB", "p1"), NoticeRecipient("jugMayor", "p2")),
            recipients
        )
    }

    @Test
    fun apoderadoConDosHijosRecibeUnSoloAviso() {
        val players = listOf(
            Player(id = "p1", teamId = "t1", isMinor = true, guardianIds = listOf("padA")),
            Player(id = "p2", teamId = "t1", isMinor = true, guardianIds = listOf("padA"))
        )
        val recipients = summaryNoticeRecipients(players, "t1")
        assertEquals(1, recipients.size)
        assertEquals("padA", recipients.single().uid)
        assertEquals("p1", recipients.single().playerId)   // con el primero de sus jugadores
    }

    @Test
    fun jugadorInactivoOtroEquipoOMayorSinCuentaNoReciben() {
        val players = listOf(
            Player(id = "retirado", teamId = "t1", isMinor = true, guardianIds = listOf("padR"), active = false),
            Player(id = "otro", teamId = "t2", isMinor = true, guardianIds = listOf("padO")),
            Player(id = "sinCuenta", teamId = "t1", isMinor = false, userId = ""),
            // Un mayor con apoderados registrados: el aviso va a su cuenta, no a los apoderados (como la regla)
            Player(id = "mayor", teamId = "t1", isMinor = false, userId = "jug", guardianIds = listOf("padM"))
        )
        assertEquals(listOf(NoticeRecipient("jug", "mayor")), summaryNoticeRecipients(players, "t1"))
    }

    @Test
    fun avisoSinNombresYConIdFijoPorNumero() {
        val match = Match(id = "m1", teamId = "t1", teamName = "Sub-12 A", rival = "Real Centro")
        val draft = summaryPublishedNotice(match, 3)
        assertEquals("RESUMEN_PUBLICADO_m1_padA_3", draft.idFor("padA"))
        assertTrue(draft.body.startsWith("Sub-12 A vs Real Centro"))
    }

    // ---------------------------------------------------------------- Texto para la comunidad

    private val score = Score(local = 2, rival = 1)

    @Test
    fun reemplazaIdentificadoresSinDejarDorsales() {
        val text = communitySummaryText(
            "Sub-12 A", "Real Centro", score,
            "• Jugador #7 abrió el marcador en el 12'.\n• Rival #9 empató en el 30'.\n\nGanamos 2-1 con gol de Jugador #10."
        )
        assertEquals(
            "Resumen del partido: Sub-12 A vs Real Centro (2-1)\n\n" +
                "• Un jugador de Sub-12 A abrió el marcador en el 12'.\n" +
                "• Un jugador del rival empató en el 30'.\n\n" +
                "Ganamos 2-1 con gol de un jugador de Sub-12 A.",
            text
        )
        assertFalse(text.contains("#"))
    }

    @Test
    fun reemplazaSinDorsalYMayusculaAlInicioDeFrase() {
        val text = communitySummaryText(
            "Sub-12 A", "Real Centro", score,
            "Jugador s/n salió lesionado. Después Rival s/n vio la amarilla y jugador #4 entró."
        )
        assertTrue(text.endsWith(
            "Un jugador de Sub-12 A salió lesionado. Después un jugador del rival vio la amarilla y " +
                "un jugador de Sub-12 A entró."
        ))
        assertFalse(text.contains("s/n"))
        assertFalse(text.contains("#"))
    }

    @Test
    fun respetaElBordeDePalabra() {
        // "Jugador #70" se reemplaza entero (no queda un "0" suelto); otras palabras no cambian
        val text = communitySummaryText("Sub-12 A", "Real Centro", score, "Gran jugada de Jugador #70. Jugadores atentos.")
        assertTrue(text.endsWith("Gran jugada de un jugador de Sub-12 A. Jugadores atentos."))
    }

    @Test
    fun textoCompartidoPasaElFiltroDeContactoYElLimite() {
        val ok = communitySummaryText("Sub-12 A", "Real Centro", score, "Jugador #7 marcó en el 5'.")
        assertNull(validateSummaryPostText(ok))

        val withPhone = communitySummaryText("Sub-12 A", "Real Centro", score, "Llamen al 987 654 321.")
        assertNotNull(validateSummaryPostText(withPhone))

        // El resumen más largo (5 000) más el título cabe en 5 200
        val longest = communitySummaryText("Sub-12 A", "Real Centro", score, "a".repeat(SUMMARY_TEXT_MAX))
        assertTrue(longest.length <= SUMMARY_POST_TEXT_MAX)
        assertNull(validateSummaryPostText(longest))
        assertNotNull(validateSummaryPostText("a".repeat(SUMMARY_POST_TEXT_MAX + 1)))
    }

    @Test
    fun idFijoDelResumenCompartido() {
        assertEquals("RESUMEN_m1_2", summaryPostId("m1", 2))
    }
}
