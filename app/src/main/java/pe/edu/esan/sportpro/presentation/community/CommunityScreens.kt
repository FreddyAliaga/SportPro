package pe.edu.esan.sportpro.presentation.community

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pe.edu.esan.sportpro.data.model.COMMENT_TEXT_MAX
import pe.edu.esan.sportpro.data.model.CommunityComment
import pe.edu.esan.sportpro.data.model.CommunityPost
import pe.edu.esan.sportpro.data.model.POST_TEXT_MAX
import pe.edu.esan.sportpro.data.model.PostVisibility
import pe.edu.esan.sportpro.data.remote.FeedScope
import pe.edu.esan.sportpro.presentation.components.ConfirmDialog
import pe.edu.esan.sportpro.presentation.components.ErrorBox
import pe.edu.esan.sportpro.presentation.components.Illustration
import pe.edu.esan.sportpro.presentation.components.InfoBox
import pe.edu.esan.sportpro.presentation.components.LoadingBox
import pe.edu.esan.sportpro.presentation.components.Messages
import pe.edu.esan.sportpro.presentation.components.PrimaryButton
import pe.edu.esan.sportpro.presentation.components.SecondaryButton
import pe.edu.esan.sportpro.presentation.components.SelectablePill
import pe.edu.esan.sportpro.presentation.components.SportProCard
import pe.edu.esan.sportpro.presentation.components.SportProScreen
import pe.edu.esan.sportpro.presentation.components.SportProTextField
import pe.edu.esan.sportpro.presentation.components.Subtitle
import pe.edu.esan.sportpro.presentation.components.TextLink
import pe.edu.esan.sportpro.presentation.components.Title
import pe.edu.esan.sportpro.presentation.components.TopBarWithSteps
import pe.edu.esan.sportpro.ui.theme.ErrorTexto
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario

// US-013 · Comunidad: feed en dos pestañas, de 20 en 20, más nuevas primero.
// Cada tarjeta muestra academia, rol y nombre del autor. Solo publicaciones de texto: nunca datos de jugadores ni
// de partidos.
@Composable
fun CommunityScreen(
    viewModel: CommunityViewModel,
    onBack: () -> Unit,
    onNewPost: () -> Unit,
    onEditPost: (CommunityPost) -> Unit,
    onOpenPost: (CommunityPost) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    var deleting by remember { mutableStateOf<CommunityPost?>(null) }
    val myUid = state.profile?.uid.orEmpty()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Comunidad")
        Spacer(Modifier.height(8.dp))
        Subtitle("Comparte con otras familias y academias. Solo texto, sin celulares ni correos.")
        Spacer(Modifier.height(16.dp))

        state.blockedText?.let {
            BlockedBanner(it)
            Spacer(Modifier.height(12.dp))
        }
        if (!state.isBlocked) {
            PrimaryButton("Nueva publicación", onNewPost)
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(12.dp))

        // Pestañas
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SelectablePill("Mi academia", state.scope == FeedScope.ACADEMY, Modifier.weight(1f)) {
                viewModel.selectScope(FeedScope.ACADEMY)
            }
            SelectablePill("Pública", state.scope == FeedScope.PUBLIC, Modifier.weight(1f)) {
                viewModel.selectScope(FeedScope.PUBLIC)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextLink("Actualizar", onClick = viewModel::refresh)
        }

        val tab = state.tab
        if (!tab.loaded) {
            LoadingBox()
            return@SportProScreen
        }
        if (tab.posts.isEmpty()) {
            Illustration(icon = if (state.scope == FeedScope.PUBLIC) Icons.Outlined.Public else Icons.Outlined.Forum, height = 160.dp)
            Spacer(Modifier.height(16.dp))
            Subtitle(
                if (state.scope == FeedScope.ACADEMY) "Aún no hay publicaciones en tu academia. ¡Anímate a escribir la primera!"
                else "Aún no hay publicaciones públicas."
            )
            return@SportProScreen
        }

        tab.posts.forEach { post ->
            PostCard(
                post = post,
                liked = post.id in tab.liked,
                isMine = post.authorUid == myUid,
                blocked = state.isBlocked,
                onLike = { viewModel.toggleLike(post) },
                onComments = { onOpenPost(post) },
                onEdit = { onEditPost(post) },
                onDelete = { deleting = post },
                onReport = { viewModel.askReportPost(post) }
            )
            Spacer(Modifier.height(12.dp))
        }
        if (tab.hasMore) {
            SecondaryButton(if (tab.loading) "Cargando…" else "Ver más", onClick = viewModel::loadMore, enabled = !tab.loading)
        }
    }

    deleting?.let { post ->
        ConfirmDialog(
            title = "¿Eliminar tu publicación?",
            text = "Dejará de verse en la comunidad. No se puede deshacer.",
            confirmText = "Eliminar",
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                viewModel.deletePost(post)
            }
        )
    }
    if (state.reportTarget != null) {
        ReportDialog(onDismiss = viewModel::dismissReport, onReport = viewModel::report)
    }
}

// Tarjeta de una publicación (feed y detalle)
@Composable
fun PostCard(
    post: CommunityPost,
    liked: Boolean,
    isMine: Boolean,
    blocked: Boolean,
    onLike: () -> Unit,
    onComments: (() -> Unit)?,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit
) {
    SportProCard {
        AuthorHeader(post.authorName, post.authorRole, post.academyName, post.createdAt, post.edited)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VisibilityChip(post.isPublic)
            if (post.isMatchSummary) MatchSummaryChip()   // US-015
        }
        Text(post.text, color = TextoPrincipal, style = MaterialTheme.typography.bodyLarge)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            LikeButton(liked, post.likeCount, enabled = !blocked, onClick = onLike)
            Spacer(Modifier.weight(1f))
            onComments?.let { TextLink("Comentarios", onClick = it) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isMine) {
                // Un resumen del partido (US-015) no se edita (la regla tampoco lo deja): solo se elimina
                if (!blocked && !post.isMatchSummary) TextLink("Editar", onClick = onEdit)
                TextLink("Eliminar", color = ErrorTexto, onClick = onDelete)
            } else {
                TextLink("Reportar", color = TextoSecundario, onClick = onReport)
            }
        }
    }
}

// "Nueva publicación" / "Editar publicación"
@Composable
fun PostFormScreen(viewModel: CommunityViewModel, onBack: () -> Unit, onSaved: () -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val draft = state.draft
    val isNew = draft.postId.isEmpty()

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title(if (isNew) "Nueva publicación" else "Editar publicación")
        Spacer(Modifier.height(8.dp))
        Subtitle("Solo texto. No incluyas números de celular, correos ni datos de jugadores o partidos.")
        Spacer(Modifier.height(16.dp))

        state.blockedText?.let {
            BlockedBanner(it)
            Spacer(Modifier.height(12.dp))
        }

        SportProCard {
            if (isNew) {
                Text("¿Quién la verá?", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = TextoPrincipal)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    SelectablePill("Mi academia", draft.visibility == PostVisibility.ACADEMY, Modifier.weight(1f)) {
                        viewModel.onDraftVisibility(PostVisibility.ACADEMY)
                    }
                    SelectablePill("Pública", draft.visibility == PostVisibility.PUBLIC, Modifier.weight(1f)) {
                        viewModel.onDraftVisibility(PostVisibility.PUBLIC)
                    }
                }
                InfoBox {
                    Text(
                        if (draft.visibility == PostVisibility.PUBLIC) "Pública: la verán todas las academias."
                        else "Mi academia: solo la verán las personas de tu academia.",
                        color = TextoPrincipal, fontWeight = FontWeight.Bold, fontSize = 14.sp
                    )
                }
            } else {
                VisibilityChip(draft.visibility == PostVisibility.PUBLIC)
            }
            SportProTextField(
                value = draft.text,
                onValueChange = { viewModel.onDraftText(it.take(POST_TEXT_MAX + 50)) },
                label = "Tu publicación",
                placeholder = "¿Qué quieres compartir?",
                error = draft.error,
                minLines = 5
            )
            Text(
                "${draft.text.trim().length} / $POST_TEXT_MAX",
                color = if (draft.text.trim().length > POST_TEXT_MAX) ErrorTexto else TextoSecundario,
                fontSize = 13.sp,
                modifier = Modifier.align(Alignment.End)
            )
        }
        Messages(state.errorMessage, null)
        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            if (isNew) "Publicar" else "Guardar cambios",
            onClick = { viewModel.saveDraft(onSaved) },
            enabled = !state.isBlocked,
            loading = state.isSaving
        )
    }
}

// Detalle de una publicación con sus comentarios
@Composable
fun PostDetailScreen(viewModel: CommunityViewModel, onBack: () -> Unit, onEditPost: (CommunityPost) -> Unit) {
    val state by viewModel.uiState.collectAsState()
    val myUid = state.profile?.uid.orEmpty()
    var deletingPost by remember { mutableStateOf(false) }
    var deletingComment by remember { mutableStateOf<CommunityComment?>(null) }

    SportProScreen {
        TopBarWithSteps(onBack = onBack)
        Spacer(Modifier.height(20.dp))
        Title("Publicación")
        Spacer(Modifier.height(16.dp))

        state.blockedText?.let {
            BlockedBanner(it)
            Spacer(Modifier.height(12.dp))
        }
        Messages(state.errorMessage, state.infoMessage)
        Spacer(Modifier.height(12.dp))

        val post = state.post
        if (post == null || !post.isVisible) {
            if (state.postError != null || (post != null && !post.isVisible)) {
                ErrorBox(state.postError ?: "Esta publicación ya no está disponible.")
            } else {
                LoadingBox()
            }
            return@SportProScreen
        }

        PostCard(
            post = post,
            liked = state.liked,
            isMine = post.authorUid == myUid,
            blocked = state.isBlocked,
            onLike = viewModel::toggleLikeInDetail,
            onComments = null,
            onEdit = { onEditPost(post) },
            onDelete = { deletingPost = true },
            onReport = { viewModel.askReportPost(post) }
        )
        Spacer(Modifier.height(20.dp))
        Text("Comentarios", fontWeight = FontWeight.Black, fontSize = 18.sp, color = TextoPrincipal)
        Spacer(Modifier.height(10.dp))

        if (!state.commentsLoaded) {
            LoadingBox()
        } else if (state.comments.isEmpty()) {
            Subtitle("Aún no hay comentarios.")
        }
        state.comments.forEach { comment ->
            CommentCard(
                comment = comment,
                isMine = comment.authorUid == myUid,
                blocked = state.isBlocked,
                onEdit = { viewModel.startEditComment(comment) },
                onDelete = { deletingComment = comment },
                onReport = { viewModel.askReportComment(comment) }
            )
            Spacer(Modifier.height(10.dp))
        }

        if (!state.isBlocked) {
            Spacer(Modifier.height(10.dp))
            SportProCard {
                SportProTextField(
                    value = state.commentText,
                    onValueChange = { viewModel.onCommentText(it.take(COMMENT_TEXT_MAX + 50)) },
                    label = if (state.editingCommentId.isEmpty()) "Escribe un comentario" else "Editar tu comentario",
                    error = state.commentError,
                    minLines = 2
                )
                Text(
                    "${state.commentText.trim().length} / $COMMENT_TEXT_MAX",
                    color = if (state.commentText.trim().length > COMMENT_TEXT_MAX) ErrorTexto else TextoSecundario,
                    fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.End)
                )
                PrimaryButton(
                    if (state.editingCommentId.isEmpty()) "Comentar" else "Guardar cambios",
                    onClick = viewModel::sendComment,
                    loading = state.isSaving
                )
                if (state.editingCommentId.isNotEmpty()) {
                    TextLink("Cancelar", color = TextoSecundario, onClick = viewModel::cancelEditComment)
                }
            }
        }
    }

    if (deletingPost) {
        ConfirmDialog(
            title = "¿Eliminar tu publicación?",
            text = "Dejará de verse en la comunidad. No se puede deshacer.",
            confirmText = "Eliminar",
            onDismiss = { deletingPost = false },
            onConfirm = {
                deletingPost = false
                state.post?.let { viewModel.deletePost(it, onDone = onBack) }
            }
        )
    }
    deletingComment?.let { comment ->
        ConfirmDialog(
            title = "¿Eliminar tu comentario?",
            text = "Dejará de verse. No se puede deshacer.",
            confirmText = "Eliminar",
            onDismiss = { deletingComment = null },
            onConfirm = {
                deletingComment = null
                viewModel.deleteComment(comment)
            }
        )
    }
    if (state.reportTarget != null) {
        ReportDialog(onDismiss = viewModel::dismissReport, onReport = viewModel::report)
    }
}

@Composable
private fun CommentCard(
    comment: CommunityComment,
    isMine: Boolean,
    blocked: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReport: () -> Unit
) {
    SportProCard {
        AuthorHeader(comment.authorName, comment.authorRole, comment.academyName, comment.createdAt, comment.edited)
        Text(comment.text, color = TextoPrincipal, style = MaterialTheme.typography.bodyLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isMine) {
                if (!blocked) TextLink("Editar", onClick = onEdit)
                TextLink("Eliminar", color = ErrorTexto, onClick = onDelete)
            } else {
                TextLink("Reportar", color = TextoSecundario, onClick = onReport)
            }
        }
    }
}
