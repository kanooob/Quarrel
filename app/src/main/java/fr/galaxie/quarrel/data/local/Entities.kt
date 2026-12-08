package fr.galaxie.quarrel.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

object DeliveryStatus {
    const val QUEUED = "QUEUED"
    const val DELIVERED = "DELIVERED"
    const val READ = "READ"
}

object PacketKind {
    const val CHAT = "CHAT"
    const val POST = "POST"
}

object PostSourceType {
    const val P2P = "P2P"
    const val NOSTR = "NOSTR"
    const val MASTODON = "MASTODON"
}

object ServerType {
    const val NOSTR = "NOSTR"
    const val MASTODON = "MASTODON"
}

object ServerStatus {
    const val IDLE = "IDLE"
    const val CONNECTING = "CONNECTING"
    const val CONNECTED = "CONNECTED"
    const val ERROR = "ERROR"
}

object PeerProtocol {
    const val P2P = "P2P"
    const val NOSTR = "NOSTR"
}

object GroupAutoAddPolicy {
    const val NOBODY = "NOBODY"
    const val FRIENDS = "FRIENDS"
    const val EVERYONE = "EVERYONE"
}

data class RichActivityParts(
    val appName: String = "",
    val details: String = "",
    val state: String = "",
    val startedAt: Long = 0L
)

object ActivityType {
    const val NONE = ""
    const val MUSIC = "MUSIC"
    const val VIDEO = "VIDEO"
    const val GAMING = "GAMING"
    const val STREAMING = "STREAMING"
    const val COMPETING = "COMPETING"
    const val CHILL = "CHILL"
    const val WORK = "WORK"

    private const val KIZZY_PREFIX = "kz|"

    fun isMediaActivity(type: String): Boolean =
        type == MUSIC || type == VIDEO || type == GAMING || type == STREAMING

    fun emoji(type: String): String = when (type) {
        MUSIC -> "🎵"
        VIDEO -> "🎬"
        GAMING -> "🎮"
        STREAMING -> "🟣"
        COMPETING -> "🏆"
        CHILL -> "☕"
        WORK -> "💻"
        else -> ""
    }

    fun verb(type: String): String = when (type) {
        MUSIC -> "Écoute"
        VIDEO -> "Regarde"
        GAMING -> "Joue à"
        STREAMING -> "En live"
        COMPETING -> "Participe à"
        CHILL -> "Chill"
        WORK -> "Travaille"
        else -> ""
    }

    fun label(type: String): String = when (type) {
        MUSIC -> "Écoute"
        VIDEO -> "Regarde"
        GAMING -> "Joue"
        STREAMING -> "Stream"
        COMPETING -> "Compétition"
        CHILL -> "Chill"
        WORK -> "Travail"
        else -> "Aucun"
    }

    fun encodeRichDetail(
        appName: String = "",
        details: String = "",
        state: String = "",
        startedAt: Long = 0L
    ): String {
        val cleanApp = sanitizeField(appName, 40)
        val cleanDetails = sanitizeField(details, 64)
        val cleanState = sanitizeField(state, 56)
        if (cleanApp.isBlank() && cleanState.isBlank() && startedAt <= 0L) {
            return cleanDetails.take(80)
        }
        return "$KIZZY_PREFIX$cleanApp|$cleanDetails|$cleanState|${startedAt.coerceAtLeast(0L)}"
    }

    fun parseRichDetail(rawDetail: String): RichActivityParts {
        val trimmed = rawDetail.trim()
        if (trimmed.isBlank()) return RichActivityParts()
        if (trimmed.startsWith(KIZZY_PREFIX)) {
            val parts = trimmed.removePrefix(KIZZY_PREFIX).split("|", limit = 4)
            return RichActivityParts(
                appName = parts.getOrNull(0).orEmpty().trim(),
                details = parts.getOrNull(1).orEmpty().trim(),
                state = parts.getOrNull(2).orEmpty().trim(),
                startedAt = parts.getOrNull(3)?.toLongOrNull() ?: 0L
            )
        }
        return RichActivityParts(details = trimmed)
    }

    fun formatElapsed(startedAtMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        if (startedAtMillis <= 0L || startedAtMillis > nowMillis + 60_000L) return ""
        val totalSec = ((nowMillis - startedAtMillis).coerceAtLeast(0L)) / 1000L
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatShortTitle(type: String, rawDetail: String): String {
        if (type.isBlank()) return ""
        val parsed = parseRichDetail(rawDetail)
        val app = parsed.appName.trim()
        val isGenericApp = app in setOf("Lecteur audio", "Lecteur vidéo", "Jeu mobile", "Lecteur média")
        return when {
            app.isNotBlank() && !isGenericApp -> app
            parsed.details.isNotBlank() -> parsed.details
            app.isNotBlank() -> app
            parsed.state.isNotBlank() -> parsed.state
            else -> label(type)
        }
    }

    fun formatHeadline(
        type: String,
        rawDetail: String,
        nowMillis: Long = System.currentTimeMillis(),
        includeElapsed: Boolean = true
    ): String {
        if (type.isBlank()) return ""
        val v = verb(type)
        val parsed = parseRichDetail(rawDetail)
        val headline = buildString {
            if (parsed.appName.isNotBlank()) {
                append(v).append(" ").append(parsed.appName)
                if (parsed.details.isNotBlank()) append(" : ").append(parsed.details)
            } else if (parsed.details.isNotBlank()) {
                append(v).append(" • ").append(parsed.details)
            } else {
                append(v)
            }
            if (parsed.state.isNotBlank()) {
                append(" (").append(parsed.state).append(")")
            }
        }
        val elapsed = if (includeElapsed) formatElapsed(parsed.startedAt, nowMillis) else ""
        return if (elapsed.isNotBlank()) "$headline • $elapsed" else headline
    }

    fun formatDisplay(
        type: String,
        rawDetail: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        if (type.isBlank()) return ""
        val e = emoji(type)
        val headline = formatHeadline(type, rawDetail, nowMillis, includeElapsed = true)
        return if (e.isNotBlank()) "$e $headline" else headline
    }

    private fun sanitizeField(value: String, maxLen: Int): String =
        value.replace("|", " ").replace("\n", " ").trim().take(maxLen)
}

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val lastHost: String = "",
    val lastPort: Int = 0,
    val isOnline: Boolean = false,
    val presenceStatus: String = "",
    val lastSeenAt: Long = 0L,
    val lastFeedSyncAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val unreadCount: Int = 0,
    val protocol: String = PeerProtocol.P2P,
    val nostrPubHex: String? = null,
    val isApproved: Boolean = true,
    val handle: String = "",
    val avatarPath: String? = null,
    val allowPhotos: Boolean = true,
    val streakCount: Int = 0,
    val lastMySnapDay: Long = 0L,
    val lastPeerSnapDay: Long = 0L,
    val streakUpdatedDay: Long = 0L,
    val activityType: String = "",
    val activityDetail: String = "",
    val activityUpdatedAt: Long = 0L,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val locationLabel: String = "",
    val locationUpdatedAt: Long = 0L,
    val isGroup: Boolean = false,
    val groupMembersJson: String = "",
    val hasCustomNickname: Boolean = false,
    val isBlocked: Boolean = false,
    val allowGroupAutoAdd: Boolean = true
)

@Entity(tableName = "chat_messages")
data class ChatMessageEntity(
    @PrimaryKey val id: String,
    val peerId: String,
    val senderId: String,
    val text: String,
    val imagePath: String? = null,
    val timestamp: Long,
    val isFromMe: Boolean,
    val deliveryStatus: String = DeliveryStatus.QUEUED,
    val isEncrypted: Boolean = true,
    val senderName: String = "",
    val isEdited: Boolean = false,
    val isDeleted: Boolean = false,
    val isContentHidden: Boolean = false,
    val reactionsJson: String = "{}",
    val replyToId: String? = null,
    val replyPreview: String? = null,
    val replyImagePath: String? = null
)

@Entity(tableName = "feed_posts")
data class FeedPostEntity(
    @PrimaryKey val id: String,
    val authorId: String,
    val authorName: String,
    val caption: String,
    val imagePath: String? = null,
    val filterName: String? = null,
    val timestamp: Long,
    val likesCount: Int = 0,
    val isLikedByMe: Boolean = false,
    val sourceType: String = PostSourceType.P2P,
    val serverUrl: String = "",
    val remoteId: String = "",
    val authorAvatarUrl: String? = null,
    val remoteImageUrl: String? = null,
    val isSnap: Boolean = false,
    val snapDurationSec: Int = 0,
    val expiresAt: Long = 0L,
    val snapViewed: Boolean = false,
    val authorNostrPubHex: String? = null,
    val isEdited: Boolean = false,
    val audiencePeerId: String? = null,
    val audienceLabel: String = "",
    val likedByJson: String = "[]",
    val commentsCount: Int = 0
)

@Entity(tableName = "post_comments")
data class PostCommentEntity(
    @PrimaryKey val id: String,
    val postId: String,
    val authorId: String,
    val authorName: String,
    val authorNostrPubHex: String? = null,
    val text: String,
    val timestamp: Long
)

@Entity(tableName = "outbox_packets")
data class OutboxPacketEntity(
    @PrimaryKey val packetId: String,
    val targetPeerId: String,
    val packetKind: String,
    val relatedEntityId: String,
    val ivBase64: String,
    val cipherBase64: String,
    val createdAt: Long = System.currentTimeMillis(),
    val delivered: Boolean = false
)

@Entity(tableName = "servers")
data class ServerEntity(
    @PrimaryKey val id: String,
    val type: String,
    val url: String,
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    val accessToken: String? = null,
    val accountHandle: String? = null,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val status: String = ServerStatus.IDLE,
    val lastError: String? = null,
    val lastSyncAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis()
)
