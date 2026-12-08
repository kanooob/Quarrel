package fr.galaxie.quarrel.data.identity

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import fr.galaxie.quarrel.crypto.CryptoManager
import fr.galaxie.quarrel.crypto.HandleCodec
import fr.galaxie.quarrel.crypto.NostrCrypto
import fr.galaxie.quarrel.data.local.GroupAutoAddPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.identityDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexo_identity")

private fun normalizeGroupPolicy(raw: String?): String = when (raw?.trim()?.uppercase()) {
    GroupAutoAddPolicy.NOBODY -> GroupAutoAddPolicy.NOBODY
    GroupAutoAddPolicy.EVERYONE -> GroupAutoAddPolicy.EVERYONE
    else -> GroupAutoAddPolicy.FRIENDS
}

data class LocalIdentity(
    val peerId: String,
    val displayName: String,
    val handle: String = "",
    val useHandle: Boolean = true,
    val publicKeyBase64: String,
    val privateKeyBase64: String,
    val nostrPublicKeyHex: String = "",
    val nostrPrivateKeyHex: String = "",
    val isOnboarded: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val avatarPath: String? = null,
    val activityType: String = "",
    val activityDetail: String = "",
    val activitySource: String = "",
    val shareActivityStatus: Boolean = true,
    val showStreaksAndScore: Boolean = true,
    val shareLocation: Boolean = false,
    val showMapFeature: Boolean = true,
    val enableExternalFilters: Boolean = true,
    val publicDirectoryEnabled: Boolean = false,
    val sharePreciseLocation: Boolean = false,
    val myLatitude: Double? = null,
    val myLongitude: Double? = null,
    val myLocationLabel: String = "",
    val myLocationUpdatedAt: Long = 0L,
    val lastSeenFeedTimestamp: Long = 0L,
    val photosSentCount: Int = 0,
    val photosReceivedCount: Int = 0,
    val messagesSentCount: Int = 0,
    val messagesReceivedCount: Int = 0,
    val appLockPinHash: String = "",
    val appLockBiometricEnabled: Boolean = false,
    val autoDetectAudioActivity: Boolean = false,
    val discordUserId: String = "",
    val discordUsername: String = "",
    val discordAccessToken: String = "",
    val discordStatus: String = "online",
    val autoDeleteHours: Int = 0,
    val groupAutoAddPolicy: String = GroupAutoAddPolicy.FRIENDS,
    val notifyDirectChats: Boolean = true,
    val notifyGroupChats: Boolean = true,
    val notifyFriendPhotos: Boolean = true,
    val notifyFriendRequests: Boolean = true,
    val lastVaultSyncAt: Long = 0L,
    val dbName: String = "nexo_p2p.db"
) {
    val activityParts: fr.galaxie.quarrel.data.local.RichActivityParts
        get() = fr.galaxie.quarrel.data.local.ActivityType.parseRichDetail(activityDetail)
    val normalizedHandle: String
        get() = if (!useHandle) "" else HandleCodec.normalizeHandle(handle)
    val displayHandle: String
        get() = if (!useHandle || normalizedHandle.isBlank()) "" else HandleCodec.formatDisplayHandle(normalizedHandle)
    val nostrNpub: String
        get() = if (nostrPublicKeyHex.isNotBlank()) NostrCrypto.hexToNpub(nostrPublicKeyHex) else ""
    val nostrNsec: String
        get() = if (nostrPrivateKeyHex.isNotBlank()) {
            NostrCrypto.fromPrivateKeyInput(nostrPrivateKeyHex)?.nsec ?: ""
        } else ""
    val isAppLockEnabled: Boolean
        get() = appLockPinHash.isNotBlank() || appLockBiometricEnabled

    val snapScore: Int
        get() = (photosSentCount * 10) +
            (photosReceivedCount * 5) +
            (messagesSentCount * 2) +
            (messagesReceivedCount * 1)
}

data class SavedAccountSummary(
    val accountId: String,
    val displayName: String,
    val displayHandle: String,
    val avatarPath: String?,
    val nostrNpub: String,
    val dbName: String,
    val isActive: Boolean,
    val isOnboarded: Boolean
)

private data class SavedAccountRecord(
    val accountId: String,
    val dbName: String,
    val peerId: String,
    val displayName: String,
    val handle: String,
    val useHandle: Boolean,
    val publicKeyBase64: String,
    val privateKeyBase64: String,
    val nostrPublicKeyHex: String,
    val nostrPrivateKeyHex: String,
    val isOnboarded: Boolean,
    val notificationsEnabled: Boolean,
    val avatarPath: String?,
    val activityType: String,
    val activityDetail: String,
    val activitySource: String = "",
    val shareActivityStatus: Boolean,
    val showStreaksAndScore: Boolean,
    val shareLocation: Boolean,
    val showMapFeature: Boolean,
    val enableExternalFilters: Boolean,
    val publicDirectoryEnabled: Boolean,
    val sharePreciseLocation: Boolean,
    val myLatitude: Double?,
    val myLongitude: Double?,
    val myLocationLabel: String,
    val myLocationUpdatedAt: Long = 0L,
    val lastSeenFeedTimestamp: Long = 0L,
    val photosSentCount: Int,
    val photosReceivedCount: Int,
    val messagesSentCount: Int,
    val messagesReceivedCount: Int,
    val appLockPinHash: String,
    val appLockBiometricEnabled: Boolean,
    val autoDetectAudioActivity: Boolean,
    val discordUserId: String,
    val discordUsername: String,
    val discordAccessToken: String,
    val discordStatus: String,
    val autoDeleteHours: Int,
    val groupAutoAddPolicy: String,
    val notifyDirectChats: Boolean,
    val notifyGroupChats: Boolean,
    val notifyFriendPhotos: Boolean,
    val notifyFriendRequests: Boolean,
    val lastVaultSyncAt: Long,
    val defaultServersSeeded: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("accountId", accountId)
        put("dbName", dbName)
        put("peerId", peerId)
        put("displayName", displayName)
        put("handle", handle)
        put("useHandle", useHandle)
        put("publicKeyBase64", publicKeyBase64)
        put("privateKeyBase64", privateKeyBase64)
        put("nostrPublicKeyHex", nostrPublicKeyHex)
        put("nostrPrivateKeyHex", nostrPrivateKeyHex)
        put("isOnboarded", isOnboarded)
        put("notificationsEnabled", notificationsEnabled)
        if (avatarPath != null) put("avatarPath", avatarPath)
        put("activityType", activityType)
        put("activityDetail", activityDetail)
        put("activitySource", activitySource)
        put("shareActivityStatus", shareActivityStatus)
        put("showStreaksAndScore", showStreaksAndScore)
        put("shareLocation", shareLocation)
        put("showMapFeature", showMapFeature)
        put("enableExternalFilters", enableExternalFilters)
        put("publicDirectoryEnabled", publicDirectoryEnabled)
        put("sharePreciseLocation", sharePreciseLocation)
        if (myLatitude != null) put("myLatitude", myLatitude)
        if (myLongitude != null) put("myLongitude", myLongitude)
        put("myLocationLabel", myLocationLabel)
        put("myLocationUpdatedAt", myLocationUpdatedAt)
        put("lastSeenFeedTimestamp", lastSeenFeedTimestamp)
        put("photosSentCount", photosSentCount)
        put("photosReceivedCount", photosReceivedCount)
        put("messagesSentCount", messagesSentCount)
        put("messagesReceivedCount", messagesReceivedCount)
        put("appLockPinHash", appLockPinHash)
        put("appLockBiometricEnabled", appLockBiometricEnabled)
        put("autoDetectAudioActivity", autoDetectAudioActivity)
        put("discordUserId", discordUserId)
        put("discordUsername", discordUsername)
        put("discordAccessToken", discordAccessToken)
        put("discordStatus", discordStatus)
        put("autoDeleteHours", autoDeleteHours)
        put("groupAutoAddPolicy", groupAutoAddPolicy)
        put("notifyDirectChats", notifyDirectChats)
        put("notifyGroupChats", notifyGroupChats)
        put("notifyFriendPhotos", notifyFriendPhotos)
        put("notifyFriendRequests", notifyFriendRequests)
        put("lastVaultSyncAt", lastVaultSyncAt)
        put("defaultServersSeeded", defaultServersSeeded)
    }

    fun toSummary(activeId: String): SavedAccountSummary {
        val normHandle = if (useHandle) HandleCodec.normalizeHandle(handle) else ""
        val formattedHandle = if (useHandle && normHandle.isNotBlank()) HandleCodec.formatDisplayHandle(normHandle) else ""
        return SavedAccountSummary(
            accountId = accountId,
            displayName = displayName,
            displayHandle = formattedHandle,
            avatarPath = avatarPath,
            nostrNpub = if (nostrPublicKeyHex.isNotBlank()) NostrCrypto.hexToNpub(nostrPublicKeyHex) else "",
            dbName = dbName,
            isActive = accountId == activeId,
            isOnboarded = isOnboarded
        )
    }

    companion object {
        fun fromJson(obj: JSONObject): SavedAccountRecord? {
            val peerId = obj.optString("peerId", "")
            val pub = obj.optString("publicKeyBase64", "")
            val priv = obj.optString("privateKeyBase64", "")
            if (peerId.isBlank() || pub.isBlank() || priv.isBlank()) return null
            val accountId = obj.optString("accountId", peerId).ifBlank { peerId }
            val useHandle = obj.optBoolean("useHandle", true)
            val handle = obj.optString("handle", "")
            return SavedAccountRecord(
                accountId = accountId,
                dbName = obj.optString("dbName", "nexo_p2p.db").ifBlank { "nexo_p2p.db" },
                peerId = peerId,
                displayName = obj.optString("displayName", "Appareil"),
                handle = handle,
                useHandle = useHandle,
                publicKeyBase64 = pub,
                privateKeyBase64 = priv,
                nostrPublicKeyHex = obj.optString("nostrPublicKeyHex", ""),
                nostrPrivateKeyHex = obj.optString("nostrPrivateKeyHex", ""),
                isOnboarded = obj.optBoolean("isOnboarded", false),
                notificationsEnabled = obj.optBoolean("notificationsEnabled", true),
                avatarPath = obj.optString("avatarPath", "").takeIf { it.isNotBlank() && it != "null" },
                activityType = obj.optString("activityType", ""),
                activityDetail = obj.optString("activityDetail", ""),
                activitySource = obj.optString("activitySource", ""),
                shareActivityStatus = obj.optBoolean("shareActivityStatus", true),
                showStreaksAndScore = obj.optBoolean("showStreaksAndScore", true),
                shareLocation = obj.optBoolean("shareLocation", false),
                showMapFeature = obj.optBoolean("showMapFeature", true),
                enableExternalFilters = obj.optBoolean("enableExternalFilters", true),
                publicDirectoryEnabled = if (useHandle) obj.optBoolean("publicDirectoryEnabled", handle.isNotBlank()) else false,
                sharePreciseLocation = obj.optBoolean("sharePreciseLocation", false),
                myLatitude = if (obj.has("myLatitude") && !obj.isNull("myLatitude")) obj.optDouble("myLatitude") else null,
                myLongitude = if (obj.has("myLongitude") && !obj.isNull("myLongitude")) obj.optDouble("myLongitude") else null,
                myLocationLabel = obj.optString("myLocationLabel", ""),
                myLocationUpdatedAt = obj.optLong("myLocationUpdatedAt", 0L),
                lastSeenFeedTimestamp = obj.optLong("lastSeenFeedTimestamp", 0L),
                photosSentCount = obj.optInt("photosSentCount", 0),
                photosReceivedCount = obj.optInt("photosReceivedCount", 0),
                messagesSentCount = obj.optInt("messagesSentCount", 0),
                messagesReceivedCount = obj.optInt("messagesReceivedCount", 0),
                appLockPinHash = obj.optString("appLockPinHash", ""),
                appLockBiometricEnabled = obj.optBoolean("appLockBiometricEnabled", false),
                autoDetectAudioActivity = obj.optBoolean("autoDetectAudioActivity", false),
                discordUserId = obj.optString("discordUserId", ""),
                discordUsername = obj.optString("discordUsername", ""),
                discordAccessToken = obj.optString("discordAccessToken", ""),
                discordStatus = obj.optString("discordStatus", "online"),
                autoDeleteHours = obj.optInt("autoDeleteHours", 0),
                groupAutoAddPolicy = normalizeGroupPolicy(obj.optString("groupAutoAddPolicy", GroupAutoAddPolicy.FRIENDS)),
                notifyDirectChats = obj.optBoolean("notifyDirectChats", true),
                notifyGroupChats = obj.optBoolean("notifyGroupChats", true),
                notifyFriendPhotos = obj.optBoolean("notifyFriendPhotos", true),
                notifyFriendRequests = obj.optBoolean("notifyFriendRequests", true),
                lastVaultSyncAt = obj.optLong("lastVaultSyncAt", 0L),
                defaultServersSeeded = obj.optBoolean("defaultServersSeeded", false)
            )
        }
    }
}

class IdentityStore(private val context: Context) {
    private val keyPeerId = stringPreferencesKey("peer_id")
    private val keyDisplayName = stringPreferencesKey("display_name")
    private val keyHandle = stringPreferencesKey("handle")
    private val keyUseHandle = booleanPreferencesKey("use_handle")
    private val keyPub = stringPreferencesKey("public_key")
    private val keyPriv = stringPreferencesKey("private_key")
    private val keyNostrPub = stringPreferencesKey("nostr_pub_hex")
    private val keyNostrPriv = stringPreferencesKey("nostr_priv_hex")
    private val keyDefaultServersSeeded = booleanPreferencesKey("default_servers_seeded")
    private val keyPrimalCleanServersMigrated = booleanPreferencesKey("primal_clean_servers_v1")
    private val keyIsOnboarded = booleanPreferencesKey("is_onboarded")
    private val keyNotificationsEnabled = booleanPreferencesKey("notifications_enabled")

    private val keyAvatarPath = stringPreferencesKey("avatar_path")
    private val keyActivityType = stringPreferencesKey("activity_type")
    private val keyActivityDetail = stringPreferencesKey("activity_detail")
    private val keyActivitySource = stringPreferencesKey("activity_source")
    private val keyShareActivity = booleanPreferencesKey("share_activity_status")
    private val keyShareActivityDefaultMigrated = booleanPreferencesKey("share_activity_default_migrated_v1")
    private val keyShowStreaksAndScore = booleanPreferencesKey("show_streaks_and_score")
    private val keyShareLocation = booleanPreferencesKey("share_location")
    private val keyShowMapFeature = booleanPreferencesKey("show_map_feature")
    private val keyEnableExternalFilters = booleanPreferencesKey("enable_external_filters")
    private val keyPublicDirectoryEnabled = booleanPreferencesKey("public_directory_enabled")
    private val keySharePreciseLocation = booleanPreferencesKey("share_precise_location")
    private val keyMyLat = doublePreferencesKey("my_latitude")
    private val keyMyLon = doublePreferencesKey("my_longitude")
    private val keyMyLocLabel = stringPreferencesKey("my_location_label")
    private val keyMyLocUpdatedAt = longPreferencesKey("my_location_updated_at")
    private val keyLastSeenFeedTs = longPreferencesKey("last_seen_feed_timestamp")
    private val keyPhotosSent = intPreferencesKey("score_photos_sent")
    private val keyPhotosReceived = intPreferencesKey("score_photos_received")
    private val keyMsgsSent = intPreferencesKey("score_msgs_sent")
    private val keyMsgsReceived = intPreferencesKey("score_msgs_received")
    private val keyAppLockPinHash = stringPreferencesKey("app_lock_pin_hash")
    private val keyAppLockBiometric = booleanPreferencesKey("app_lock_biometric")
    private val keyAutoDetectAudio = booleanPreferencesKey("auto_detect_audio_activity")
    private val keyDiscordUserId = stringPreferencesKey("discord_user_id")
    private val keyDiscordUsername = stringPreferencesKey("discord_username")
    private val keyDiscordAccessToken = stringPreferencesKey("discord_access_token")
    private val keyDiscordStatus = stringPreferencesKey("discord_status")
    private val keyAutoDeleteHours = intPreferencesKey("auto_delete_hours")
    private val keyGroupAutoAddPolicy = stringPreferencesKey("group_auto_add_policy")
    private val keyNotifyDirectChats = booleanPreferencesKey("notify_direct_chats")
    private val keyNotifyGroupChats = booleanPreferencesKey("notify_group_chats")
    private val keyNotifyFriendPhotos = booleanPreferencesKey("notify_friend_photos")
    private val keyNotifyFriendRequests = booleanPreferencesKey("notify_friend_requests")
    private val keyLastVaultSyncAt = longPreferencesKey("last_vault_sync_at")

    private val keyActiveDbName = stringPreferencesKey("active_db_name")
    private val keySavedAccountsJson = stringPreferencesKey("saved_accounts_json")
    private val keyPreviousAccountId = stringPreferencesKey("previous_active_account_id")

    @Volatile
    var currentDbName: String = "nexo_p2p.db"
        private set

    val activeDbNameFlow: Flow<String> = context.identityDataStore.data
        .map { prefs ->
            val dbName = prefs[keyActiveDbName]?.takeIf { it.isNotBlank() } ?: "nexo_p2p.db"
            currentDbName = dbName
            dbName
        }
        .distinctUntilChanged()

    val identityFlow: Flow<LocalIdentity?> = context.identityDataStore.data.map { prefs ->
        val dbName = prefs[keyActiveDbName]?.takeIf { it.isNotBlank() } ?: "nexo_p2p.db"
        currentDbName = dbName
        buildLocalIdentityFromPrefs(prefs, dbName)
    }

    val savedAccountsFlow: Flow<List<SavedAccountSummary>> = context.identityDataStore.data.map { prefs ->
        val activeId = prefs[keyPeerId].orEmpty()
        val list = parseSavedAccounts(prefs[keySavedAccountsJson])
            .filter { it.isOnboarded }
            .toMutableList()
        val current = buildSavedRecordFromPrefs(prefs)
        if (current != null && current.isOnboarded && list.none { it.accountId == current.accountId }) {
            list.add(0, current)
        }
        list.map { it.toSummary(activeId) }
    }

    val canCancelAddAccountFlow: Flow<Boolean> = context.identityDataStore.data.map { prefs ->
        val prevId = prefs[keyPreviousAccountId].orEmpty()
        val isDraft = !(prefs[keyIsOnboarded] ?: false)
        if (!isDraft || prevId.isBlank()) return@map false
        parseSavedAccounts(prefs[keySavedAccountsJson]).any { it.accountId == prevId && it.isOnboarded }
    }

    private fun buildLocalIdentityFromPrefs(prefs: Preferences, dbName: String): LocalIdentity? {
        val peerId = prefs[keyPeerId]
        val pub = prefs[keyPub]
        val priv = prefs[keyPriv]
        if (peerId == null || pub == null || priv == null) return null

        val name = prefs[keyDisplayName] ?: defaultDeviceName()
        val useHandle = prefs[keyUseHandle] ?: true
        val rawHandle = prefs[keyHandle].orEmpty()
        val resolvedHandle = if (useHandle) {
            rawHandle.ifBlank { HandleCodec.defaultHandleFromDisplayName(name, peerId) }
        } else {
            ""
        }
        return LocalIdentity(
            peerId = peerId,
            displayName = name,
            handle = resolvedHandle,
            useHandle = useHandle,
            publicKeyBase64 = pub,
            privateKeyBase64 = priv,
            nostrPublicKeyHex = prefs[keyNostrPub] ?: "",
            nostrPrivateKeyHex = prefs[keyNostrPriv] ?: "",
            isOnboarded = prefs[keyIsOnboarded] ?: false,
            notificationsEnabled = prefs[keyNotificationsEnabled] ?: true,
            avatarPath = prefs[keyAvatarPath]?.takeIf { it.isNotBlank() },
            activityType = prefs[keyActivityType] ?: "",
            activityDetail = prefs[keyActivityDetail] ?: "",
            activitySource = prefs[keyActivitySource] ?: "",
            shareActivityStatus = prefs[keyShareActivity] ?: true,
            showStreaksAndScore = prefs[keyShowStreaksAndScore] ?: true,
            shareLocation = prefs[keyShareLocation] ?: false,
            showMapFeature = prefs[keyShowMapFeature] ?: true,
            enableExternalFilters = prefs[keyEnableExternalFilters] ?: true,
            publicDirectoryEnabled = if (useHandle && resolvedHandle.isNotBlank()) (prefs[keyPublicDirectoryEnabled] ?: true) else false,
            sharePreciseLocation = prefs[keySharePreciseLocation] ?: false,
            myLatitude = prefs[keyMyLat],
            myLongitude = prefs[keyMyLon],
            myLocationLabel = prefs[keyMyLocLabel] ?: "",
            myLocationUpdatedAt = prefs[keyMyLocUpdatedAt] ?: 0L,
            lastSeenFeedTimestamp = prefs[keyLastSeenFeedTs] ?: 0L,
            photosSentCount = prefs[keyPhotosSent] ?: 0,
            photosReceivedCount = prefs[keyPhotosReceived] ?: 0,
            messagesSentCount = prefs[keyMsgsSent] ?: 0,
            messagesReceivedCount = prefs[keyMsgsReceived] ?: 0,
            appLockPinHash = prefs[keyAppLockPinHash] ?: "",
            appLockBiometricEnabled = prefs[keyAppLockBiometric] ?: false,
            autoDetectAudioActivity = prefs[keyAutoDetectAudio] ?: false,
            discordUserId = prefs[keyDiscordUserId] ?: "",
            discordUsername = prefs[keyDiscordUsername] ?: "",
            discordAccessToken = prefs[keyDiscordAccessToken] ?: "",
            discordStatus = prefs[keyDiscordStatus] ?: "online",
            autoDeleteHours = prefs[keyAutoDeleteHours] ?: 0,
            groupAutoAddPolicy = normalizeGroupPolicy(prefs[keyGroupAutoAddPolicy]),
            notifyDirectChats = prefs[keyNotifyDirectChats] ?: true,
            notifyGroupChats = prefs[keyNotifyGroupChats] ?: true,
            notifyFriendPhotos = prefs[keyNotifyFriendPhotos] ?: true,
            notifyFriendRequests = prefs[keyNotifyFriendRequests] ?: true,
            lastVaultSyncAt = prefs[keyLastVaultSyncAt] ?: 0L,
            dbName = dbName
        )
    }

    private fun buildSavedRecordFromPrefs(prefs: Preferences): SavedAccountRecord? {
        val id = buildLocalIdentityFromPrefs(
            prefs,
            prefs[keyActiveDbName]?.takeIf { it.isNotBlank() } ?: "nexo_p2p.db"
        ) ?: return null
        return SavedAccountRecord(
            accountId = id.peerId,
            dbName = id.dbName,
            peerId = id.peerId,
            displayName = id.displayName,
            handle = id.handle,
            useHandle = id.useHandle,
            publicKeyBase64 = id.publicKeyBase64,
            privateKeyBase64 = id.privateKeyBase64,
            nostrPublicKeyHex = id.nostrPublicKeyHex,
            nostrPrivateKeyHex = id.nostrPrivateKeyHex,
            isOnboarded = id.isOnboarded,
            notificationsEnabled = id.notificationsEnabled,
            avatarPath = id.avatarPath,
            activityType = id.activityType,
            activityDetail = id.activityDetail,
            activitySource = id.activitySource,
            shareActivityStatus = id.shareActivityStatus,
            showStreaksAndScore = id.showStreaksAndScore,
            shareLocation = id.shareLocation,
            showMapFeature = id.showMapFeature,
            enableExternalFilters = id.enableExternalFilters,
            publicDirectoryEnabled = id.publicDirectoryEnabled,
            sharePreciseLocation = id.sharePreciseLocation,
            myLatitude = id.myLatitude,
            myLongitude = id.myLongitude,
            myLocationLabel = id.myLocationLabel,
            myLocationUpdatedAt = id.myLocationUpdatedAt,
            lastSeenFeedTimestamp = id.lastSeenFeedTimestamp,
            photosSentCount = id.photosSentCount,
            photosReceivedCount = id.photosReceivedCount,
            messagesSentCount = id.messagesSentCount,
            messagesReceivedCount = id.messagesReceivedCount,
            appLockPinHash = id.appLockPinHash,
            appLockBiometricEnabled = id.appLockBiometricEnabled,
            autoDetectAudioActivity = id.autoDetectAudioActivity,
            discordUserId = id.discordUserId,
            discordUsername = id.discordUsername,
            discordAccessToken = id.discordAccessToken,
            discordStatus = id.discordStatus,
            autoDeleteHours = id.autoDeleteHours,
            groupAutoAddPolicy = id.groupAutoAddPolicy,
            notifyDirectChats = id.notifyDirectChats,
            notifyGroupChats = id.notifyGroupChats,
            notifyFriendPhotos = id.notifyFriendPhotos,
            notifyFriendRequests = id.notifyFriendRequests,
            lastVaultSyncAt = id.lastVaultSyncAt,
            defaultServersSeeded = prefs[keyDefaultServersSeeded] ?: false
        )
    }

    private fun writeRecordToPrefs(prefs: MutablePreferences, rec: SavedAccountRecord) {
        prefs[keyActiveDbName] = rec.dbName
        currentDbName = rec.dbName
        prefs[keyPeerId] = rec.peerId
        prefs[keyDisplayName] = rec.displayName
        prefs[keyHandle] = rec.handle
        prefs[keyUseHandle] = rec.useHandle
        prefs[keyPub] = rec.publicKeyBase64
        prefs[keyPriv] = rec.privateKeyBase64
        prefs[keyNostrPub] = rec.nostrPublicKeyHex
        prefs[keyNostrPriv] = rec.nostrPrivateKeyHex
        prefs[keyIsOnboarded] = rec.isOnboarded
        prefs[keyNotificationsEnabled] = rec.notificationsEnabled
        if (rec.avatarPath.isNullOrBlank()) prefs.remove(keyAvatarPath) else prefs[keyAvatarPath] = rec.avatarPath
        prefs[keyActivityType] = rec.activityType
        prefs[keyActivityDetail] = rec.activityDetail
        prefs[keyActivitySource] = rec.activitySource
        prefs[keyShareActivity] = rec.shareActivityStatus
        prefs[keyShowStreaksAndScore] = rec.showStreaksAndScore
        prefs[keyShareLocation] = rec.shareLocation
        prefs[keyShowMapFeature] = rec.showMapFeature
        prefs[keyEnableExternalFilters] = rec.enableExternalFilters
        prefs[keyPublicDirectoryEnabled] = rec.publicDirectoryEnabled
        prefs[keySharePreciseLocation] = rec.sharePreciseLocation
        if (rec.myLatitude != null && rec.myLongitude != null) {
            prefs[keyMyLat] = rec.myLatitude
            prefs[keyMyLon] = rec.myLongitude
            prefs[keyMyLocUpdatedAt] = rec.myLocationUpdatedAt
        } else {
            prefs.remove(keyMyLat)
            prefs.remove(keyMyLon)
            prefs.remove(keyMyLocUpdatedAt)
        }
        prefs[keyMyLocLabel] = rec.myLocationLabel
        prefs[keyLastSeenFeedTs] = rec.lastSeenFeedTimestamp
        prefs[keyPhotosSent] = rec.photosSentCount
        prefs[keyPhotosReceived] = rec.photosReceivedCount
        prefs[keyMsgsSent] = rec.messagesSentCount
        prefs[keyMsgsReceived] = rec.messagesReceivedCount
        if (rec.appLockPinHash.isBlank()) prefs.remove(keyAppLockPinHash) else prefs[keyAppLockPinHash] = rec.appLockPinHash
        prefs[keyAppLockBiometric] = rec.appLockBiometricEnabled
        prefs[keyAutoDetectAudio] = rec.autoDetectAudioActivity
        prefs[keyDiscordUserId] = rec.discordUserId
        prefs[keyDiscordUsername] = rec.discordUsername
        prefs[keyDiscordAccessToken] = rec.discordAccessToken
        prefs[keyDiscordStatus] = rec.discordStatus
        prefs[keyAutoDeleteHours] = rec.autoDeleteHours
        prefs[keyGroupAutoAddPolicy] = normalizeGroupPolicy(rec.groupAutoAddPolicy)
        prefs[keyNotifyDirectChats] = rec.notifyDirectChats
        prefs[keyNotifyGroupChats] = rec.notifyGroupChats
        prefs[keyNotifyFriendPhotos] = rec.notifyFriendPhotos
        prefs[keyNotifyFriendRequests] = rec.notifyFriendRequests
        prefs[keyLastVaultSyncAt] = rec.lastVaultSyncAt
        prefs[keyDefaultServersSeeded] = rec.defaultServersSeeded
    }

    private fun parseSavedAccounts(raw: String?): List<SavedAccountRecord> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    SavedAccountRecord.fromJson(obj)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun serializeSavedAccounts(list: List<SavedAccountRecord>): String {
        return JSONArray().apply {
            list.forEach { put(it.toJson()) }
        }.toString()
    }

    private fun syncActiveRecordIntoSavedList(prefs: MutablePreferences) {
        val active = buildSavedRecordFromPrefs(prefs) ?: return
        if (!active.isOnboarded) return
        val list = parseSavedAccounts(prefs[keySavedAccountsJson]).toMutableList()
        val idx = list.indexOfFirst { it.accountId == active.accountId }
        if (idx >= 0) {
            list[idx] = active
        } else {
            list.add(active)
        }
        prefs[keySavedAccountsJson] = serializeSavedAccounts(list)
    }

    suspend fun getOrCreateIdentity(): LocalIdentity {
        val current = identityFlow.first()
        if (current != null && current.nostrPublicKeyHex.isNotBlank() && current.nostrPrivateKeyHex.isNotBlank()) {
            return current
        }

        val p2pKeys = if (current == null) CryptoManager.generateIdentityKeys() else null
        val nostrKeys = if (current == null || current.nostrPrivateKeyHex.isBlank()) NostrCrypto.generateKeyPair() else null

        val finalPeerId = current?.peerId ?: p2pKeys!!.peerId
        val finalName = current?.displayName ?: defaultDeviceName()
        val useHandle = current?.useHandle ?: true
        val finalHandle = if (useHandle) {
            current?.handle?.ifBlank { null }
                ?: HandleCodec.defaultHandleFromDisplayName(finalName, finalPeerId)
        } else ""
        val finalPub = current?.publicKeyBase64 ?: p2pKeys!!.publicKeyBase64
        val finalPriv = current?.privateKeyBase64 ?: p2pKeys!!.privateKeyBase64
        val finalNostrPub = current?.nostrPublicKeyHex?.ifBlank { null } ?: nostrKeys!!.publicKeyHex
        val finalNostrPriv = current?.nostrPrivateKeyHex?.ifBlank { null } ?: nostrKeys!!.privateKeyHex
        val finalOnboarded = current?.isOnboarded ?: false
        val finalNotifs = current?.notificationsEnabled ?: true

        context.identityDataStore.edit { prefs ->
            val dbName = prefs[keyActiveDbName]?.takeIf { it.isNotBlank() } ?: "nexo_p2p.db"
            prefs[keyActiveDbName] = dbName
            currentDbName = dbName
            prefs[keyPeerId] = finalPeerId
            prefs[keyDisplayName] = finalName
            prefs[keyUseHandle] = useHandle
            prefs[keyHandle] = finalHandle
            prefs[keyPub] = finalPub
            prefs[keyPriv] = finalPriv
            prefs[keyNostrPub] = finalNostrPub
            prefs[keyNostrPriv] = finalNostrPriv
            prefs[keyIsOnboarded] = finalOnboarded
            prefs[keyNotificationsEnabled] = finalNotifs
            syncActiveRecordIntoSavedList(prefs)
        }
        return (current ?: LocalIdentity(
            peerId = finalPeerId,
            displayName = finalName,
            handle = finalHandle,
            useHandle = useHandle,
            publicKeyBase64 = finalPub,
            privateKeyBase64 = finalPriv,
            nostrPublicKeyHex = finalNostrPub,
            nostrPrivateKeyHex = finalNostrPriv,
            isOnboarded = finalOnboarded,
            notificationsEnabled = finalNotifs,
            dbName = currentDbName
        )).copy(
            peerId = finalPeerId,
            displayName = finalName,
            handle = finalHandle,
            useHandle = useHandle,
            publicKeyBase64 = finalPub,
            privateKeyBase64 = finalPriv,
            nostrPublicKeyHex = finalNostrPub,
            nostrPrivateKeyHex = finalNostrPriv,
            isOnboarded = finalOnboarded,
            notificationsEnabled = finalNotifs,
            dbName = currentDbName
        )
    }

    suspend fun ensureShareActivityDefaultMigrated() {
        val currentPrefs = context.identityDataStore.data.first()
        if (currentPrefs[keyShareActivityDefaultMigrated] == true) return
        context.identityDataStore.edit { prefs ->
            if (prefs[keyShareActivityDefaultMigrated] != true) {
                prefs[keyShareActivityDefaultMigrated] = true
                if (prefs[keyShareActivity] != true) {
                    prefs[keyShareActivity] = true
                    syncActiveRecordIntoSavedList(prefs)
                }
            }
        }
    }

    suspend fun updateDisplayName(newName: String) {
        val cleaned = newName.trim().take(28)
        if (cleaned.isEmpty()) return
        context.identityDataStore.edit { prefs ->
            prefs[keyDisplayName] = cleaned
            val useHandle = prefs[keyUseHandle] ?: true
            if (useHandle && prefs[keyHandle].isNullOrBlank()) {
                prefs[keyHandle] = HandleCodec.defaultHandleFromDisplayName(cleaned, prefs[keyPeerId] ?: "")
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun updateHandle(rawHandle: String): String {
        val norm = HandleCodec.normalizeHandle(rawHandle)
        if (norm.isBlank()) return ""
        context.identityDataStore.edit { prefs ->
            prefs[keyUseHandle] = true
            prefs[keyHandle] = norm
            prefs[keyPublicDirectoryEnabled] = true
            syncActiveRecordIntoSavedList(prefs)
        }
        return norm
    }

    suspend fun setUseHandle(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyUseHandle] = enabled
            if (!enabled) {
                prefs[keyHandle] = ""
                prefs[keyPublicDirectoryEnabled] = false
            } else {
                if (prefs[keyHandle].isNullOrBlank()) {
                    val name = prefs[keyDisplayName] ?: defaultDeviceName()
                    val peerId = prefs[keyPeerId].orEmpty()
                    prefs[keyHandle] = HandleCodec.defaultHandleFromDisplayName(name, peerId)
                }
                prefs[keyPublicDirectoryEnabled] = true
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setOnboarded(onboarded: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyIsOnboarded] = onboarded
            if (onboarded) {
                prefs.remove(keyPreviousAccountId)
                if ((prefs[keyUseHandle] ?: true) && !prefs[keyHandle].isNullOrBlank()) {
                    prefs[keyPublicDirectoryEnabled] = true
                }
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyNotificationsEnabled] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setGroupAutoAddPolicy(policy: String) {
        val normalized = normalizeGroupPolicy(policy)
        context.identityDataStore.edit { prefs ->
            prefs[keyGroupAutoAddPolicy] = normalized
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setNotifyDirectChats(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyNotifyDirectChats] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setNotifyGroupChats(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyNotifyGroupChats] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setNotifyFriendPhotos(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyNotifyFriendPhotos] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setNotifyFriendRequests(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyNotifyFriendRequests] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setLastVaultSyncAt(tsSeconds: Long) {
        context.identityDataStore.edit { prefs ->
            prefs[keyLastVaultSyncAt] = tsSeconds
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun applyRestoredVaultIdentitySettings(
        displayName: String?,
        handle: String?,
        useHandle: Boolean?,
        publicDirectoryEnabled: Boolean?,
        avatarPath: String?,
        notificationsEnabled: Boolean?,
        notifyDirectChats: Boolean?,
        notifyGroupChats: Boolean?,
        notifyFriendPhotos: Boolean?,
        notifyFriendRequests: Boolean?,
        groupAutoAddPolicy: String?,
        autoDeleteHours: Int?,
        shareActivityStatus: Boolean?,
        showStreaksAndScore: Boolean?,
        shareLocation: Boolean?,
        sharePreciseLocation: Boolean?,
        showMapFeature: Boolean?,
        enableExternalFilters: Boolean?,
        vaultTsSeconds: Long
    ) {
        context.identityDataStore.edit { prefs ->
            displayName?.trim()?.take(28)?.takeIf { it.isNotBlank() }?.let { prefs[keyDisplayName] = it }
            if (useHandle != null) {
                prefs[keyUseHandle] = useHandle
                if (!useHandle) {
                    prefs[keyHandle] = ""
                    prefs[keyPublicDirectoryEnabled] = false
                }
            }
            if (handle != null && (useHandle ?: prefs[keyUseHandle] ?: true)) {
                val norm = HandleCodec.normalizeHandle(handle)
                if (norm.isNotBlank()) prefs[keyHandle] = norm
            }
            if (publicDirectoryEnabled != null) {
                val effectiveUseHandle = prefs[keyUseHandle] ?: true
                prefs[keyPublicDirectoryEnabled] = effectiveUseHandle && publicDirectoryEnabled
            }
            if (!avatarPath.isNullOrBlank()) {
                prefs[keyAvatarPath] = avatarPath
            }
            notificationsEnabled?.let { prefs[keyNotificationsEnabled] = it }
            notifyDirectChats?.let { prefs[keyNotifyDirectChats] = it }
            notifyGroupChats?.let { prefs[keyNotifyGroupChats] = it }
            notifyFriendPhotos?.let { prefs[keyNotifyFriendPhotos] = it }
            notifyFriendRequests?.let { prefs[keyNotifyFriendRequests] = it }
            groupAutoAddPolicy?.let { prefs[keyGroupAutoAddPolicy] = normalizeGroupPolicy(it) }
            autoDeleteHours?.let { prefs[keyAutoDeleteHours] = it.coerceAtLeast(0) }
            shareActivityStatus?.let { prefs[keyShareActivity] = it }
            showStreaksAndScore?.let { prefs[keyShowStreaksAndScore] = it }
            shareLocation?.let { prefs[keyShareLocation] = it }
            sharePreciseLocation?.let { prefs[keySharePreciseLocation] = it }
            showMapFeature?.let { prefs[keyShowMapFeature] = it }
            enableExternalFilters?.let { prefs[keyEnableExternalFilters] = it }
            prefs[keyLastVaultSyncAt] = vaultTsSeconds
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setAutoDeleteHours(hours: Int) {
        val safeHours = hours.coerceAtLeast(0)
        context.identityDataStore.edit { prefs ->
            prefs[keyAutoDeleteHours] = safeHours
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setAvatarPath(path: String?) {
        context.identityDataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(keyAvatarPath) else prefs[keyAvatarPath] = path
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setActivityStatus(type: String, detail: String, source: String = "") {
        context.identityDataStore.edit { prefs ->
            prefs[keyActivityType] = type
            prefs[keyActivityDetail] = detail.trim().take(80)
            prefs[keyActivitySource] = if (type.isBlank()) "" else source
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setLastSeenFeedTimestamp(timestampMillis: Long) {
        if (timestampMillis <= 0L) return
        context.identityDataStore.edit { prefs ->
            val current = prefs[keyLastSeenFeedTs] ?: 0L
            if (timestampMillis > current) {
                prefs[keyLastSeenFeedTs] = timestampMillis
                syncActiveRecordIntoSavedList(prefs)
            }
        }
    }

    suspend fun setShareActivityStatus(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyShareActivity] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setShowStreaksAndScore(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyShowStreaksAndScore] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setShareLocation(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyShareLocation] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setSharePreciseLocation(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keySharePreciseLocation] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setShowMapFeature(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyShowMapFeature] = enabled
            if (!enabled) prefs[keyShareLocation] = false
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setEnableExternalFilters(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyEnableExternalFilters] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setPublicDirectoryEnabled(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            val useHandle = prefs[keyUseHandle] ?: true
            prefs[keyPublicDirectoryEnabled] = if (useHandle) enabled else false
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun updateMyLocation(lat: Double?, lon: Double?, label: String) {
        context.identityDataStore.edit { prefs ->
            if (lat != null && lon != null) {
                prefs[keyMyLat] = lat
                prefs[keyMyLon] = lon
                prefs[keyMyLocLabel] = label
                prefs[keyMyLocUpdatedAt] = System.currentTimeMillis()
            } else {
                prefs.remove(keyMyLat)
                prefs.remove(keyMyLon)
                prefs.remove(keyMyLocLabel)
                prefs.remove(keyMyLocUpdatedAt)
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun recordScoreEvent(
        photosSentDelta: Int = 0,
        photosReceivedDelta: Int = 0,
        messagesSentDelta: Int = 0,
        messagesReceivedDelta: Int = 0
    ) {
        context.identityDataStore.edit { prefs ->
            if (photosSentDelta > 0) {
                prefs[keyPhotosSent] = (prefs[keyPhotosSent] ?: 0) + photosSentDelta
            }
            if (photosReceivedDelta > 0) {
                prefs[keyPhotosReceived] = (prefs[keyPhotosReceived] ?: 0) + photosReceivedDelta
            }
            if (messagesSentDelta > 0) {
                prefs[keyMsgsSent] = (prefs[keyMsgsSent] ?: 0) + messagesSentDelta
            }
            if (messagesReceivedDelta > 0) {
                prefs[keyMsgsReceived] = (prefs[keyMsgsReceived] ?: 0) + messagesReceivedDelta
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun seedScoreCountsIfEmpty(
        photosSent: Int,
        photosReceived: Int,
        messagesSent: Int,
        messagesReceived: Int
    ) {
        context.identityDataStore.edit { prefs ->
            val currentTotal = (prefs[keyPhotosSent] ?: 0) +
                (prefs[keyPhotosReceived] ?: 0) +
                (prefs[keyMsgsSent] ?: 0) +
                (prefs[keyMsgsReceived] ?: 0)
            if (currentTotal == 0) {
                prefs[keyPhotosSent] = photosSent
                prefs[keyPhotosReceived] = photosReceived
                prefs[keyMsgsSent] = messagesSent
                prefs[keyMsgsReceived] = messagesReceived
                syncActiveRecordIntoSavedList(prefs)
            }
        }
    }

    suspend fun setAppLockPin(pin: String) {
        val current = getOrCreateIdentity()
        val hashed = if (pin.isBlank()) "" else BiometricLockHelper.hashPin(current.peerId, pin)
        context.identityDataStore.edit { prefs ->
            if (hashed.isBlank()) {
                prefs.remove(keyAppLockPinHash)
                prefs[keyAppLockBiometric] = false
            } else {
                prefs[keyAppLockPinHash] = hashed
            }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setAppLockBiometricEnabled(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyAppLockBiometric] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun disableAppLock() {
        context.identityDataStore.edit { prefs ->
            prefs.remove(keyAppLockPinHash)
            prefs[keyAppLockBiometric] = false
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setAutoDetectAudioActivity(enabled: Boolean) {
        context.identityDataStore.edit { prefs ->
            prefs[keyAutoDetectAudio] = enabled
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun setDiscordAccount(
        userId: String,
        username: String,
        accessToken: String,
        status: String = "online"
    ) {
        context.identityDataStore.edit { prefs ->
            prefs[keyDiscordUserId] = userId.trim()
            prefs[keyDiscordUsername] = username.trim()
            prefs[keyDiscordAccessToken] = accessToken.trim()
            prefs[keyDiscordStatus] = status.trim().ifBlank { "online" }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun updateDiscordStatus(status: String) {
        context.identityDataStore.edit { prefs ->
            prefs[keyDiscordStatus] = status.trim().ifBlank { "online" }
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun clearDiscordAccount() {
        context.identityDataStore.edit { prefs ->
            prefs.remove(keyDiscordUserId)
            prefs.remove(keyDiscordUsername)
            prefs.remove(keyDiscordAccessToken)
            prefs.remove(keyDiscordStatus)
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun startAddNewAccountFlow(): LocalIdentity {
        val p2pKeys = CryptoManager.generateIdentityKeys()
        val nostrKeys = NostrCrypto.generateKeyPair()
        val defaultName = defaultDeviceName()
        val defaultHandle = HandleCodec.defaultHandleFromDisplayName(defaultName, p2pKeys.peerId)
        val newDbName = "nexo_p2p_${p2pKeys.peerId.take(12)}.db"

        context.identityDataStore.edit { prefs ->
            syncActiveRecordIntoSavedList(prefs)
            val prevId = prefs[keyPeerId].orEmpty()
            if (prevId.isNotBlank() && (prefs[keyIsOnboarded] == true)) {
                prefs[keyPreviousAccountId] = prevId
            }
            val freshDraft = SavedAccountRecord(
                accountId = p2pKeys.peerId,
                dbName = newDbName,
                peerId = p2pKeys.peerId,
                displayName = defaultName,
                handle = defaultHandle,
                useHandle = true,
                publicKeyBase64 = p2pKeys.publicKeyBase64,
                privateKeyBase64 = p2pKeys.privateKeyBase64,
                nostrPublicKeyHex = nostrKeys.publicKeyHex,
                nostrPrivateKeyHex = nostrKeys.privateKeyHex,
                isOnboarded = false,
                notificationsEnabled = true,
                avatarPath = null,
                activityType = "",
                activityDetail = "",
                shareActivityStatus = true,
                showStreaksAndScore = true,
                shareLocation = false,
                showMapFeature = true,
                enableExternalFilters = true,
                publicDirectoryEnabled = true,
                sharePreciseLocation = false,
                myLatitude = null,
                myLongitude = null,
                myLocationLabel = "",
                photosSentCount = 0,
                photosReceivedCount = 0,
                messagesSentCount = 0,
                messagesReceivedCount = 0,
                appLockPinHash = "",
                appLockBiometricEnabled = false,
                autoDetectAudioActivity = false,
                discordUserId = "",
                discordUsername = "",
                discordAccessToken = "",
                discordStatus = "online",
                autoDeleteHours = 0,
                groupAutoAddPolicy = GroupAutoAddPolicy.FRIENDS,
                notifyDirectChats = true,
                notifyGroupChats = true,
                notifyFriendPhotos = true,
                notifyFriendRequests = true,
                lastVaultSyncAt = 0L,
                defaultServersSeeded = false
            )
            writeRecordToPrefs(prefs, freshDraft)
        }
        return LocalIdentity(
            peerId = p2pKeys.peerId,
            displayName = defaultName,
            handle = defaultHandle,
            useHandle = true,
            publicKeyBase64 = p2pKeys.publicKeyBase64,
            privateKeyBase64 = p2pKeys.privateKeyBase64,
            nostrPublicKeyHex = nostrKeys.publicKeyHex,
            nostrPrivateKeyHex = nostrKeys.privateKeyHex,
            isOnboarded = false,
            notificationsEnabled = true,
            dbName = newDbName
        )
    }

    suspend fun cancelAddNewAccountFlow(): Boolean {
        var restored = false
        context.identityDataStore.edit { prefs ->
            val prevId = prefs[keyPreviousAccountId].orEmpty()
            val list = parseSavedAccounts(prefs[keySavedAccountsJson])
            val target = list.firstOrNull { it.accountId == prevId && it.isOnboarded }
                ?: list.firstOrNull { it.isOnboarded }
            if (target != null) {
                writeRecordToPrefs(prefs, target)
                prefs.remove(keyPreviousAccountId)
                restored = true
            }
        }
        return restored
    }

    suspend fun switchToAccount(accountId: String): Boolean {
        var switched = false
        context.identityDataStore.edit { prefs ->
            syncActiveRecordIntoSavedList(prefs)
            val list = parseSavedAccounts(prefs[keySavedAccountsJson])
            val target = list.firstOrNull { it.accountId == accountId } ?: return@edit
            writeRecordToPrefs(prefs, target)
            prefs.remove(keyPreviousAccountId)
            switched = true
        }
        return switched
    }

    suspend fun removeSavedAccount(accountId: String): String? {
        var dbToDelete: String? = null
        context.identityDataStore.edit { prefs ->
            val list = parseSavedAccounts(prefs[keySavedAccountsJson]).toMutableList()
            val removed = list.firstOrNull { it.accountId == accountId }
            list.removeAll { it.accountId == accountId }
            prefs[keySavedAccountsJson] = serializeSavedAccounts(list)
            dbToDelete = removed?.dbName
            if (prefs[keyPeerId] == accountId) {
                val fallback = list.firstOrNull { it.isOnboarded }
                if (fallback != null) {
                    writeRecordToPrefs(prefs, fallback)
                }
            }
        }
        return dbToDelete
    }

    suspend fun regenerateFreshDraftAccount(): LocalIdentity {
        val p2pKeys = CryptoManager.generateIdentityKeys()
        val nostrKeys = NostrCrypto.generateKeyPair()
        val defaultName = defaultDeviceName()
        val defaultHandle = HandleCodec.defaultHandleFromDisplayName(defaultName, p2pKeys.peerId)
        var resolvedDbName = currentDbName
        context.identityDataStore.edit { prefs ->
            val activeId = prefs[keyPeerId].orEmpty()
            val saved = parseSavedAccounts(prefs[keySavedAccountsJson])
                .filter { it.accountId != activeId }
            prefs[keySavedAccountsJson] = serializeSavedAccounts(saved)
            prefs.remove(keyPreviousAccountId)

            val otherFallback = saved.firstOrNull { it.isOnboarded }
            if (otherFallback != null) {
                writeRecordToPrefs(prefs, otherFallback)
                resolvedDbName = otherFallback.dbName
            } else {
                resolvedDbName = prefs[keyActiveDbName]?.takeIf { it.isNotBlank() } ?: "nexo_p2p.db"
                val fresh = SavedAccountRecord(
                    accountId = p2pKeys.peerId,
                    dbName = resolvedDbName,
                    peerId = p2pKeys.peerId,
                    displayName = defaultName,
                    handle = defaultHandle,
                    useHandle = true,
                    publicKeyBase64 = p2pKeys.publicKeyBase64,
                    privateKeyBase64 = p2pKeys.privateKeyBase64,
                    nostrPublicKeyHex = nostrKeys.publicKeyHex,
                    nostrPrivateKeyHex = nostrKeys.privateKeyHex,
                    isOnboarded = false,
                    notificationsEnabled = true,
                    avatarPath = null,
                    activityType = "",
                    activityDetail = "",
                    shareActivityStatus = true,
                    showStreaksAndScore = true,
                    shareLocation = false,
                    showMapFeature = true,
                    enableExternalFilters = true,
                    publicDirectoryEnabled = true,
                    sharePreciseLocation = false,
                    myLatitude = null,
                    myLongitude = null,
                    myLocationLabel = "",
                    photosSentCount = 0,
                    photosReceivedCount = 0,
                    messagesSentCount = 0,
                    messagesReceivedCount = 0,
                    appLockPinHash = "",
                    appLockBiometricEnabled = false,
                    autoDetectAudioActivity = false,
                    discordUserId = "",
                    discordUsername = "",
                    discordAccessToken = "",
                    discordStatus = "online",
                    autoDeleteHours = 0,
                    groupAutoAddPolicy = GroupAutoAddPolicy.FRIENDS,
                    notifyDirectChats = true,
                    notifyGroupChats = true,
                    notifyFriendPhotos = true,
                    notifyFriendRequests = true,
                    lastVaultSyncAt = 0L,
                    defaultServersSeeded = false
                )
                writeRecordToPrefs(prefs, fresh)
            }
        }
        return getOrCreateIdentity()
    }

    suspend fun importNostrPrivateKey(
        rawNsecOrHex: String,
        newDisplayName: String? = null,
        newHandle: String? = null
    ): Result<LocalIdentity> {
        val parsed = NostrCrypto.fromPrivateKeyInput(rawNsecOrHex)
            ?: return Result.failure(IllegalArgumentException("Clé privée invalide (utilisez nsec1… ou 64 caractères hex)."))
        val current = getOrCreateIdentity()
        val finalName = newDisplayName?.trim()?.take(28)?.takeIf { it.isNotBlank() } ?: current.displayName
        val finalHandle = if (current.useHandle) {
            newHandle?.let { HandleCodec.normalizeHandle(it) }?.takeIf { it.isNotBlank() }
                ?: HandleCodec.defaultHandleFromDisplayName(finalName, current.peerId)
        } else {
            ""
        }
        context.identityDataStore.edit { prefs ->
            prefs[keyNostrPub] = parsed.publicKeyHex
            prefs[keyNostrPriv] = parsed.privateKeyHex
            prefs[keyDisplayName] = finalName
            prefs[keyHandle] = finalHandle
            prefs[keyLastVaultSyncAt] = 0L
            if (current.useHandle && finalHandle.isNotBlank()) {
                prefs[keyPublicDirectoryEnabled] = true
            }
            syncActiveRecordIntoSavedList(prefs)
        }
        return Result.success(
            current.copy(
                displayName = finalName,
                handle = finalHandle,
                publicDirectoryEnabled = current.useHandle && finalHandle.isNotBlank(),
                nostrPublicKeyHex = parsed.publicKeyHex,
                nostrPrivateKeyHex = parsed.privateKeyHex,
                lastVaultSyncAt = 0L
            )
        )
    }

    suspend fun hasSeededDefaultServers(): Boolean {
        return context.identityDataStore.data.first()[keyDefaultServersSeeded] ?: false
    }

    suspend fun markDefaultServersSeeded() {
        context.identityDataStore.edit { prefs ->
            prefs[keyDefaultServersSeeded] = true
            prefs[keyPrimalCleanServersMigrated] = true
            syncActiveRecordIntoSavedList(prefs)
        }
    }

    suspend fun hasMigratedPrimalCleanServers(): Boolean {
        return context.identityDataStore.data.first()[keyPrimalCleanServersMigrated] ?: false
    }

    suspend fun markPrimalCleanServersMigrated() {
        context.identityDataStore.edit { prefs ->
            prefs[keyPrimalCleanServersMigrated] = true
        }
    }

    private fun threeDefaultRelaysV2Key(dbName: String): Preferences.Key<Boolean> {
        val safeDb = dbName.trim().ifBlank { "nexo_p2p.db" }
        return booleanPreferencesKey("three_default_relays_v2_$safeDb")
    }

    suspend fun hasMigratedThreeDefaultRelaysV2(dbName: String = currentDbName): Boolean {
        return context.identityDataStore.data.first()[threeDefaultRelaysV2Key(dbName)] ?: false
    }

    suspend fun markThreeDefaultRelaysV2Migrated(dbName: String = currentDbName) {
        context.identityDataStore.edit { prefs ->
            prefs[keyDefaultServersSeeded] = true
            prefs[keyPrimalCleanServersMigrated] = true
            prefs[threeDefaultRelaysV2Key(dbName)] = true
        }
    }

    internal suspend fun resetDefaultServerSeedFlagsForTest(dbName: String = currentDbName) {
        context.identityDataStore.edit { prefs ->
            prefs.remove(keyDefaultServersSeeded)
            prefs.remove(keyPrimalCleanServersMigrated)
            prefs.remove(threeDefaultRelaysV2Key(dbName))
        }
    }

    private fun defaultDeviceName(): String {
        val model = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Appareil"
        return model.take(18)
    }
}
