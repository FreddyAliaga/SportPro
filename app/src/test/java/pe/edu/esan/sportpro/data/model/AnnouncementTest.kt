package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// US-012 · Pruebas de los destinatarios de un anuncio (RN-003) y de los textos sin datos sensibles (RN-016).
// Datos ficticios (Academia Los Cóndores). Se corren con: gradlew testDebugUnitTest
class AnnouncementTest {

    // Sub-12 A (t1) y Sub-12 B (t2) son de la categoría Sub-12; Sub-15 (t3) no
    private val teams = listOf(
        Team(id = "t1", name = "Sub-12 A", category = "Sub-12"),
        Team(id = "t2", name = "Sub-12 B", category = "Sub-12"),
        Team(id = "t3", name = "Sub-15", category = "Sub-15"),
        Team(id = "t4", name = "Sub-12 C", category = "Sub-12", active = false)
    )

    // Mateo (menor, apoderada Carmen), Lucía (menor, apoderados Carmen y Jorge), Pedro (mayor con cuenta),
    // Iván (mayor sin cuenta), Rosa del t3 y un jugador retirado
    private val players = listOf(
        Player(id = "mateo", teamId = "t1", isMinor = true, guardianIds = listOf("carmen")),
        Player(id = "lucia", teamId = "t1", isMinor = true, guardianIds = listOf("carmen", "jorge")),
        Player(id = "pedro", teamId = "t1", isMinor = false, userId = "pedroUid"),
        Player(id = "ivan", teamId = "t1", isMinor = false, userId = ""),
        Player(id = "sofia", teamId = "t2", isMinor = true, guardianIds = listOf("ana")),
        Player(id = "retirado", teamId = "t1", isMinor = true, guardianIds = listOf("exPad"), active = false),
        Player(id = "nico", teamId = "t3", isMinor = true, guardianIds = listOf("luis"))
    )

    private val staff = listOf(
        StaffMember("carlos", "DT", "t1"),
        StaffMember("dtB", "DT", "t2"),
        StaffMember("dt15", "DT", "t3"),
        StaffMember("rosa", "ADM"),
        StaffMember("dtInactivo", "DT", "t1", active = false)
    )

    private val members = listOf(
        AcademyMember("rosa", "Rosa", "ADM", "active"),
        AcademyMember("carlos", "Carlos", "DT", "active"),
        AcademyMember("carmen", "Carmen", "PAD", "active"),
        AcademyMember("pedroUid", "Pedro", "JUG", "active"),
        AcademyMember("baja", "Baja", "PAD", "inactive")
    )

    private fun uids(list: List<NoticeRecipient>) = list.map { it.uid }.toSet()

    @Test
    fun equipo_llegaALosApoderadosDeMenores_alMayorConCuenta_alDTyAlADM_nuncaAQuienPublica() {
        val result = announcementRecipients(AnnouncementScope.TEAM, setOf("t1"), players, staff, members, authorUid = "carlos")
        assertEquals(setOf("carmen", "jorge", "pedroUid", "rosa"), uids(result))
        // Carmen tiene dos hijos en el equipo: recibe UN solo aviso
        assertEquals(1, result.count { it.uid == "carmen" })
        // Los avisos de familia llevan el jugador (la regla lo revisa con el jugador real); el del ADM no
        assertEquals("mateo", result.first { it.uid == "carmen" }.playerId)
        assertEquals("", result.first { it.uid == "rosa" }.playerId)
    }

    @Test
    fun equipo_publicadoPorElADM_incluyeAlDTDelEquipo() {
        val result = announcementRecipients(AnnouncementScope.TEAM, setOf("t1"), players, staff, members, authorUid = "rosa")
        assertEquals(setOf("carmen", "jorge", "pedroUid", "carlos"), uids(result))
        assertFalse("dtInactivo" in uids(result))
        assertFalse("exPad" in uids(result))   // el jugador retirado no cuenta
    }

    @Test
    fun categoria_soloEquiposActivosDeEsaCategoria() {
        val scopeTeams = teamsInScope(AnnouncementScope.CATEGORY, "", "Sub-12", teams)
        assertEquals(setOf("t1", "t2"), scopeTeams.map { it.id }.toSet())
        val result = announcementRecipients(AnnouncementScope.CATEGORY, scopeTeams.map { it.id }.toSet(), players, staff, members, "rosa")
        assertEquals(setOf("carmen", "jorge", "pedroUid", "ana", "carlos", "dtB"), uids(result))
        assertFalse("luis" in uids(result))
        assertFalse("dt15" in uids(result))
    }

    @Test
    fun academia_todosLosMiembrosActivos_menosQuienPublica() {
        val result = announcementRecipients(AnnouncementScope.ACADEMY, emptySet(), emptyList(), emptyList(), members, "rosa")
        assertEquals(setOf("carlos", "carmen", "pedroUid"), uids(result))
    }

    @Test
    fun soloElADMPublicaPorCategoria() {
        assertEquals(listOf(AnnouncementScope.TEAM, AnnouncementScope.ACADEMY), AnnouncementScope.allowedFor("DT"))
        assertTrue(AnnouncementScope.CATEGORY in AnnouncementScope.allowedFor("ADM"))
        assertTrue(AnnouncementScope.allowedFor("PAD").isEmpty())
        val form = AnnouncementForm(scope = AnnouncementScope.CATEGORY, category = "Sub-12", title = "Hola equipo", message = "Mensaje")
        assertEquals("Elige a quién va dirigido.", validateAnnouncementForm(form, "DT").target)
        assertNull(validateAnnouncementForm(form, "ADM").target)
    }

    @Test
    fun avisoDeAnuncio_esGenerico_soloElTitulo_sinElMensaje() {
        val announcement = Announcement(
            id = "a1", scope = AnnouncementScope.TEAM, teamName = "Sub-12 A",
            title = "Cambio de uniforme", message = "Mateo R. no podrá jugar por una lesión"
        )
        val draft = announcementNotice(announcement)
        assertEquals("Nuevo anuncio de Sub-12 A", draft.title)
        assertEquals("Cambio de uniforme", draft.body)
        assertFalse(draft.body.contains("Mateo"))
        assertEquals("ANUNCIO_a1_carmen", draft.idFor("carmen"))
    }

    @Test
    fun avisosDeSesion_sinAsistenciaNiNombres_eIdFijo() {
        val training = Training(id = "s1", teamName = "Sub-12 A", place = "Cancha 2",
            startsAt = java.util.Date(1_800_000_000_000L))
        val draft = trainingNewNotice(training)
        assertEquals("SESION_NUEVA_s1_carmen", draft.idFor("carmen"))
        assertTrue(draft.body.startsWith("Sub-12 A:"))
        assertEquals("SESION_CAMBIO_s1_carmen_123", trainingChangedNotice(training, training.startsAt!!, 123L).idFor("carmen"))
        assertEquals("SESION_CANCELADA_s1_carmen", trainingCancelledNotice(training).idFor("carmen"))
    }

    @Test
    fun avisoDeResumen_llevaElNumeroDelResumen() {
        val match = Match(id = "m1", teamName = "Sub-12 A", rival = "Real Centro")
        assertEquals("RESUMEN_PUBLICADO_m1_carmen_2", summaryPublishedNotice(match, 2).idFor("carmen"))
    }

    @Test
    fun avisosDePartido_mantienenSuIdDeSiempre() {
        val match = Match(id = "m1", teamName = "Sub-12 A", rival = "Real Centro")
        assertEquals("CONVOCATORIA_m1_carmen", newCallupNotice(match).idFor("carmen"))
        assertEquals("PARTIDO_CANCELADO_m1_carmen", matchCancelledNotice(match).idFor("carmen"))
    }
}
