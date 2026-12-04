package pe.edu.esan.sportpro.presentation.community

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import pe.edu.esan.sportpro.data.model.CommunityBlock
import pe.edu.esan.sportpro.data.model.CommunityComment
import pe.edu.esan.sportpro.data.model.CommunityPost
import pe.edu.esan.sportpro.data.model.PostVisibility
import pe.edu.esan.sportpro.data.model.ReportContentType
import pe.edu.esan.sportpro.data.model.ReportReason
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.blockedMessage
import pe.edu.esan.sportpro.data.model.validateCommentText
import pe.edu.esan.sportpro.data.model.validatePostText
import pe.edu.esan.sportpro.data.remote.CommunityRepository
import pe.edu.esan.sportpro.data.remote.FeedScope
import pe.edu.esan.sportpro.data.remote.ReportTarget

// Lo que se edita en "Nueva publicación" / "Editar publicación"
data class PostDraft(
    val postId: String = "",                       // "" = nueva
    val text: String = "",
    val visibility: String = PostVisibility.ACADEMY,
    val error: String? = null
)

// Una pestaña del feed (cada una se pagina por separado, de 20 en 20)
data class FeedTab(
    val posts: List<CommunityPost> = emptyList(),
    val liked: Set<String> = emptySet(),
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasMore: Boolean = false
)

data class CommunityUiState(
    val profile: UserProfile? = null,
    val scope: FeedScope = FeedScope.ACADEMY,
    val academyTab: FeedTab = FeedTab(),
    val publicTab: FeedTab = FeedTab(),
    val block: CommunityBlock? = null,
    val draft: PostDraft = PostDraft(),
    // Detalle de una publicación
    val selectedPostId: String = "",
    val post: CommunityPost? = null,
    val postError: String? = null,
    val liked: Boolean = false,
    val comments: List<CommunityComment> = emptyList(),
    val commentsLoaded: Boolean = false,
    val commentText: String = "",
    val commentError: String? = null,
    val editingCommentId: String = "",
    // Reportar
    val reportTarget: ReportTarget? = null,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null
) {
    val tab: FeedTab get() = if (scope == FeedScope.ACADEMY) academyTab else publicTab

    // Un bloqueo activo impide publicar, comentar, reaccionar y editar (US-013 criterio 4)
    val isBlocked: Boolean get() = block?.active == true
    val blockedText: String? get() = block?.takeIf { it.active }?.let { blockedMessage(it.reason) }
}

// US-013 · Comunidad: feed en dos pestañas ("Mi academia" y "Pública"), publicar, editar, eliminar, comentar,
// "Me gusta" y reportar. Todo lo que escribe exige conexión (transacciones).
class CommunityViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CommunityUiState())
    val uiState: StateFlow<CommunityUiState> = _uiState.asStateFlow()

    private var blockJob: Job? = null
    private var detailJobs: List<Job> = emptyList()
    private var listeningUid = ""
    // El último documento de cada pestaña (para pedir la página siguiente con startAfter)
    private val lastDoc = mutableMapOf<FeedScope, DocumentSnapshot?>()

    fun start(profile: UserProfile) {
        if (profile.uid.isEmpty()) return
        if (profile.uid == listeningUid) {
            _uiState.update { it.copy(profile = profile) }
            return
        }
        stop()
        listeningUid = profile.uid
        _uiState.value = CommunityUiState(profile = profile)
        blockJob = viewModelScope.launch {
            CommunityRepository.myBlockFlow(profile.uid).collect { result ->
                result.onSuccess { block -> _uiState.update { it.copy(block = block) } }
            }
        }
        refresh()
    }

    fun stop() {
        blockJob?.cancel()
        blockJob = null
        closePost()
        listeningUid = ""
        lastDoc.clear()
        _uiState.value = CommunityUiState()
    }

    fun clearMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    // ---------------------------------------------------------------- Feed

    fun selectScope(scope: FeedScope) {
        _uiState.update { it.copy(scope = scope) }
        if (!_uiState.value.tab.loaded) loadPage(scope, reset = true)
    }

    // "Actualizar": vuelve a la primera página de la pestaña actual
    fun refresh() = loadPage(_uiState.value.scope, reset = true)

    fun loadMore() {
        val tab = _uiState.value.tab
        if (tab.hasMore && !tab.loading) loadPage(_uiState.value.scope, reset = false)
    }

    private fun loadPage(scope: FeedScope, reset: Boolean) {
        val profile = _uiState.value.profile ?: return
        updateTab(scope) { it.copy(loading = true) }
        viewModelScope.launch {
            CommunityRepository.feedPage(scope, profile, if (reset) null else lastDoc[scope]).fold(
                onSuccess = { page ->
                    lastDoc[scope] = page.last ?: if (reset) null else lastDoc[scope]
                    updateTab(scope) { tab ->
                        FeedTab(
                            posts = if (reset) page.posts else (tab.posts + page.posts).distinctBy { it.id },
                            liked = if (reset) page.likedIds else tab.liked + page.likedIds,
                            loaded = true,
                            loading = false,
                            hasMore = page.hasMore
                        )
                    }
                },
                onFailure = { e ->
                    updateTab(scope) { it.copy(loading = false, loaded = true) }
                    _uiState.update { it.copy(errorMessage = e.message) }
                }
            )
        }
    }

    private fun updateTab(scope: FeedScope, change: (FeedTab) -> FeedTab) {
        _uiState.update {
            if (scope == FeedScope.ACADEMY) it.copy(academyTab = change(it.academyTab))
            else it.copy(publicTab = change(it.publicTab))
        }
    }

    // Cambia una publicación en las dos pestañas (Me gusta, edición o eliminación) sin volver a leer todo
    private fun updatePostEverywhere(postId: String, change: (CommunityPost) -> CommunityPost?) {
        fun FeedTab.apply() = copy(posts = posts.mapNotNull { if (it.id == postId) change(it) else it })
        _uiState.update { it.copy(academyTab = it.academyTab.apply(), publicTab = it.publicTab.apply()) }
    }

    // ---------------------------------------------------------------- Publicar / editar / eliminar

    fun startNewPost() {
        _uiState.update { it.copy(draft = PostDraft(), errorMessage = null, infoMessage = null) }
    }

    fun startEditPost(post: CommunityPost) {
        if (post.isMatchSummary) return   // US-015: un resumen del partido no se edita
        _uiState.update {
            it.copy(draft = PostDraft(postId = post.id, text = post.text, visibility = post.visibility),
                errorMessage = null, infoMessage = null)
        }
    }

    fun onDraftText(text: String) = _uiState.update { it.copy(draft = it.draft.copy(text = text, error = null)) }

    fun onDraftVisibility(visibility: String) = _uiState.update { it.copy(draft = it.draft.copy(visibility = visibility)) }

    fun saveDraft(onSaved: () -> Unit) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.isBlocked) {
            _uiState.update { it.copy(errorMessage = state.blockedText) }
            return
        }
        val draft = state.draft
        validatePostText(draft.text)?.let { error ->
            _uiState.update { it.copy(draft = draft.copy(error = error)) }
            return
        }
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val result = if (draft.postId.isEmpty()) {
                CommunityRepository.publishPost(draft.text, draft.visibility, profile)
            } else {
                CommunityRepository.editPost(draft.postId, draft.text)
            }
            result.fold(
                onSuccess = {
                    if (draft.postId.isNotEmpty()) {
                        updatePostEverywhere(draft.postId) { it.copy(text = draft.text.trim(), edited = true) }
                    }
                    _uiState.update {
                        it.copy(isSaving = false,
                            infoMessage = if (draft.postId.isEmpty()) "¡Listo! Tu publicación ya está en la comunidad." else "¡Listo! Guardamos los cambios.")
                    }
                    // Una publicación nueva aparece arriba de la pestaña donde corresponde
                    if (draft.postId.isEmpty()) {
                        loadPage(FeedScope.ACADEMY, reset = true)
                        if (draft.visibility == PostVisibility.PUBLIC) loadPage(FeedScope.PUBLIC, reset = true)
                    }
                    onSaved()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    fun deletePost(post: CommunityPost, onDone: () -> Unit = {}) {
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            CommunityRepository.deletePost(post.id).fold(
                onSuccess = {
                    updatePostEverywhere(post.id) { null }
                    _uiState.update { it.copy(isSaving = false, infoMessage = "Eliminamos tu publicación.") }
                    onDone()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    // ---------------------------------------------------------------- Me gusta

    fun toggleLike(post: CommunityPost) {
        val state = _uiState.value
        val profile = state.profile ?: return
        if (state.isBlocked) {
            _uiState.update { it.copy(errorMessage = state.blockedText) }
            return
        }
        viewModelScope.launch {
            CommunityRepository.toggleLike(post.id, profile.uid).fold(
                onSuccess = { liked ->
                    updatePostEverywhere(post.id) { it.copy(likeCount = (it.likeCount + if (liked) 1 else -1).coerceAtLeast(0)) }
                    fun FeedTab.mark() = copy(liked = if (liked) this.liked + post.id else this.liked - post.id)
                    _uiState.update { it.copy(academyTab = it.academyTab.mark(), publicTab = it.publicTab.mark()) }
                },
                onFailure = { e -> _uiState.update { it.copy(errorMessage = e.message) } }
            )
        }
    }

    // ---------------------------------------------------------------- Detalle y comentarios

    fun openPost(postId: String) {
        val profile = _uiState.value.profile ?: return
        if (postId == _uiState.value.selectedPostId && detailJobs.isNotEmpty()) return
        closePost()
        _uiState.update {
            it.copy(selectedPostId = postId, post = null, postError = null, comments = emptyList(), commentsLoaded = false,
                commentText = "", commentError = null, editingCommentId = "")
        }
        detailJobs = listOf(
            viewModelScope.launch {
                CommunityRepository.postFlow(postId).collect { result ->
                    _uiState.update { state ->
                        result.fold(
                            onSuccess = { state.copy(post = it, postError = null) },
                            onFailure = { state.copy(postError = it.message) }
                        )
                    }
                }
            },
            viewModelScope.launch {
                CommunityRepository.myLikeFlow(postId, profile.uid).collect { result ->
                    result.onSuccess { liked -> _uiState.update { it.copy(liked = liked == true) } }
                }
            },
            viewModelScope.launch {
                CommunityRepository.commentsFlow(postId).collect { result ->
                    _uiState.update { state ->
                        result.fold(
                            onSuccess = { state.copy(comments = it, commentsLoaded = true) },
                            onFailure = { state.copy(commentsLoaded = true, errorMessage = it.message) }
                        )
                    }
                }
            }
        )
    }

    fun closePost() {
        detailJobs.forEach { it.cancel() }
        detailJobs = emptyList()
        _uiState.update { it.copy(selectedPostId = "", post = null) }
    }

    // Me gusta desde el detalle (la publicación se actualiza sola con el listener)
    fun toggleLikeInDetail() {
        val post = _uiState.value.post ?: return
        toggleLike(post)
    }

    fun onCommentText(text: String) = _uiState.update { it.copy(commentText = text, commentError = null) }

    fun startEditComment(comment: CommunityComment) =
        _uiState.update { it.copy(editingCommentId = comment.id, commentText = comment.text, commentError = null) }

    fun cancelEditComment() = _uiState.update { it.copy(editingCommentId = "", commentText = "", commentError = null) }

    fun sendComment() {
        val state = _uiState.value
        val profile = state.profile ?: return
        val postId = state.selectedPostId.ifEmpty { return }
        if (state.isBlocked) {
            _uiState.update { it.copy(errorMessage = state.blockedText) }
            return
        }
        validateCommentText(state.commentText)?.let { error ->
            _uiState.update { it.copy(commentError = error) }
            return
        }
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            val result = if (state.editingCommentId.isEmpty()) {
                CommunityRepository.addComment(postId, state.commentText, profile)
            } else {
                CommunityRepository.editComment(postId, state.editingCommentId, state.commentText)
            }
            result.fold(
                onSuccess = { _uiState.update { it.copy(isSaving = false, commentText = "", editingCommentId = "") } },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    fun deleteComment(comment: CommunityComment) {
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            CommunityRepository.deleteComment(comment.postId, comment.id).fold(
                onSuccess = { _uiState.update { it.copy(isSaving = false, infoMessage = "Eliminamos tu comentario.") } },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }

    // ---------------------------------------------------------------- Reportar

    fun askReportPost(post: CommunityPost) =
        _uiState.update { it.copy(reportTarget = ReportTarget(ReportContentType.POST, postId = post.id)) }

    fun askReportComment(comment: CommunityComment) =
        _uiState.update { it.copy(reportTarget = ReportTarget(ReportContentType.COMMENT, postId = comment.postId, commentId = comment.id)) }

    fun dismissReport() = _uiState.update { it.copy(reportTarget = null) }

    fun report(reason: ReportReason) {
        val state = _uiState.value
        val profile = state.profile ?: return
        val target = state.reportTarget ?: return
        _uiState.update { it.copy(reportTarget = null, isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            CommunityRepository.report(target, reason, profile.uid).fold(
                onSuccess = {
                    _uiState.update { it.copy(isSaving = false, infoMessage = "Gracias por avisarnos. Revisaremos este contenido.") }
                    // Si se ocultó con este reporte, al actualizar desaparece del feed
                    if (target.type == ReportContentType.POST) refresh()
                },
                onFailure = { e -> _uiState.update { it.copy(isSaving = false, errorMessage = e.message) } }
            )
        }
    }
}
