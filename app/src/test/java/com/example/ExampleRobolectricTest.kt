package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.NostrCrypto
import com.example.data.identity.BiometricLockHelper
import com.example.data.local.ChatMessageEntity
import com.example.data.local.NexoDatabase
import com.example.data.local.PeerEntity
import kotlinx.coroutines.runBlocking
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
        assertEquals("Nexo", appName)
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
}
