package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

object DeliveryStatus {
    const val QUEUED = "QUEUED"
    const val DELIVERED = "DELIVERED"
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

object ActivityType {
    const val NONE = ""
    const val MUSIC = "MUSIC"
    const val VIDEO = "VIDEO"
    const val GAMING = "GAMING"
    const val CHILL = "CHILL"
    const val WORK = "WORK"

    fun emoji(type: String): String = when (type) {
        MUSIC -> "🎵"
        VIDEO -> "🎬"
        GAMING -> "🎮"
        CHILL -> "☕"
        WORK -> "💻"
        else -> ""
    }

    fun verb(type: String): String = when (type) {
        MUSIC -> "Écoute"
        VIDEO -> "Regarde"
        GAMING -> "Joue à"
        CHILL -> "Chill"
        WORK -> "Travaille"
        else -> ""
    }

    fun label(type: String): String = when (type) {
        MUSIC -> "Musique"
        VIDEO -> "Vidéo"
        GAMING -> "Jeux"
        CHILL -> "Chill"
        WORK -> "Travail"
        else -> "Aucun"
    }

    fun formatDisplay(type: String, detail: String): String {
        if (type.isBlank()) return ""
        val e = emoji(type)
        val v = verb(type)
        val cleanDetail = detail.trim().take(80)
        return if (cleanDetail.isNotBlank()) {
            "$e $v • $cleanDetail"
        } else {
            "$e $v"
        }
    }
}

@Entity(tableName = "peers")
data class PeerEntity(
    @PrimaryKey val peerId: String,
    val displayName: String,
    val publicKeyBase64: String,
    val lastHost: String = "",
    val lastPort: Int = 0,
    val isOnline: Boolean = false,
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
    val groupMembersJson: String = ""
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
    val authorNostrPubHex: String? = null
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
