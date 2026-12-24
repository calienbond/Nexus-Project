package com.example.engine

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface

/**
 * Honest speculation grading for mesh transport layers.
 * Clearly separates live classical networking from future/research quantum interfaces.
 */
enum class SpeculationGrade(val badge: String, val explanation: String) {
    GRADE_A_LIVE_CLASSICAL(
        badge = "GRADE A · LIVE",
        explanation = "Active classical P2P transport (WebRTC DTLS-SRTP over UDP :47801, LAN, or self-hosted WireGuard/Yggdrasil)."
    ),
    GRADE_B_POST_QUANTUM_STUB(
        badge = "GRADE B · PQC STUB",
        explanation = "Interface placeholder for future hybrid post-quantum key exchange (e.g., X25519 + ML-KEM-768). Not active in hardware."
    ),
    GRADE_C_QUANTUM_SPECULATIVE(
        badge = "GRADE C · SPECULATIVE",
        explanation = "Research abstraction stub for future entanglement/QKD links (BB84/E91). Phones lack photonic quantum hardware today."
    )
}

enum class QuantumTransportMode(val label: String) {
    CLASSICAL_ONLY("Classical Mesh"),
    QUANTUM_PREFERRED_FALLBACK("Quantum → Fallback"),
    INSPECT_STUB("Inspect Q-Stub")
}

enum class MeshOverlayKind(val label: String) {
    LAN_LOCAL_47801("LAN / Hotspot :47801"),
    WIREGUARD_SELF_HOSTED("WireGuard Self-Hosted"),
    YGGDRASIL_SELF_HOSTED("Yggdrasil IPv6"),
    MANUAL_DIRECT_IP("Direct Mesh IP")
}

enum class QkdProtocol(val label: String, val grade: SpeculationGrade) {
    NONE("None (Classical DTLS-SRTP)", SpeculationGrade.GRADE_A_LIVE_CLASSICAL),
    HYBRID_PQC_MLKEM_STUB("Hybrid ML-KEM-768 (Stub)", SpeculationGrade.GRADE_B_POST_QUANTUM_STUB),
    BB84_STUB("BB84 QKD (Stub)", SpeculationGrade.GRADE_C_QUANTUM_SPECULATIVE),
    E91_ENTANGLEMENT_STUB("E91 Entanglement (Stub)", SpeculationGrade.GRADE_C_QUANTUM_SPECULATIVE)
}

/** Future-facing interface contract describing an entanglement pair slot. */
data class EntanglementSlot(
    val slotId: String,
    val localNodeId: String,
    val remoteNodeId: String,
    val bellPairState: String,
    val estimatedFidelity: Float,
    val coherenceWindowMs: Long,
    val isHardwareBacked: Boolean = false
)

sealed class QkdResult {
    data class Available(
        val keyBytes: ByteArray,
        val protocol: QkdProtocol,
        val slot: EntanglementSlot?
    ) : QkdResult() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Available) return false
            return keyBytes.contentEquals(other.keyBytes) &&
                protocol == other.protocol &&
                slot == other.slot
        }

        override fun hashCode(): Int {
            var result = keyBytes.contentHashCode()
            result = 31 * result + protocol.hashCode()
            result = 31 * result + (slot?.hashCode() ?: 0)
            return result
        }
    }

    data class Unavailable(
        val protocol: QkdProtocol,
        val grade: SpeculationGrade,
        val reason: String
    ) : QkdResult()
}

/**
 * Plug-in boundary for future quantum key distribution (QKD) or entanglement repeater hardware.
 * The default Android implementation is [NullHardwareQkdProvider], which honestly reports
 * hardware unavailability and triggers classical mesh fallback.
 */
interface QkdKeyProvider {
    val protocol: QkdProtocol
    val speculationGrade: SpeculationGrade
    fun isHardwareAvailable(): Boolean
    fun requestKeyMaterial(remotePeerId: String, bitLength: Int = 256): QkdResult
    fun requestEntanglementSlot(localPeerId: String, remotePeerId: String): EntanglementSlot?
}

/**
 * Honest default provider for consumer smartphones without photonic quantum hardware.
 * Never fabricates quantum keys or presents simulated values as physical entanglement.
 */
class NullHardwareQkdProvider(
    override val protocol: QkdProtocol = QkdProtocol.E91_ENTANGLEMENT_STUB
) : QkdKeyProvider {
    override val speculationGrade: SpeculationGrade = protocol.grade

    override fun isHardwareAvailable(): Boolean = false

    override fun requestKeyMaterial(remotePeerId: String, bitLength: Int): QkdResult =
        QkdResult.Unavailable(
            protocol = protocol,
            grade = speculationGrade,
            reason = "No local QKD/photonic modem attached on this device — falling back to classical DTLS-SRTP over mesh."
        )

    override fun requestEntanglementSlot(localPeerId: String, remotePeerId: String): EntanglementSlot? = null
}

data class OverlayEndpointInfo(
    val interfaceName: String,
    val address: String,
    val kind: MeshOverlayKind
)

data class TransportNegotiation(
    val requestedMode: QuantumTransportMode = QuantumTransportMode.QUANTUM_PREFERRED_FALLBACK,
    val effectiveTransport: String = "Classical WebRTC DTLS-SRTP",
    val speculationGrade: SpeculationGrade = SpeculationGrade.GRADE_A_LIVE_CLASSICAL,
    val stubGradeInspected: SpeculationGrade = SpeculationGrade.GRADE_C_QUANTUM_SPECULATIVE,
    val didFallbackToClassical: Boolean = false,
    val overlayKind: MeshOverlayKind = MeshOverlayKind.LAN_LOCAL_47801,
    val qkdProtocol: QkdProtocol = QkdProtocol.E91_ENTANGLEMENT_STUB,
    val qkdStatusNote: String = "Classical mesh active (no QKD hardware attached).",
    val fallbackReason: String = "",
    val activeSlot: EntanglementSlot? = null
)

/**
 * Deterministic transport abstraction router.
 * Attempts any injected [QkdKeyProvider] when requested and always falls back safely
 * to classical WebRTC DTLS-SRTP over UDP :47801 / WireGuard / Yggdrasil.
 */
object QuantumTransportRouter {

    fun classifyAddress(address: String, interfaceName: String = ""): MeshOverlayKind {
        val cleanIp = address.trim().lowercase()
        val cleanIf = interfaceName.trim().lowercase()
        return when {
            cleanIf.startsWith("ygg") ||
                cleanIp.startsWith("fd77:") ||
                cleanIp.matches(Regex("^0?2[0-9a-f]{2}:.*")) -> MeshOverlayKind.YGGDRASIL_SELF_HOSTED
            cleanIf.startsWith("wg") ||
                cleanIp.startsWith("10.77.") -> MeshOverlayKind.WIREGUARD_SELF_HOSTED
            cleanIp.startsWith("192.168.") ||
                cleanIp.startsWith("10.") ||
                cleanIp.startsWith("172.") ||
                cleanIp.startsWith("127.") -> MeshOverlayKind.LAN_LOCAL_47801
            else -> MeshOverlayKind.MANUAL_DIRECT_IP
        }
    }

    fun detectLocalMeshOverlays(): List<OverlayEndpointInfo> = runCatching {
        val found = mutableListOf<OverlayEndpointInfo>()
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
        for (nif in interfaces) {
            if (!nif.isUp || nif.isLoopback) continue
            val name = nif.name.orEmpty()
            for (addr in nif.inetAddresses) {
                if (addr.isLoopbackAddress || addr.isLinkLocalAddress) continue
                val host = addr.hostAddress?.substringBefore('%').orEmpty()
                if (host.isBlank()) continue
                val kind = when {
                    addr is Inet6Address && (
                        name.startsWith("ygg", true) ||
                            host.startsWith("fd77:", true) ||
                            host.lowercase().matches(Regex("^0?2[0-9a-f]{2}:.*"))
                        ) -> MeshOverlayKind.YGGDRASIL_SELF_HOSTED
                    name.startsWith("wg", true) || host.startsWith("10.77.") -> MeshOverlayKind.WIREGUARD_SELF_HOSTED
                    addr is Inet4Address && addr.isSiteLocalAddress -> MeshOverlayKind.LAN_LOCAL_47801
                    else -> continue
                }
                found += OverlayEndpointInfo(interfaceName = name, address = host, kind = kind)
            }
        }
        found.sortedBy {
            when (it.kind) {
                MeshOverlayKind.WIREGUARD_SELF_HOSTED -> 0
                MeshOverlayKind.YGGDRASIL_SELF_HOSTED -> 1
                MeshOverlayKind.LAN_LOCAL_47801 -> 2
                MeshOverlayKind.MANUAL_DIRECT_IP -> 3
            }
        }
    }.getOrDefault(emptyList())

    fun negotiate(
        requestedMode: QuantumTransportMode,
        localPeerId: String,
        remotePeerId: String,
        remoteIpHint: String = "",
        qkdProvider: QkdKeyProvider = NullHardwareQkdProvider()
    ): TransportNegotiation {
        val overlay = if (remoteIpHint.isNotBlank()) {
            classifyAddress(remoteIpHint)
        } else {
            detectLocalMeshOverlays().firstOrNull()?.kind ?: MeshOverlayKind.LAN_LOCAL_47801
        }
        val classicalDesc = "Classical WebRTC DTLS-SRTP (${overlay.label})"

        if (requestedMode == QuantumTransportMode.CLASSICAL_ONLY) {
            return TransportNegotiation(
                requestedMode = requestedMode,
                effectiveTransport = classicalDesc,
                speculationGrade = SpeculationGrade.GRADE_A_LIVE_CLASSICAL,
                stubGradeInspected = SpeculationGrade.GRADE_A_LIVE_CLASSICAL,
                didFallbackToClassical = false,
                overlayKind = overlay,
                qkdProtocol = QkdProtocol.NONE,
                qkdStatusNote = "Direct classical P2P encryption selected (zero paid relays)."
            )
        }

        val probe = qkdProvider.requestKeyMaterial(remotePeerId.ifBlank { "peer" })
        return when (probe) {
            is QkdResult.Available -> {
                val slot = probe.slot ?: qkdProvider.requestEntanglementSlot(localPeerId, remotePeerId)
                TransportNegotiation(
                    requestedMode = requestedMode,
                    effectiveTransport = "${probe.protocol.label} + WebRTC (${overlay.label})",
                    speculationGrade = probe.protocol.grade,
                    stubGradeInspected = probe.protocol.grade,
                    didFallbackToClassical = false,
                    overlayKind = overlay,
                    qkdProtocol = probe.protocol,
                    qkdStatusNote = "Injected QKD provider supplied ${probe.keyBytes.size * 8}-bit key material.",
                    activeSlot = slot
                )
            }
            is QkdResult.Unavailable -> {
                val modePrefix = if (requestedMode == QuantumTransportMode.INSPECT_STUB) {
                    "Stub inspection active — media uses $classicalDesc"
                } else {
                    classicalDesc
                }
                TransportNegotiation(
                    requestedMode = requestedMode,
                    effectiveTransport = modePrefix,
                    speculationGrade = SpeculationGrade.GRADE_A_LIVE_CLASSICAL,
                    stubGradeInspected = probe.grade,
                    didFallbackToClassical = true,
                    overlayKind = overlay,
                    qkdProtocol = probe.protocol,
                    qkdStatusNote = "${probe.protocol.label} unavailable (${probe.grade.badge}).",
                    fallbackReason = probe.reason
                )
            }
        }
    }
}
