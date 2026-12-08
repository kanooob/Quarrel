package fr.galaxie.quarrel.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PeerDao {
    @Query("SELECT * FROM peers WHERE isApproved = 1 AND isBlocked = 0 ORDER BY isOnline DESC, lastSeenAt DESC, addedAt DESC")
    fun observeApprovedPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isApproved = 0 AND isBlocked = 0 ORDER BY addedAt DESC")
    fun observePendingPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isBlocked = 1 ORDER BY addedAt DESC")
    fun observeBlockedPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE isBlocked = 1 ORDER BY addedAt DESC")
    suspend fun getBlockedPeersOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers ORDER BY isApproved DESC, isOnline DESC, lastSeenAt DESC, addedAt DESC")
    fun observeAllPeers(): Flow<List<PeerEntity>>

    @Query("SELECT * FROM peers WHERE protocol = 'P2P' AND isApproved = 1 AND isBlocked = 0 AND isGroup = 0")
    suspend fun getAllP2pPeersOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers WHERE protocol = 'P2P' AND isApproved = 1 AND isBlocked = 0 AND allowPhotos = 1 AND isGroup = 0")
    suspend fun getAllP2pPeersForPhotosOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers WHERE isApproved = 1 AND isBlocked = 0 AND isGroup = 0 AND nostrPubHex IS NOT NULL AND nostrPubHex != ''")
    suspend fun getApprovedServerPeersOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers WHERE isApproved = 1 AND isBlocked = 0 AND allowPhotos = 1 AND isGroup = 0 AND nostrPubHex IS NOT NULL AND nostrPubHex != ''")
    suspend fun getApprovedServerPeersForPhotosOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers")
    suspend fun getAllPeersOnce(): List<PeerEntity>

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    suspend fun getPeerById(peerId: String): PeerEntity?

    @Query("SELECT * FROM peers WHERE LOWER(nostrPubHex) = LOWER(:pubHex) AND isGroup = 0 ORDER BY isApproved DESC, addedAt ASC LIMIT 1")
    suspend fun getPeerByNostrPubHex(pubHex: String): PeerEntity?

    @Query("SELECT * FROM peers WHERE LOWER(handle) = LOWER(:handle) AND isGroup = 0 LIMIT 1")
    suspend fun getPeerByHandle(handle: String): PeerEntity?

    @Query("SELECT * FROM peers WHERE peerId = :peerId LIMIT 1")
    fun observePeerById(peerId: String): Flow<PeerEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeer(peer: PeerEntity)

    @Query("UPDATE peers SET isApproved = :approved WHERE peerId = :peerId")
    suspend fun setPeerApproved(peerId: String, approved: Boolean)

    @Query("UPDATE peers SET allowPhotos = :allowPhotos WHERE peerId = :peerId")
    suspend fun setPeerAllowPhotos(peerId: String, allowPhotos: Boolean)

    @Query("UPDATE peers SET isBlocked = :blocked, unreadCount = CASE WHEN :blocked = 1 THEN 0 ELSE unreadCount END WHERE peerId = :peerId")
    suspend fun setPeerBlocked(peerId: String, blocked: Boolean)

    @Query("UPDATE peers SET allowGroupAutoAdd = :allow WHERE peerId = :peerId")
    suspend fun setPeerAllowGroupAutoAdd(peerId: String, allow: Boolean)

    @Query("UPDATE peers SET handle = :handle WHERE peerId = :peerId")
    suspend fun updatePeerHandle(peerId: String, handle: String)

    @Query(
        """
        UPDATE peers
        SET nostrPubHex = CASE WHEN :nostrPubHex != '' THEN :nostrPubHex ELSE nostrPubHex END,
            handle = CASE WHEN :handle != '' AND handle = '' THEN :handle ELSE handle END
        WHERE peerId = :peerId
        """
    )
    suspend fun linkPeerNostrIdentity(peerId: String, nostrPubHex: String, handle: String)

    @Query("UPDATE peers SET avatarPath = :avatarPath WHERE peerId = :peerId")
    suspend fun updatePeerAvatar(peerId: String, avatarPath: String?)

    @Query("UPDATE peers SET displayName = :displayName, hasCustomNickname = :hasCustomNickname WHERE peerId = :peerId")
    suspend fun updatePeerDisplayName(peerId: String, displayName: String, hasCustomNickname: Boolean)

    @Query(
        "UPDATE peers SET streakCount = :streakCount, lastMySnapDay = :lastMyDay, lastPeerSnapDay = :lastPeerDay, streakUpdatedDay = :updatedDay WHERE peerId = :peerId"
    )
    suspend fun updatePeerStreak(
        peerId: String,
        streakCount: Int,
        lastMyDay: Long,
        lastPeerDay: Long,
        updatedDay: Long
    )

    @Query(
        "UPDATE peers SET activityType = :activityType, activityDetail = :activityDetail, activityUpdatedAt = :updatedAt WHERE peerId = :peerId"
    )
    suspend fun updatePeerActivity(
        peerId: String,
        activityType: String,
        activityDetail: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE peers SET latitude = :latitude, longitude = :longitude, locationLabel = :label, locationUpdatedAt = :updatedAt WHERE peerId = :peerId"
    )
    suspend fun updatePeerLocation(
        peerId: String,
        latitude: Double?,
        longitude: Double?,
        label: String,
        updatedAt: Long
    )

    @Query(
        "UPDATE peers SET lastHost = :host, lastPort = :port, isOnline = :isOnline, lastSeenAt = :seenAt WHERE peerId = :peerId"
    )
    suspend fun updateEndpoint(
        peerId: String,
        host: String,
        port: Int,
        isOnline: Boolean,
        seenAt: Long
    )

    @Query("UPDATE peers SET isOnline = :isOnline, presenceStatus = :presenceStatus, lastSeenAt = :seenAt WHERE peerId = :peerId")
    suspend fun updatePeerOnlineStatus(peerId: String, isOnline: Boolean, seenAt: Long, presenceStatus: String = "")

    @Query("UPDATE peers SET isOnline = 0, presenceStatus = CASE WHEN presenceStatus != '' THEN 'offline' ELSE '' END WHERE isGroup = 0 AND isOnline = 1 AND lastSeenAt < :staleBeforeMillis")
    suspend fun markStalePeersOffline(staleBeforeMillis: Long)

    @Query("UPDATE peers SET activityType = '', activityDetail = '' WHERE isGroup = 0 AND isOnline = 0 AND activityType != '' AND activityUpdatedAt > 0 AND activityUpdatedAt < :staleBeforeMillis")
    suspend fun clearStalePeerActivities(staleBeforeMillis: Long)

    @Query("UPDATE peers SET latitude = NULL, longitude = NULL, locationLabel = '', locationUpdatedAt = 0 WHERE locationUpdatedAt > 0 AND locationUpdatedAt < :cutoffMillis")
    suspend fun clearExpiredPeerLocations(cutoffMillis: Long)

    @Query("UPDATE peers SET isOnline = 0, presenceStatus = CASE WHEN presenceStatus != '' THEN 'offline' ELSE '' END WHERE protocol = 'P2P'")
    suspend fun markAllOffline()

    @Query("UPDATE peers SET lastFeedSyncAt = :syncAt WHERE peerId = :peerId")
    suspend fun updateFeedSyncAt(peerId: String, syncAt: Long)

    @Query("UPDATE peers SET unreadCount = unreadCount + 1 WHERE peerId = :peerId")
    suspend fun incrementUnread(peerId: String)

    @Query("UPDATE peers SET unreadCount = 0 WHERE peerId = :peerId")
    suspend fun clearUnread(peerId: String)

    @Query("DELETE FROM peers WHERE peerId = :peerId")
    suspend fun deletePeer(peerId: String)
}

@Dao
interface ChatMessageDao {
    @Query("SELECT * FROM chat_messages WHERE peerId = :peerId ORDER BY timestamp ASC")
    fun observeMessagesForPeer(peerId: String): Flow<List<ChatMessageEntity>>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE peerId IN (SELECT peerId FROM peers WHERE isApproved = 1 AND isBlocked = 0)
        ORDER BY timestamp DESC
        """
    )
    fun observeAllMessages(): Flow<List<ChatMessageEntity>>

    @Query(
        """
        SELECT m.* FROM chat_messages m
        INNER JOIN (
            SELECT peerId, MAX(timestamp) AS maxTs
            FROM chat_messages
            WHERE peerId IN (SELECT peerId FROM peers WHERE isApproved = 1 AND isBlocked = 0)
            GROUP BY peerId
        ) latest ON m.peerId = latest.peerId AND m.timestamp = latest.maxTs
        ORDER BY m.timestamp DESC
        """
    )
    fun observeLatestMessagesPerPeer(): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): ChatMessageEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: ChatMessageEntity): Long

    @Query("UPDATE chat_messages SET deliveryStatus = :status WHERE id = :messageId")
    suspend fun updateDeliveryStatus(messageId: String, status: String)

    @Query("UPDATE chat_messages SET deliveryStatus = 'READ' WHERE peerId = :peerId AND isFromMe = 0 AND deliveryStatus != 'READ'")
    suspend fun markIncomingMessagesRead(peerId: String): Int

    @Query("UPDATE chat_messages SET deliveryStatus = 'READ' WHERE peerId = :peerId AND isFromMe = 1 AND timestamp <= :upToTs AND deliveryStatus != 'READ'")
    suspend fun markOutgoingMessagesReadUpTo(peerId: String, upToTs: Long): Int

    @Query("SELECT MAX(timestamp) FROM chat_messages WHERE peerId = :peerId AND isFromMe = 0 AND isDeleted = 0")
    suspend fun getLatestIncomingTimestamp(peerId: String): Long?

    @Query("SELECT MAX(timestamp) FROM chat_messages WHERE peerId = :peerId AND isFromMe = 0 AND deliveryStatus = 'READ'")
    suspend fun getLatestReadIncomingTimestamp(peerId: String): Long?

    @Query("UPDATE chat_messages SET text = :newText, isEdited = 1 WHERE id = :messageId")
    suspend fun editMessage(messageId: String, newText: String)

    @Query("UPDATE chat_messages SET text = '', imagePath = NULL, isDeleted = 1 WHERE id = :messageId")
    suspend fun softDeleteMessage(messageId: String)

    @Query("UPDATE chat_messages SET reactionsJson = :reactionsJson WHERE id = :messageId")
    suspend fun updateReactions(messageId: String, reactionsJson: String)

    @Query("UPDATE chat_messages SET isContentHidden = :hidden WHERE id = :messageId")
    suspend fun setMessageHidden(messageId: String, hidden: Boolean)

    @Query("UPDATE chat_messages SET isContentHidden = :hidden WHERE peerId = :peerId")
    suspend fun setAllMessagesHiddenForPeer(peerId: String, hidden: Boolean)

    @Query("SELECT * FROM chat_messages WHERE timestamp < :cutoffMillis")
    suspend fun getMessagesOlderThan(cutoffMillis: Long): List<ChatMessageEntity>

    @Query("DELETE FROM chat_messages WHERE timestamp < :cutoffMillis")
    suspend fun deleteMessagesOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM chat_messages WHERE peerId = :peerId")
    suspend fun deleteConversation(peerId: String)
}

@Dao
interface FeedPostDao {
    @Query(
        """
        SELECT * FROM feed_posts
        WHERE (
            authorId = :myPeerId
            OR (:myNostrPubHex != '' AND LOWER(authorNostrPubHex) = LOWER(:myNostrPubHex))
            OR authorId IN (SELECT peerId FROM peers WHERE isApproved = 1 AND isBlocked = 0)
            OR (authorNostrPubHex IS NOT NULL AND LOWER(authorNostrPubHex) IN (SELECT LOWER(nostrPubHex) FROM peers WHERE isApproved = 1 AND isBlocked = 0 AND nostrPubHex IS NOT NULL))
            OR (
                audiencePeerId IS NOT NULL
                AND EXISTS (
                    SELECT 1 FROM peers g
                    WHERE g.isGroup = 1 AND g.isApproved = 1 AND g.isBlocked = 0
                    AND (',' || audiencePeerId || ',') LIKE ('%,' || g.peerId || ',%')
                )
                AND NOT EXISTS (
                    SELECT 1 FROM peers b
                    WHERE b.isBlocked = 1
                    AND (
                        b.peerId = feed_posts.authorId
                        OR (feed_posts.authorNostrPubHex IS NOT NULL AND b.nostrPubHex IS NOT NULL AND LOWER(b.nostrPubHex) = LOWER(feed_posts.authorNostrPubHex))
                    )
                )
            )
        )
        ORDER BY timestamp DESC
        LIMIT 200
        """
    )
    fun observeApprovedFriendsFeed(myPeerId: String, myNostrPubHex: String): Flow<List<FeedPostEntity>>

    @Query("SELECT * FROM feed_posts WHERE authorId = :myPeerId AND timestamp > :since ORDER BY timestamp ASC")
    suspend fun getMyPostsSince(myPeerId: String, since: Long): List<FeedPostEntity>

    @Query("SELECT * FROM feed_posts WHERE authorId = :myPeerId ORDER BY timestamp DESC")
    suspend fun getAllMyPosts(myPeerId: String): List<FeedPostEntity>

    @Query("SELECT id FROM feed_posts WHERE authorId = :authorId")
    suspend fun getKnownPostIdsForAuthor(authorId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPost(post: FeedPostEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPosts(posts: List<FeedPostEntity>)

    @Query("UPDATE feed_posts SET isLikedByMe = :liked, likesCount = :count WHERE id = :postId")
    suspend fun updateLike(postId: String, liked: Boolean, count: Int)

    @Query("UPDATE feed_posts SET isLikedByMe = :liked, likesCount = :count, likedByJson = :likedByJson WHERE id = :postId")
    suspend fun updateLikeState(postId: String, liked: Boolean, count: Int, likedByJson: String)

    @Query("UPDATE feed_posts SET commentsCount = :count WHERE id = :postId")
    suspend fun updateCommentsCount(postId: String, count: Int)

    @Query("UPDATE feed_posts SET authorName = :authorName, authorAvatarUrl = :avatarUrl WHERE LOWER(authorNostrPubHex) = LOWER(:pubHex)")
    suspend fun updateNostrAuthorProfile(pubHex: String, authorName: String, avatarUrl: String?)

    @Query("UPDATE feed_posts SET authorName = :authorName WHERE authorId = :myPeerId OR (:myPubHex != '' AND LOWER(authorNostrPubHex) = LOWER(:myPubHex))")
    suspend fun updateMyPostsAuthorName(myPeerId: String, myPubHex: String, authorName: String)

    @Query("SELECT * FROM feed_posts WHERE id = :postId LIMIT 1")
    suspend fun getPostById(postId: String): FeedPostEntity?

    @Query("DELETE FROM feed_posts WHERE authorId = :authorId")
    suspend fun deletePostsByAuthor(authorId: String)

    @Query("DELETE FROM feed_posts WHERE serverUrl = :serverUrl")
    suspend fun deletePostsByServer(serverUrl: String)

    @Query("UPDATE feed_posts SET caption = :newCaption, isEdited = 1 WHERE id = :postId")
    suspend fun editPost(postId: String, newCaption: String)

    @Query("DELETE FROM feed_posts WHERE id = :postId")
    suspend fun deletePostById(postId: String)
}

@Dao
interface OutboxDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPacket(packet: OutboxPacketEntity)

    @Query("SELECT * FROM outbox_packets WHERE targetPeerId = :peerId AND delivered = 0 ORDER BY createdAt ASC")
    suspend fun getPendingPacketsForPeer(peerId: String): List<OutboxPacketEntity>

    @Query("SELECT * FROM outbox_packets WHERE packetId = :packetId LIMIT 1")
    suspend fun getPacketById(packetId: String): OutboxPacketEntity?

    @Query("UPDATE outbox_packets SET delivered = 1 WHERE packetId = :packetId")
    suspend fun markPacketDelivered(packetId: String)

    @Query("SELECT COUNT(*) FROM outbox_packets WHERE delivered = 0")
    fun observeTotalPendingCount(): Flow<Int>

    @Query("DELETE FROM outbox_packets WHERE targetPeerId = :peerId")
    suspend fun deletePacketsForPeer(peerId: String)
}

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY addedAt ASC")
    fun observeAllServers(): Flow<List<ServerEntity>>

    @Query("SELECT * FROM servers")
    suspend fun getAllServersOnce(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE enabled = 1")
    suspend fun getEnabledServersOnce(): List<ServerEntity>

    @Query("SELECT * FROM servers WHERE id = :id LIMIT 1")
    suspend fun getServerById(id: String): ServerEntity?

    @Query("SELECT * FROM servers WHERE url = :url LIMIT 1")
    suspend fun getServerByUrl(url: String): ServerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServer(server: ServerEntity)

    @Query("UPDATE servers SET enabled = :enabled WHERE id = :id")
    suspend fun setServerEnabled(id: String, enabled: Boolean)

    @Query("UPDATE servers SET status = :status, lastError = :lastError, lastSyncAt = :syncAt WHERE id = :id")
    suspend fun updateServerStatus(id: String, status: String, lastError: String?, syncAt: Long)

    @Query("UPDATE servers SET accessToken = :token, accountHandle = :handle, clientId = :clientId, clientSecret = :clientSecret WHERE id = :id")
    suspend fun updateServerAuth(
        id: String,
        token: String?,
        handle: String?,
        clientId: String?,
        clientSecret: String?
    )

    @Query("DELETE FROM servers WHERE id = :id")
    suspend fun deleteServer(id: String)
}

@Dao
interface PostCommentDao {
    @Query("SELECT * FROM post_comments ORDER BY timestamp ASC")
    fun observeAllComments(): Flow<List<PostCommentEntity>>

    @Query("SELECT * FROM post_comments WHERE postId = :postId ORDER BY timestamp ASC")
    suspend fun getCommentsForPost(postId: String): List<PostCommentEntity>

    @Query("SELECT COUNT(*) FROM post_comments WHERE postId = :postId")
    suspend fun getCommentCountForPost(postId: String): Int

    @Query("SELECT * FROM post_comments WHERE id = :commentId LIMIT 1")
    suspend fun getCommentById(commentId: String): PostCommentEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertComment(comment: PostCommentEntity): Long

    @Query("DELETE FROM post_comments WHERE id = :commentId")
    suspend fun deleteCommentById(commentId: String)

    @Query("DELETE FROM post_comments WHERE postId = :postId")
    suspend fun deleteCommentsForPost(postId: String)

    @Query("UPDATE post_comments SET authorName = :authorName WHERE LOWER(authorNostrPubHex) = LOWER(:pubHex)")
    suspend fun updateNostrAuthorName(pubHex: String, authorName: String)

    @Query("UPDATE post_comments SET authorName = :authorName WHERE authorId = :myPeerId OR (:myPubHex != '' AND LOWER(authorNostrPubHex) = LOWER(:myPubHex))")
    suspend fun updateMyCommentsAuthorName(myPeerId: String, myPubHex: String, authorName: String)
}

