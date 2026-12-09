package fr.galaxie.quarrel.calls

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import androidx.core.content.ContextCompat
import fr.galaxie.quarrel.data.local.PeerEntity
import fr.galaxie.quarrel.data.repository.NexoRepository
import fr.galaxie.quarrel.federation.FederationManager
import fr.galaxie.quarrel.notifications.NexoNotificationHelper
import fr.galaxie.quarrel.p2p.P2pEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

enum class CallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    ACTIVE
}

enum class ParticipantCallStatus {
    RINGING,
    CONNECTED,
    DECLINED,
    LEFT
}

data class CallParticipant(
    val peerId: String,
    val nostrPubHex: String = "",
    val displayName: String,
    val avatarPath: String? = null,
    val status: ParticipantCallStatus = ParticipantCallStatus.RINGING,
    val lastAudioAtMillis: Long = 0L
)

data class CallUiState(
    val callId: String = "",
    val peerId: String = "",
    val peerNostrPubHex: String = "",
    val peerName: String = "",
    val peerAvatarPath: String? = null,
    val isGroupCall: Boolean = false,
    val groupId: String = "",
    val participants: List<CallParticipant> = emptyList(),
    val phase: CallPhase = CallPhase.IDLE,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val startedAtMillis: Long = 0L,
    val noticeMessage: String? = null
)

object ImaAdpcmCodec {
    private val INDEX_TABLE = intArrayOf(
        -1, -1, -1, -1, 2, 4, 6, 8,
        -1, -1, -1, -1, 2, 4, 6, 8
    )

    private val STEP_TABLE = intArrayOf(
        7, 8, 9, 10, 11, 12, 13, 14, 16, 17,
        19, 21, 23, 25, 28, 31, 34, 37, 41, 45,
        50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
        130, 143, 157, 173, 190, 209, 230, 253, 279, 307,
        337, 371, 408, 449, 494, 544, 598, 658, 724, 796,
        876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066,
        2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358,
        5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
        15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767
    )

    fun encode(pcm: ShortArray, length: Int = pcm.size): ByteArray {
        val count = length.coerceIn(0, pcm.size)
        if (count == 0) return ByteArray(0)
        val packedSize = (count + 1) / 2
        // Header: 2 bytes initial sample (LE), 1 byte step index, 1 byte padding, 2 bytes sample count (LE)
        val out = ByteArray(6 + packedSize)
        var predictor = pcm[0].toInt()
        var stepIndex = 0
        out[0] = (predictor and 0xFF).toByte()
        out[1] = ((predictor ushr 8) and 0xFF).toByte()
        out[2] = 0
        out[3] = 0
        out[4] = (count and 0xFF).toByte()
        out[5] = ((count ushr 8) and 0xFF).toByte()

        var step = STEP_TABLE[stepIndex]
        for (i in 0 until count) {
            val sample = pcm[i].toInt()
            var diff = sample - predictor
            var code = 0
            if (diff < 0) {
                code = 8
                diff = -diff
            }
            var tempStep = step
            if (diff >= tempStep) {
                code = code or 4
                diff -= tempStep
            }
            tempStep = tempStep shr 1
            if (diff >= tempStep) {
                code = code or 2
                diff -= tempStep
            }
            tempStep = tempStep shr 1
            if (diff >= tempStep) {
                code = code or 1
            }

            var diffq = step shr 3
            if ((code and 4) != 0) diffq += step
            if ((code and 2) != 0) diffq += step shr 1
            if ((code and 1) != 0) diffq += step shr 2

            if ((code and 8) != 0) {
                predictor -= diffq
            } else {
                predictor += diffq
            }
            predictor = predictor.coerceIn(-32768, 32767)
            stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)
            step = STEP_TABLE[stepIndex]

            val byteIdx = 6 + (i / 2)
            if ((i and 1) == 0) {
                out[byteIdx] = (code and 0x0F).toByte()
            } else {
                out[byteIdx] = (out[byteIdx].toInt() or ((code and 0x0F) shl 4)).toByte()
            }
        }
        return out
    }

    fun decode(encoded: ByteArray): ShortArray {
        if (encoded.size < 6) return ShortArray(0)
        var predictor = ((encoded[1].toInt() shl 8) or (encoded[0].toInt() and 0xFF)).toShort().toInt()
        var stepIndex = (encoded[2].toInt() and 0xFF).coerceIn(0, STEP_TABLE.lastIndex)
        val count = ((encoded[5].toInt() and 0xFF) shl 8) or (encoded[4].toInt() and 0xFF)
        if (count <= 0) return ShortArray(0)
        val maxSamples = ((encoded.size - 6) * 2).coerceAtMost(count)
        val out = ShortArray(maxSamples)
        var step = STEP_TABLE[stepIndex]
        for (i in 0 until maxSamples) {
            val rawByte = encoded[6 + (i / 2)].toInt() and 0xFF
            val code = if ((i and 1) == 0) (rawByte and 0x0F) else ((rawByte ushr 4) and 0x0F)

            var diffq = step shr 3
            if ((code and 4) != 0) diffq += step
            if ((code and 2) != 0) diffq += step shr 1
            if ((code and 1) != 0) diffq += step shr 2

            if ((code and 8) != 0) {
                predictor -= diffq
            } else {
                predictor += diffq
            }
            predictor = predictor.coerceIn(-32768, 32767)
            stepIndex = (stepIndex + INDEX_TABLE[code]).coerceIn(0, STEP_TABLE.lastIndex)
            step = STEP_TABLE[stepIndex]
            out[i] = predictor.toShort()
        }
        return out
    }
}

class CallManager(
    private val context: Context,
    private val repository: NexoRepository,
    private val federationManager: FederationManager,
    private val p2pEngine: P2pEngine
) {
    companion object {
        private const val SAMPLE_RATE_HZ = 16_000
        // 160 ms audio chunks (2560 PCM samples -> ~1.28 KB ADPCM -> < 2 KB Base64)
        private const val CHUNK_SAMPLES = 2_560
        private const val SIGNAL_TTL_MS = 45_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(CallUiState())
    val state: StateFlow<CallUiState> = _state.asStateFlow()

    private val seenSignals: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val seenAudioSeq: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
    private val audioSeqCounter = AtomicInteger(0)
    private val remoteTracks = ConcurrentHashMap<String, AudioTrack>()
    private val lastAudioUiUpdateMs = ConcurrentHashMap<String, Long>()

    private var timeoutJob: Job? = null
    private var toneJob: Job? = null
    private var captureJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val audioManager: AudioManager? by lazy {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }

    fun startCall(peer: PeerEntity) {
        if (!peer.isApproved || peer.isBlocked) {
            _state.value = _state.value.copy(noticeMessage = "Validez d'abord cet ami avant de l'appeler.")
            return
        }
        if (_state.value.phase != CallPhase.IDLE) {
            _state.value = _state.value.copy(noticeMessage = "Un appel est déjà en cours.")
            return
        }

        if (peer.isGroup) {
            scope.launch {
                val me = repository.getOrCreateIdentity()
                val members = repository.resolveGroupMemberPeers(peer)
                    .filter {
                        it.isApproved &&
                            !it.isBlocked &&
                            !it.isGroup &&
                            it.peerId != me.peerId &&
                            !it.nostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                    }
                if (members.isEmpty()) {
                    _state.value = _state.value.copy(
                        noticeMessage = "Aucun membre joignable dans ce groupe pour le moment."
                    )
                    return@launch
                }
                startMultiCallInternal(
                    targets = members,
                    callTitle = peer.displayName,
                    isGroupCall = true,
                    groupId = peer.peerId,
                    groupAvatarPath = peer.avatarPath
                )
            }
            return
        }

        val callId = UUID.randomUUID().toString()
        audioSeqCounter.set(0)
        seenAudioSeq.clear()
        lastAudioUiUpdateMs.clear()

        val singleParticipant = CallParticipant(
            peerId = peer.peerId,
            nostrPubHex = peer.nostrPubHex.orEmpty(),
            displayName = peer.displayName,
            avatarPath = peer.avatarPath,
            status = ParticipantCallStatus.RINGING
        )

        _state.value = CallUiState(
            callId = callId,
            peerId = peer.peerId,
            peerNostrPubHex = peer.nostrPubHex.orEmpty(),
            peerName = peer.displayName,
            peerAvatarPath = peer.avatarPath,
            isGroupCall = false,
            groupId = "",
            participants = listOf(singleParticipant),
            phase = CallPhase.OUTGOING_RINGING,
            isMuted = false,
            isSpeakerOn = false,
            startedAtMillis = 0L,
            noticeMessage = null
        )

        startRingTone(isIncoming = false)
        startRingingTimeout(callId)

        scope.launch {
            sendCallSignal(
                peer = peer,
                nxType = "call_invite",
                callId = callId,
                persistGuarantee = true
            )
        }
    }

    fun startMultiCall(peers: List<PeerEntity>, title: String? = null) {
        if (_state.value.phase != CallPhase.IDLE) {
            _state.value = _state.value.copy(noticeMessage = "Un appel est déjà en cours.")
            return
        }
        scope.launch {
            val me = repository.getOrCreateIdentity()
            val cleanTargets = peers
                .filter {
                    !it.isGroup &&
                        it.isApproved &&
                        !it.isBlocked &&
                        it.peerId != me.peerId &&
                        !it.nostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                }
                .distinctBy { it.peerId }
            if (cleanTargets.isEmpty()) {
                _state.value = _state.value.copy(noticeMessage = "Sélectionne au moins un ami à appeler.")
                return@launch
            }
            if (cleanTargets.size == 1 && title.isNullOrBlank()) {
                startCall(cleanTargets.first())
                return@launch
            }
            val displayTitle = title?.takeIf { it.isNotBlank() }
                ?: cleanTargets.joinToString(", ") { it.displayName.substringBefore(" ") }
            startMultiCallInternal(
                targets = cleanTargets,
                callTitle = displayTitle,
                isGroupCall = true,
                groupId = "",
                groupAvatarPath = cleanTargets.firstOrNull()?.avatarPath
            )
        }
    }

    private suspend fun startMultiCallInternal(
        targets: List<PeerEntity>,
        callTitle: String,
        isGroupCall: Boolean,
        groupId: String,
        groupAvatarPath: String?
    ) {
        val callId = UUID.randomUUID().toString()
        audioSeqCounter.set(0)
        seenAudioSeq.clear()
        lastAudioUiUpdateMs.clear()

        val participantList = targets.map { member ->
            CallParticipant(
                peerId = member.peerId,
                nostrPubHex = member.nostrPubHex.orEmpty(),
                displayName = member.displayName,
                avatarPath = member.avatarPath,
                status = ParticipantCallStatus.RINGING
            )
        }

        _state.value = CallUiState(
            callId = callId,
            peerId = groupId.ifBlank { targets.first().peerId },
            peerNostrPubHex = targets.firstOrNull()?.nostrPubHex.orEmpty(),
            peerName = callTitle,
            peerAvatarPath = groupAvatarPath,
            isGroupCall = isGroupCall || participantList.size > 1,
            groupId = groupId,
            participants = participantList,
            phase = CallPhase.OUTGOING_RINGING,
            isMuted = false,
            isSpeakerOn = false,
            startedAtMillis = 0L,
            noticeMessage = null
        )

        startRingTone(isIncoming = false)
        startRingingTimeout(callId)

        val hexList = targets.mapNotNull { it.nostrPubHex?.lowercase()?.takeIf(String::isNotBlank) }
        val extraFields = buildMultiPartyExtra(
            isGroupCall = true,
            groupId = groupId,
            groupName = callTitle,
            participantHexes = hexList
        )
        for (member in targets) {
            sendCallSignal(
                peer = member,
                nxType = "call_invite",
                callId = callId,
                persistGuarantee = true,
                extra = extraFields
            )
        }
    }

    fun invitePeersToCall(peersToInvite: List<PeerEntity>) {
        val current = _state.value
        if (current.phase != CallPhase.ACTIVE && current.phase != CallPhase.OUTGOING_RINGING) return
        if (current.callId.isBlank()) return

        scope.launch {
            val me = repository.getOrCreateIdentity()
            val existingById = current.participants.associateBy { it.peerId }
            val candidates = peersToInvite
                .filter {
                    !it.isGroup &&
                        it.isApproved &&
                        !it.isBlocked &&
                        it.peerId != me.peerId &&
                        !it.nostrPubHex.equals(me.nostrPublicKeyHex, ignoreCase = true)
                }
                .filter { peer ->
                    val prev = existingById[peer.peerId]
                    prev == null ||
                        prev.status == ParticipantCallStatus.DECLINED ||
                        prev.status == ParticipantCallStatus.LEFT
                }
                .distinctBy { it.peerId }

            if (candidates.isEmpty()) return@launch

            val updatedParticipants = current.participants.toMutableList()
            for (candidate in candidates) {
                val entry = CallParticipant(
                    peerId = candidate.peerId,
                    nostrPubHex = candidate.nostrPubHex.orEmpty(),
                    displayName = candidate.displayName,
                    avatarPath = candidate.avatarPath,
                    status = ParticipantCallStatus.RINGING
                )
                val idx = updatedParticipants.indexOfFirst { it.peerId == candidate.peerId }
                if (idx >= 0) {
                    updatedParticipants[idx] = entry
                } else {
                    updatedParticipants.add(entry)
                }
            }

            val newTitle = if (current.groupId.isNotBlank() && current.peerName.isNotBlank()) {
                current.peerName
            } else if (updatedParticipants.size > 1) {
                updatedParticipants.joinToString(", ") { it.displayName.substringBefore(" ") }
            } else {
                current.peerName
            }

            _state.value = _state.value.copy(
                isGroupCall = true,
                peerName = newTitle,
                participants = updatedParticipants
            )

            val allHexes = updatedParticipants
                .mapNotNull { it.nostrPubHex.lowercase().takeIf(String::isNotBlank) }
                .distinct()
            val extraFields = buildMultiPartyExtra(
                isGroupCall = true,
                groupId = current.groupId,
                groupName = newTitle,
                participantHexes = allHexes
            )

            for (candidate in candidates) {
                sendCallSignal(
                    peer = candidate,
                    nxType = "call_invite",
                    callId = current.callId,
                    persistGuarantee = true,
                    extra = extraFields
                )
            }

            // Inform already-connected participants so full-mesh audio works immediately
            val alreadyConnected = current.participants.filter { it.status == ParticipantCallStatus.CONNECTED }
            for (connected in alreadyConnected) {
                val peer = resolveParticipantPeer(connected) ?: continue
                sendCallSignal(
                    peer = peer,
                    nxType = "call_participants_update",
                    callId = current.callId,
                    persistGuarantee = false,
                    extra = extraFields
                )
            }
        }
    }

    fun acceptCall(expectedCallId: String? = null) {
        val current = _state.value
        if (current.phase != CallPhase.INCOMING_RINGING) return
        if (!expectedCallId.isNullOrBlank() && current.callId != expectedCallId) return

        NexoNotificationHelper.cancelCallNotification(context, current.callId)
        stopRingAndTimeout()

        val activeStartedAt = System.currentTimeMillis()
        val updatedParticipants = current.participants.map { p ->
            if (p.peerId == current.peerId ||
                (current.peerNostrPubHex.isNotBlank() && p.nostrPubHex.equals(current.peerNostrPubHex, ignoreCase = true))
            ) {
                p.copy(status = ParticipantCallStatus.CONNECTED)
            } else {
                p
            }
        }

        _state.value = current.copy(
            phase = CallPhase.ACTIVE,
            participants = updatedParticipants,
            startedAtMillis = activeStartedAt,
            noticeMessage = null
        )

        scope.launch {
            val targetPeers = resolveAllParticipantPeers(updatedParticipants, fallbackState = current)
            val allHexes = updatedParticipants
                .mapNotNull { it.nostrPubHex.lowercase().takeIf(String::isNotBlank) }
                .distinct()
            val extra = if (current.isGroupCall || updatedParticipants.size > 1) {
                buildMultiPartyExtra(
                    isGroupCall = true,
                    groupId = current.groupId,
                    groupName = current.peerName,
                    participantHexes = allHexes
                )
            } else {
                null
            }
            for (peer in targetPeers) {
                sendCallSignal(
                    peer = peer,
                    nxType = "call_accept",
                    callId = current.callId,
                    persistGuarantee = true,
                    extra = extra
                )
            }
            startFullDuplexAudio(current.callId)
        }
    }

    fun rejectCall(expectedCallId: String? = null) {
        val current = _state.value
        if (current.callId.isBlank()) return
        if (!expectedCallId.isNullOrBlank() && current.callId != expectedCallId) return
        NexoNotificationHelper.cancelCallNotification(context, current.callId)
        stopRingAndTimeout()
        stopAudioEngine()
        _state.value = CallUiState()
        scope.launch {
            val targetPeers = resolveAllParticipantPeers(current.participants, fallbackState = current)
            for (peer in targetPeers) {
                sendCallSignal(
                    peer = peer,
                    nxType = "call_reject",
                    callId = current.callId,
                    persistGuarantee = true
                )
            }
        }
    }

    fun hangupCall(reason: String? = null) {
        val current = _state.value
        if (current.phase == CallPhase.IDLE) return
        NexoNotificationHelper.cancelCallNotification(context, current.callId)
        stopRingAndTimeout()
        stopAudioEngine()
        val oldCallId = current.callId
        _state.value = CallUiState(noticeMessage = reason)
        scope.launch {
            val activeOrRinging = current.participants.filter {
                it.status == ParticipantCallStatus.CONNECTED || it.status == ParticipantCallStatus.RINGING
            }
            val targetPeers = resolveAllParticipantPeers(
                activeOrRinging.ifEmpty { current.participants },
                fallbackState = current
            )
            for (peer in targetPeers) {
                sendCallSignal(
                    peer = peer,
                    nxType = "call_hangup",
                    callId = oldCallId,
                    persistGuarantee = true
                )
            }
        }
    }

    fun toggleMute() {
        val current = _state.value
        if (current.phase == CallPhase.IDLE) return
        _state.value = current.copy(isMuted = !current.isMuted)
    }

    fun toggleSpeaker() {
        val current = _state.value
        if (current.phase == CallPhase.IDLE) return
        val next = !current.isSpeakerOn
        _state.value = current.copy(isSpeakerOn = next)
        applyAudioRouting(speakerOn = next, active = current.phase == CallPhase.ACTIVE)
    }

    fun clearNotice() {
        if (_state.value.noticeMessage != null) {
            _state.value = _state.value.copy(noticeMessage = null)
        }
    }

    fun release() {
        stopRingAndTimeout()
        stopAudioEngine()
    }

    fun onRemoteCallPacketFromNostr(senderPubHex: String, json: JSONObject) {
        scope.launch {
            val peer = repository.getPeerByNostrPubHex(senderPubHex.lowercase()) ?: return@launch
            if (!peer.isApproved || peer.isBlocked) return@launch
            handleIncomingCallPacket(peer, json)
        }
    }

    fun onRemoteCallPacketFromP2p(senderId: String, json: JSONObject) {
        scope.launch {
            val peer = repository.getPeerById(senderId) ?: return@launch
            if (!peer.isApproved || peer.isBlocked) return@launch
            handleIncomingCallPacket(peer, json)
        }
    }

    private suspend fun handleIncomingCallPacket(peer: PeerEntity, json: JSONObject) {
        val nxType = json.optString("nx", "")
        val callId = json.optString("callId", "")
        if (callId.isBlank()) return
        val ts = json.optLong("ts", 0L)

        if (nxType == "call_audio") {
            val current = _state.value
            if (current.phase != CallPhase.ACTIVE || current.callId != callId) return
            val isKnownCaller = current.peerId == peer.peerId ||
                (!peer.nostrPubHex.isNullOrBlank() && current.peerNostrPubHex.equals(peer.nostrPubHex, ignoreCase = true))
            val isParticipant = current.participants.any {
                it.peerId == peer.peerId ||
                    (!peer.nostrPubHex.isNullOrBlank() && it.nostrPubHex.equals(peer.nostrPubHex, ignoreCase = true))
            }
            if (!isKnownCaller && !isParticipant) {
                return
            }

            val seq = json.optInt("seq", -1)
            val dedupKey = "$callId:${peer.peerId}:$seq"
            if (seq >= 0 && !seenAudioSeq.add(dedupKey)) return
            if (seenAudioSeq.size > 3000) seenAudioSeq.clear()
            val dataB64 = json.optString("data", "")
            if (dataB64.isBlank()) return
            val adpcm = runCatching { Base64.decode(dataB64, Base64.DEFAULT) }.getOrNull() ?: return
            val pcm = ImaAdpcmCodec.decode(adpcm)
            if (pcm.isNotEmpty()) {
                val track = getOrCreateParticipantTrack(peer.peerId)
                track?.let { t ->
                    runCatching {
                        if (t.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            t.write(pcm, 0, pcm.size)
                        }
                    }
                }
                val nowMs = System.currentTimeMillis()
                val prevUiMs = lastAudioUiUpdateMs[peer.peerId] ?: 0L
                if (nowMs - prevUiMs > 280L) {
                    lastAudioUiUpdateMs[peer.peerId] = nowMs
                    val latest = _state.value
                    if (latest.callId == callId && latest.phase == CallPhase.ACTIVE) {
                        val updated = latest.participants.map { p ->
                            if (p.peerId == peer.peerId) {
                                p.copy(status = ParticipantCallStatus.CONNECTED, lastAudioAtMillis = nowMs)
                            } else p
                        }
                        _state.value = latest.copy(participants = updated)
                    }
                }
            }
            return
        }

        // Ignore stale signaling (e.g., historic events on relay sync)
        if (ts > 0L && (System.currentTimeMillis() - ts) > SIGNAL_TTL_MS) {
            return
        }

        val signalKey = "$nxType:${peer.peerId}:$callId:${json.optLong("ts", 0L)}"
        if (!seenSignals.add(signalKey)) return
        if (seenSignals.size > 500) seenSignals.clear()

        when (nxType) {
            "call_invite" -> {
                val current = _state.value
                val incomingIsGroup = json.optBoolean("isGroupCall", false)
                val incomingGroupId = json.optString("groupId", "")
                val incomingGroupName = json.optString("groupName", "")
                val participantHexes = extractHexArray(json.optJSONArray("participantHexes"))

                if (current.phase != CallPhase.IDLE) {
                    if (current.callId == callId) {
                        // Existing call updated with new participants
                        mergeParticipantsIntoCurrentCall(
                            sender = peer,
                            participantHexes = participantHexes,
                            groupName = incomingGroupName,
                            isGroupCall = incomingIsGroup
                        )
                    } else {
                        sendCallSignal(peer, "call_reject", callId, persistGuarantee = true)
                    }
                    return
                }

                audioSeqCounter.set(0)
                seenAudioSeq.clear()
                lastAudioUiUpdateMs.clear()

                val me = repository.getOrCreateIdentity()
                val localGroup = incomingGroupId.takeIf { it.isNotBlank() }?.let { repository.getPeerById(it) }
                val participants = buildIncomingParticipants(
                    caller = peer,
                    participantHexes = participantHexes,
                    myPeerId = me.peerId,
                    myPubHex = me.nostrPublicKeyHex
                )
                val isMulti = incomingIsGroup || participants.size > 1
                val displayTitle = when {
                    localGroup != null -> localGroup.displayName
                    incomingGroupName.isNotBlank() -> incomingGroupName
                    isMulti -> participants.joinToString(", ") { it.displayName.substringBefore(" ") }
                    else -> peer.displayName
                }

                _state.value = CallUiState(
                    callId = callId,
                    peerId = peer.peerId,
                    peerNostrPubHex = peer.nostrPubHex.orEmpty(),
                    peerName = displayTitle,
                    peerAvatarPath = localGroup?.avatarPath ?: peer.avatarPath,
                    isGroupCall = isMulti,
                    groupId = incomingGroupId,
                    participants = participants,
                    phase = CallPhase.INCOMING_RINGING,
                    isMuted = false,
                    isSpeakerOn = false,
                    startedAtMillis = 0L
                )

                if (me.notificationsEnabled) {
                    val notifTitle = if (isMulti && displayTitle != peer.displayName) {
                        "${peer.displayName} ($displayTitle)"
                    } else {
                        peer.displayName
                    }
                    NexoNotificationHelper.notifyIncomingCall(
                        context = context,
                        callId = callId,
                        peerId = incomingGroupId.ifBlank { peer.peerId },
                        callerName = notifTitle
                    )
                }
                startRingTone(isIncoming = true)
                startRingingTimeout(callId)
            }

            "call_participants_update" -> {
                val current = _state.value
                if (current.callId != callId || current.phase == CallPhase.IDLE) return
                val participantHexes = extractHexArray(json.optJSONArray("participantHexes"))
                val groupName = json.optString("groupName", "")
                mergeParticipantsIntoCurrentCall(
                    sender = peer,
                    participantHexes = participantHexes,
                    groupName = groupName,
                    isGroupCall = true
                )
            }

            "call_accept" -> {
                val current = _state.value
                if (current.callId != callId || current.phase == CallPhase.IDLE) return

                val updatedParticipants = updateOrAddParticipant(
                    participants = current.participants,
                    peer = peer,
                    newStatus = ParticipantCallStatus.CONNECTED
                )

                if (current.phase == CallPhase.OUTGOING_RINGING) {
                    stopRingAndTimeout()
                    _state.value = current.copy(
                        phase = CallPhase.ACTIVE,
                        participants = updatedParticipants,
                        startedAtMillis = System.currentTimeMillis(),
                        noticeMessage = null
                    )
                    startFullDuplexAudio(callId)
                } else {
                    _state.value = current.copy(
                        participants = updatedParticipants,
                        noticeMessage = if (current.isGroupCall || updatedParticipants.size > 1) {
                            "${peer.displayName} a rejoint l’appel"
                        } else null
                    )
                }
            }

            "call_reject", "call_hangup" -> {
                val current = _state.value
                if (current.callId != callId || current.phase == CallPhase.IDLE) return

                val isMulti = current.isGroupCall || current.participants.size > 1
                if (!isMulti) {
                    NexoNotificationHelper.cancelCallNotification(context, callId)
                    stopRingAndTimeout()
                    stopAudioEngine()
                    val reason = if (nxType == "call_reject") {
                        "${peer.displayName} a refusé l’appel."
                    } else {
                        "Appel terminé."
                    }
                    _state.value = CallUiState(noticeMessage = reason)
                } else {
                    val newStatus = if (nxType == "call_reject") {
                        ParticipantCallStatus.DECLINED
                    } else {
                        ParticipantCallStatus.LEFT
                    }
                    releaseParticipantTrack(peer.peerId)
                    val updatedParticipants = updateOrAddParticipant(
                        participants = current.participants,
                        peer = peer,
                        newStatus = newStatus
                    )
                    val stillRemaining = updatedParticipants.any {
                        it.status == ParticipantCallStatus.CONNECTED || it.status == ParticipantCallStatus.RINGING
                    }
                    if (!stillRemaining) {
                        NexoNotificationHelper.cancelCallNotification(context, callId)
                        stopRingAndTimeout()
                        stopAudioEngine()
                        _state.value = CallUiState(noticeMessage = "Appel de groupe terminé.")
                    } else {
                        val actionText = if (nxType == "call_reject") "a refusé" else "a quitté l’appel"
                        _state.value = current.copy(
                            participants = updatedParticipants,
                            noticeMessage = "${peer.displayName} $actionText"
                        )
                    }
                }
            }
        }
    }

    private suspend fun mergeParticipantsIntoCurrentCall(
        sender: PeerEntity,
        participantHexes: List<String>,
        groupName: String,
        isGroupCall: Boolean
    ) {
        val current = _state.value
        val me = repository.getOrCreateIdentity()
        val existing = current.participants.toMutableList()
        if (existing.none { it.peerId == sender.peerId }) {
            existing.add(
                CallParticipant(
                    peerId = sender.peerId,
                    nostrPubHex = sender.nostrPubHex.orEmpty(),
                    displayName = sender.displayName,
                    avatarPath = sender.avatarPath,
                    status = ParticipantCallStatus.CONNECTED
                )
            )
        }
        for (hex in participantHexes) {
            if (hex.equals(me.nostrPublicKeyHex, ignoreCase = true)) continue
            val known = repository.getPeerByNostrPubHex(hex) ?: continue
            if (!known.isApproved || known.isBlocked || known.isGroup) continue
            if (existing.none { it.peerId == known.peerId || it.nostrPubHex.equals(hex, ignoreCase = true) }) {
                existing.add(
                    CallParticipant(
                        peerId = known.peerId,
                        nostrPubHex = known.nostrPubHex.orEmpty(),
                        displayName = known.displayName,
                        avatarPath = known.avatarPath,
                        status = ParticipantCallStatus.RINGING
                    )
                )
            }
        }
        val finalName = groupName.takeIf { it.isNotBlank() } ?: current.peerName
        _state.value = current.copy(
            isGroupCall = current.isGroupCall || isGroupCall || existing.size > 1,
            peerName = finalName,
            participants = existing
        )
    }

    private suspend fun buildIncomingParticipants(
        caller: PeerEntity,
        participantHexes: List<String>,
        myPeerId: String,
        myPubHex: String
    ): List<CallParticipant> {
        val list = mutableListOf(
            CallParticipant(
                peerId = caller.peerId,
                nostrPubHex = caller.nostrPubHex.orEmpty(),
                displayName = caller.displayName,
                avatarPath = caller.avatarPath,
                status = ParticipantCallStatus.CONNECTED
            )
        )
        for (hex in participantHexes) {
            if (hex.equals(myPubHex, ignoreCase = true)) continue
            if (hex.equals(caller.nostrPubHex, ignoreCase = true)) continue
            val p = repository.getPeerByNostrPubHex(hex) ?: continue
            if (p.peerId == myPeerId || p.isGroup || !p.isApproved || p.isBlocked) continue
            if (list.none { it.peerId == p.peerId }) {
                list.add(
                    CallParticipant(
                        peerId = p.peerId,
                        nostrPubHex = p.nostrPubHex.orEmpty(),
                        displayName = p.displayName,
                        avatarPath = p.avatarPath,
                        status = ParticipantCallStatus.RINGING
                    )
                )
            }
        }
        return list
    }

    private fun updateOrAddParticipant(
        participants: List<CallParticipant>,
        peer: PeerEntity,
        newStatus: ParticipantCallStatus
    ): List<CallParticipant> {
        val idx = participants.indexOfFirst {
            it.peerId == peer.peerId ||
                (!peer.nostrPubHex.isNullOrBlank() && it.nostrPubHex.equals(peer.nostrPubHex, ignoreCase = true))
        }
        return if (idx >= 0) {
            participants.mapIndexed { i, item ->
                if (i == idx) item.copy(status = newStatus) else item
            }
        } else {
            participants + CallParticipant(
                peerId = peer.peerId,
                nostrPubHex = peer.nostrPubHex.orEmpty(),
                displayName = peer.displayName,
                avatarPath = peer.avatarPath,
                status = newStatus
            )
        }
    }

    private fun buildMultiPartyExtra(
        isGroupCall: Boolean,
        groupId: String,
        groupName: String,
        participantHexes: List<String>
    ): Map<String, Any> = buildMap {
        put("isGroupCall", isGroupCall)
        if (groupId.isNotBlank()) put("groupId", groupId)
        if (groupName.isNotBlank()) put("groupName", groupName)
        if (participantHexes.isNotEmpty()) {
            put("participantHexes", JSONArray(participantHexes))
        }
    }

    private fun extractHexArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val hex = arr.optString(i).trim().lowercase()
                if (hex.length == 64) add(hex)
            }
        }.distinct()
    }

    private suspend fun resolveParticipantPeer(participant: CallParticipant): PeerEntity? {
        return repository.getPeerById(participant.peerId)
            ?: participant.nostrPubHex.takeIf { it.isNotBlank() }?.let { repository.getPeerByNostrPubHex(it) }
    }

    private suspend fun resolveAllParticipantPeers(
        participants: List<CallParticipant>,
        fallbackState: CallUiState
    ): List<PeerEntity> {
        val resolved = participants.mapNotNull { resolveParticipantPeer(it) }
            .filter { !it.isGroup }
            .distinctBy { it.peerId }
        if (resolved.isNotEmpty()) return resolved
        val fallback = resolveTargetPeer(fallbackState)?.takeIf { !it.isGroup }
        return listOfNotNull(fallback)
    }

    private suspend fun resolveTargetPeer(state: CallUiState): PeerEntity? {
        return repository.getPeerById(state.peerId)
            ?: state.peerNostrPubHex.takeIf { it.isNotBlank() }?.let { repository.getPeerByNostrPubHex(it) }
    }

    private suspend fun sendCallSignal(
        peer: PeerEntity,
        nxType: String,
        callId: String,
        persistGuarantee: Boolean,
        extra: Map<String, Any>? = null
    ) {
        val payload = JSONObject().apply {
            put("nx", nxType)
            put("callId", callId)
            put("ts", System.currentTimeMillis())
            extra?.forEach { (k, v) -> put(k, v) }
        }
        if (peer.lastHost.isNotBlank() && peer.lastPort > 0) {
            p2pEngine.sendCallPacketToPeer(peer, payload)
        }
        val hex = peer.nostrPubHex
        if (!hex.isNullOrBlank()) {
            federationManager.sendFastCallPayload(
                recipientHex = hex,
                payload = payload,
                alsoPersistGiftWrap = persistGuarantee
            )
        }
    }

    private fun startRingingTimeout(callId: String) {
        timeoutJob?.cancel()
        timeoutJob = scope.launch {
            delay(45_000L)
            val current = _state.value
            if (current.callId != callId) return@launch
            if (current.phase == CallPhase.OUTGOING_RINGING || current.phase == CallPhase.INCOMING_RINGING) {
                NexoNotificationHelper.cancelCallNotification(context, callId)
                stopRingAndTimeout()
                stopAudioEngine()
                val msg = if (current.phase == CallPhase.OUTGOING_RINGING) {
                    "Aucune réponse de ${current.peerName}."
                } else {
                    "Appel manqué de ${current.peerName}."
                }
                _state.value = CallUiState(noticeMessage = msg)
                val targetPeers = resolveAllParticipantPeers(current.participants, fallbackState = current)
                for (peer in targetPeers) {
                    sendCallSignal(peer, "call_hangup", callId, persistGuarantee = true)
                }
            }
        }
    }

    private fun startRingTone(isIncoming: Boolean) {
        toneJob?.cancel()
        toneJob = scope.launch {
            val stream = if (isIncoming) AudioManager.STREAM_RING else AudioManager.STREAM_VOICE_CALL
            val toneType = if (isIncoming) ToneGenerator.TONE_SUP_RINGTONE else ToneGenerator.TONE_SUP_PIP
            val toneGen = runCatching { ToneGenerator(stream, 55) }.getOrNull() ?: return@launch
            try {
                while (isActive) {
                    runCatching { toneGen.startTone(toneType, 900) }
                    delay(2600L)
                }
            } finally {
                runCatching { toneGen.stopTone() }
                runCatching { toneGen.release() }
            }
        }
    }

    private fun stopRingAndTimeout() {
        timeoutJob?.cancel()
        timeoutJob = null
        toneJob?.cancel()
        toneJob = null
    }

    private fun getOrCreateParticipantTrack(participantKey: String): AudioTrack? {
        remoteTracks[participantKey]?.let { existing ->
            if (existing.state == AudioTrack.STATE_INITIALIZED) return existing
            remoteTracks.remove(participantKey)
            runCatching { existing.release() }
        }
        val outBufSize = maxOf(
            AudioTrack.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ),
            CHUNK_SAMPLES * 4
        )
        return runCatching {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(outBufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            remoteTracks[participantKey] = track
            track
        }.getOrNull()
    }

    private fun releaseParticipantTrack(participantKey: String) {
        val track = remoteTracks.remove(participantKey) ?: return
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.release() }
    }

    @SuppressLint("MissingPermission")
    private fun startFullDuplexAudio(callId: String) {
        stopAudioEngine()
        applyAudioRouting(speakerOn = _state.value.isSpeakerOn, active = true)

        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _state.value = _state.value.copy(
                noticeMessage = "Autorisez le microphone pour transmettre votre voix."
            )
            return
        }

        val inMin = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val inBufBytes = maxOf(inMin, CHUNK_SAMPLES * 4)
        val rec = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                inBufBytes
            )
        }.getOrNull() ?: return

        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return
        }
        audioRecord = rec

        runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply {
                    enabled = true
                }
            }
            if (NoiseSuppressor.isAvailable()) {
                noiseSuppressor = NoiseSuppressor.create(rec.audioSessionId)?.apply {
                    enabled = true
                }
            }
        }

        captureJob = scope.launch {
            val chunk = ShortArray(CHUNK_SAMPLES)
            var filled = 0
            val readBuf = ShortArray(640)
            runCatching { rec.startRecording() }

            while (isActive && _state.value.phase == CallPhase.ACTIVE && _state.value.callId == callId) {
                val readCount = rec.read(readBuf, 0, readBuf.size)
                if (readCount <= 0) {
                    delay(10L)
                    continue
                }
                if (_state.value.isMuted) {
                    filled = 0
                    continue
                }
                var offset = 0
                while (offset < readCount) {
                    val toCopy = minOf(CHUNK_SAMPLES - filled, readCount - offset)
                    System.arraycopy(readBuf, offset, chunk, filled, toCopy)
                    filled += toCopy
                    offset += toCopy

                    if (filled >= CHUNK_SAMPLES) {
                        filled = 0
                        val encoded = ImaAdpcmCodec.encode(chunk, CHUNK_SAMPLES)
                        val seq = audioSeqCounter.getAndIncrement()
                        val b64 = Base64.encodeToString(encoded, Base64.NO_WRAP)
                        val audioJson = JSONObject().apply {
                            put("nx", "call_audio")
                            put("callId", callId)
                            put("seq", seq)
                            put("ts", System.currentTimeMillis())
                            put("data", b64)
                        }
                        val currentState = _state.value
                        val connectedTargets = currentState.participants
                            .filter { it.status == ParticipantCallStatus.CONNECTED }
                        val resolvedTargets = if (connectedTargets.isNotEmpty()) {
                            connectedTargets.mapNotNull { resolveParticipantPeer(it) }.distinctBy { it.peerId }
                        } else {
                            listOfNotNull(resolveTargetPeer(currentState)?.takeIf { !it.isGroup })
                        }
                        for (peer in resolvedTargets) {
                            var sentLan = false
                            if (peer.lastHost.isNotBlank() && peer.lastPort > 0) {
                                sentLan = p2pEngine.sendCallPacketToPeer(peer, audioJson)
                            }
                            val hex = peer.nostrPubHex
                            if (!sentLan && !hex.isNullOrBlank()) {
                                federationManager.sendFastCallPayload(
                                    recipientHex = hex,
                                    payload = audioJson,
                                    alsoPersistGiftWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun applyAudioRouting(speakerOn: Boolean, active: Boolean) {
        runCatching {
            val am = audioManager ?: return
            if (active) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                am.isSpeakerphoneOn = speakerOn
            } else {
                am.isSpeakerphoneOn = false
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    private fun stopAudioEngine() {
        captureJob?.cancel()
        captureJob = null
        runCatching { echoCanceler?.release() }
        echoCanceler = null
        runCatching { noiseSuppressor?.release() }
        noiseSuppressor = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        val keys = remoteTracks.keys().toList()
        for (k in keys) {
            releaseParticipantTrack(k)
        }
        remoteTracks.clear()
        applyAudioRouting(speakerOn = false, active = false)
    }
}
