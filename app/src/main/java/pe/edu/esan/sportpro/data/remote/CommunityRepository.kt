package pe.edu.esan.sportpro.data.remote

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.COMMENT_TEXT_MAX
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.CommunityComment
import pe.edu.esan.sportpro.data.model.CommunityPost
import pe.edu.esan.sportpro.data.model.ContentStatus
import pe.edu.esan.sportpro.data.model.FEED_PAGE_SIZE
import pe.edu.esan.sportpro.data.model.POST_TEXT_MAX
import pe.edu.esan.sportpro.data.model.PostKind
import pe.edu.esan.sportpro.data.model.PostVisibility
import pe.edu.esan.sportpro.data.model.PrivacyTexts
import pe.edu.esan.sportpro.data.model.ReportContentType
import pe.edu.esan.sportpro.data.model.ReportReason
import pe.edu.esan.sportpro.data.model.SUMMARY_POST_TEXT_MAX
import pe.edu.esan.sportpro.data.model.SUMMARY_SHARE_DENIED_MESSAGE
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.commentCaseId
import pe.edu.esan.sportpro.data.model.summaryPostId
import pe.edu.esan.sportpro.data.model.postCaseId
import pe.edu.esan.sportpro.data.model.statusAfterReport
import pe.edu.esan.sportpro.data.model.trialCaseId

// Pestañas del feed
enum class FeedScope { ACADEMY, PUBLIC }

// Una página del feed (de 20 en 20). last = el último documento, para pedir la siguiente con startAfter.
data class FeedPage(
    val posts: List<CommunityPost>,
    val likedIds: Set<String>,
    val last: DocumentSnapshot?,
    val hasMore: Boolean
)

// Qué se reporta (publicación, comentario o aviso de prueba)
data class ReportTarget(val type: String, val postId: String = "", val commentId: String = "", val noticeId: String = "") {
    val caseId: String
        get() = when (type) {
            ReportContentType.POST -> postCaseId(postId)
            ReportContentType.COMMENT -> commentCaseId(postId, commentId)
            else -> trialCaseId(noticeId)
        }
}

// US-013 · Comunidad: publicaciones, comentarios, "Me gusta", reportes y el bloqueo propio.
// Todas las escrituras son TRANSACCIONES con await() (exigen conexión): así los contadores (Me gusta y reportes)
// se suman bien aunque dos personas toquen a la vez, y la regla comprueba cada +1 / -1.
object CommunityRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val postsRef = firestore.collection("communityPosts")
    private val casesRef = firestore.collection("reportCases")

    private fun postRef(postId: String) = postsRef.document(postId)
    private fun commentsRef(postId: String) = postRef(postId).collection("comments")
    private fun likeRef(postId: String, uid: String) = postRef(postId).collection("likes").document(uid)
    private fun blockRef(uid: String) = firestore.collection("communityBlocks").document(uid)

    // ---------------------------------------------------------------- Lecturas

    // Una página del feed, más nuevas primero (siempre status == VISIBLE: la regla lo exige).
    //  - "Mi academia": las de mi academia (Academia y Pública)
    //  - "Pública": las públicas de todas las academias
    // Necesita los índices compuestos (academyId/visibility + status + createdAt), ver README.
    // También trae, en paralelo, si ya di "Me gusta" a cada una (1 lectura por publicación).
    suspend fun feedPage(scope: FeedScope, profile: UserProfile, after: DocumentSnapshot?): Result<FeedPage> = try {
        var query: Query = when (scope) {
            FeedScope.ACADEMY -> postsRef.whereEqualTo("academyId", profile.academyId)
            FeedScope.PUBLIC -> postsRef.whereEqualTo("visibility", PostVisibility.PUBLIC)
        }
            .whereEqualTo("status", ContentStatus.VISIBLE)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(FEED_PAGE_SIZE)
        if (after != null) query = query.startAfter(after)
        val snapshot = query.get().await()
        val posts = snapshot.documents.map { it.toPost() }
        val liked = coroutineScope {
            posts.map { post ->
                async { if (likeRef(post.id, profile.uid).get().await().exists()) post.id else null }
            }.awaitAll().filterNotNull().toSet()
        }
        Result.success(FeedPage(posts, liked, snapshot.documents.lastOrNull(), snapshot.size() >= FEED_PAGE_SIZE))
    } catch (e: Exception) {
        Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
    }

    // Una publicación (detalle con sus comentarios)
    fun postFlow(postId: String): Flow<Result<CommunityPost>> =
        documentFlow(postRef(postId), "Esta publicación ya no está disponible.") { it.toPost() }

    // ¿Ya di "Me gusta"?
    fun myLikeFlow(postId: String, uid: String): Flow<Result<Boolean?>> =
        optionalDocumentFlow(likeRef(postId, uid)) { true }

    // Comentarios visibles, del más antiguo al más nuevo (índice: status + createdAt)
    fun commentsFlow(postId: String): Flow<Result<List<CommunityComment>>> =
        queryFlow(
            commentsRef(postId).whereEqualTo("status", ContentStatus.VISIBLE)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limit(200)
        ) { it.toComment(postId) }

    // Mi bloqueo (null = nunca me bloquearon). Si está activo, la app muestra el motivo.
    fun myBlockFlow(uid: String): Flow<Result<CommunityBlock?>> =
        optionalDocumentFlow(blockRef(uid)) { it.toBlock() }

    // ---------------------------------------------------------------- Publicaciones

    suspend fun publishPost(text: String, visibility: String, profile: UserProfile): Result<Unit> =
        write {
            val ref = postsRef.document()
            firestore.runTransaction { transaction ->
                transaction.set(ref, hashMapOf(
                    "academyId" to profile.academyId,
                    "academyName" to profile.academyName,
                    "authorUid" to profile.uid,
                    "authorName" to profile.name,
                    "authorRole" to profile.role,
                    "text" to text.trim().take(POST_TEXT_MAX),
                    "visibility" to visibility,
                    "kind" to PostKind.TEXT,
                    "status" to ContentStatus.VISIBLE,
                    "edited" to false,
                    "likeCount" to 0,
                    "reportCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ))
            }.await()
        }

    // US-015: compartir el resumen PUBLICADO de un partido (solo el DT del equipo; la regla lo revisa).
    // Visibilidad SIEMPRE 'ACADEMIA'. ID fijo RESUMEN_{matchId}_{n}: una sola vez por resumen. No se lee antes
    // (la regla de lectura no deja preguntar por una publicación que no existe): si ya existía, la regla rechaza
    // la escritura y se avisa dónde encontrarla.
    suspend fun shareSummary(matchId: String, summaryNumber: Int, text: String, profile: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val ref = postsRef.document(summaryPostId(matchId, summaryNumber))
            firestore.runTransaction { transaction ->
                transaction.set(ref, hashMapOf(
                    "academyId" to profile.academyId,
                    "academyName" to profile.academyName,
                    "authorUid" to profile.uid,
                    "authorName" to profile.name,
                    "authorRole" to profile.role,
                    "text" to text.trim().take(SUMMARY_POST_TEXT_MAX),
                    "visibility" to PostVisibility.ACADEMY,
                    "kind" to PostKind.MATCH_SUMMARY,
                    "status" to ContentStatus.VISIBLE,
                    "edited" to false,
                    "likeCount" to 0,
                    "reportCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "matchId" to matchId,
                    "summaryNumber" to summaryNumber
                ))
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            val denied = generateSequence<Throwable>(e) { it.cause }
                .any { it is FirebaseFirestoreException && it.code == FirebaseFirestoreException.Code.PERMISSION_DENIED }
            Result.failure(Exception(if (denied) SUMMARY_SHARE_DENIED_MESSAGE else abortedMessage(e)))
        }
    }

    // Editar: solo el texto, con la marca "editado"
    suspend fun editPost(postId: String, text: String): Result<Unit> =
        editText(postRef(postId), text.trim().take(POST_TEXT_MAX))

    // Eliminar lo mío: ELIMINADO con el texto vacío (no se borra el documento)
    suspend fun deletePost(postId: String): Result<Unit> = deleteOwn(postRef(postId))

    // "Me gusta" / quitarlo, en una transacción: el contador sube o baja junto con mi documento likes/{uid}
    suspend fun toggleLike(postId: String, uid: String): Result<Boolean> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val liked = firestore.runTransaction { transaction ->
                val post = transaction.get(postRef(postId))
                val like = transaction.get(likeRef(postId, uid))
                if (post.getString("status") != ContentStatus.VISIBLE) abort("Esta publicación ya no está disponible.")
                val count = (post.getLong("likeCount") ?: 0L).toInt()
                if (like.exists()) {
                    transaction.delete(likeRef(postId, uid))
                    transaction.update(postRef(postId), "likeCount", count - 1)
                    false
                } else {
                    transaction.set(likeRef(postId, uid), hashMapOf("createdAt" to FieldValue.serverTimestamp()))
                    transaction.update(postRef(postId), "likeCount", count + 1)
                    true
                }
            }.await()
            Result.success(liked)
        } catch (e: Exception) {
            Result.failure(Exception(abortedMessage(e)))
        }
    }

    // ---------------------------------------------------------------- Comentarios

    suspend fun addComment(postId: String, text: String, profile: UserProfile): Result<Unit> =
        write {
            val ref = commentsRef(postId).document()
            firestore.runTransaction { transaction ->
                transaction.set(ref, hashMapOf(
                    "postId" to postId,
                    "academyId" to profile.academyId,
                    "academyName" to profile.academyName,
                    "authorUid" to profile.uid,
                    "authorName" to profile.name,
                    "authorRole" to profile.role,
                    "text" to text.trim().take(COMMENT_TEXT_MAX),
                    "status" to ContentStatus.VISIBLE,
                    "edited" to false,
                    "reportCount" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ))
            }.await()
        }

    // Si la publicación se ocultó o se eliminó mientras tanto, la regla rechaza la edición (exige que la publicación
    // siga visible). Como quien comenta no siempre puede leer una publicación oculta, ese "permiso denegado" se
    // explica con un mensaje claro en vez del genérico.
    suspend fun editComment(postId: String, commentId: String, text: String): Result<Unit> =
        editText(commentsRef(postId).document(commentId), text.trim().take(COMMENT_TEXT_MAX)).recoverCatching { e ->
            throw if (e.message == PrivacyTexts.PERMISSION_DENIED) Exception(POST_NOT_VISIBLE_MESSAGE) else e
        }

    const val POST_NOT_VISIBLE_MESSAGE = "Esta publicación ya no está visible: no se puede editar."

    suspend fun deleteComment(postId: String, commentId: String): Result<Unit> =
        deleteOwn(commentsRef(postId).document(commentId))

    // ---------------------------------------------------------------- Reportar (RN-019)

    // En UNA transacción:
    //  1) mi reporte reportCases/{caso}/reports/{mi uid} (una sola vez por contenido),
    //  2) el contador del contenido +1 y, si llega a 3, queda OCULTO,
    //  3) el caso de la bandeja del ADM (se crea con el primer reporte; después solo cambia la hora del último).
    suspend fun report(target: ReportTarget, reason: ReportReason, uid: String): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val caseRef = casesRef.document(target.caseId)
            val myReportRef = caseRef.collection("reports").document(uid)
            val contentRef = contentRef(target)
            firestore.runTransaction { transaction ->
                // Primero se lee todo y después se escribe
                val content = transaction.get(contentRef)
                val case = transaction.get(caseRef)
                val mine = transaction.get(myReportRef)
                if (mine.exists()) abort("Ya reportaste este contenido. Gracias por avisarnos.")
                if (!content.exists() || content.getString("status") != ContentStatus.VISIBLE) {
                    abort("Este contenido ya no está disponible.")
                }
                val authorUid = content.getString(if (target.type == ReportContentType.TRIAL) "createdBy" else "authorUid") ?: ""
                if (authorUid == uid) abort("No puedes reportar algo que tú publicaste.")

                val newCount = (content.getLong("reportCount") ?: 0L).toInt() + 1
                transaction.set(myReportRef, hashMapOf(
                    "reason" to reason.code,
                    "createdAt" to FieldValue.serverTimestamp()
                ))
                transaction.update(contentRef, mapOf(
                    "reportCount" to newCount,
                    "status" to statusAfterReport(ContentStatus.VISIBLE, newCount)
                ))
                if (case.exists()) {
                    transaction.update(caseRef, "lastReportAt", FieldValue.serverTimestamp())
                } else {
                    transaction.set(caseRef, hashMapOf(
                        "contentType" to target.type,
                        "postId" to target.postId,
                        "commentId" to target.commentId,
                        "noticeId" to target.noticeId,
                        "academyId" to (content.getString("academyId") ?: ""),
                        "authorUid" to authorUid,
                        "authorName" to (content.getString(
                            if (target.type == ReportContentType.TRIAL) "createdByName" else "authorName") ?: ""),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "lastReportAt" to FieldValue.serverTimestamp()
                    ))
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(abortedMessage(e)))
        }
    }

    // Documento del contenido reportado (lo usa también la moderación)
    fun contentRef(target: ReportTarget): DocumentReference = when (target.type) {
        ReportContentType.POST -> postRef(target.postId)
        ReportContentType.COMMENT -> commentsRef(target.postId).document(target.commentId)
        else -> firestore.collection("trialNotices").document(target.noticeId)
    }

    // ---------------------------------------------------------------- Ayudas

    private suspend fun write(block: suspend () -> Unit): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            block()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(abortedMessage(e)))
        }
    }

    private suspend fun editText(ref: DocumentReference, text: String): Result<Unit> = write {
        firestore.runTransaction { transaction ->
            val current = transaction.get(ref)
            if (current.getString("status") != ContentStatus.VISIBLE) abort("Ya no se puede editar: está oculto o eliminado.")
            transaction.update(ref, mapOf(
                "text" to text,
                "edited" to true,
                "updatedAt" to FieldValue.serverTimestamp()
            ))
        }.await()
    }

    private suspend fun deleteOwn(ref: DocumentReference): Result<Unit> = write {
        firestore.runTransaction { transaction ->
            val current = transaction.get(ref)
            if (current.getString("status") == ContentStatus.DELETED) return@runTransaction
            transaction.update(ref, mapOf(
                "status" to ContentStatus.DELETED,
                "text" to "",
                "updatedAt" to FieldValue.serverTimestamp()
            ))
        }.await()
    }

    // Detiene una transacción con un mensaje para la persona (mismo estilo que MatchEventRepository:
    // friendlyMessage muestra el texto tal cual)
    internal fun abort(message: String): Nothing = throw IllegalStateException(message)

    internal fun abortedMessage(e: Exception): String = FirebaseAuthManager.friendlyMessage(e)

    internal fun DocumentSnapshot.toPost() = CommunityPost(
        id = id,
        academyId = getString("academyId") ?: "",
        academyName = getString("academyName") ?: "",
        authorUid = getString("authorUid") ?: "",
        authorName = getString("authorName") ?: "",
        authorRole = getString("authorRole") ?: "",
        text = getString("text") ?: "",
        visibility = getString("visibility") ?: PostVisibility.ACADEMY,
        kind = getString("kind") ?: PostKind.TEXT,
        status = getString("status") ?: ContentStatus.VISIBLE,
        edited = getBoolean("edited") ?: false,
        likeCount = (getLong("likeCount") ?: 0L).toInt(),
        reportCount = (getLong("reportCount") ?: 0L).toInt(),
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )

    internal fun DocumentSnapshot.toComment(postId: String) = CommunityComment(
        id = id,
        postId = postId,
        academyId = getString("academyId") ?: "",
        academyName = getString("academyName") ?: "",
        authorUid = getString("authorUid") ?: "",
        authorName = getString("authorName") ?: "",
        authorRole = getString("authorRole") ?: "",
        text = getString("text") ?: "",
        status = getString("status") ?: ContentStatus.VISIBLE,
        edited = getBoolean("edited") ?: false,
        reportCount = (getLong("reportCount") ?: 0L).toInt(),
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )

    internal fun DocumentSnapshot.toBlock() = CommunityBlock(
        uid = id,
        academyId = getString("academyId") ?: "",
        active = getBoolean("active") ?: false,
        reason = getString("reason") ?: "",
        updatedAt = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )
}
