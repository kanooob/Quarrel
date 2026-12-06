package fr.galaxie.quarrel

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.identity.BiometricLockHelper
import fr.galaxie.quarrel.data.identity.IdentityStore
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.NexoDatabase
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.NostrRelayClient
import fr.galaxie.quarrel.ui.components.effectiveStreakCount
import fr.galaxie.quarrel.ui.components.isStreakExpiringSoon
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Quarrel", appName)
    }

    @Test
    fun `pin hash is deterministic per peer and differs for wrong pin`() {
        val h1 = BiometricLockHelper.hashPin("peer-1", "1234")
        val h2 = BiometricLockHelper.hashPin("peer-1", "1234")
        val h3 = BiometricLockHelper.hashPin("peer-1", "9999")
        val h4 = BiometricLockHelper.hashPin("peer-2", "1234")

        assertTrue(h1.isNotEmpty())
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)
        assertNotEquals(h1, h4)
    }

    @Test
    fun `chat message content hidden defaults to false`() {
        val msg = ChatMessageEntity(
            id = "m1",
            peerId = "p1",
            senderId = "me",
            isFromMe = true,
            text = "Salut",
            timestamp = 1000L
        )
        assertFalse(msg.isContentHidden)
        assertNull(msg.replyImagePath)
    }

    @Test
    fun `room stores reply image path and deletes group on leave`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val group = PeerEntity(
                    peerId = "grp_1",
                    displayName = "Week-end",
                    publicKeyBase64 = "pk",
                    isGroup = true,
                    groupMembersJson = """["aaaa","bbbb"]"""
                )
                db.peerDao().upsertPeer(group)
                val msg = ChatMessageEntity(
                    id = "m_reply_img",
                    peerId = "grp_1",
                    senderId = "me",
                    isFromMe = true,
                    text = "Trop belle photo !",
                    timestamp = 2000L,
                    replyToId = "post_1",
                    replyPreview = "Coucher de soleil",
                    replyImagePath = "/tmp/reply_thumb.jpg"
                )
                db.chatMessageDao().insertMessage(msg)

                val loaded = db.chatMessageDao().getMessageById("m_reply_img")
                assertNotNull(loaded)
                assertEquals("/tmp/reply_thumb.jpg", loaded?.replyImagePath)

                db.chatMessageDao().deleteConversation("grp_1")
                db.peerDao().deletePeer("grp_1")
                assertNull(db.peerDao().getPeerById("grp_1"))
                assertNull(db.chatMessageDao().getMessageById("m_reply_img"))

                val friend = PeerEntity(
                    peerId = "friend_1",
                    displayName = "npub1abc…",
                    publicKeyBase64 = "pk"
                )
                db.peerDao().upsertPeer(friend)
                assertFalse(db.peerDao().getPeerById("friend_1")!!.hasCustomNickname)
                db.peerDao().updatePeerDisplayName("friend_1", "Camille", true)
                val updatedFriend = db.peerDao().getPeerById("friend_1")
                assertEquals("Camille", updatedFriend?.displayName)
                assertTrue(updatedFriend?.hasCustomNickname == true)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `room blocking, group auto add toggle, and exclusive audience posts work properly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                val friend = PeerEntity(
                    peerId = "peer_a",
                    displayName = "Lucas",
                    publicKeyBase64 = "pk_a",
                    isApproved = true
                )
                db.peerDao().upsertPeer(friend)
                db.feedPostDao().insertPost(
                    FeedPostEntity(
                        id = "post_friend",
                        authorId = "peer_a",
                        authorName = "Lucas",
                        caption = "Photo test",
                        timestamp = 1000L
                    )
                )
                db.feedPostDao().insertPost(
                    FeedPostEntity(
                        id = "post_targeted",
                        authorId = "me",
                        authorName = "Moi",
                        caption = "Juste pour Lucas",
                        timestamp = 2000L,
                        audiencePeerId = "peer_a",
                        audienceLabel = "Lucas"
                    )
                )

                assertEquals(1, db.peerDao().observeApprovedPeers().first().size)
                assertEquals(0, db.peerDao().observeBlockedPeers().first().size)
                assertEquals(2, db.feedPostDao().observeApprovedFriendsFeed("me", "").first().size)

                // Block friend -> excluded from approved peers and feed, listed in blocked peers
                db.peerDao().setPeerBlocked("peer_a", true)
                assertEquals(0, db.peerDao().observeApprovedPeers().first().size)
                assertEquals(1, db.peerDao().observeBlockedPeers().first().size)
                val feedWhileBlocked = db.feedPostDao().observeApprovedFriendsFeed("me", "").first()
                assertEquals(1, feedWhileBlocked.size)
                assertEquals("post_targeted", feedWhileBlocked.first().id)
                assertEquals("peer_a", feedWhileBlocked.first().audiencePeerId)
                assertEquals("Lucas", feedWhileBlocked.first().audienceLabel)

                // Unblock restores visibility; toggle group auto-add per friend
                db.peerDao().setPeerBlocked("peer_a", false)
                assertEquals(1, db.peerDao().observeApprovedPeers().first().size)
                assertEquals(0, db.peerDao().observeBlockedPeers().first().size)

                db.peerDao().setPeerAllowGroupAutoAdd("peer_a", false)
                assertFalse(db.peerDao().getPeerById("peer_a")!!.allowGroupAutoAdd)
                db.peerDao().setPeerAllowGroupAutoAdd("peer_a", true)
                assertTrue(db.peerDao().getPeerById("peer_a")!!.allowGroupAutoAdd)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `nostr directory profile resolution drops released or deleted handles`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val client = NostrRelayClient()

        fun profileEvent(pubHex: String, createdAt: Long, id: String, handle: String, name: String): JSONObject =
            JSONObject().apply {
                put("id", id)
                put("pubkey", pubHex)
                put("kind", 30078)
                put("created_at", createdAt)
                put("tags", JSONArray().apply {
                    put(JSONArray(listOf("d", "nexo-profile")))
                    put(JSONArray(listOf("t", "nexo-dir")))
                })
                put("content", JSONObject().apply {
                    put("handle", handle)
                    put("display_name", name)
                }.toString())
            }

        val aliceOld = profileEvent(alice.publicKeyHex, 100L, "ev1", "galaxie", "Alice")
        val aliceCleared = profileEvent(alice.publicKeyHex, 200L, "ev2", "", "Alice")
        val bobClaim = profileEvent(bob.publicKeyHex, 250L, "ev3", "galaxie", "Bob")

        val resolvedAfterRename = client.resolveEffectiveProfiles(
            profileEvents = listOf(aliceOld, aliceCleared, bobClaim),
            deletionEvents = emptyList()
        )
        assertEquals(1, resolvedAfterRename.size)
        assertEquals(bob.publicKeyHex, resolvedAfterRename.first().pubHex)
        assertEquals("galaxie", resolvedAfterRename.first().handle)

        val bobDelete = JSONObject().apply {
            put("id", "del1")
            put("pubkey", bob.publicKeyHex)
            put("kind", 5)
            put("created_at", 300L)
            put("tags", JSONArray().apply {
                put(JSONArray(listOf("a", "30078:${bob.publicKeyHex}:nexo-profile")))
            })
            put("content", "released")
        }
        val resolvedAfterDelete = client.resolveEffectiveProfiles(
            profileEvents = listOf(bobClaim),
            deletionEvents = listOf(bobDelete)
        )
        assertTrue(resolvedAfterDelete.isEmpty())
    }

    @Test
    fun `nip59 gift wrap unwrap verifies signatures and hides metadata`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val eve = NostrCrypto.generateKeyPair()
        val payload = """{"nx":"chat","id":"gw1","text":"Message 100% anonyme"}"""

        val giftWrap = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = alice.privateKeyHex,
            recipientPubHex = bob.publicKeyHex,
            content = payload
        )

        val unwrappedByBob = NostrCrypto.unwrapGiftWrap(bob.privateKeyHex, giftWrap.toJsonObject())
        assertNotNull(unwrappedByBob)
        assertEquals(alice.publicKeyHex, unwrappedByBob!!.senderPubHex)
        assertEquals(bob.publicKeyHex, unwrappedByBob.recipientPubHex)
        assertEquals(payload, unwrappedByBob.content)
        assertEquals(14, unwrappedByBob.rumorKind)

        // Eve cannot unwrap Bob's gift wrap
        assertNull(NostrCrypto.unwrapGiftWrap(eve.privateKeyHex, giftWrap.toJsonObject()))

        // Tampered outer event fails Schnorr verification
        val tamperedJson = giftWrap.toJsonObject().apply {
            put("created_at", giftWrap.createdAt + 1L)
        }
        assertNull(NostrCrypto.unwrapGiftWrap(bob.privateKeyHex, tamperedJson))
    }

    @Test
    fun `photo-only flame streaks, synced likes, and primal public relay defaults work properly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val identityStore = IdentityStore(context)
        val db = NexoDatabase.getInstance(context, identityStore.currentDbName)
        val repository = NexoRepository(context, db, identityStore)

        runBlocking {
            val identity = repository.getOrCreateIdentity()
            repository.ensureDefaultFreeEncryptedServersSeeded()

            // Verify Primal Public Relay is seeded and enabled without Gratuit/E2EE labels
            val servers = repository.getAllServersOnce()
            val primal = servers.find { it.url == "wss://relay.primal.net" }
            assertNotNull(primal)
            assertEquals("Primal Public Relay", primal?.name)
            assertTrue(primal?.enabled == true)
            assertTrue(servers.none { it.name.contains("Gratuit", ignoreCase = true) || it.name.contains("E2EE", ignoreCase = true) })

            // Verify photo-only streak rules
            val peer = PeerEntity(
                peerId = "streak_friend",
                displayName = "Camille",
                publicKeyBase64 = "pk_streak",
                isApproved = true
            )
            db.peerDao().upsertPeer(peer)

            val day1Ms = 1_760_000_000_000L
            val day2Ms = day1Ms + 24L * 60L * 60L * 1000L
            val day1 = NexoRepository.epochDayLocal(day1Ms)
            val day2 = NexoRepository.epochDayLocal(day2Ms)

            // Plain text activity must NOT increment or start a streak
            repository.updateStreakForActivity("streak_friend", isFromMe = true, timestampMillis = day1Ms, isPhoto = false)
            repository.updateStreakForActivity("streak_friend", isFromMe = false, timestampMillis = day1Ms, isPhoto = false)
            var updated = db.peerDao().getPeerById("streak_friend")!!
            assertEquals(0, updated.streakCount)
            assertEquals(0L, updated.lastMySnapDay)
            assertEquals(0L, updated.lastPeerSnapDay)

            // Mutual photos on day1 and day2 build streak to 2
            repository.updateStreakForActivity("streak_friend", isFromMe = true, timestampMillis = day1Ms, isPhoto = true)
            repository.updateStreakForActivity("streak_friend", isFromMe = false, timestampMillis = day1Ms, isPhoto = true)
            updated = db.peerDao().getPeerById("streak_friend")!!
            assertEquals(1, updated.streakCount)
            assertEquals(day1, updated.streakUpdatedDay)
            assertTrue(isStreakExpiringSoon(updated, day2))
            assertEquals(1, effectiveStreakCount(updated, day2))
            assertEquals(0, effectiveStreakCount(updated, day2 + 1L))

            repository.updateStreakForActivity("streak_friend", isFromMe = true, timestampMillis = day2Ms, isPhoto = true)
            repository.updateStreakForActivity("streak_friend", isFromMe = false, timestampMillis = day2Ms, isPhoto = true)
            updated = db.peerDao().getPeerById("streak_friend")!!
            assertEquals(2, updated.streakCount)
            assertEquals(day2, updated.streakUpdatedDay)
            assertFalse(isStreakExpiringSoon(updated, day2))

            // Verify toggleLike + applyRemotePostLike sync state
            val postId = "post_sync_like"
            db.feedPostDao().insertPost(
                FeedPostEntity(
                    id = postId,
                    authorId = identity.peerId,
                    authorName = identity.displayName,
                    caption = "Coucher de soleil",
                    timestamp = day2Ms
                )
            )
            val toggleRes = repository.toggleLike(postId)
            assertNotNull(toggleRes)
            assertTrue(toggleRes!!.second)
            assertEquals(1, toggleRes.first.likesCount)

            repository.applyRemotePostLike(postId, actorKey = "abcdef123456", liked = true)
            // Re-applying same remote actor does not double count
            repository.applyRemotePostLike(postId, actorKey = "abcdef123456", liked = true)
            var post = db.feedPostDao().getPostById(postId)!!
            assertEquals(2, post.likesCount)
            assertTrue(post.isLikedByMe)

            repository.applyRemotePostLike(postId, actorKey = "abcdef123456", liked = false)
            post = db.feedPostDao().getPostById(postId)!!
            assertEquals(1, post.likesCount)
            assertTrue(post.isLikedByMe)
        }
    }
}
