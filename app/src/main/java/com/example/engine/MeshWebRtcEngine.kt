package com.example.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.concurrent.thread

enum class RtcSignalKind {
    CALL_INVITE,
    CALL_ACCEPT,
    CALL_REJECT,
    CALL_HANGUP,
    SDP_OFFER,
    SDP_ANSWER,
    ICE_CANDIDATE,
    DATA_PING,
    QKD_NEGOTIATE
}

data class RtcSignalEnvelope(
    val seqId: String,
    val callId: String,
    val kind: RtcSignalKind,
    val fromPeerId: String,
    val fromLabel: String,
    val toPeerId: String,
    val transportMode: QuantumTransportMode,
    val isVideo: Boolean,
    val payload: String,
    val chunkIndex: Int = 0,
    val chunkTotal: Int = 1,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Pure-Kotlin, dependency-free UDP-safe WebRTC signaling codec.
 * Splits large SDP offers/answers into <= 900-char chunks so they traverse
 * Wi-Fi Hotspot UDP (:47801), WireGuard (MTU 1420), and Yggdrasil without IP fragmentation.
 */
object MeshRtcSignalCodec {
    const val MAGIC = "NEXUS_RTC_1"

    fun encodeChunked(
        callId: String,
        kind: RtcSignalKind,
        fromPeerId: String,
        fromLabel: String,
        toPeerId: String = "",
        transportMode: QuantumTransportMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
        isVideo: Boolean = true,
        payload: String = "",
        maxChunkChars: Int = 820,
        seqId: String = UUID.randomUUID().toString().take(8)
    ): List<String> {
        val safeChunk = maxChunkChars.coerceIn(120, 1000)
        val chunks = if (payload.isEmpty()) listOf("") else payload.chunked(safeChunk)
        val total = chunks.size
        val now = System.currentTimeMillis()
        return chunks.mapIndexed { idx, part ->
            buildString {
                append('{')
                append("\"magic\":\"").append(esc(MAGIC)).append("\",")
                append("\"seq\":\"").append(esc(seqId)).append("\",")
                append("\"cid\":\"").append(esc(callId)).append("\",")
                append("\"kind\":\"").append(kind.name).append("\",")
                append("\"from\":\"").append(esc(fromPeerId)).append("\",")
                append("\"label\":\"").append(esc(fromLabel.take(28))).append("\",")
                append("\"to\":\"").append(esc(toPeerId)).append("\",")
                append("\"tm\":\"").append(transportMode.name).append("\",")
                append("\"vid\":").append(isVideo).append(',')
                append("\"ci\":").append(idx).append(',')
                append("\"ct\":").append(total).append(',')
                append("\"p\":\"").append(esc(part)).append("\",")
                append("\"ts\":").append(now)
                append('}')
            }
        }
    }

    fun decodeChunk(raw: String): RtcSignalEnvelope? = runCatching {
        val m = parseFlatJson(raw) ?: return null
        if (m["magic"] != MAGIC) return null
        val seq = m["seq"].orEmpty()
        val cid = m["cid"].orEmpty()
        val from = m["from"].orEmpty()
        val kindName = m["kind"].orEmpty()
        if (seq.isBlank() || cid.isBlank() || from.isBlank() || kindName.isBlank()) return null
        val kind = runCatching { RtcSignalKind.valueOf(kindName) }.getOrNull() ?: return null
        val tm = runCatching {
            QuantumTransportMode.valueOf(m["tm"] ?: QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK.name)
        }.getOrDefault(QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK)
        val ct = (m["ct"]?.toIntOrNull() ?: 1).coerceIn(1, 32)
        val ci = (m["ci"]?.toIntOrNull() ?: 0).coerceIn(0, ct - 1)
        RtcSignalEnvelope(
            seqId = seq,
            callId = cid,
            kind = kind,
            fromPeerId = from,
            fromLabel = (m["label"] ?: "Peer").take(28),
            toPeerId = m["to"].orEmpty(),
            transportMode = tm,
            isVideo = m["vid"]?.toBooleanStrictOrNull() ?: true,
            payload = m["p"].orEmpty(),
            chunkIndex = ci,
            chunkTotal = ct,
            timestampMs = m["ts"]?.toLongOrNull() ?: System.currentTimeMillis()
        )
    }.getOrNull()

    fun isRtcSignalJson(raw: String): Boolean = raw.contains("\"$MAGIC\"")

    fun encodeIceCandidate(sdpMid: String?, sdpMLineIndex: Int, sdp: String): String =
        "${sdpMid.orEmpty()}|$sdpMLineIndex|$sdp"

    fun decodeIceCandidate(encoded: String): Triple<String, Int, String>? {
        val first = encoded.indexOf('|')
        if (first < 0) return null
        val second = encoded.indexOf('|', first + 1)
        if (second < 0) return null
        val mid = encoded.substring(0, first)
        val mLine = encoded.substring(first + 1, second).toIntOrNull() ?: return null
        val sdp = encoded.substring(second + 1)
        if (sdp.isBlank()) return null
        return Triple(mid, mLine, sdp)
    }

    private fun esc(s: String): String = buildString(s.length) {
        for (c in s) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }

    private fun parseFlatJson(raw: String): Map<String, String>? {
        val s = raw.trim()
        if (s.length < 2 || s.first() != '{' || s.last() != '}') return null
        val out = LinkedHashMap<String, String>()
        var i = 1
        val end = s.length - 1
        fun skipWs() { while (i < end && s[i].isWhitespace()) i++ }
        fun readQuoted(): String? {
            if (i >= end || s[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < end) {
                val c = s[i++]
                if (c == '\\') {
                    if (i >= end) return null
                    when (val e = s[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 > end) return null
                            val code = s.substring(i, i + 4).toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            i += 4
                        }
                        else -> sb.append(e)
                    }
                } else if (c == '"') {
                    return sb.toString()
                } else {
                    sb.append(c)
                }
            }
            return null
        }
        while (true) {
            skipWs()
            if (i >= end) break
            val key = readQuoted() ?: return null
            skipWs()
            if (i >= end || s[i] != ':') return null
            i++
            skipWs()
            if (i >= end) return null
            val value = if (s[i] == '"') {
                readQuoted() ?: return null
            } else {
                val start = i
                while (i < end && s[i] != ',') i++
                s.substring(start, i).trim()
            }
            out[key] = value
            skipWs()
            if (i < end && s[i] == ',') i++ else if (i < end) return null
        }
        return out
    }
}

/** Thread-safe reassembler for multi-chunk WebRTC SDP packets arriving over UDP :47801. */
class SignalChunkAssembler(private val staleMs: Long = 15_000L) {
    private data class Bucket(
        val template: RtcSignalEnvelope,
        val parts: MutableMap<Int, String> = mutableMapOf(),
        val createdAtMs: Long
    )

    private val buckets = LinkedHashMap<String, Bucket>()

    @Synchronized
    fun ingest(env: RtcSignalEnvelope, nowMs: Long = System.currentTimeMillis()): RtcSignalEnvelope? {
        val iter = buckets.entries.iterator()
        while (iter.hasNext()) {
            if (nowMs - iter.next().value.createdAtMs > staleMs) iter.remove()
        }
        if (env.chunkTotal <= 1) return env
        val bucket = buckets.getOrPut(env.seqId) { Bucket(env, createdAtMs = nowMs) }
        bucket.parts[env.chunkIndex] = env.payload
        if (bucket.parts.size < env.chunkTotal) return null
        val fullPayload = buildString {
            for (i in 0 until env.chunkTotal) append(bucket.parts[i].orEmpty())
        }
        buckets.remove(env.seqId)
        return bucket.template.copy(
            payload = fullPayload,
            chunkIndex = 0,
            chunkTotal = 1
        )
    }

    @Synchronized
    fun clear() = buckets.clear()
}

enum class RtcCallPhase {
    IDLE,
    OUTGOING_RINGING,
    INCOMING_RINGING,
    NEGOTIATING,
    CONNECTED,
    FAILED_FALLBACK,
    ENDED
}

data class RtcDataMessage(
    val id: String = UUID.randomUUID().toString().take(8),
    val fromLocal: Boolean,
    val senderLabel: String,
    val body: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class MeshRtcCallState(
    val phase: RtcCallPhase = RtcCallPhase.IDLE,
    val callId: String = "",
    val remotePeerId: String = "",
    val remoteLabel: String = "",
    val remoteIpHint: String = "",
    val isVideoCall: Boolean = true,
    val localVideoEnabled: Boolean = true,
    val localMicEnabled: Boolean = true,
    val useFrontCamera: Boolean = true,
    val speakerphoneEnabled: Boolean = true,
    val iceConnectionState: String = "NEW",
    val dataChannelState: String = "CLOSED",
    val transportMode: QuantumTransportMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
    val negotiation: TransportNegotiation = TransportNegotiation(),
    val localOverlays: List<OverlayEndpointInfo> = emptyList(),
    val selfHostedStunUri: String = "",
    val localSdpExport: String = "",
    val dataMessages: List<RtcDataMessage> = emptyList(),
    val signalsSent: Int = 0,
    val signalsReceived: Int = 0,
    val dataPacketsSent: Int = 0,
    val dataPacketsReceived: Int = 0,
    val lastStatusNote: String = "Ready — P2P WebRTC over UDP :47801 / WireGuard / Yggdrasil (zero paid relays)."
)

/**
 * Real zero-cloud peer-to-peer WebRTC media & DataChannel engine.
 * - Uses `RTCConfiguration(emptyList())` by default (host/LAN/WireGuard/Yggdrasil ICE only — zero paid STUN/TURN).
 * - Signals SDP offers/answers and ICE candidates via chunked UDP :47801 datagrams (or manual copy/paste fallback).
 * - Negotiates through [QuantumTransportRouter], transparently exposing future QKD/entanglement stubs
 *   and always falling back cleanly to classical DTLS-SRTP over mesh.
 */
class MeshWebRtcEngine(
    private val context: Context,
    private val localPeerId: String,
    private val localLabelProvider: () -> String,
    private val onSendSignalDatagram: (rawJson: String, targetIp: String) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val assembler = SignalChunkAssembler()
    private val qkdProvider: QkdKeyProvider = NullHardwareQkdProvider()

    private val _state = MutableStateFlow(
        MeshRtcCallState(
            localOverlays = QuantumTransportRouter.detectLocalMeshOverlays(),
            negotiation = QuantumTransportRouter.negotiate(
                requestedMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
                localPeerId = localPeerId,
                remotePeerId = "",
                qkdProvider = qkdProvider
            )
        )
    )
    val state: StateFlow<MeshRtcCallState> = _state.asStateFlow()

    private val _localVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val localVideoTrack: StateFlow<VideoTrack?> = _localVideoTrack.asStateFlow()

    private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
    val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null
    private var videoSource: VideoSource? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var localTrack: VideoTrack? = null
    private var pendingIceCandidates = mutableListOf<IceCandidate>()
    private var pendingIncomingOffer: RtcSignalEnvelope? = null

    fun getEglBaseContext(): EglBase.Context? = ensureEgl().eglBaseContext

    private fun ensureEgl(): EglBase {
        return eglBase ?: EglBase.create().also { eglBase = it }
    }

    private fun ensureFactory(): PeerConnectionFactory {
        factory?.let { return it }
        val egl = ensureEgl()
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
            .also { factory = it }
    }

    fun refreshOverlays() {
        val overlays = QuantumTransportRouter.detectLocalMeshOverlays()
        val cur = _state.value
        val neg = QuantumTransportRouter.negotiate(
            requestedMode = cur.transportMode,
            localPeerId = localPeerId,
            remotePeerId = cur.remotePeerId,
            remoteIpHint = cur.remoteIpHint,
            qkdProvider = qkdProvider
        )
        _state.value = cur.copy(localOverlays = overlays, negotiation = neg)
    }

    fun setTransportMode(mode: QuantumTransportMode) {
        val cur = _state.value
        val neg = QuantumTransportRouter.negotiate(
            requestedMode = mode,
            localPeerId = localPeerId,
            remotePeerId = cur.remotePeerId,
            remoteIpHint = cur.remoteIpHint,
            qkdProvider = qkdProvider
        )
        _state.value = cur.copy(
            transportMode = mode,
            negotiation = neg,
            lastStatusNote = if (neg.didFallbackToClassical) {
                "${mode.label}: ${neg.qkdStatusNote} Using classical mesh."
            } else {
                "${mode.label}: ${neg.effectiveTransport}"
            }
        )
    }

    fun setSelfHostedStunUri(uri: String) {
        val clean = uri.trim().take(120)
        // Reject paid/commercial hints silently or notify; allow user's own stun: endpoint.
        val valid = clean.isEmpty() || clean.startsWith("stun:", ignoreCase = true) || clean.startsWith("turn:", ignoreCase = true)
        _state.value = _state.value.copy(
            selfHostedStunUri = if (valid) clean else _state.value.selfHostedStunUri,
            lastStatusNote = if (valid) {
                if (clean.isEmpty()) "ICE set to host-only (zero STUN/TURN servers)."
                else "Custom self-hosted ICE URI set: $clean"
            } else {
                "Enter a self-hosted stun:host:port or turn:host:port URI (or leave blank for pure LAN/overlay)."
            }
        )
    }

    fun startOutgoingCall(
        remotePeerId: String,
        remoteLabel: String,
        remoteIpHint: String = "",
        isVideo: Boolean = true
    ) {
        val callId = UUID.randomUUID().toString().take(8)
        val cur = _state.value
        val neg = QuantumTransportRouter.negotiate(
            requestedMode = cur.transportMode,
            localPeerId = localPeerId,
            remotePeerId = remotePeerId,
            remoteIpHint = remoteIpHint,
            qkdProvider = qkdProvider
        )
        cleanupPeerConnectionOnly()
        _state.value = cur.copy(
            phase = RtcCallPhase.OUTGOING_RINGING,
            callId = callId,
            remotePeerId = remotePeerId,
            remoteLabel = remoteLabel.ifBlank { remoteIpHint.ifBlank { "Mesh Peer" } },
            remoteIpHint = remoteIpHint,
            isVideoCall = isVideo,
            localVideoEnabled = isVideo && hasPermission(Manifest.permission.CAMERA),
            localMicEnabled = hasPermission(Manifest.permission.RECORD_AUDIO),
            iceConnectionState = "CHECKING",
            dataChannelState = "CONNECTING",
            negotiation = neg,
            localOverlays = QuantumTransportRouter.detectLocalMeshOverlays(),
            localSdpExport = "",
            dataMessages = emptyList(),
            lastStatusNote = "Calling ${remoteLabel.ifBlank { remoteIpHint }} via ${neg.overlayKind.label}…"
        )
        configureAudioMode(true)
        emitSignal(
            callId = callId,
            kind = RtcSignalKind.CALL_INVITE,
            toPeerId = remotePeerId,
            targetIp = remoteIpHint,
            isVideo = isVideo,
            payload = neg.qkdProtocol.name
        )
        runCatching {
            val pc = buildPeerConnection(createDataChannel = true, attachVideo = isVideo)
            pc.createOffer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    if (sdp == null) return
                    pc.setLocalDescription(SimpleSdpObserver(), sdp)
                    _state.value = _state.value.copy(
                        localSdpExport = "OFFER|${sdp.description}",
                        lastStatusNote = "Sent WebRTC offer over ${neg.overlayKind.label} (waiting for answer)…"
                    )
                    emitSignal(
                        callId = callId,
                        kind = RtcSignalKind.SDP_OFFER,
                        toPeerId = remotePeerId,
                        targetIp = remoteIpHint,
                        isVideo = isVideo,
                        payload = sdp.description
                    )
                }

                override fun onCreateFailure(error: String?) {
                    _state.value = _state.value.copy(
                        phase = RtcCallPhase.FAILED_FALLBACK,
                        lastStatusNote = "Offer failed (${error ?: "unknown"}) — classical mesh text/relay remains available."
                    )
                }
            }, MediaConstraints())
        }.onFailure { err ->
            _state.value = _state.value.copy(
                phase = RtcCallPhase.FAILED_FALLBACK,
                lastStatusNote = "WebRTC init unavailable (${err.message ?: "error"}) — use classical mesh chat/file relay."
            )
        }
    }

    fun acceptIncomingCall() {
        val offer = pendingIncomingOffer ?: run {
            hangUp("No incoming offer pending.")
            return
        }
        val cur = _state.value
        val neg = QuantumTransportRouter.negotiate(
            requestedMode = cur.transportMode,
            localPeerId = localPeerId,
            remotePeerId = offer.fromPeerId,
            remoteIpHint = cur.remoteIpHint,
            qkdProvider = qkdProvider
        )
        _state.value = cur.copy(
            phase = RtcCallPhase.NEGOTIATING,
            negotiation = neg,
            localVideoEnabled = cur.isVideoCall && hasPermission(Manifest.permission.CAMERA),
            localMicEnabled = hasPermission(Manifest.permission.RECORD_AUDIO),
            lastStatusNote = "Accepting P2P call via ${neg.overlayKind.label}…"
        )
        configureAudioMode(true)
        runCatching {
            val pc = buildPeerConnection(createDataChannel = false, attachVideo = cur.isVideoCall)
            val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, offer.payload)
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    flushPendingIce(pc)
                    pc.createAnswer(object : SimpleSdpObserver() {
                        override fun onCreateSuccess(sdp: SessionDescription?) {
                            if (sdp == null) return
                            pc.setLocalDescription(SimpleSdpObserver(), sdp)
                            _state.value = _state.value.copy(
                                localSdpExport = "ANSWER|${sdp.description}",
                                lastStatusNote = "Sent WebRTC answer — completing direct P2P handshake…"
                            )
                            emitSignal(
                                callId = offer.callId,
                                kind = RtcSignalKind.SDP_ANSWER,
                                toPeerId = offer.fromPeerId,
                                targetIp = _state.value.remoteIpHint,
                                isVideo = offer.isVideo,
                                payload = sdp.description
                            )
                        }

                        override fun onCreateFailure(error: String?) {
                            _state.value = _state.value.copy(
                                phase = RtcCallPhase.FAILED_FALLBACK,
                                lastStatusNote = "Answer failed (${error ?: "unknown"}) — fallback to classical mesh."
                            )
                        }
                    }, MediaConstraints())
                }

                override fun onSetFailure(error: String?) {
                    _state.value = _state.value.copy(
                        phase = RtcCallPhase.FAILED_FALLBACK,
                        lastStatusNote = "Remote offer rejected (${error ?: "bad SDP"})."
                    )
                }
            }, remoteDesc)
        }.onFailure { err ->
            _state.value = _state.value.copy(
                phase = RtcCallPhase.FAILED_FALLBACK,
                lastStatusNote = "WebRTC accept error: ${err.message ?: "unknown"}"
            )
        }
    }

    /** Manual copy/paste fallback when UDP broadcast is blocked on a strict AP or WireGuard tunnel. */
    fun importManualSdp(rawText: String) {
        val trimmed = rawText.trim()
        val isOffer = trimmed.startsWith("OFFER|", ignoreCase = true)
        val isAnswer = trimmed.startsWith("ANSWER|", ignoreCase = true)
        val sdpBody = if (isOffer || isAnswer) trimmed.substringAfter('|').trim() else trimmed
        if (!sdpBody.contains("v=0")) {
            _state.value = _state.value.copy(lastStatusNote = "Paste a valid OFFER|v=0… or ANSWER|v=0… SDP block.")
            return
        }
        val cur = _state.value
        val synth = RtcSignalEnvelope(
            seqId = UUID.randomUUID().toString().take(8),
            callId = cur.callId.ifBlank { UUID.randomUUID().toString().take(8) },
            kind = if (isAnswer && cur.phase == RtcCallPhase.OUTGOING_RINGING) RtcSignalKind.SDP_ANSWER else RtcSignalKind.SDP_OFFER,
            fromPeerId = cur.remotePeerId.ifBlank { "manual_peer" },
            fromLabel = cur.remoteLabel.ifBlank { "Direct SDP Peer" },
            toPeerId = localPeerId,
            transportMode = cur.transportMode,
            isVideo = true,
            payload = sdpBody
        )
        handleIncomingEnvelope(synth, senderIp = cur.remoteIpHint)
    }

    fun handleIncomingRawDatagram(rawJson: String, senderIp: String): Boolean {
        val chunk = MeshRtcSignalCodec.decodeChunk(rawJson) ?: return false
        if (chunk.fromPeerId == localPeerId) return true
        if (chunk.toPeerId.isNotBlank() && chunk.toPeerId != localPeerId) return true
        val assembled = assembler.ingest(chunk) ?: return true
        mainHandler.post { handleIncomingEnvelope(assembled, senderIp) }
        return true
    }

    private fun handleIncomingEnvelope(env: RtcSignalEnvelope, senderIp: String) {
        val cur = _state.value
        _state.value = cur.copy(signalsReceived = cur.signalsReceived + 1)
        when (env.kind) {
            RtcSignalKind.CALL_INVITE -> {
                if (cur.phase == RtcCallPhase.IDLE || cur.phase == RtcCallPhase.ENDED) {
                    val neg = QuantumTransportRouter.negotiate(
                        requestedMode = env.transportMode,
                        localPeerId = localPeerId,
                        remotePeerId = env.fromPeerId,
                        remoteIpHint = senderIp,
                        qkdProvider = qkdProvider
                    )
                    _state.value = _state.value.copy(
                        phase = RtcCallPhase.INCOMING_RINGING,
                        callId = env.callId,
                        remotePeerId = env.fromPeerId,
                        remoteLabel = env.fromLabel,
                        remoteIpHint = senderIp,
                        isVideoCall = env.isVideo,
                        transportMode = env.transportMode,
                        negotiation = neg,
                        lastStatusNote = "Incoming ${if (env.isVideo) "video" else "audio"} call from ${env.fromLabel} ($senderIp)"
                    )
                }
            }
            RtcSignalKind.SDP_OFFER -> {
                pendingIncomingOffer = env
                val neg = QuantumTransportRouter.negotiate(
                    requestedMode = env.transportMode,
                    localPeerId = localPeerId,
                    remotePeerId = env.fromPeerId,
                    remoteIpHint = senderIp,
                    qkdProvider = qkdProvider
                )
                _state.value = _state.value.copy(
                    phase = RtcCallPhase.INCOMING_RINGING,
                    callId = env.callId,
                    remotePeerId = env.fromPeerId,
                    remoteLabel = env.fromLabel,
                    remoteIpHint = senderIp.ifBlank { _state.value.remoteIpHint },
                    isVideoCall = env.isVideo,
                    negotiation = neg,
                    lastStatusNote = "Offer received from ${env.fromLabel} — tap Answer to connect P2P."
                )
            }
            RtcSignalKind.SDP_ANSWER -> {
                val pc = peerConnection ?: return
                if (env.callId != _state.value.callId && _state.value.callId.isNotBlank()) return
                val ans = SessionDescription(SessionDescription.Type.ANSWER, env.payload)
                pc.setRemoteDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        flushPendingIce(pc)
                        _state.value = _state.value.copy(
                            phase = RtcCallPhase.NEGOTIATING,
                            remoteIpHint = senderIp.ifBlank { _state.value.remoteIpHint },
                            lastStatusNote = "Remote answer applied — establishing direct ICE media path…"
                        )
                    }
                }, ans)
            }
            RtcSignalKind.ICE_CANDIDATE -> {
                if (env.callId != _state.value.callId && _state.value.callId.isNotBlank()) return
                val triple = MeshRtcSignalCodec.decodeIceCandidate(env.payload) ?: return
                val ice = IceCandidate(triple.first, triple.second, triple.third)
                val pc = peerConnection
                if (pc != null && pc.remoteDescription != null) {
                    runCatching { pc.addIceCandidate(ice) }
                } else {
                    pendingIceCandidates += ice
                }
            }
            RtcSignalKind.CALL_REJECT, RtcSignalKind.CALL_HANGUP -> {
                if (env.callId == _state.value.callId || _state.value.callId.isBlank()) {
                    hangUp("Call ended by ${env.fromLabel}.", notifyPeer = false)
                }
            }
            RtcSignalKind.DATA_PING, RtcSignalKind.QKD_NEGOTIATE -> {
                _state.value = _state.value.copy(
                    lastStatusNote = "Control signal ${env.kind.name} from ${env.fromLabel} (Q-layer fallback: classical DTLS-SRTP)."
                )
            }
            RtcSignalKind.CALL_ACCEPT -> Unit
        }
    }

    fun sendDataChannelMessage(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val dc = dataChannel
        val label = localLabelProvider()
        if (dc != null && dc.state() == DataChannel.State.OPEN) {
            val bytes = clean.toByteArray(Charsets.UTF_8)
            val sent = runCatching { dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false)) }.getOrDefault(false)
            if (sent) {
                val cur = _state.value
                val msg = RtcDataMessage(fromLocal = true, senderLabel = label, body = clean)
                _state.value = cur.copy(
                    dataMessages = (cur.dataMessages + msg).takeLast(60),
                    dataPacketsSent = cur.dataPacketsSent + 1,
                    lastStatusNote = "Sent via encrypted WebRTC DataChannel."
                )
                return
            }
        }
        // Honest fallback over UDP :47801 classical mesh
        emitSignal(
            callId = _state.value.callId.ifBlank { "fallback" },
            kind = RtcSignalKind.DATA_PING,
            toPeerId = _state.value.remotePeerId,
            targetIp = _state.value.remoteIpHint,
            isVideo = _state.value.isVideoCall,
            payload = clean.take(240)
        )
        val cur = _state.value
        val msg = RtcDataMessage(fromLocal = true, senderLabel = "$label (mesh)", body = clean)
        _state.value = cur.copy(
            dataMessages = (cur.dataMessages + msg).takeLast(60),
            lastStatusNote = "DataChannel not open — queued via classical UDP :47801 fallback."
        )
    }

    fun toggleMic() {
        val next = !_state.value.localMicEnabled
        audioTrack?.setEnabled(next)
        _state.value = _state.value.copy(localMicEnabled = next)
    }

    fun toggleVideo() {
        val next = !_state.value.localVideoEnabled
        localTrack?.setEnabled(next)
        _state.value = _state.value.copy(localVideoEnabled = next)
    }

    fun flipCamera() {
        val cap = videoCapturer ?: return
        cap.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) {
                _state.value = _state.value.copy(useFrontCamera = isFront)
            }

            override fun onCameraSwitchError(errorDescription: String?) {
                _state.value = _state.value.copy(lastStatusNote = "Camera flip failed: ${errorDescription ?: "unavailable"}")
            }
        })
    }

    fun toggleSpeakerphone() {
        val next = !_state.value.speakerphoneEnabled
        configureAudioMode(next)
        _state.value = _state.value.copy(speakerphoneEnabled = next)
    }

    fun rejectIncomingCall() {
        val cur = _state.value
        if (cur.callId.isNotBlank()) {
            emitSignal(
                callId = cur.callId,
                kind = RtcSignalKind.CALL_REJECT,
                toPeerId = cur.remotePeerId,
                targetIp = cur.remoteIpHint,
                isVideo = cur.isVideoCall
            )
        }
        pendingIncomingOffer = null
        cleanupPeerConnectionOnly()
        _state.value = cur.copy(
            phase = RtcCallPhase.IDLE,
            callId = "",
            lastStatusNote = "Incoming call declined."
        )
    }

    fun hangUp(note: String = "Call ended.", notifyPeer: Boolean = true) {
        val cur = _state.value
        if (notifyPeer && cur.callId.isNotBlank()) {
            emitSignal(
                callId = cur.callId,
                kind = RtcSignalKind.CALL_HANGUP,
                toPeerId = cur.remotePeerId,
                targetIp = cur.remoteIpHint,
                isVideo = cur.isVideoCall
            )
        }
        pendingIncomingOffer = null
        cleanupPeerConnectionOnly()
        configureAudioMode(false)
        _state.value = cur.copy(
            phase = RtcCallPhase.ENDED,
            iceConnectionState = "CLOSED",
            dataChannelState = "CLOSED",
            localSdpExport = "",
            lastStatusNote = note
        )
    }

    fun resetToIdle() {
        if (_state.value.phase == RtcCallPhase.ENDED || _state.value.phase == RtcCallPhase.FAILED_FALLBACK) {
            _state.value = _state.value.copy(phase = RtcCallPhase.IDLE, callId = "")
        }
    }

    private fun buildPeerConnection(createDataChannel: Boolean, attachVideo: Boolean): PeerConnection {
        val pcf = ensureFactory()
        val iceServers = mutableListOf<PeerConnection.IceServer>()
        val customUri = _state.value.selfHostedStunUri
        if (customUri.isNotBlank()) {
            iceServers += PeerConnection.IceServer.builder(customUri).createIceServer()
        }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = pcf.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                val label = newState?.name ?: "UNKNOWN"
                mainHandler.post {
                    val phase = when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> RtcCallPhase.CONNECTED
                        PeerConnection.IceConnectionState.FAILED -> RtcCallPhase.FAILED_FALLBACK
                        PeerConnection.IceConnectionState.CLOSED -> RtcCallPhase.ENDED
                        else -> _state.value.phase
                    }
                    val note = when (newState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED ->
                            "P2P media connected (${_state.value.negotiation.effectiveTransport})."
                        PeerConnection.IceConnectionState.FAILED ->
                            "ICE direct path failed — try WireGuard/Yggdrasil IP, self-hosted STUN, or classical mesh relay."
                        else -> _state.value.lastStatusNote
                    }
                    _state.value = _state.value.copy(
                        phase = phase,
                        iceConnectionState = label,
                        lastStatusNote = note
                    )
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                val cur = _state.value
                emitSignal(
                    callId = cur.callId,
                    kind = RtcSignalKind.ICE_CANDIDATE,
                    toPeerId = cur.remotePeerId,
                    targetIp = cur.remoteIpHint,
                    isVideo = cur.isVideoCall,
                    payload = MeshRtcSignalCodec.encodeIceCandidate(
                        candidate.sdpMid,
                        candidate.sdpMLineIndex,
                        candidate.sdp
                    )
                )
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit

            override fun onAddStream(stream: MediaStream?) {
                val vt = stream?.videoTracks?.firstOrNull()
                if (vt != null) _remoteVideoTrack.value = vt
            }

            override fun onRemoveStream(stream: MediaStream?) = Unit

            override fun onDataChannel(dc: DataChannel?) {
                if (dc != null) bindDataChannel(dc)
            }

            override fun onRenegotiationNeeded() = Unit

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) _remoteVideoTrack.value = track
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) _remoteVideoTrack.value = track
            }
        }) ?: error("PeerConnectionFactory returned null PeerConnection")

        peerConnection = pc

        // Audio track (graceful if RECORD_AUDIO not granted)
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) {
            val aSrc = pcf.createAudioSource(MediaConstraints())
            val aTrack = pcf.createAudioTrack("nexus-audio", aSrc)
            aTrack.setEnabled(_state.value.localMicEnabled)
            pc.addTrack(aTrack, listOf("nexus-stream"))
            audioSource = aSrc
            audioTrack = aTrack
        }

        // Video track (graceful if CAMERA not granted or missing hardware)
        if (attachVideo && hasPermission(Manifest.permission.CAMERA)) {
            val capturer = createCameraCapturer(preferFront = _state.value.useFrontCamera)
            if (capturer != null) {
                val egl = ensureEgl()
                val helper = SurfaceTextureHelper.create("NexusCamThread", egl.eglBaseContext)
                val vSrc = pcf.createVideoSource(capturer.isScreencast)
                capturer.initialize(helper, context.applicationContext, vSrc.capturerObserver)
                runCatching { capturer.startCapture(640, 480, 24) }
                val vTrack = pcf.createVideoTrack("nexus-video", vSrc)
                vTrack.setEnabled(_state.value.localVideoEnabled)
                pc.addTrack(vTrack, listOf("nexus-stream"))
                videoCapturer = capturer
                surfaceTextureHelper = helper
                videoSource = vSrc
                localTrack = vTrack
                _localVideoTrack.value = vTrack
            }
        }

        if (createDataChannel) {
            val init = DataChannel.Init().apply { ordered = true }
            pc.createDataChannel("nexus-mesh-data", init)?.let(::bindDataChannel)
        }

        return pc
    }

    private fun bindDataChannel(dc: DataChannel) {
        dataChannel = dc
        _state.value = _state.value.copy(dataChannelState = dc.state().name)
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                mainHandler.post {
                    _state.value = _state.value.copy(dataChannelState = dc.state().name)
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer?) {
                val buf = buffer?.data ?: return
                val bytes = ByteArray(buf.remaining())
                buf.get(bytes)
                val text = String(bytes, Charsets.UTF_8)
                mainHandler.post {
                    val cur = _state.value
                    val msg = RtcDataMessage(
                        fromLocal = false,
                        senderLabel = cur.remoteLabel.ifBlank { "Peer" },
                        body = text
                    )
                    _state.value = cur.copy(
                        dataMessages = (cur.dataMessages + msg).takeLast(60),
                        dataPacketsReceived = cur.dataPacketsReceived + 1
                    )
                }
            }
        })
    }

    private fun flushPendingIce(pc: PeerConnection) {
        if (pendingIceCandidates.isEmpty()) return
        val copy = pendingIceCandidates.toList()
        pendingIceCandidates.clear()
        copy.forEach { runCatching { pc.addIceCandidate(it) } }
    }

    private fun createCameraCapturer(preferFront: Boolean): CameraVideoCapturer? {
        if (!Camera2Enumerator.isSupported(context)) return null
        val enumerator = Camera2Enumerator(context)
        val devices = enumerator.deviceNames
        val target = devices.firstOrNull {
            if (preferFront) enumerator.isFrontFacing(it) else enumerator.isBackFacing(it)
        } ?: devices.firstOrNull() ?: return null
        return enumerator.createCapturer(target, null)
    }

    private fun emitSignal(
        callId: String,
        kind: RtcSignalKind,
        toPeerId: String,
        targetIp: String,
        isVideo: Boolean,
        payload: String = ""
    ) {
        val packets = MeshRtcSignalCodec.encodeChunked(
            callId = callId,
            kind = kind,
            fromPeerId = localPeerId,
            fromLabel = localLabelProvider(),
            toPeerId = toPeerId,
            transportMode = _state.value.transportMode,
            isVideo = isVideo,
            payload = payload
        )
        _state.value = _state.value.copy(signalsSent = _state.value.signalsSent + packets.size)
        thread(start = true, isDaemon = true, name = "NexusRtcSigTx") {
            for (pkt in packets) {
                onSendSignalDatagram(pkt, targetIp)
                if (packets.size > 1) runCatching { Thread.sleep(14L) }
            }
        }
    }

    private fun configureAudioMode(inCallSpeaker: Boolean) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            if (inCallSpeaker) {
                am.mode = AudioManager.MODE_IN_COMMUNICATION
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val speaker = am.availableCommunicationDevices.firstOrNull {
                        it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (speaker != null) am.setCommunicationDevice(speaker)
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = false
                }
                am.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun cleanupPeerConnectionOnly() {
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localTrack?.dispose() }
        localTrack = null
        _localVideoTrack.value = null
        _remoteVideoTrack.value = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { audioTrack?.dispose() }
        audioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { dataChannel?.dispose() }
        dataChannel = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        pendingIceCandidates.clear()
        assembler.clear()
    }

    fun release() {
        cleanupPeerConnectionOnly()
        configureAudioMode(false)
        runCatching { factory?.dispose() }
        factory = null
        runCatching { eglBase?.release() }
        eglBase = null
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
