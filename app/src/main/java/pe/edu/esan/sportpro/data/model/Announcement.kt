package pe.edu.esan.sportpro.data.model

import java.util.Date

// US-012 · Anuncios internos: announcements/{announcementId}. Nunca se editan ni se borran.
// - El ADM publica a un equipo, a una categoría o a toda la academia.
// - El DT publica a SU equipo o a toda la academia (por categoría solo el ADM: el DT no ve otros equipos).
// recipientUids sirve SOLO para que cada destinatario lea el anuncio (incluye a quien lo publica).
// La regla de cada notificación revisa al destinatario REAL (jugador y apoderados, o perfil del DT / ADM).
data class Announcement(
    val id: String = "",
    val academyId: String = "",
    val scope: String = AnnouncementScope.TEAM,
    val teamId: String = "",          // solo alcance EQUIPO
    val teamName: String = "",        // solo alcance EQUIPO
    val category: String = "",        // solo alcance CATEGORIA
    val title: String = "",
    val message: String = "",
    val recipientUids: List<String> = emptyList(),
    val createdBy: String = "",
    val createdByName: String = "",
    val createdByRole: String = "",
    val createdAt: Date? = null
) {
    // "Sub-12 A", "la categoría Sub-12" o "toda la academia"
    val audienceText: String
        get() = when (scope) {
            AnnouncementScope.TEAM -> teamName
            AnnouncementScope.CATEGORY -> "la categoría $category"
            else -> "toda la academia"
        }
}

object AnnouncementScope {
    const val TEAM = "EQUIPO"
    const val CATEGORY = "CATEGORIA"
    const val ACADEMY = "ACADEMIA"

    fun label(scope: String): String = when (scope) {
        TEAM -> "Equipo"
        CATEGORY -> "Categoría"
        ACADEMY -> "Toda la academia"
        else -> scope
    }

    // Alcances que puede elegir cada rol
    fun allowedFor(role: String): List<String> = when (role) {
        "ADM" -> listOf(TEAM, CATEGORY, ACADEMY)
        "DT" -> listOf(TEAM, ACADEMY)
        else -> emptyList()
    }
}

const val ANNOUNCEMENT_TITLE_MIN = 3
const val ANNOUNCEMENT_TITLE_MAX = 80
const val ANNOUNCEMENT_MESSAGE_MAX = 1000
const val ANNOUNCEMENT_RECIPIENTS_MAX = 500

// Lo que se escribe en "Nuevo anuncio"
data class AnnouncementForm(
    val scope: String = AnnouncementScope.TEAM,
    val teamId: String = "",
    val category: String = "",
    val title: String = "",
    val message: String = ""
)

data class AnnouncementFormErrors(
    val target: String? = null,
    val title: String? = null,
    val message: String? = null
) {
    val hasErrors: Boolean get() = listOf(target, title, message).any { it != null }
}

fun validateAnnouncementForm(form: AnnouncementForm, role: String): AnnouncementFormErrors =
    AnnouncementFormErrors(
        target = when {
            form.scope !in AnnouncementScope.allowedFor(role) -> "Elige a quién va dirigido."
            form.scope == AnnouncementScope.TEAM && form.teamId.isEmpty() -> "Elige el equipo."
            form.scope == AnnouncementScope.CATEGORY && form.category.isEmpty() -> "Elige la categoría."
            else -> null
        },
        title = when {
            form.title.trim().length < ANNOUNCEMENT_TITLE_MIN -> "Escribe un título (mínimo $ANNOUNCEMENT_TITLE_MIN letras)."
            form.title.trim().length > ANNOUNCEMENT_TITLE_MAX -> "Máximo $ANNOUNCEMENT_TITLE_MAX caracteres."
            else -> null
        },
        message = when {
            form.message.isBlank() -> "Escribe el mensaje."
            form.message.trim().length > ANNOUNCEMENT_MESSAGE_MAX -> "Máximo $ANNOUNCEMENT_MESSAGE_MAX caracteres."
            else -> null
        }
    )

// Personal con cuenta que puede recibir un anuncio de equipo o categoría (DT o ADM)
data class StaffMember(val uid: String, val role: String, val teamId: String = "", val active: Boolean = true)

// ---------------------------------------------------------------- Destinatarios (US-012, criterio 2; RN-003)

// Quién recibe lo que se dirige a un jugador: sus apoderados si es menor; él mismo si es mayor con cuenta.
// Misma lógica que recipientsOf(callup) y que la regla de notifications (con el jugador REAL).
fun recipientsOf(player: Player): List<NoticeRecipient> =
    (if (player.isMinor) player.guardianIds else listOfNotNull(player.userId.ifEmpty { null }))
        .map { NoticeRecipient(it, player.id) }

// Destinatarios de un anuncio, sin repetir personas y nunca quien lo publica:
// - Equipo o categoría (teamIds = equipos del alcance): jugadores ACTIVOS de esos equipos (mayores con cuenta y
//   los apoderados de cada menor), el DT de cada uno de esos equipos y el ADM.
// - Toda la academia: todos los miembros activos del directorio (members).
// Un apoderado con dos hijos recibe un solo aviso (con el primero de sus jugadores).
fun announcementRecipients(
    scope: String,
    teamIds: Set<String>,
    players: List<Player>,
    staff: List<StaffMember>,
    members: List<AcademyMember>,
    authorUid: String
): List<NoticeRecipient> {
    val all = if (scope == AnnouncementScope.ACADEMY) {
        members.filter { it.isActive }.map { NoticeRecipient(it.uid, "") }
    } else {
        val family = players.filter { it.active && it.teamId in teamIds }.flatMap { recipientsOf(it) }
        val coaches = staff.filter { it.active && (it.role == "ADM" || (it.role == "DT" && it.teamId in teamIds)) }
            .map { NoticeRecipient(it.uid, "") }
        family + coaches
    }
    return all.filter { it.uid.isNotBlank() && it.uid != authorUid }.distinctBy { it.uid }
}

// Equipos que entran en el alcance (activos)
fun teamsInScope(scope: String, teamId: String, category: String, teams: List<Team>): List<Team> = when (scope) {
    AnnouncementScope.TEAM -> teams.filter { it.active && it.id == teamId }
    AnnouncementScope.CATEGORY -> teams.filter { it.active && it.category == category }
    else -> teams.filter { it.active }
}
