package fr.galaxie.quarrel

import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.KeyBackupCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.crypto.NostrCrypto.hexToBytes
import fr.galaxie.quarrel.federation.MastodonClient
import fr.galaxie.quarrel.federation.NostrRelayClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NostrCryptoAndFederationTest {

    @Test
    fun `nostr keypair npub nsec roundtrip and schnorr signature verify`() {
        val kp = NostrCrypto.generateKeyPair()
        assertTrue(kp.npub.startsWith("npub1"))
        assertTrue(kp.nsec.startsWith("nsec1"))
        assertEquals(64, kp.publicKeyHex.length)
        assertEquals(64, kp.privateKeyHex.length)

        val imported = NostrCrypto.fromPrivateKeyInput(kp.nsec)
        assertNotNull(imported)
        assertEquals(kp.publicKeyHex, imported!!.publicKeyHex)
        assertEquals(kp.publicKeyHex, NostrCrypto.decodeNpubToHex(kp.npub))

        val event = NostrCrypto.createSignedEvent(
            privateKeyHex = kp.privateKeyHex,
            kind = 4,
            content = "encrypted-payload",
            tags = listOf(listOf("p", kp.publicKeyHex), listOf("t", "nexo-private"))
        )
        val idBytes = event.id.hexToBytes()
        val pubBytes = event.pubkey.hexToBytes()
        val sigBytes = event.sig.hexToBytes()
        assertTrue(NostrCrypto.verifySchnorr(idBytes, pubBytes, sigBytes))
        assertTrue(event.toJsonString().contains("\"nexo-private\""))
    }

    @Test
    fun `private server envelope decrypts only for approved recipient`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val eve = NostrCrypto.generateKeyPair()
        val privatePayload = """{"nx":"post","id":"p1","caption":"Photo privée entre amis","img":"base64img"}"""

        val encrypted = NostrCrypto.nip04Encrypt(alice.privateKeyHex, bob.publicKeyHex, privatePayload)
        assertTrue(encrypted.contains("?iv="))

        val decryptedByBob = NostrCrypto.nip04Decrypt(bob.privateKeyHex, alice.publicKeyHex, encrypted)
        assertEquals(privatePayload, decryptedByBob)

        val decryptedByEve = NostrCrypto.nip04Decrypt(eve.privateKeyHex, alice.publicKeyHex, encrypted)
        assertNull(decryptedByEve)
    }

    @Test
    fun `nip44 encrypt decrypt roundtrip pads length and rejects tampering or wrong key`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val eve = NostrCrypto.generateKeyPair()

        assertEquals(32, NostrCrypto.nip44CalcPaddedLen(1))
        assertEquals(32, NostrCrypto.nip44CalcPaddedLen(32))
        assertEquals(64, NostrCrypto.nip44CalcPaddedLen(33))
        assertEquals(96, NostrCrypto.nip44CalcPaddedLen(65))

        val message = """{"nx":"chat","id":"m1","text":"Salut secret 🔒✨"}"""
        val cipher = NostrCrypto.nip44Encrypt(alice.privateKeyHex, bob.publicKeyHex, message)
        assertEquals(message, NostrCrypto.nip44Decrypt(bob.privateKeyHex, alice.publicKeyHex, cipher))
        assertNull(NostrCrypto.nip44Decrypt(eve.privateKeyHex, alice.publicKeyHex, cipher))

        val tampered = cipher.dropLast(4) + "AAAA"
        assertNull(NostrCrypto.nip44Decrypt(bob.privateKeyHex, alice.publicKeyHex, tampered))
    }

    @Test
    fun `nip59 gift wrap hides sender and omits app tags`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val payload = """{"nx":"chat","id":"gw1","text":"Message 100% anonyme"}"""

        val giftWrap = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = alice.privateKeyHex,
            recipientPubHex = bob.publicKeyHex,
            content = payload
        )

        assertEquals(1059, giftWrap.kind)
        // Outer pubkey must be ephemeral and unlinkable to Alice
        assertFalse(giftWrap.pubkey.equals(alice.publicKeyHex, ignoreCase = true))
        // No nexo-private or app fingerprint tags allowed on outer envelope
        assertEquals(listOf(listOf("p", bob.publicKeyHex.lowercase())), giftWrap.tags)
        assertFalse(giftWrap.toJsonString().contains("nexo-private"))
        assertTrue(
            NostrCrypto.verifySchnorr(
                giftWrap.id.hexToBytes(),
                giftWrap.pubkey.hexToBytes(),
                giftWrap.sig.hexToBytes()
            )
        )
    }

    @Test
    fun `local identity defaults are private and anonymous`() {
        val identity = fr.galaxie.quarrel.data.identity.LocalIdentity(
            peerId = "me",
            displayName = "Alex",
            publicKeyBase64 = "pk",
            privateKeyBase64 = "sk"
        )
        assertFalse(identity.publicDirectoryEnabled)
        assertFalse(identity.shareLocation)
        assertTrue(identity.shareActivityStatus)
        assertTrue(identity.enableExternalFilters)
    }

    @Test
    fun `relay and mastodon urls normalize cleanly`() {
        val nostr = NostrRelayClient()
        assertEquals("wss://nos.lol", nostr.normalizeRelayUrl("nos.lol/"))
        assertEquals("ws://192.168.1.42:7777", nostr.normalizeRelayUrl("ws://192.168.1.42:7777/"))

        val masto = MastodonClient()
        assertEquals("https://mastodon.social", masto.normalizeBaseUrl("mastodon.social/"))
        assertEquals("https://piaille.fr", masto.normalizeBaseUrl("https://piaille.fr/"))
    }

    @Test
    fun `key backup file format and extract roundtrip works`() {
        val kp = NostrCrypto.generateKeyPair()
        val fileName = KeyBackupCodec.buildBackupFileName("Camille & Co!")
        assertEquals("quarrel-cle-camille_co.txt", fileName)

        val content = KeyBackupCodec.formatBackupContent(
            displayName = "Camille",
            nostrNsec = kp.nsec,
            nostrNpub = kp.npub,
            handle = "@Camille_B!"
        )
        val extractedKey = KeyBackupCodec.extractPrivateKey(content)
        val extractedName = KeyBackupCodec.extractDisplayName(content)
        val extractedHandle = KeyBackupCodec.extractHandle(content)

        assertEquals(kp.nsec, extractedKey)
        assertEquals("Camille", extractedName)
        assertEquals("camille_b", extractedHandle)

        val parsed = NostrCrypto.fromPrivateKeyInput(extractedKey!!)
        assertNotNull(parsed)
        assertEquals(kp.publicKeyHex, parsed!!.publicKeyHex)
        assertEquals(kp.privateKeyHex, parsed.privateKeyHex)

        // Ensure npub-only text is not misidentified as a private key
        assertNull(KeyBackupCodec.extractPrivateKey("Clé publique (npub) : ${kp.npub}"))
    }

    @Test
    fun `handle normalization and query detection work`() {
        assertEquals("camille.b", HandleCodec.normalizeHandle(" @Camille B "))
        assertEquals("@elodie.42", HandleCodec.formatDisplayHandle("Élodie 42!"))
        assertEquals("alex.dupont", HandleCodec.defaultHandleFromDisplayName("Alex Dupont", "abc123"))
        assertTrue(HandleCodec.isHandleQuery("@camille"))
        assertFalse(HandleCodec.isHandleQuery("quarrel://peer?id=123"))
        assertFalse(HandleCodec.isHandleQuery("QUARREL1:abc"))
        assertFalse(HandleCodec.isHandleQuery("nexo://peer?id=123"))
        assertFalse(HandleCodec.isHandleQuery("npub1qqqq"))
    }

    @Test
    fun `nexoscore calculates photos and messages weights accurately`() {
        val identity = fr.galaxie.quarrel.data.identity.LocalIdentity(
            peerId = "me",
            displayName = "Alex",
            publicKeyBase64 = "pk",
            privateKeyBase64 = "sk",
            photosSentCount = 3,      // +30
            photosReceivedCount = 4,  // +20
            messagesSentCount = 5,    // +10
            messagesReceivedCount = 7 // +7
        )
        assertEquals(67, identity.snapScore)
    }

    @Test
    fun `activity type formats discord-like status display`() {
        assertEquals(
            "🎵 Écoute • Daft Punk",
            fr.galaxie.quarrel.data.local.ActivityType.formatDisplay(
                fr.galaxie.quarrel.data.local.ActivityType.MUSIC,
                "Daft Punk"
            )
        )
        assertEquals(
            "🎮 Joue à",
            fr.galaxie.quarrel.data.local.ActivityType.formatDisplay(
                fr.galaxie.quarrel.data.local.ActivityType.GAMING,
                "   "
            )
        )
        assertEquals("", fr.galaxie.quarrel.data.local.ActivityType.formatDisplay("", "ignored"))

        val encoded = fr.galaxie.quarrel.data.local.ActivityType.encodeRichDetail(
            appName = "Spotify",
            details = "Instant Crush",
            state = "Daft Punk",
            startedAt = 1_000L
        )
        val parsed = fr.galaxie.quarrel.data.local.ActivityType.parseRichDetail(encoded)
        assertEquals("Spotify", parsed.appName)
        assertEquals("Instant Crush", parsed.details)
        assertEquals("Daft Punk", parsed.state)
        assertEquals(1_000L, parsed.startedAt)
        val formatted = fr.galaxie.quarrel.data.local.ActivityType.formatDisplay(
            type = fr.galaxie.quarrel.data.local.ActivityType.MUSIC,
            rawDetail = encoded,
            nowMillis = 66_000L
        )
        assertEquals("🎵 Écoute Spotify : Instant Crush (Daft Punk) • 01:05", formatted)
    }

    @Test
    fun `local identity defaults to friends group auto add and all notification channels enabled`() {
        val id = fr.galaxie.quarrel.data.identity.LocalIdentity(
            peerId = "me-1",
            displayName = "Alice",
            publicKeyBase64 = "pk",
            privateKeyBase64 = "sk"
        )
        assertEquals("FRIENDS", fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.FRIENDS)
        assertEquals("NOBODY", fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.NOBODY)
        assertEquals("EVERYONE", fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.EVERYONE)
        assertEquals(fr.galaxie.quarrel.data.local.GroupAutoAddPolicy.FRIENDS, id.groupAutoAddPolicy)
        assertTrue(id.notifyDirectChats)
        assertTrue(id.notifyGroupChats)
        assertTrue(id.notifyFriendPhotos)
        assertTrue(id.notifyFriendRequests)
    }

    @Test
    fun `photo flame helpers detect active, expiring, and expired streaks accurately`() {
        val day10 = 10_000L
        assertEquals(3, fr.galaxie.quarrel.ui.components.effectiveStreakCount(3, day10, day10))
        assertEquals(3, fr.galaxie.quarrel.ui.components.effectiveStreakCount(3, day10, day10 + 1L))
        assertEquals(0, fr.galaxie.quarrel.ui.components.effectiveStreakCount(3, day10, day10 + 2L))

        assertFalse(fr.galaxie.quarrel.ui.components.isStreakExpiringSoon(3, day10, day10, day10))
        assertTrue(fr.galaxie.quarrel.ui.components.isStreakExpiringSoon(3, day10, day10, day10 + 1L))
        assertFalse(fr.galaxie.quarrel.ui.components.isStreakExpiringSoon(3, day10, day10 + 1L, day10 + 1L))
        assertFalse(fr.galaxie.quarrel.ui.components.isStreakExpiringSoon(3, day10, day10, day10 + 2L))
        assertFalse(fr.galaxie.quarrel.ui.components.isStreakExpiringSoon(0, day10, day10, day10 + 1L))

        val dayA = fr.galaxie.quarrel.data.repository.NexoRepository.epochDayLocal(1_760_000_000_000L)
        val dayB = fr.galaxie.quarrel.data.repository.NexoRepository.epochDayLocal(1_760_000_000_000L + 24L * 60L * 60L * 1000L)
        assertEquals(dayA + 1L, dayB)

        val post = fr.galaxie.quarrel.data.local.FeedPostEntity(
            id = "p1",
            authorId = "a1",
            authorName = "Camille",
            caption = "Test",
            timestamp = 1_000L
        )
        assertEquals("[]", post.likedByJson)
    }

    @Test
    fun `targeted post audience matching covers single peer, multi peer, and group members`() {
        val bobHex = "a".repeat(64)
        val carolHex = "b".repeat(64)
        val group = fr.galaxie.quarrel.data.local.PeerEntity(
            peerId = "group_team",
            displayName = "Team",
            publicKeyBase64 = "",
            lastHost = "Groupe chiffré",
            lastPort = 0,
            isApproved = true,
            isGroup = true,
            groupMembersJson = """{"hexes":["$bobHex"],"peerIds":["peer_carol"]}"""
        )
        val blockedGroup = group.copy(peerId = "group_blocked", isBlocked = true)
        val groups = mapOf(group.peerId to group, blockedGroup.peerId to blockedGroup)

        // Unrestricted post matches any approved peer
        assertTrue(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = null,
                targetPeerId = "peer_bob",
                targetNostrPubHex = bobHex,
                groupsById = groups
            )
        )
        // Multi-peer targeted post matches listed peers only
        assertTrue(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "peer_alice, peer_bob",
                targetPeerId = "peer_bob",
                targetNostrPubHex = bobHex,
                groupsById = groups
            )
        )
        assertFalse(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "peer_alice, peer_bob",
                targetPeerId = "peer_dave",
                targetNostrPubHex = "c".repeat(64),
                groupsById = groups
            )
        )
        // Group targeted post matches member by hex or peerId, and excludes non-members / blocked groups
        assertTrue(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "group_team",
                targetPeerId = "p2p_bob",
                targetNostrPubHex = bobHex,
                groupsById = groups
            )
        )
        assertTrue(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "group_team",
                targetPeerId = "peer_carol",
                targetNostrPubHex = carolHex,
                groupsById = groups
            )
        )
        assertFalse(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "group_team",
                targetPeerId = "peer_dave",
                targetNostrPubHex = "c".repeat(64),
                groupsById = groups
            )
        )
        assertFalse(
            fr.galaxie.quarrel.data.repository.NexoRepository.isPostAudienceMatchForPeer(
                audiencePeerId = "group_blocked",
                targetPeerId = "p2p_bob",
                targetNostrPubHex = bobHex,
                groupsById = groups
            )
        )
    }

    @Test
    fun `nip59 gift wrap preserves targeted group photo payload structure`() {
        val alice = NostrCrypto.generateKeyPair()
        val bob = NostrCrypto.generateKeyPair()
        val payload = """{"nx":"post","id":"p_grp_1","authorName":"Alice","caption":"Pour vous","audienceType":"group","audienceId":"group_123","audienceLabel":"Amis Proches","groupName":"Amis Proches","groupMembers":["${alice.publicKeyHex}","${bob.publicKeyHex}"],"img":"AAAA"}"""

        val giftWrap = NostrCrypto.createGiftWrappedEvent(
            senderPrivHex = alice.privateKeyHex,
            recipientPubHex = bob.publicKeyHex,
            content = payload,
            rumorTags = listOf(listOf("p", bob.publicKeyHex.lowercase()))
        )

        val serialized = giftWrap.toJsonString()
        assertTrue(serialized.contains("\"kind\":1059"))
        assertTrue(serialized.contains(bob.publicKeyHex.lowercase()))
        // Ensure encrypted envelope does not leak plaintext group name or audienceType
        assertFalse(serialized.contains("Amis Proches"))
        assertFalse(serialized.contains("audienceType"))
    }

    @Test
    fun `ima adpcm codec encodes and decodes pcm speech frames cleanly`() {
        val sampleCount = 320
        val input = ShortArray(sampleCount) { idx ->
            (kotlin.math.sin(idx * 0.12) * 8000.0).toInt().toShort()
        }
        val encoded = fr.galaxie.quarrel.calls.ImaAdpcmCodec.encode(input, sampleCount)
        assertEquals(6 + sampleCount / 2, encoded.size)

        val decoded = fr.galaxie.quarrel.calls.ImaAdpcmCodec.decode(encoded)
        assertEquals(sampleCount, decoded.size)
        // After the ~20-sample ADPCM step-index warm-up from 0, steady-state error stays well bounded
        val steadyStateMaxError = (25 until sampleCount).maxOf { kotlin.math.abs(input[it] - decoded[it]) }
        assertTrue("Unexpected high steady-state ADPCM error: $steadyStateMaxError", steadyStateMaxError < 1200)
    }

    @Test
    fun `partitionFeedPosts keeps unseen posts above and seen posts below`() {
        val posts = listOf(
            fr.galaxie.quarrel.data.local.FeedPostEntity(id = "p4", authorId = "a", authorName = "A", caption = "4", timestamp = 4000L),
            fr.galaxie.quarrel.data.local.FeedPostEntity(id = "p3", authorId = "a", authorName = "A", caption = "3", timestamp = 3000L),
            fr.galaxie.quarrel.data.local.FeedPostEntity(id = "p2", authorId = "a", authorName = "A", caption = "2", timestamp = 2000L),
            fr.galaxie.quarrel.data.local.FeedPostEntity(id = "p1", authorId = "a", authorName = "A", caption = "1", timestamp = 1000L)
        )

        // When no seen watermark yet, all posts go in seen section so screen starts at top normally
        val (noMarkUnseen, noMarkSeen) = fr.galaxie.quarrel.ui.screens.partitionFeedPosts(posts, 0L)
        assertTrue(noMarkUnseen.isEmpty())
        assertEquals(4, noMarkSeen.size)

        // Watermark at 2000 -> p4, p3 are unseen (above divider), p2, p1 are seen (below divider)
        val (unseen, seen) = fr.galaxie.quarrel.ui.screens.partitionFeedPosts(posts, 2000L)
        assertEquals(listOf("p4", "p3"), unseen.map { it.id })
        assertEquals(listOf("p2", "p1"), seen.map { it.id })
    }

    @Test
    fun `filterFeedPosts filters by type, search query, and friend spotlight cleanly`() {
        val alice = fr.galaxie.quarrel.data.local.PeerEntity(
            peerId = "peer_alice",
            displayName = "Alice Martin",
            publicKeyBase64 = "pk_a",
            nostrPubHex = "a".repeat(64),
            isApproved = true
        )
        val bob = fr.galaxie.quarrel.data.local.PeerEntity(
            peerId = "peer_bob",
            displayName = "Bob",
            publicKeyBase64 = "pk_b",
            nostrPubHex = "b".repeat(64),
            isApproved = true
        )
        val posts = listOf(
            fr.galaxie.quarrel.data.local.FeedPostEntity(
                id = "p_photo_alice",
                authorId = alice.peerId,
                authorName = "Alice Martin",
                authorNostrPubHex = alice.nostrPubHex,
                caption = "Plage au soleil",
                imagePath = "/tmp/beach.jpg",
                timestamp = 4000L
            ),
            fr.galaxie.quarrel.data.local.FeedPostEntity(
                id = "p_text_bob",
                authorId = bob.peerId,
                authorName = "Bob",
                authorNostrPubHex = bob.nostrPubHex,
                caption = "Café du matin",
                timestamp = 3000L
            ),
            fr.galaxie.quarrel.data.local.FeedPostEntity(
                id = "p_priv_me",
                authorId = "me",
                authorName = "Moi",
                authorNostrPubHex = "f".repeat(64),
                caption = "Message privé",
                audiencePeerId = "peer_alice",
                timestamp = 2000L
            )
        )
        val peers = listOf(alice, bob)

        assertEquals(
            listOf("p_photo_alice"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.PHOTOS,
                searchQuery = "",
                selectedFriend = null,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
        assertEquals(
            listOf("p_text_bob", "p_priv_me"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.TEXT,
                searchQuery = "",
                selectedFriend = null,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
        assertEquals(
            listOf("p_priv_me"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.MINE,
                searchQuery = "",
                selectedFriend = null,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
        assertEquals(
            listOf("p_priv_me"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.PRIVATE,
                searchQuery = "",
                selectedFriend = null,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
        assertEquals(
            listOf("p_text_bob"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.ALL,
                searchQuery = "café",
                selectedFriend = null,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
        assertEquals(
            listOf("p_photo_alice"),
            fr.galaxie.quarrel.ui.screens.filterFeedPosts(
                posts = posts,
                filter = fr.galaxie.quarrel.ui.screens.FeedFilter.ALL,
                searchQuery = "",
                selectedFriend = alice,
                myPeerId = "me",
                myNostrPubHex = "f".repeat(64),
                peers = peers
            ).map { it.id }
        )
    }

    @Test
    fun `relay health cooldown, latency ranking, and round robin rotation work cleanly`() {
        val client = NostrRelayClient()
        val relays = listOf("wss://nos.lol", "wss://relay.damus.io", "wss://relay.primal.net")

        // Round-robin rotation cycles through all 3 relays in turn when healthy
        assertEquals(
            listOf("wss://nos.lol", "wss://relay.damus.io", "wss://relay.primal.net"),
            client.pickNextRoundRobinOrder(relays, cursor = 0, nowMs = 1_000L)
        )
        assertEquals(
            listOf("wss://relay.damus.io", "wss://relay.primal.net", "wss://nos.lol"),
            client.pickNextRoundRobinOrder(relays, cursor = 1, nowMs = 1_000L)
        )
        assertEquals(
            listOf("wss://relay.primal.net", "wss://nos.lol", "wss://relay.damus.io"),
            client.pickNextRoundRobinOrder(relays, cursor = 2, nowMs = 1_000L)
        )

        // Failing a relay puts it in cooldown and moves healthy backups ahead of it
        client.recordRelayFailure("wss://nos.lol/", nowMs = 10_000L)
        assertFalse(client.isRelayHealthy("wss://nos.lol", nowMs = 15_000L))
        assertTrue(client.isRelayHealthy("wss://relay.damus.io", nowMs = 15_000L))
        assertEquals(
            listOf("wss://relay.damus.io", "wss://relay.primal.net", "wss://nos.lol"),
            client.pickNextRoundRobinOrder(relays, cursor = 0, nowMs = 15_000L)
        )

        // Fast healthy relay ranks first among healthy relays
        client.recordRelaySuccess("wss://relay.primal.net", latencyMs = 80L, nowMs = 15_000L)
        client.recordRelaySuccess("wss://relay.damus.io", latencyMs = 420L, nowMs = 15_000L)
        assertEquals(
            listOf("wss://relay.primal.net", "wss://relay.damus.io", "wss://nos.lol"),
            client.rankRelaysByHealth(relays, nowMs = 15_000L)
        )

        // Recovery clears failure state and restores eligibility
        client.recordRelaySuccess("wss://nos.lol", latencyMs = 50L, nowMs = 30_000L)
        assertTrue(client.isRelayHealthy("wss://nos.lol", nowMs = 30_000L))
        assertEquals(
            listOf("wss://nos.lol", "wss://relay.primal.net", "wss://relay.damus.io"),
            client.rankRelaysByHealth(relays, nowMs = 30_000L)
        )
    }
}
