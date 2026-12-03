package pe.edu.esan.sportpro.data.remote

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.ANNOUNCEMENT_RECIPIENTS_MAX
import pe.edu.esan.sportpro.data.model.Announcement
import pe.edu.esan.sportpro.data.model.AnnouncementForm
import pe.edu.esan.sportpro.data.model.AnnouncementScope
import pe.edu.esan.sportpro.data.model.NoticeRecipient
import pe.edu.esan.sportpro.data.model.Team
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.announcementNotice

// US-012 · Anuncios internos: announcements/{id}. Publicar exige conexión (transacción con await()).
// Después la app escribe una notificación por destinatario con NotificationRepository (ID fijo ANUNCIO_{id}_{uid}).
object AnnouncementRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val announcementsRef = firestore.collection("announcements")

    // ---------------------------------------------------------------- Lecturas (listeners)

    // Los anuncios que me llegaron (o que publiqué). Un filtro array-contains: sin índice compuesto.
    fun myAnnouncementsFlow(uid: String): Flow<Result<List<Announcement>>> =
        queryFlow(announcementsRef.whereArrayContains("recipientUids", uid)) { it.toAnnouncement() }

    // Todos los de la academia (ADM)
    fun academyAnnouncementsFlow(academyId: String): Flow<Result<List<Announcement>>> =
        queryFlow(announcementsRef.whereEqualTo("academyId", academyId)) { it.toAnnouncement() }

    fun announcementFlow(announcementId: String): Flow<Result<Announcement>> =
        documentFlow(announcementsRef.document(announcementId), "No encontramos este anuncio.") { it.toAnnouncement() }

    // ---------------------------------------------------------------- Publicar (DT o ADM)

    // Resultado: el anuncio se guardó; noticeError != null si no se pudo avisar a todos (el anuncio ya se ve en la
    // lista de cada destinatario, y se puede reintentar el aviso sin duplicar).
    data class PublishResult(val announcement: Announcement, val noticeError: String?)

    // Usar con el formulario ya validado. recipients = announcementRecipients(...) (nunca incluye al autor).
    suspend fun publish(
        profile: UserProfile,
        form: AnnouncementForm,
        team: Team?,
        recipients: List<NoticeRecipient>
    ): Result<PublishResult> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        if (recipients.isEmpty()) {
            return Result.failure(Exception("Aún no hay personas con cuenta para recibir este anuncio."))
        }
        val recipientUids = (recipients.map { it.uid } + profile.uid).distinct()
        if (recipientUids.size > ANNOUNCEMENT_RECIPIENTS_MAX) {
            return Result.failure(Exception("Son demasiados destinatarios. Elige un equipo o una categoría."))
        }
        return try {
            val ref = announcementsRef.document()
            val announcement = Announcement(
                id = ref.id,
                academyId = profile.academyId,
                scope = form.scope,
                teamId = if (form.scope == AnnouncementScope.TEAM) team?.id.orEmpty() else "",
                teamName = if (form.scope == AnnouncementScope.TEAM) team?.name.orEmpty() else "",
                category = if (form.scope == AnnouncementScope.CATEGORY) form.category else "",
                title = form.title.trim(),
                message = form.message.trim(),
                recipientUids = recipientUids,
                createdBy = profile.uid,
                createdByName = profile.name,
                createdByRole = profile.role
            )
            firestore.runTransaction { transaction ->
                transaction.set(
                    ref,
                    hashMapOf(
                        "academyId" to announcement.academyId,
                        "scope" to announcement.scope,
                        "teamId" to announcement.teamId,
                        "teamName" to announcement.teamName,
                        "category" to announcement.category,
                        "title" to announcement.title,
                        "message" to announcement.message,
                        "recipientUids" to announcement.recipientUids,
                        "createdBy" to announcement.createdBy,
                        "createdByName" to announcement.createdByName,
                        "createdByRole" to announcement.createdByRole,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            val noticeError = sendNotices(announcement, recipients, profile).exceptionOrNull()?.message
            Result.success(PublishResult(announcement, noticeError))
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
        }
    }

    // Avisos del anuncio (también sirve para reintentar: los que ya existen se saltan)
    suspend fun sendNotices(announcement: Announcement, recipients: List<NoticeRecipient>, profile: UserProfile): Result<Unit> =
        NotificationRepository.send(
            announcement.academyId,
            recipients,
            announcementNotice(announcement),
            profile,
            chunkSize = if (announcement.scope == AnnouncementScope.CATEGORY) NotificationRepository.CHUNK_ANNOUNCEMENT_CATEGORY
            else NotificationRepository.CHUNK_ANNOUNCEMENT
        )

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.toAnnouncement() = Announcement(
        id = id,
        academyId = getString("academyId") ?: "",
        scope = getString("scope") ?: AnnouncementScope.TEAM,
        teamId = getString("teamId") ?: "",
        teamName = getString("teamName") ?: "",
        category = getString("category") ?: "",
        title = getString("title") ?: "",
        message = getString("message") ?: "",
        recipientUids = (get("recipientUids") as? List<String>).orEmpty(),
        createdBy = getString("createdBy") ?: "",
        createdByName = getString("createdByName") ?: "",
        createdByRole = getString("createdByRole") ?: "",
        // ESTIMATE: justo al publicar, la hora del servidor aún no está; se usa la estimada del teléfono
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )
}
