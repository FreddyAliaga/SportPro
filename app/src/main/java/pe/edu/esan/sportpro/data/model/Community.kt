package pe.edu.esan.sportpro.data.model

import java.util.Date

// US-013 · Comunidad: publicaciones, comentarios, "Me gusta", reportes, moderación y bloqueo.
// PRIVACIDAD: solo texto (sin fotos), sin celulares ni correos, y nunca datos de jugadores ni de partidos
// (salvo el resumen del partido de la US-015: solo en 'Mi academia' y sin nombres ni dorsales).
// Solo participan usuarios verificados (correo verificado + cuenta activa en una academia, RN-017).
// Los menores no tienen cuenta, así que no participan.

// Estado de una publicación, un comentario o un aviso de prueba (US-014)
object ContentStatus {
    const val VISIBLE = "VISIBLE"
    const val HIDDEN = "OCULTO"       // 3 reportes (RN-019) o "Mantener oculto" del ADM
    const val DELETED = "ELIMINADO"   // lo eliminó su autor o el ADM: no se borra, se vacía el texto
}

// Quién ve una publicación
object PostVisibility {
    const val ACADEMY = "ACADEMIA"    // solo los miembros activos de la academia del autor
    const val PUBLIC = "PUBLICA"      // los usuarios verificados de TODAS las academias
}

// Tipo de publicación: texto, o el resumen del partido con IA (US-015), siempre con visibilidad ACADEMIA.
// Un resumen compartido no se edita (la regla lo impide): su autor solo lo elimina.
object PostKind {
    const val TEXT = "TEXTO"
    const val MATCH_SUMMARY = "RESUMEN_PARTIDO"
}

// US-015: ID fijo de un resumen compartido (una sola vez por resumen; la regla lo exige)
fun summaryPostId(matchId: String, summaryNumber: Int) = "RESUMEN_${matchId}_$summaryNumber"

// El resumen tiene hasta 5 000 caracteres; con el título cabe en 5 200 (la regla tiene el mismo límite)
const val SUMMARY_POST_TEXT_MAX = 5_200

// Si ya se compartió, la regla rechaza la escritura (no se puede preguntar antes si existe)
const val SUMMARY_SHARE_DENIED_MESSAGE =
    "No se pudo compartir. Si ya lo compartiste, lo encontrarás en Comunidad › Mi academia."
const val SUMMARY_SHARED_MESSAGE = "¡Listo! El resumen ya está en Comunidad › Mi academia."

// Publicación: communityPosts/{postId}
data class CommunityPost(
    val id: String = "",
    val academyId: String = "",
    val academyName: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val authorRole: String = "",
    val text: String = "",
    val visibility: String = PostVisibility.ACADEMY,
    val kind: String = PostKind.TEXT,
    val status: String = ContentStatus.VISIBLE,
    val edited: Boolean = false,
    val likeCount: Int = 0,
    val reportCount: Int = 0,
    val createdAt: Date? = null
) {
    val isPublic: Boolean get() = visibility == PostVisibility.PUBLIC
    val isVisible: Boolean get() = status == ContentStatus.VISIBLE
    val isMatchSummary: Boolean get() = kind == PostKind.MATCH_SUMMARY   // US-015: no se edita
}

// Comentario: communityPosts/{postId}/comments/{commentId}
// academyId = la academia de quien COMENTA (la modera su ADM); puede ser otra en una publicación 'Pública'.
data class CommunityComment(
    val id: String = "",
    val postId: String = "",
    val academyId: String = "",
    val academyName: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val authorRole: String = "",
    val text: String = "",
    val status: String = ContentStatus.VISIBLE,
    val edited: Boolean = false,
    val reportCount: Int = 0,
    val createdAt: Date? = null
) {
    val isVisible: Boolean get() = status == ContentStatus.VISIBLE
}

// "Rol · Nombre" del autor que se muestra en las tarjetas
fun roleNameOf(role: String): String = when (role) {
    "ADM" -> "Administrador"
    "DT" -> "Entrenador"
    "JUG" -> "Jugador"
    "PAD" -> "Apoderado"
    else -> role
}

// Iniciales del autor para su insignia ("Carmen López" -> "CL"), igual que UserProfile.initials
fun initialsOf(name: String): String =
    name.trim().split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

// ---------------------------------------------------------------- Textos: límites y contacto

const val POST_TEXT_MAX = 1000
const val COMMENT_TEXT_MAX = 500
const val FEED_PAGE_SIZE = 20L

// Patrón de celular o correo. Es EXACTAMENTE el mismo que usa firestore.rules (communityContactPattern) con
// matches('(?s).*(' + patrón + ').*'). Solo usa cosas que entienden Kotlin y las reglas (sin "\" ni lookbehind).
//  - Celular peruano: 9 dígitos que empiezan con 9, con o sin un espacio, punto o guion entre dígitos, y con +51
//    delante o sin él (987654321, 987 654 321, 987-654-321, +51987654321). No debe estar pegado a otros dígitos.
//  - Correo: algo@algo.dominio
// Límite: no detecta números escritos con palabras ("nueve ocho siete…") ni correos con "arroba".
const val CONTACT_PATTERN =
    "(^|[^0-9]|51)9[ .-]?[0-9][ .-]?[0-9][ .-]?[0-9][ .-]?[0-9][ .-]?[0-9][ .-]?[0-9][ .-]?[0-9][ .-]?[0-9]([^0-9]|$)" +
        "|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,}"

private val CONTACT_REGEX = Regex("(?s).*($CONTACT_PATTERN).*")

// true = el texto tiene un número de celular o un correo
fun containsPhoneOrEmail(text: String): Boolean = CONTACT_REGEX.matches(text)

const val CONTACT_NOT_ALLOWED = "Tu publicación no puede incluir números de celular ni correos."

// Error de una publicación (null = se puede publicar)
fun validatePostText(text: String): String? =
    validateCommunityText(text, POST_TEXT_MAX, "Escribe tu publicación.", CONTACT_NOT_ALLOWED)

// Error de un comentario (null = se puede comentar)
fun validateCommentText(text: String): String? =
    validateCommunityText(text, COMMENT_TEXT_MAX, "Escribe tu comentario.",
        "Tu comentario no puede incluir números de celular ni correos.")

// Se guarda el texto sin espacios al inicio ni al final (el límite se cuenta así, igual que en la regla)
private fun validateCommunityText(text: String, max: Int, emptyMessage: String, contactMessage: String): String? = when {
    text.isBlank() -> emptyMessage
    text.trim().length > max -> "Usa como máximo $max caracteres."
    containsPhoneOrEmail(text) -> contactMessage
    else -> null
}

// ---------------------------------------------------------------- Reportes y moderación (RN-019, sin IA: RN-020)

// Motivos de un reporte (no se escribe texto libre: así no se cuelan datos personales)
enum class ReportReason(val code: String, val label: String) {
    OFFENSIVE("OFENSIVO", "Contenido ofensivo"),
    FALSE_INFO("FALSA", "Información falsa"),
    MISLEADING_TRIAL("CONVOCATORIA_ENGANOSA", "Convocatoria engañosa"),
    MINOR_DATA("DATOS_MENOR", "Datos de un menor"),
    OTHER("OTRO", "Otro");

    companion object {
        fun labelOf(code: String): String = entries.firstOrNull { it.code == code }?.label ?: code
    }
}

// Con 3 reportes el contenido se oculta solo (RN-019)
const val REPORTS_TO_HIDE = 3

// Estado después de sumar un reporte (la regla exige lo mismo)
fun statusAfterReport(currentStatus: String, newCount: Int): String =
    if (newCount >= REPORTS_TO_HIDE) ContentStatus.HIDDEN else currentStatus

// Qué se reportó. El ID del caso es fijo por contenido: un caso por publicación, comentario o aviso.
object ReportContentType {
    const val POST = "POST"
    const val COMMENT = "COMMENT"
    const val TRIAL = "AVISO"
}

fun postCaseId(postId: String) = "POST_$postId"
fun commentCaseId(postId: String, commentId: String) = "COMMENT_${postId}_$commentId"
fun trialCaseId(noticeId: String) = "AVISO_$noticeId"

// Caso de la bandeja del ADM: reportCases/{caseId}. academyId = la academia del AUTOR del contenido.
// El contador de reportes vive en el contenido (no aquí).
data class ReportCase(
    val id: String = "",
    val contentType: String = "",
    val postId: String = "",
    val commentId: String = "",
    val noticeId: String = "",
    val academyId: String = "",
    val authorUid: String = "",
    val authorName: String = "",
    val lastAction: String = "",
    val lastReportAt: Date? = null,
    val lastActionAt: Date? = null
)

// Acciones del ADM (cada una queda registrada en reportCases/{caseId}/actions/{id})
object ModerationAction {
    const val RESTORE = "RESTAURAR"
    const val KEEP_HIDDEN = "MANTENER_OCULTO"
    const val DELETE = "ELIMINAR"
    const val BLOCK = "BLOQUEAR"
    const val UNBLOCK = "DESBLOQUEAR"   // solo en communityBlocks/{uid}/actions

    fun labelOf(action: String): String = when (action) {
        RESTORE -> "Restaurado"
        KEEP_HIDDEN -> "Se mantiene oculto"
        DELETE -> "Eliminado"
        BLOCK -> "Bloqueo aplicado"
        UNBLOCK -> "Bloqueo quitado"
        else -> action
    }
}

// Registro de una acción
data class ModerationLog(
    val id: String = "",
    val action: String = "",
    val reason: String = "",
    val byName: String = "",
    val at: Date? = null
)

// Qué acciones puede hacer el ADM con un contenido (las mismas condiciones que la regla).
// El ADM autor del contenido no puede restaurar lo suyo ni bloquearse: solo eliminarlo.
data class ModerationOptions(
    val canRestore: Boolean,
    val canKeepHidden: Boolean,
    val canDelete: Boolean,
    val canBlock: Boolean
)

fun moderationOptions(contentStatus: String, authorUid: String, adminUid: String, authorAlreadyBlocked: Boolean): ModerationOptions {
    val own = authorUid == adminUid
    return ModerationOptions(
        canRestore = contentStatus == ContentStatus.HIDDEN && !own,
        canKeepHidden = contentStatus == ContentStatus.HIDDEN,
        canDelete = contentStatus != ContentStatus.DELETED,
        canBlock = !own && !authorAlreadyBlocked
    )
}

// Bloqueo de la comunidad: communityBlocks/{uid}. Nunca se borra (quitar = active false).
// Solo lo leen la persona bloqueada (para ver el motivo) y el ADM de su academia. Nunca dice quién reportó.
data class CommunityBlock(
    val uid: String = "",
    val academyId: String = "",
    val active: Boolean = false,
    val reason: String = "",
    val updatedAt: Date? = null
)

const val MODERATION_REASON_MAX = 200

fun blockedMessage(reason: String) = "Tu cuenta no puede publicar en la comunidad: $reason"
