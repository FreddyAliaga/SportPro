package pe.edu.esan.sportpro.data.remote

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.ContentStatus
import pe.edu.esan.sportpro.data.model.MODERATION_REASON_MAX
import pe.edu.esan.sportpro.data.model.ModerationAction
import pe.edu.esan.sportpro.data.model.ModerationLog
import pe.edu.esan.sportpro.data.model.ReportCase
import pe.edu.esan.sportpro.data.model.ReportContentType
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.remote.CommunityRepository.toBlock

// Contenido reportado tal como lo ve el ADM en la bandeja (el texto o el título del aviso)
data class ReportedContent(
    val text: String,
    val status: String,
    val reportCount: Int,
    val reasons: List<String>   // códigos de los motivos (nunca quién reportó)
)

// US-013 · Bandeja de reportes del ADM y bloqueo (RN-019). Sin IA (RN-020): decide el ADM.
// Cada acción se escribe en UNA transacción junto con su registro (actions/{id}): quién, cuándo y qué.
object ModerationRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val casesRef = firestore.collection("reportCases")
    private val blocksRef = firestore.collection("communityBlocks")

    // ---------------------------------------------------------------- Lecturas

    // Casos de la academia del ADM, el último reporte primero (índice: academyId + lastReportAt)
    fun casesFlow(academyId: String): Flow<Result<List<ReportCase>>> =
        queryFlow(casesRef.whereEqualTo("academyId", academyId).orderBy("lastReportAt", Query.Direction.DESCENDING)) {
            it.toCase()
        }

    // Bloqueos ACTIVOS de la academia (dos filtros de igualdad: sin índice compuesto)
    fun activeBlocksFlow(academyId: String): Flow<Result<List<CommunityBlock>>> =
        queryFlow(blocksRef.whereEqualTo("academyId", academyId).whereEqualTo("active", true)) { it.toBlock() }

    // Registro de acciones de un caso, la más nueva primero
    fun caseActionsFlow(caseId: String): Flow<Result<List<ModerationLog>>> =
        queryFlow(casesRef.document(caseId).collection("actions").orderBy("at", Query.Direction.DESCENDING)) {
            it.toLog()
        }

    // El contenido reportado y los motivos (una lectura puntual al abrir el caso)
    suspend fun reportedContent(case: ReportCase): Result<ReportedContent> = try {
        val content = CommunityRepository.contentRef(case.toTarget()).get().await()
        val reasons = casesRef.document(case.id).collection("reports").get().await()
            .documents.mapNotNull { it.getString("reason") }
        val text = if (case.contentType == ReportContentType.TRIAL) {
            listOf(content.getString("title"), content.getString("requirements")).filterNotNull().joinToString("\n")
        } else {
            content.getString("text") ?: ""
        }
        Result.success(
            ReportedContent(
                text = text,
                status = content.getString("status") ?: ContentStatus.VISIBLE,
                reportCount = (content.getLong("reportCount") ?: 0L).toInt(),
                reasons = reasons
            )
        )
    } catch (e: Exception) {
        Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
    }

    // ---------------------------------------------------------------- Acciones del ADM

    // Restaurar, mantener oculto, eliminar o bloquear al autor. reason: obligatorio solo al bloquear
    // (es el motivo que verá la persona bloqueada; no debe decir quién reportó).
    suspend fun act(case: ReportCase, action: String, reason: String, admin: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        val cleanReason = reason.trim().take(MODERATION_REASON_MAX)
        if (action == ModerationAction.BLOCK && cleanReason.isEmpty()) {
            return Result.failure(Exception("Escribe el motivo del bloqueo: la persona lo verá."))
        }
        return try {
            val caseRef = casesRef.document(case.id)
            val contentRef = CommunityRepository.contentRef(case.toTarget())
            val actionRef = caseRef.collection("actions").document()
            firestore.runTransaction { transaction ->
                val content = transaction.get(contentRef)
                val status = content.getString("status") ?: ""
                // Segunda barrera (la regla también lo revisa)
                when (action) {
                    ModerationAction.RESTORE -> {
                        if (case.authorUid == admin.uid) CommunityRepository.abort("No puedes restaurar tu propio contenido: solo eliminarlo.")
                        if (status != ContentStatus.HIDDEN) CommunityRepository.abort("Este contenido no está oculto.")
                    }
                    ModerationAction.KEEP_HIDDEN ->
                        if (status != ContentStatus.HIDDEN) CommunityRepository.abort("Este contenido no está oculto.")
                    ModerationAction.DELETE ->
                        if (status == ContentStatus.DELETED) CommunityRepository.abort("Este contenido ya fue eliminado.")
                    ModerationAction.BLOCK ->
                        if (case.authorUid == admin.uid) CommunityRepository.abort("No puedes bloquearte a ti mismo.")
                }

                // 1) El contenido
                when (action) {
                    ModerationAction.RESTORE -> transaction.update(contentRef, mapOf(
                        "status" to ContentStatus.VISIBLE,
                        "reportCount" to 0,
                        "moderationActionId" to actionRef.id
                    ))
                    ModerationAction.DELETE -> transaction.update(contentRef,
                        if (case.contentType == ReportContentType.TRIAL) {
                            mapOf("status" to ContentStatus.DELETED, "moderationActionId" to actionRef.id)
                        } else {
                            mapOf("status" to ContentStatus.DELETED, "text" to "", "moderationActionId" to actionRef.id)
                        }
                    )
                }
                // 2) El bloqueo del autor (con su propio registro)
                if (action == ModerationAction.BLOCK) {
                    writeBlock(transaction, case.authorUid, case.academyId, active = true, reason = cleanReason,
                        caseId = case.id, admin = admin)
                }
                // 3) El registro de la acción y el caso
                transaction.set(actionRef, hashMapOf(
                    "action" to action,
                    "reason" to if (action == ModerationAction.BLOCK) cleanReason else "",
                    "by" to admin.uid,
                    "byName" to admin.name,
                    "at" to FieldValue.serverTimestamp()
                ))
                transaction.update(caseRef, mapOf(
                    "lastAction" to action,
                    "lastActionAt" to FieldValue.serverTimestamp(),
                    "lastActionId" to actionRef.id
                ))
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(CommunityRepository.abortedMessage(e)))
        }
    }

    // Quitar el bloqueo (queda registrado en communityBlocks/{uid}/actions)
    suspend fun unblock(uid: String, academyId: String, admin: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            firestore.runTransaction { transaction ->
                writeBlock(transaction, uid, academyId, active = false, reason = "", caseId = "", admin = admin)
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(CommunityRepository.abortedMessage(e)))
        }
    }

    // communityBlocks/{uid} + communityBlocks/{uid}/actions/{id} en la misma transacción
    private fun writeBlock(
        transaction: com.google.firebase.firestore.Transaction,
        uid: String,
        academyId: String,
        active: Boolean,
        reason: String,
        caseId: String,
        admin: UserProfile
    ) {
        val blockRef = blocksRef.document(uid)
        val logRef = blockRef.collection("actions").document()
        transaction.set(blockRef, hashMapOf(
            "academyId" to academyId,
            "active" to active,
            "reason" to reason,
            "updatedAt" to FieldValue.serverTimestamp(),
            "lastActionId" to logRef.id
        ))
        transaction.set(logRef, hashMapOf(
            "action" to if (active) ModerationAction.BLOCK else ModerationAction.UNBLOCK,
            "reason" to reason,
            "caseId" to caseId,
            "by" to admin.uid,
            "byName" to admin.name,
            "at" to FieldValue.serverTimestamp()
        ))
    }

    // ---------------------------------------------------------------- Conversión

    private fun ReportCase.toTarget() = ReportTarget(contentType, postId, commentId, noticeId)

    private fun DocumentSnapshot.toCase() = ReportCase(
        id = id,
        contentType = getString("contentType") ?: "",
        postId = getString("postId") ?: "",
        commentId = getString("commentId") ?: "",
        noticeId = getString("noticeId") ?: "",
        academyId = getString("academyId") ?: "",
        authorUid = getString("authorUid") ?: "",
        authorName = getString("authorName") ?: "",
        lastAction = getString("lastAction") ?: "",
        lastReportAt = getTimestamp("lastReportAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        lastActionAt = getTimestamp("lastActionAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )

    private fun DocumentSnapshot.toLog() = ModerationLog(
        id = id,
        action = getString("action") ?: "",
        reason = getString("reason") ?: "",
        byName = getString("byName") ?: "",
        at = getTimestamp("at", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )
}
