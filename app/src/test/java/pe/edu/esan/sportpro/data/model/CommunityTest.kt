package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// US-013 · Pruebas de la comunidad: detector de celular / correo, límites de texto, reportes y moderación.
// Datos ficticios. Se corren con: gradlew testDebugUnitTest
class CommunityTest {

    // ---------------------------------------------------------------- Celular o correo

    @Test
    fun detectaCelularesEnVariosFormatos() {
        listOf(
            "Llámame al 987654321",
            "987654321",
            "mi número: 987 654 321 gracias",
            "escribe al 987-654-321",
            "o al 987.654.321",
            "+51987654321",
            "+51 987 654 321",
            "Línea 1\nCelular 912345678\nLínea 3"   // también en otra línea
        ).forEach { assertTrue("Debió detectar: $it", containsPhoneOrEmail(it)) }
    }

    @Test
    fun detectaCorreos() {
        listOf(
            "Escríbeme a carmen.lopez@correo.com",
            "info@academia-ficticia.pe por favor",
            "A@B.CO"
        ).forEach { assertTrue("Debió detectar: $it", containsPhoneOrEmail(it)) }
    }

    @Test
    fun noConfundeTextosNormales() {
        listOf(
            "¡Gran partido el sábado! Ganamos 3 a 1.",
            "Entrenamos a las 16:30 en la cancha 2",
            "Somos 9 jugadores y 2 entrenadores",
            "El año 2026 fue muy bueno",
            "Código de la academia 12345678",          // 8 dígitos
            "Número largo 9876543210",                  // 10 dígitos: no es un celular
            "Síguenos @academia"                        // sin dominio no es un correo
        ).forEach { assertFalse("No debió detectar: $it", containsPhoneOrEmail(it)) }
    }

    // ---------------------------------------------------------------- Límites de texto

    @Test
    fun publicacionRespetaLimites() {
        assertEquals("Escribe tu publicación.", validatePostText("   "))
        assertNull(validatePostText("a".repeat(POST_TEXT_MAX)))
        assertEquals("Usa como máximo 1000 caracteres.", validatePostText("a".repeat(POST_TEXT_MAX + 1)))
        // los espacios de los extremos no cuentan
        assertNull(validatePostText("  " + "a".repeat(POST_TEXT_MAX) + "  "))
        assertEquals(CONTACT_NOT_ALLOWED, validatePostText("Más info al 987654321"))
    }

    @Test
    fun comentarioRespetaLimites() {
        assertEquals("Escribe tu comentario.", validateCommentText(""))
        assertNull(validateCommentText("b".repeat(COMMENT_TEXT_MAX)))
        assertEquals("Usa como máximo 500 caracteres.", validateCommentText("b".repeat(COMMENT_TEXT_MAX + 1)))
        assertEquals(
            "Tu comentario no puede incluir números de celular ni correos.",
            validateCommentText("escríbeme a pedro@correo.com")
        )
    }

    // ---------------------------------------------------------------- Reportes y moderación

    @Test
    fun conTresReportesSeOculta() {
        assertEquals(ContentStatus.VISIBLE, statusAfterReport(ContentStatus.VISIBLE, 1))
        assertEquals(ContentStatus.VISIBLE, statusAfterReport(ContentStatus.VISIBLE, 2))
        assertEquals(ContentStatus.HIDDEN, statusAfterReport(ContentStatus.VISIBLE, 3))
        assertEquals(ContentStatus.HIDDEN, statusAfterReport(ContentStatus.VISIBLE, 4))
    }

    @Test
    fun idsDeCasoFijosPorContenido() {
        assertEquals("POST_p1", postCaseId("p1"))
        assertEquals("COMMENT_p1_c9", commentCaseId("p1", "c9"))
        assertEquals("AVISO_a7", trialCaseId("a7"))
    }

    @Test
    fun admAutorSoloPuedeEliminarLoSuyo() {
        val own = moderationOptions(ContentStatus.HIDDEN, authorUid = "rosa", adminUid = "rosa", authorAlreadyBlocked = false)
        assertFalse(own.canRestore)
        assertFalse(own.canBlock)
        assertTrue(own.canDelete)
        assertTrue(own.canKeepHidden)
    }

    @Test
    fun admModeraContenidoAjeno() {
        val hidden = moderationOptions(ContentStatus.HIDDEN, authorUid = "carmen", adminUid = "rosa", authorAlreadyBlocked = false)
        assertTrue(hidden.canRestore && hidden.canKeepHidden && hidden.canDelete && hidden.canBlock)

        // Visible con menos de 3 reportes: no hay nada que restaurar ni mantener oculto
        val visible = moderationOptions(ContentStatus.VISIBLE, authorUid = "carmen", adminUid = "rosa", authorAlreadyBlocked = true)
        assertFalse(visible.canRestore)
        assertFalse(visible.canKeepHidden)
        assertTrue(visible.canDelete)
        assertFalse(visible.canBlock)   // ya está bloqueado

        val deleted = moderationOptions(ContentStatus.DELETED, authorUid = "carmen", adminUid = "rosa", authorAlreadyBlocked = false)
        assertFalse(deleted.canDelete)
    }

    @Test
    fun motivosConEtiqueta() {
        assertEquals("Datos de un menor", ReportReason.labelOf("DATOS_MENOR"))
        assertEquals(5, ReportReason.entries.size)
    }
}
