package fr.galaxie.quarrel

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.identity.BiometricLockHelper
import fr.galaxie.quarrel.data.identity.IdentityStore
import fr.galaxie.quarrel.data.local.ChatMessageEntity
import fr.galaxie.quarrel.data.local.DeliveryStatus
import fr.galaxie.quarrel.data.local.FeedPostEntity
import fr.galaxie.quarrel.data.local.NexoDatabase
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.DiscordClient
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

    @Test
    fun `location ttl is 24h and prunes expired peer and own locations`() {
        assertEquals(24L * 60L * 60L * 1000L, NexoRepository.LOCATION_TTL_MS)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                val now = 1_770_000_000_000L
                val expiredTs = now - NexoRepository.LOCATION_TTL_MS - 1_000L
                val freshTs = now - 60_000L

                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_old_loc",
                        displayName = "Alice",
                        publicKeyBase64 = "pk1",
                        isApproved = true,
                        latitude = 48.8566,
                        longitude = 2.3522,
                        locationLabel = "Paris",
                        locationUpdatedAt = expiredTs
                    )
                )
                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_fresh_loc",
                        displayName = "Bob",
                        publicKeyBase64 = "pk2",
                        isApproved = true,
                        latitude = 45.764,
                        longitude = 4.8357,
                        locationLabel = "Lyon",
                        locationUpdatedAt = freshTs
                    )
                )

                repository.pruneExpiredLocations(nowMillis = now)

                val oldPeer = db.peerDao().getPeerById("peer_old_loc")!!
                assertNull(oldPeer.latitude)
                assertNull(oldPeer.longitude)
                assertEquals("", oldPeer.locationLabel)
                assertEquals(0L, oldPeer.locationUpdatedAt)

                val freshPeer = db.peerDao().getPeerById("peer_fresh_loc")!!
                assertNotNull(freshPeer.latitude)
                assertEquals("Lyon", freshPeer.locationLabel)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `bounded photo post json stays within nip44 gift wrap limit and unwraps cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)
        val fedManager = fr.galaxie.quarrel.federation.FederationManager(repository)

        try {
            val bmp = android.graphics.Bitmap.createBitmap(1200, 1200, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint()
            for (y in 0 until 1200 step 40) {
                paint.color = if ((y / 40) % 2 == 0) android.graphics.Color.CYAN else android.graphics.Color.MAGENTA
                canvas.drawRect(0f, y.toFloat(), 1200f, (y + 40).toFloat(), paint)
            }
            val jpegStream = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, jpegStream)
            val largeImageBytes = jpegStream.toByteArray()

            val (innerJson, _) = fedManager.buildJsonWithBoundedImage(largeImageBytes) { imgB64 ->
                JSONObject().apply {
                    put("nx", "post")
                    put("id", "photo_bound_1")
                    put("authorName", "Alice")
                    put("caption", "Photo entre amis")
                    put("img", imgB64)
                    put("audienceType", "direct")
                    put("audienceId", "bob_id")
                }.toString()
            }

            assertTrue(innerJson.toByteArray(Charsets.UTF_8).size <= fr.galaxie.quarrel.federation.FederationManager.MAX_GIFT_WRAP_RUMOR_BYTES)
            assertTrue(JSONObject(innerJson).optString("img").isNotEmpty())

            val alice = NostrCrypto.generateKeyPair()
            val bob = NostrCrypto.generateKeyPair()
            val wrap = NostrCrypto.createGiftWrappedEvent(
                senderPrivHex = alice.privateKeyHex,
                recipientPubHex = bob.publicKeyHex,
                content = innerJson
            )
            val unwrapped = NostrCrypto.unwrapGiftWrap(bob.privateKeyHex, wrap.toJsonObject())
            assertNotNull(unwrapped)
            assertEquals("Photo entre amis", JSONObject(unwrapped!!.content).optString("caption"))
            assertEquals("photo_bound_1", JSONObject(unwrapped.content).optString("id"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `out-of-order remote post edit applies when post arrives later`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                val alice = NostrCrypto.generateKeyPair()
                val bob = NostrCrypto.generateKeyPair()
                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_alice",
                        displayName = "Alice",
                        publicKeyBase64 = "pk_alice",
                        nostrPubHex = alice.publicKeyHex,
                        isApproved = true
                    )
                )

                // Edit arrives BEFORE the original post (out-of-order Nostr/P2P delivery)
                val queued = repository.applyOrQueueRemotePostEdit(
                    postId = "post_ooo_1",
                    senderKeys = setOf(alice.publicKeyHex, "peer_alice"),
                    newCaption = "Texte corrigé",
                    editTsMillis = 5000L
                )
                assertTrue(queued)

                // Now the original post arrives with the initial caption
                val saved = repository.saveIncomingServerPost(
                    postId = "post_ooo_1",
                    senderPubHex = alice.publicKeyHex,
                    authorName = "Alice",
                    caption = "Texte initial",
                    filterName = null,
                    imageBytes = null,
                    serverUrl = "wss://nos.lol",
                    timestampMillis = 4000L
                )
                assertTrue(saved)

                val stored = db.feedPostDao().getPostById("post_ooo_1")!!
                assertEquals("Texte corrigé", stored.caption)
                assertTrue(stored.isEdited)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `targeted multi-peer post payload strips co-recipient names and ids for peers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            val bob = PeerEntity(
                peerId = "peer_bob",
                displayName = "Bob",
                publicKeyBase64 = "pk_bob",
                isApproved = true
            )
            val carol = PeerEntity(
                peerId = "peer_carol",
                displayName = "Carol",
                publicKeyBase64 = "pk_carol",
                isApproved = true
            )
            val post = FeedPostEntity(
                id = "post_multi_secret",
                authorId = "me",
                authorName = "Alice",
                caption = "Secret partagé",
                timestamp = 10_000L,
                audiencePeerId = "${bob.peerId},${carol.peerId}",
                audienceLabel = "Bob, Carol"
            )

            val bobPayload = repository.buildPostPayloadJson(post, imageBytes = null, forPeer = bob)
            assertFalse(bobPayload.contains("Carol"))
            assertFalse(bobPayload.contains("peer_carol"))
            assertFalse(bobPayload.contains("peer_bob"))
            assertEquals("peer", JSONObject(bobPayload).optString("audienceType"))
            assertEquals("Privé", JSONObject(bobPayload).optString("audienceLabel"))

            val ownerPayload = repository.buildPostPayloadJson(post, imageBytes = null, forPeer = null)
            assertTrue(ownerPayload.contains("Bob, Carol"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `feed post comments save, enforce delete authorization, and cascade on post delete`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                val me = repository.getOrCreateIdentity()
                val post = FeedPostEntity(
                    id = "post_comments_1",
                    authorId = me.peerId,
                    authorName = me.displayName,
                    authorNostrPubHex = me.nostrPublicKeyHex,
                    caption = "Soirée jeux",
                    timestamp = 10_000L
                )
                db.feedPostDao().insertPost(post)

                val added = repository.addLocalFeedComment(post.id, "Trop cool !")
                assertNotNull(added)
                assertTrue(
                    repository.saveIncomingFeedComment(
                        commentId = "c_bob_1",
                        postId = post.id,
                        senderId = "peer_bob",
                        senderName = "Bob",
                        senderPubHex = "b".repeat(64),
                        text = "J'arrive !",
                        timestamp = 10_500L
                    )
                )
                assertEquals(2, db.postCommentDao().getCommentsForPost(post.id).size)

                // Random third-party cannot delete Bob's comment on my post
                assertFalse(repository.deleteFeedCommentIfAuthorized("c_bob_1", setOf("peer_eve")))
                assertEquals(2, db.postCommentDao().getCommentsForPost(post.id).size)

                // Post author can moderate/delete Bob's comment
                assertTrue(repository.deleteFeedCommentIfAuthorized("c_bob_1", setOf(me.peerId)))
                assertEquals(1, db.postCommentDao().getCommentsForPost(post.id).size)

                // Deleting post cascades remaining comments
                repository.deletePost(post.id)
                assertTrue(db.postCommentDao().getCommentsForPost(post.id).isEmpty())
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `private comment enforcement rejects third-party content and syncs author count`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                val me = repository.getOrCreateIdentity()
                val bobPub = "b".repeat(64)
                val carolPub = "c".repeat(64)
                val alicePost = FeedPostEntity(
                    id = "post_bob_1",
                    authorId = "peer_bob",
                    authorName = "Bob",
                    authorNostrPubHex = bobPub,
                    caption = "Sortie vélo",
                    timestamp = 10_000L
                )
                db.feedPostDao().insertPost(alicePost)

                // Third-party comment from Carol on Bob's post must NOT be stored locally
                val rejected = repository.saveIncomingFeedComment(
                    commentId = "c_carol_1",
                    postId = alicePost.id,
                    senderId = "peer_carol",
                    senderName = "Carol",
                    senderPubHex = carolPub,
                    text = "Commentaire indiscret",
                    timestamp = 11_000L
                )
                assertFalse(rejected)
                assertTrue(db.postCommentDao().getCommentsForPost(alicePost.id).isEmpty())

                // Own comment on Bob's post IS stored locally for the comment author
                val myAdded = repository.addLocalFeedComment(alicePost.id, "Super photo Bob !")
                assertNotNull(myAdded)
                assertEquals(1, db.postCommentDao().getCommentsForPost(alicePost.id).size)

                // Unauthorized sender cannot spoof comment count
                assertFalse(repository.applyRemoteCommentCount(alicePost.id, 99, setOf(carolPub)))
                assertEquals(1, db.feedPostDao().getPostById(alicePost.id)?.commentsCount)

                // Post author (Bob) updates total comment count without exposing Carol's text
                assertTrue(repository.applyRemoteCommentCount(alicePost.id, 4, setOf(bobPub)))
                assertEquals(4, db.feedPostDao().getPostById(alicePost.id)?.commentsCount)
                assertEquals(1, db.postCommentDao().getCommentsForPost(alicePost.id).size)

                // Self-authored comment echo on Bob's post matching me is idempotent
                val myComment = myAdded!!.second
                assertFalse(
                    repository.saveIncomingFeedComment(
                        commentId = myComment.id,
                        postId = alicePost.id,
                        senderId = me.peerId,
                        senderName = me.displayName,
                        senderPubHex = me.nostrPublicKeyHex,
                        text = myComment.text,
                        timestamp = myComment.timestamp
                    )
                )
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `observeLatestMessagesPerPeer returns only the newest message per conversation`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()

        try {
            runBlocking {
                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_1",
                        displayName = "Alice",
                        publicKeyBase64 = "pk1",
                        isApproved = true
                    )
                )
                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_2",
                        displayName = "Bob",
                        publicKeyBase64 = "pk2",
                        isApproved = true
                    )
                )
                db.peerDao().upsertPeer(
                    PeerEntity(
                        peerId = "peer_3",
                        displayName = "Pending",
                        publicKeyBase64 = "pk3",
                        isApproved = false
                    )
                )
                db.chatMessageDao().insertMessage(
                    ChatMessageEntity(
                        id = "m_p1_old",
                        peerId = "peer_1",
                        senderId = "peer_1",
                        isFromMe = false,
                        text = "Ancien",
                        timestamp = 100L
                    )
                )
                db.chatMessageDao().insertMessage(
                    ChatMessageEntity(
                        id = "m_p1_new",
                        peerId = "peer_1",
                        senderId = "me",
                        isFromMe = true,
                        text = "Nouveau",
                        timestamp = 300L
                    )
                )
                db.chatMessageDao().insertMessage(
                    ChatMessageEntity(
                        id = "m_p2_only",
                        peerId = "peer_2",
                        senderId = "peer_2",
                        isFromMe = false,
                        text = "Salut",
                        timestamp = 200L
                    )
                )
                db.chatMessageDao().insertMessage(
                    ChatMessageEntity(
                        id = "m_p3_pending",
                        peerId = "peer_3",
                        senderId = "peer_3",
                        isFromMe = false,
                        text = "Ignoré",
                        timestamp = 400L
                    )
                )

                val latest = db.chatMessageDao().observeLatestMessagesPerPeer().first()
                assertEquals(listOf("m_p1_new", "m_p2_only"), latest.map { it.id })
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `discord status label maps idle to En ligne`() {
        assertEquals("En ligne", DiscordClient.formatStatusLabel("idle"))
        assertEquals("En ligne", DiscordClient.formatStatusLabel("online"))
        assertEquals("Ne pas déranger", DiscordClient.formatStatusLabel("dnd"))
        assertEquals("Hors ligne", DiscordClient.formatStatusLabel("offline"))
    }

    @Test
    fun `ensureDefaultFreeEncryptedServersSeeded restores all 3 default relays when existing install only has primal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                repository.getOrCreateIdentity()
                identityStore.resetDefaultServerSeedFlagsForTest()
                // Simulate legacy/upgraded install where default_servers_seeded was already true with only 1 relay
                db.serverDao().upsertServer(
                    fr.galaxie.quarrel.data.local.ServerEntity(
                        id = "default_primal_net",
                        type = fr.galaxie.quarrel.data.local.ServerType.NOSTR,
                        url = "wss://relay.primal.net",
                        name = "Primal Public Relay",
                        description = "Serveur relais",
                        enabled = true,
                        status = fr.galaxie.quarrel.data.local.ServerStatus.IDLE
                    )
                )
                identityStore.markDefaultServersSeeded()

                repository.ensureDefaultFreeEncryptedServersSeeded()

                val servers = repository.getAllServersOnce()
                val urls = servers.map { it.url }.toSet()
                assertEquals(3, servers.size)
                assertTrue("wss://nos.lol" in urls)
                assertTrue("wss://relay.damus.io" in urls)
                assertTrue("wss://relay.primal.net" in urls)
                assertTrue(servers.all { it.enabled })

                // Explicit user deletion after v2 migration stays deleted
                val nos = servers.first { it.url == "wss://nos.lol" }
                repository.deleteServer(nos)
                repository.ensureDefaultFreeEncryptedServersSeeded()
                val remainingUrls = repository.getAllServersOnce().map { it.url }.toSet()
                assertEquals(2, remainingUrls.size)
                assertFalse("wss://nos.lol" in remainingUrls)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `discord lanyard init state parser resolves username, legacy #0 tag, at-sign and global name`() {
        val sampleInitState = """
            {
              "op": 0,
              "t": "INIT_STATE",
              "d": {
                "111111111111111111": {
                  "discord_user": {
                    "id": "111111111111111111",
                    "username": "alice_dev",
                    "global_name": "Alice Display",
                    "display_name": "Alice"
                  },
                  "discord_status": "online",
                  "activities": [{"name": "Visual Studio Code", "type": 0}]
                },
                "222222222222222222": {
                  "discord_user": {
                    "id": "222222222222222222",
                    "username": "bob.gamer",
                    "global_name": "Bobby",
                    "display_name": "Bobby"
                  },
                  "discord_status": "dnd",
                  "spotify": {"song": "Track", "artist": "Artist"}
                }
              }
            }
        """.trimIndent()

        assertEquals("111111111111111111", DiscordClient.findUserIdInLanyardInitStateJson(sampleInitState, "alice_dev"))
        assertEquals("111111111111111111", DiscordClient.findUserIdInLanyardInitStateJson(sampleInitState, "@Alice_Dev"))
        assertEquals("111111111111111111", DiscordClient.findUserIdInLanyardInitStateJson(sampleInitState, "alice_dev#0"))
        assertEquals("222222222222222222", DiscordClient.findUserIdInLanyardInitStateJson(sampleInitState, "Bobby"))
        assertNull(DiscordClient.findUserIdInLanyardInitStateJson(sampleInitState, "nobody_here"))
    }

    @Test
    fun `incoming server chat skips unread increment when chat is open, timestamp already read, or duplicate`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                repository.getOrCreateIdentity()
                val alice = NostrCrypto.generateKeyPair()
                val peer = PeerEntity(
                    peerId = "peer_alice_seen",
                    displayName = "Alice",
                    publicKeyBase64 = "pk_alice_seen",
                    nostrPubHex = alice.publicKeyHex,
                    isApproved = true,
                    unreadCount = 0
                )
                db.peerDao().upsertPeer(peer)

                // 1. Message received while conversation is currently open -> marked READ, unread stays 0
                repository.activeChatPeerId = peer.peerId
                assertTrue(
                    repository.saveIncomingServerChat(
                        eventId = "msg_open_1",
                        senderPubHex = alice.publicKeyHex,
                        text = "Coucou en direct",
                        imageBytes = null,
                        timestampMillis = 20_000L
                    )
                )
                val openMsg = db.chatMessageDao().getMessageById("msg_open_1")!!
                assertEquals(DeliveryStatus.READ, openMsg.deliveryStatus)
                assertEquals(0, db.peerDao().getPeerById(peer.peerId)!!.unreadCount)

                // 2. Duplicate eventId is ignored
                assertFalse(
                    repository.saveIncomingServerChat(
                        eventId = "msg_open_1",
                        senderPubHex = alice.publicKeyHex,
                        text = "Coucou en direct",
                        imageBytes = null,
                        timestampMillis = 20_000L
                    )
                )

                // 3. Older message arriving out-of-order while chat is closed (ts <= latestReadTs) -> already seen
                repository.activeChatPeerId = null
                assertTrue(
                    repository.saveIncomingServerChat(
                        eventId = "msg_old_2",
                        senderPubHex = alice.publicKeyHex,
                        text = "Ancien message rattrapé",
                        imageBytes = null,
                        timestampMillis = 15_000L
                    )
                )
                val olderMsg = db.chatMessageDao().getMessageById("msg_old_2")!!
                assertEquals(DeliveryStatus.READ, olderMsg.deliveryStatus)
                assertEquals(0, db.peerDao().getPeerById(peer.peerId)!!.unreadCount)

                // 4. Genuinely newer message while chat is closed -> DELIVERED & unread incremented
                assertTrue(
                    repository.saveIncomingServerChat(
                        eventId = "msg_new_3",
                        senderPubHex = alice.publicKeyHex,
                        text = "Nouveau message non vu",
                        imageBytes = null,
                        timestampMillis = 30_000L
                    )
                )
                val newerMsg = db.chatMessageDao().getMessageById("msg_new_3")!!
                assertEquals(DeliveryStatus.DELIVERED, newerMsg.deliveryStatus)
                assertEquals(1, db.peerDao().getPeerById(peer.peerId)!!.unreadCount)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun `addOrUpdateNostrContact uses handle fallback and upgrades npub placeholder to real pseudo`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, NexoDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val identityStore = IdentityStore(context)
        val repository = NexoRepository(context, db, identityStore)

        try {
            runBlocking {
                repository.getOrCreateIdentity()
                val bob = NostrCrypto.generateKeyPair()

                // First contact without displayName falls back to @handle rather than npub1...
                val initial = repository.addOrUpdateNostrContact(
                    pubHex = bob.publicKeyHex,
                    displayName = null,
                    handle = "bob_paris",
                    isApproved = false
                )
                assertEquals("@bob_paris", initial.displayName)
                assertEquals("bob_paris", initial.handle)

                // Incoming npub placeholder if no name or handle, then replaced cleanly when profile arrives
                val carol = NostrCrypto.generateKeyPair()
                val pending = repository.addOrUpdateNostrContact(
                    pubHex = carol.publicKeyHex,
                    displayName = null,
                    handle = null,
                    isApproved = false
                )
                assertTrue(pending.displayName.startsWith("npub1"))

                val upgraded = repository.addOrUpdateNostrContact(
                    pubHex = carol.publicKeyHex,
                    displayName = "Carol",
                    handle = "carol42",
                    isApproved = false
                )
                assertEquals("Carol", upgraded.displayName)
                assertEquals("carol42", upgraded.handle)
            }
        } finally {
            db.close()
        }
    }
}
