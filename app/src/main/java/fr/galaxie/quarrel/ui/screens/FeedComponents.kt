package fr.galaxie.quarrel.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.galaxie.quarrel.data.identity.LocalIdentity
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.local.PostCommentEntity
import fr.galaxie.quarrel.ui.components.ActivityStatusPill
import fr.galaxie.quarrel.ui.components.PeerAvatar
import fr.galaxie.quarrel.ui.components.StreakBadge
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.formatRelativeTime
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import fr.galaxie.quarrel.ui.theme.CyberEmerald
import fr.galaxie.quarrel.ui.theme.SnapBlue
import fr.galaxie.quarrel.ui.theme.SnapYellow
import fr.galaxie.quarrel.ui.theme.SnapYellowInk
import fr.galaxie.quarrel.ui.theme.WarmCoral

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FriendSpotlightCard(
    friend: PeerEntity,
    postsCount: Int,
    onOpenChat: (() -> Unit)?,
    onStartCall: (() -> Unit)?,
    onOpenProfile: () -> Unit,
    onClearSelection: () -> Unit
) {
    val streak = effectiveStreakCount(friend)
    val streakExpiring = isStreakExpiringSoon(friend)

    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SnapYellow.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("feed_friend_spotlight_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onOpenProfile),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PeerAvatar(
                        name = friend.displayName,
                        peerId = friend.peerId,
                        size = 46.dp,
                        isOnline = friend.isOnline,
                        presenceStatus = if (friend.isOnline) "online" else "offline",
                        avatarPath = friend.avatarPath
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = friend.displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            StreakBadge(
                                streakCount = streak,
                                isExpiringSoon = streakExpiring
                            )
                        }
                        val meta = buildString {
                            if (friend.handle.isNotBlank()) {
                                append("@").append(friend.handle.removePrefix("@"))
                                append(" • ")
                            }
                            append(
                                when (postsCount) {
                                    0 -> "Aucun post"
                                    1 -> "1 post"
                                    else -> "$postsCount posts"
                                }
                            )
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (friend.activityType.isNotBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            ActivityStatusPill(
                                activityType = friend.activityType,
                                activityDetail = friend.activityDetail,
                                compact = false
                            )
                        }
                    }
                }
                IconButton(
                    onClick = onClearSelection,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("spotlight_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Tout voir",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (onOpenChat != null) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = SnapBlue.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, SnapBlue.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onOpenChat)
                            .minimumInteractiveComponentSize()
                            .testTag("spotlight_chat_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Chat,
                                contentDescription = "Message",
                                tint = SnapBlue,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Message",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = SnapBlue
                            )
                        }
                    }
                }
                if (onStartCall != null) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = CyberEmerald.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CyberEmerald.copy(alpha = 0.4f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(onClick = onStartCall)
                            .minimumInteractiveComponentSize()
                            .testTag("spotlight_call_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Call,
                                contentDescription = "Appeler",
                                tint = CyberEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Appeler",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = CyberEmerald
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onOpenProfile)
                        .minimumInteractiveComponentSize()
                        .testTag("spotlight_profile_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Person,
                            contentDescription = "Profil",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Profil",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyFilterFeedCard(
    onResetFilters: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SnapYellow.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.FilterListOff,
                    contentDescription = null,
                    tint = SnapYellow,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = "Aucun post pour ce filtre",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Modifie le filtre ou réaffiche le fil complet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onResetFilters,
                shape = RoundedCornerShape(4.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SnapYellow,
                    contentColor = SnapYellowInk
                ),
                modifier = Modifier
                    .height(48.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("feed_reset_filters_button")
            ) {
                Text("Réinitialiser les filtres", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedCommentsBottomSheet(
    post: FeedPostEntity,
    isPostMine: Boolean,
    comments: List<PostCommentEntity>,
    peers: List<PeerEntity>,
    myIdentity: LocalIdentity?,
    isSelfOnline: Boolean,
    onAddComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var commentDraft by remember(post.id) { mutableStateOf("") }
    val visibleComments = remember(comments, isPostMine, myIdentity?.peerId, myIdentity?.nostrPublicKeyHex) {
        val base = if (isPostMine) {
            comments
        } else {
            comments.filter { comment ->
                comment.authorId == myIdentity?.peerId ||
                    (!comment.authorNostrPubHex.isNullOrBlank() &&
                        !myIdentity?.nostrPublicKeyHex.isNullOrBlank() &&
                        comment.authorNostrPubHex.equals(myIdentity.nostrPublicKeyHex, ignoreCase = true))
            }
        }
        base.sortedBy { it.timestamp }
    }
    val totalCommentsCount = maxOf(post.commentsCount, visibleComments.size)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("feed_comments_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Commentaires ($totalCommentsCount)",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val postSummary = post.caption.trim().ifBlank {
                        if (!post.imagePath.isNullOrBlank() || !post.remoteImageUrl.isNullOrBlank()) {
                            "Photo de ${post.authorName}"
                        } else {
                            "Publication"
                        }
                    }
                    Text(
                        text = postSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Text("Fermer")
                }
            }

            if (!isPostMine) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("feed_comments_privacy_notice")
                ) {
                    Text(
                        text = "Privé : seuls l’auteur du post et celui du commentaire peuvent lire les commentaires.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            if (visibleComments.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = if (!isPostMine && totalCommentsCount > 0) {
                            "$totalCommentsCount commentaire(s) privé(s)"
                        } else {
                            "Aucun commentaire"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (!isPostMine && totalCommentsCount > 0) {
                            "Les commentaires des autres amis restent privés."
                        } else {
                            "Écris un commentaire privé visible par l’auteur."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = visibleComments, key = { it.id }) { comment ->
                        val isCommentMine = comment.authorId == myIdentity?.peerId ||
                            (!comment.authorNostrPubHex.isNullOrBlank() &&
                                !myIdentity?.nostrPublicKeyHex.isNullOrBlank() &&
                                comment.authorNostrPubHex.equals(myIdentity.nostrPublicKeyHex, ignoreCase = true))
                        val commentPeer = if (isCommentMine) null else peers.find {
                            !it.isGroup && (
                                it.peerId == comment.authorId ||
                                    (!comment.authorNostrPubHex.isNullOrBlank() &&
                                        it.nostrPubHex.equals(comment.authorNostrPubHex, ignoreCase = true))
                                )
                        }
                        val displayName = when {
                            isCommentMine -> "${myIdentity?.displayName?.ifBlank { comment.authorName } ?: comment.authorName} (Moi)"
                            commentPeer != null -> commentPeer.displayName
                            else -> comment.authorName
                        }
                        val canDelete = isCommentMine || isPostMine

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("feed_comment_item_${comment.id}"),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            PeerAvatar(
                                name = displayName.removeSuffix(" (Moi)"),
                                peerId = comment.authorId,
                                size = 34.dp,
                                isOnline = if (isCommentMine) isSelfOnline else commentPeer?.isOnline,
                                presenceStatus = if (isCommentMine) {
                                    if (isSelfOnline) "online" else "offline"
                                } else {
                                    commentPeer?.let { if (it.isOnline) "online" else "offline" }
                                },
                                avatarPath = if (isCommentMine) myIdentity?.avatarPath else commentPeer?.avatarPath
                            )
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = formatRelativeTime(comment.timestamp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = comment.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            if (canDelete) {
                                IconButton(
                                    onClick = { onDeleteComment(comment.id) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("feed_comment_delete_${comment.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = "Supprimer le commentaire",
                                        tint = WarmCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = commentDraft,
                    onValueChange = { if (it.length <= 280) commentDraft = it },
                    placeholder = { Text("Commentaire privé…") },
                    maxLines = 3,
                    shape = RoundedCornerShape(4.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        focusedBorderColor = SnapYellow,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("feed_comment_input")
                )
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = if (commentDraft.isNotBlank()) SnapYellow else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, if (commentDraft.isNotBlank()) SnapYellow else MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(enabled = commentDraft.isNotBlank()) {
                            onAddComment(commentDraft)
                            commentDraft = ""
                        }
                        .minimumInteractiveComponentSize()
                        .testTag("feed_comment_send_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "Envoyer le commentaire",
                            tint = if (commentDraft.isNotBlank()) SnapYellowInk else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
