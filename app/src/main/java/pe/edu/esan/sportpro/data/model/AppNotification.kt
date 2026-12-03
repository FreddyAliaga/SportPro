package pe.edu.esan.sportpro.data.model

import java.util.Date

// US-012 · Bandeja de notificaciones dentro de la app (plan gratuito: sin Cloud Functions).
// notifications/{id}: la escribe la app de quien hace la acción, una por destinatario.
// PRIVACIDAD (RN-016): los textos solo llevan equipo, rival, fecha, hora, lugar o el título de un anuncio
// (nunca el motivo, la asistencia, nombres de menores, datos del jugador ni su fecha de nacimiento).
// Toda notificación de un menor la recibe su apoderado (RN-003).
//
// ID fijo para que un reintento no duplique: {tipo}_{matchId | trainingId | announcementId}_{uid del destinatario}.
// La reprogramación, la respuesta y el cambio de sesión llevan además la marca de tiempo del cambio (cada cambio
// avisa); el resumen publicado lleva el número del resumen.
data class AppNotification(
    val id: String = "",
    val recipientUid: String = "",
    val academyId: String = "",
    val type: String = "",
    val title: String = "",
    val body: String = "",
    val matchId: String = "",
    val playerId: String = "",      // jugador por el que se avisa (la regla lo usa para revisar al destinatario)
    val trainingId: String = "",    // US-005: sesión de entrenamiento
    val announcementId: String = "",// US-012: anuncio
    val read: Boolean = false,
    val createdAt: Date? = null
)

object NotificationType {
    const val CALLUP = "CONVOCATORIA"                  // al convocado (o su apoderado)
    const val CALLUP_RESPONSE = "RESPUESTA"            // al DT que creó el partido
    const val MATCH_RESCHEDULED = "PARTIDO_REPROGRAMADO"
    const val MATCH_CANCELLED = "PARTIDO_CANCELADO"
    const val TRAINING_NEW = "SESION_NUEVA"            // US-005: al jugador mayor o a los apoderados del equipo
    const val TRAINING_CHANGED = "SESION_CAMBIO"       // cambio de horario o lugar
    const val TRAINING_CANCELLED = "SESION_CANCELADA"
    const val ANNOUNCEMENT = "ANUNCIO"                 // US-012
    const val SUMMARY_PUBLISHED = "RESUMEN_PUBLICADO"  // US-015 (se conecta al unir las dos ramas)

    val MATCH_TYPES = listOf(CALLUP, CALLUP_RESPONSE, MATCH_RESCHEDULED, MATCH_CANCELLED, SUMMARY_PUBLISHED)
    val TRAINING_TYPES = listOf(TRAINING_NEW, TRAINING_CHANGED, TRAINING_CANCELLED)
}

// Una notificación por escribir (la misma para todos sus destinatarios). Lleva UNA referencia: partido,
// sesión o anuncio. idSuffix: marca de tiempo del cambio o número del resumen; "" en las demás.
data class NotificationDraft(
    val type: String,
    val title: String,
    val body: String,
    val matchId: String = "",
    val trainingId: String = "",
    val announcementId: String = "",
    val idSuffix: String = ""
) {
    private val refId: String get() = matchId.ifEmpty { trainingId.ifEmpty { announcementId } }

    fun idFor(recipientUid: String): String =
        "${type}_${refId}_$recipientUid" + if (idSuffix.isEmpty()) "" else "_$idSuffix"
}

// Un destinatario y el jugador por el que recibe el aviso ("" = DT, ADM o miembro de la academia)
data class NoticeRecipient(val uid: String, val playerId: String)

const val NOTIFICATION_TITLE_MAX = 80
const val NOTIFICATION_BODY_MAX = 160

// ---------------------------------------------------------------- Textos (sin datos sensibles)

fun newCallupNotice(match: Match) = NotificationDraft(
    type = NotificationType.CALLUP,
    title = "Tienes una nueva convocatoria",
    body = "${match.teamName} vs ${match.rival}, ${match.startsAt?.let { "el ${it.toShortDateText()} a las ${it.toMatchTimeText()}" }.orEmpty()}. Responde en Convocatorias.",
    matchId = match.id
)

// respondedAtMillis = hora de la respuesta en el servidor (cada respuesta nueva avisa)
fun callupResponseNotice(match: Match, respondedAtMillis: Long) = NotificationDraft(
    type = NotificationType.CALLUP_RESPONSE,
    title = "Hay una nueva respuesta a tu convocatoria",
    body = "${match.teamName} vs ${match.rival}${match.startsAt?.let { ", ${it.toShortDateText()}" }.orEmpty()}. Mira el resumen en el partido.",
    matchId = match.id,
    idSuffix = respondedAtMillis.toString()
)

// previousStart = fecha antes del cambio (la que conocen las familias); updatedAtMillis = hora del cambio
fun matchRescheduledNotice(match: Match, previousStart: Date, newStart: Date, updatedAtMillis: Long) = NotificationDraft(
    type = NotificationType.MATCH_RESCHEDULED,
    title = "Cambió el partido del ${previousStart.toShortDateText()}",
    body = "${match.teamName} vs ${match.rival}: ahora es el ${newStart.toShortDateText()} a las ${newStart.toMatchTimeText()}. Revisa los detalles.",
    matchId = match.id,
    idSuffix = updatedAtMillis.toString()
)

fun matchCancelledNotice(match: Match) = NotificationDraft(
    type = NotificationType.MATCH_CANCELLED,
    title = "Se canceló el partido del ${match.startsAt?.toShortDateText().orEmpty()}",
    body = "${match.teamName} vs ${match.rival}.",
    matchId = match.id
)

// US-005 · Sesiones (sin asistencia ni nombres)
fun trainingNewNotice(training: Training) = NotificationDraft(
    type = NotificationType.TRAINING_NEW,
    title = "Nueva sesión de entrenamiento",
    body = "${training.teamName}: ${training.whenAndWhereText()}.",
    trainingId = training.id
)

// previousStart = fecha antes del cambio; updatedAtMillis = hora del cambio (cada cambio avisa)
fun trainingChangedNotice(training: Training, previousStart: Date, updatedAtMillis: Long) = NotificationDraft(
    type = NotificationType.TRAINING_CHANGED,
    title = "Cambió el entrenamiento del ${previousStart.toShortDateText()}",
    body = "${training.teamName}: ahora es ${training.whenAndWhereText()}.",
    trainingId = training.id,
    idSuffix = updatedAtMillis.toString()
)

fun trainingCancelledNotice(training: Training) = NotificationDraft(
    type = NotificationType.TRAINING_CANCELLED,
    title = "Se canceló el entrenamiento del ${training.startsAt?.toShortDateText().orEmpty()}",
    body = "${training.teamName}.",
    trainingId = training.id
)

// "el 05/12 a las 16:00 en Cancha 2"
private fun Training.whenAndWhereText(): String =
    startsAt?.let { "el ${it.toShortDateText()} a las ${it.toMatchTimeText()} en $place" } ?: "en $place"

// US-012 · Anuncio: aviso genérico. El cuerpo es solo el título; el mensaje se lee dentro de la app.
fun announcementNotice(announcement: Announcement) = NotificationDraft(
    type = NotificationType.ANNOUNCEMENT,
    title = "Nuevo anuncio de ${announcement.audienceText}",
    body = announcement.title,
    announcementId = announcement.id
)

// US-015 · "Resumen publicado" (PREPARADO: se llama desde SummaryViewModel después de unir las dos ramas).
// number = número del resumen publicado (1 a 5): la regla revisa que ese resumen esté PUBLICADO.
fun summaryPublishedNotice(match: Match, number: Int) = NotificationDraft(
    type = NotificationType.SUMMARY_PUBLISHED,
    title = "Ya está el resumen del partido",
    body = "${match.teamName} vs ${match.rival}${match.startsAt?.let { ", ${it.toShortDateText()}" }.orEmpty()}. Léelo en el partido.",
    matchId = match.id,
    idSuffix = number.toString()
)

// ---------------------------------------------------------------- Destinatarios (RN-003)

// Quién recibe lo que se dirige a un convocado: sus apoderados si es menor; él mismo si es mayor con cuenta.
// Se usa la copia del convocado porque es lo que revisa la regla de notifications.
fun recipientsOf(callup: Callup): List<NoticeRecipient> =
    (if (callup.isMinor) callup.guardianIds else listOfNotNull(callup.playerUserId.ifEmpty { null }))
        .map { NoticeRecipient(it, callup.playerId) }

// Destinatarios de varios convocados, sin repetir personas (un apoderado con dos hijos recibe un aviso)
fun recipientsOf(callups: List<Callup>): List<NoticeRecipient> =
    callups.flatMap { recipientsOf(it) }.distinctBy { it.uid }
