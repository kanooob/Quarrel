package fr.galaxie.quarrel.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.concurrent.ConcurrentHashMap

@Database(
    entities = [
        PeerEntity::class,
        ChatMessageEntity::class,
        FeedPostEntity::class,
        OutboxPacketEntity::class,
        ServerEntity::class,
        PostCommentEntity::class
    ],
    version = 13,
    exportSchema = false
)
abstract class NexoDatabase : RoomDatabase() {
    abstract fun peerDao(): PeerDao
    abstract fun chatMessageDao(): ChatMessageDao
    abstract fun feedPostDao(): FeedPostDao
    abstract fun outboxDao(): OutboxDao
    abstract fun serverDao(): ServerDao
    abstract fun postCommentDao(): PostCommentDao

    companion object {
        private val instances = ConcurrentHashMap<String, NexoDatabase>()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN protocol TEXT NOT NULL DEFAULT 'P2P'")
                db.execSQL("ALTER TABLE peers ADD COLUMN nostrPubHex TEXT")

                db.execSQL("ALTER TABLE feed_posts ADD COLUMN sourceType TEXT NOT NULL DEFAULT 'P2P'")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN serverUrl TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN remoteId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN authorAvatarUrl TEXT")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN remoteImageUrl TEXT")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN isSnap INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN snapDurationSec INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN expiresAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN snapViewed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN authorNostrPubHex TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS servers (
                        id TEXT NOT NULL PRIMARY KEY,
                        type TEXT NOT NULL,
                        url TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        enabled INTEGER NOT NULL,
                        accessToken TEXT,
                        accountHandle TEXT,
                        clientId TEXT,
                        clientSecret TEXT,
                        status TEXT NOT NULL,
                        lastError TEXT,
                        lastSyncAt INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN isApproved INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN handle TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE peers ADD COLUMN avatarPath TEXT")
                db.execSQL("ALTER TABLE peers ADD COLUMN allowPhotos INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE peers ADD COLUMN streakCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN lastMySnapDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN lastPeerSnapDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN streakUpdatedDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN activityType TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE peers ADD COLUMN activityDetail TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE peers ADD COLUMN activityUpdatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN latitude REAL")
                db.execSQL("ALTER TABLE peers ADD COLUMN longitude REAL")
                db.execSQL("ALTER TABLE peers ADD COLUMN locationLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE peers ADD COLUMN locationUpdatedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN isGroup INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN groupMembersJson TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE chat_messages ADD COLUMN senderName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN isEdited INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN isDeleted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN reactionsJson TEXT NOT NULL DEFAULT '{}'")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyToId TEXT")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyPreview TEXT")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN isContentHidden INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN replyImagePath TEXT")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN hasCustomNickname INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN isEdited INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN isBlocked INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE peers ADD COLUMN allowGroupAutoAdd INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN audiencePeerId TEXT")
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN audienceLabel TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN likedByJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE peers ADD COLUMN presenceStatus TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS post_comments (
                        id TEXT NOT NULL PRIMARY KEY,
                        postId TEXT NOT NULL,
                        authorId TEXT NOT NULL,
                        authorName TEXT NOT NULL,
                        authorNostrPubHex TEXT,
                        text TEXT NOT NULL,
                        timestamp INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE feed_posts ADD COLUMN commentsCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE feed_posts SET commentsCount = (SELECT COUNT(*) FROM post_comments WHERE post_comments.postId = feed_posts.id)")
            }
        }

        fun getInstance(context: Context, dbName: String = "nexo_p2p.db"): NexoDatabase {
            val safeName = dbName.trim().ifBlank { "nexo_p2p.db" }
            return instances[safeName] ?: synchronized(this) {
                instances[safeName] ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexoDatabase::class.java,
                    safeName
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13
                    )
                    .build()
                    .also { instances[safeName] = it }
            }
        }

        fun closeAndRemove(dbName: String) {
            synchronized(this) {
                instances.remove(dbName)?.close()
            }
        }
    }
}
