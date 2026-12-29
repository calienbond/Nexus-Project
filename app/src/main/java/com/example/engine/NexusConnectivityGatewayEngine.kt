package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

enum class GatewayAdapterType(val label: String) {
    USB_CELLULAR_MODEM("USB Cellular Modem"),
    CELLULAR_4G_5G_ROUTER("4G/5G Router"),
    BLUETOOTH_PAN("Bluetooth Networking"),
    WIFI_CLIENT("Wi-Fi Client"),
    WIFI_AP("Wi-Fi AP"),
    ETHERNET("Ethernet"),
    USB_TETHERING("USB Tethering"),
    SATELLITE_FUTURE("Satellite / Alt Gateway")
}

enum class GatewayNodePlatform(val label: String) {
    ANDROID_PHONE("Android Phone"),
    RASPBERRY_PI("Raspberry Pi"),
    DEDICATED_ROUTER("Router / MiFi"),
    DEDICATED_PC("Dedicated PC")
}

enum class GatewaySecurityMode(val label: String) {
    WPA3_SAE("WPA3-SAE"),
    WPA2_AES_PSK("WPA2(AES)-PSK"),
    WPA2_WPA3_TRANSITION("WPA2/WPA3 Mixed"),
    OPEN_LOCAL_ONLY("Open (Local Only)")
}

enum class UpstreamDecisionLabel(val label: String) {
    EGRESS_READY("Approved · Real Internet Uplink"),
    LOCAL_MESH_ONLY("Local Mesh Only (No Validated WAN)"),
    STANDBY("Standby Interface"),
    AIRGAP_BLOCKED("Blocked · Air-Gap Active")
}

data class GatewayDecisionScore(
    val decision: UpstreamDecisionLabel,
    val confidenceScore: Int, // 0..100
    val allowInternetRedistribution: Boolean,
    val allowLocalNexusMesh: Boolean,
    val rationale: String
)

data class GatewayInterfaceStatus(
    val adapterType: GatewayAdapterType,
    val interfaceName: String,
    val connected: Boolean,
    val hasValidatedInternet: Boolean,
    val estimatedDownMbps: Double = 0.0,
    val estimatedUpMbps: Double = 0.0,
    val qualityScore: Int = 0, // 0..100
    val note: String = ""
)

enum class ParticipantTrustTier(val label: String) {
    PENDING_REVIEW("Pending"),
    LOCAL_MESH_ALLOWED("Local Only"),
    INTERNET_SHARED("Share Net"),
    REVOKED("Revoked")
}

data class LegacyWebBridgePolicy(
    val allowStandardWebBridge: Boolean = false,
    val requireOrbotForExternal: Boolean = true,
    val keepLocalMeshIndependent: Boolean = true
)

data class GatewayParticipant(
    val nodeId: String,
    val label: String,
    val ipAddress: String,
    val bytesTransferred: Long = 0L,
    val authorized: Boolean = false,
    val revoked: Boolean = false,
    val trustTier: ParticipantTrustTier = ParticipantTrustTier.PENDING_REVIEW,
    val joinedAtMs: Long = System.currentTimeMillis()
)

data class GatewaySharingLimits(
    val sharingEnabled: Boolean = false,
    val maxParticipants: Int = 32,
    val maxDownMbps: Double = 25.0,
    val maxUpMbps: Double = 10.0,
    val dataCapMb: Long = 0L // 0 = unmetered/no cap
)

data class GatewaySecurityPolicy(
    val securityMode: GatewaySecurityMode = GatewaySecurityMode.WPA2_AES_PSK,
    val clientIsolation: Boolean = true,
    val explicitSharingAuthorization: Boolean = true,
    // Security invariants enforced inside engine logic (never exposed/enabled automatically):
    val exposeAdminPublicly: Boolean = false,
    val allowPrivateDeviceAccess: Boolean = false
)

data class GatewayDongleHardwareProfile(
    val ssid: String = DongleLanSpec.BROADCAST_NETWORK_NAME,
    val ssidBroadcast: Boolean = true,
    val securityMode: GatewaySecurityMode = GatewaySecurityMode.WPA2_AES_PSK,
    val band: String = "2.4G",
    val networkMode: String = "802.11 b/g/n/ax",
    val channelBandwidth: String = "20MHz/40MHz",
    val countryCode: String = DongleLanSpec.REGION_CODE,
    val channel: String = DongleLanSpec.CHANNEL_MODE,
    val gatewayIp: String = DongleLanSpec.GATEWAY_IP,
    val subnetMask: String = DongleLanSpec.SUBNET_MASK,
    val dhcpEnabled: Boolean = true,
    val dhcpPoolStart: String = "192.168.1.200",
    val dhcpPoolEnd: String = "192.168.1.254",
    val dhcpLeaseHours: Int = DongleLanSpec.DHCP_LEASE_HOURS,
    val ipv4FilterRule: String = DongleLanSpec.IPV4_FILTER_RULE,
    val portMappingRule: String = DongleLanSpec.PORT_MAP_RULE,
    val fddLteBands: List<Int> = listOf(2, 4, 5, 7, 12, 13, 17, 25, 26, 66),
    val wcdmaBands: List<Int> = listOf(2, 4, 5)
)

data class NexusConnectivityGatewayState(
    val gatewayIdentity: String = "Nexus-Gateway-Freewifi",
    val platform: GatewayNodePlatform = GatewayNodePlatform.DEDICATED_ROUTER,
    val localApActive: Boolean = false,
    val localNetworkStatusLabel: String = "Dormant (local Nexus mesh independent)",
    val interfaces: List<GatewayInterfaceStatus> = emptyList(),
    val activeUpstream: GatewayInterfaceStatus? = null,
    val upstreamDecision: GatewayDecisionScore = GatewayDecisionScore(
        decision = UpstreamDecisionLabel.LOCAL_MESH_ONLY,
        confidenceScore = 0,
        allowInternetRedistribution = false,
        allowLocalNexusMesh = true,
        rationale = "No validated upstream interface detected yet — local Wi-Fi does NOT imply internet."
    ),
    val participants: List<GatewayParticipant> = emptyList(),
    val bytesTransferredTotal: Long = 0L,
    val sharingLimits: GatewaySharingLimits = GatewaySharingLimits(),
    val securityPolicy: GatewaySecurityPolicy = GatewaySecurityPolicy(),
    val legacyWebBridge: LegacyWebBridgePolicy = LegacyWebBridgePolicy(),
    val dongleProfile: GatewayDongleHardwareProfile = GatewayDongleHardwareProfile(),
    val startedAtMs: Long = 0L,
    val architecturePipeline: String = "Upstream → Gateway Manager → Routing/NAT → Local AP → Nexus Participants"
) {
    fun uptimeSeconds(nowMs: Long = System.currentTimeMillis()): Long {
        return if (startedAtMs <= 0L || nowMs <= startedAtMs) 0L else (nowMs - startedAtMs) / 1000L
    }

    val authorizedParticipantCount: Int
        get() = participants.count { it.authorized && !it.revoked }

    val hasValidatedInternetUpstream: Boolean
        get() = activeUpstream?.let { it.connected && it.hasValidatedInternet } == true
}

/**
 * Pure-Kotlin modular Nexus Connectivity Gateway engine.
 *
 * Guarantees:
 *  - Critical distinction: Local Wi-Fi AP / Dongle LAN NEVER implies internet access.
 *  - Continues local Nexus mesh communications whenever upstream internet vanishes.
 *  - Zero public admin exposure & zero automatic private device access enforced in code.
 *  - Explicit sharing authorization & revocable participant access.
 *  - Never hardcodes credentials/passphrases; user enters passphrase at runtime if needed.
 *  - Modular across Android Phone, Raspberry Pi, Router/MiFi, and Dedicated PC adapters.
 */
object NexusConnectivityGatewayEngine {

    const val ARCHITECTURE_FLOW =
        "Upstream → Gateway Manager → Routing/NAT → Local AP → Nexus Participants"

    /** Fast deterministic decision scorer (local, offline, zero API key) for upstream selection. */
    fun evaluateUpstreamDecision(
        iface: GatewayInterfaceStatus?,
        airGapped: Boolean,
        sharingEnabled: Boolean
    ): GatewayDecisionScore {
        if (airGapped) {
            return GatewayDecisionScore(
                decision = UpstreamDecisionLabel.AIRGAP_BLOCKED,
                confidenceScore = 100,
                allowInternetRedistribution = false,
                allowLocalNexusMesh = false,
                rationale = "Air-Gap active — upstream redistribution and outbound routes strictly muted."
            )
        }
        if (iface == null || !iface.connected) {
            return GatewayDecisionScore(
                decision = UpstreamDecisionLabel.LOCAL_MESH_ONLY,
                confidenceScore = 92,
                allowInternetRedistribution = false,
                allowLocalNexusMesh = true,
                rationale = "No active upstream interface — local Nexus mesh continues offline without internet."
            )
        }
        if (!iface.hasValidatedInternet) {
            return GatewayDecisionScore(
                decision = UpstreamDecisionLabel.LOCAL_MESH_ONLY,
                confidenceScore = 95,
                allowInternetRedistribution = false,
                allowLocalNexusMesh = true,
                rationale = "${iface.adapterType.label} is connected locally WITHOUT validated internet (Limited Service / No WAN). Local Wi-Fi ≠ internet."
            )
        }
        var score = 60
        score += (iface.qualityScore * 0.25).toInt()
        if (iface.estimatedDownMbps >= 10.0) score += 10
        if (iface.estimatedUpMbps >= 2.0) score += 5
        val clamped = score.coerceIn(0, 100)
        return GatewayDecisionScore(
            decision = if (sharingEnabled) UpstreamDecisionLabel.EGRESS_READY else UpstreamDecisionLabel.STANDBY,
            confidenceScore = clamped,
            allowInternetRedistribution = sharingEnabled,
            allowLocalNexusMesh = true,
            rationale = if (sharingEnabled) {
                "${iface.adapterType.label} validated internet (${iface.estimatedDownMbps.toInt()}/${iface.estimatedUpMbps.toInt()} Mbps, Q=${iface.qualityScore}) — authorized sharing allowed."
            } else {
                "${iface.adapterType.label} has real internet, but owner sharing is OFF (explicit consent required)."
            }
        )
    }

    /** Selects the best connected interface (prioritizing validated internet, then quality). */
    fun selectBestUpstream(
        interfaces: List<GatewayInterfaceStatus>,
        airGapped: Boolean,
        sharingEnabled: Boolean
    ): Pair<GatewayInterfaceStatus?, GatewayDecisionScore> {
        val best = interfaces
            .filter { it.connected }
            .sortedWith(
                compareByDescending<GatewayInterfaceStatus> { it.hasValidatedInternet }
                    .thenByDescending { it.qualityScore }
                    .thenByDescending { it.estimatedDownMbps }
            )
            .firstOrNull()
        return best to evaluateUpstreamDecision(best, airGapped, sharingEnabled)
    }

    fun updateSecurityPolicy(
        state: NexusConnectivityGatewayState,
        securityMode: GatewaySecurityMode = state.securityPolicy.securityMode,
        clientIsolation: Boolean = state.securityPolicy.clientIsolation,
        explicitSharingAuthorization: Boolean = state.securityPolicy.explicitSharingAuthorization
    ): NexusConnectivityGatewayState {
        // Hard invariants: admin panel is NEVER exposed publicly; private devices NEVER auto-accessible.
        val lockedPolicy = GatewaySecurityPolicy(
            securityMode = securityMode,
            clientIsolation = clientIsolation,
            explicitSharingAuthorization = explicitSharingAuthorization,
            exposeAdminPublicly = false,
            allowPrivateDeviceAccess = false
        )
        return state.copy(securityPolicy = lockedPolicy)
    }

    fun updateSharingLimits(
        state: NexusConnectivityGatewayState,
        limits: GatewaySharingLimits,
        airGapped: Boolean = false
    ): NexusConnectivityGatewayState {
        val safeLimits = limits.copy(
            maxParticipants = limits.maxParticipants.coerceIn(1, 64),
            maxDownMbps = limits.maxDownMbps.coerceIn(0.5, 10_000.0),
            maxUpMbps = limits.maxUpMbps.coerceIn(0.5, 10_000.0),
            dataCapMb = limits.dataCapMb.coerceAtLeast(0L),
            sharingEnabled = if (airGapped) false else limits.sharingEnabled
        )
        val (best, decision) = selectBestUpstream(state.interfaces, airGapped, safeLimits.sharingEnabled)
        return state.copy(
            sharingLimits = safeLimits,
            activeUpstream = best,
            upstreamDecision = decision
        )
    }

    fun authorizeParticipant(
        state: NexusConnectivityGatewayState,
        nodeId: String,
        label: String,
        ipAddress: String,
        nowMs: Long = System.currentTimeMillis()
    ): NexusConnectivityGatewayState {
        val cleanId = nodeId.trim().ifBlank { return state }
        val activeCount = state.participants.count { it.authorized && !it.revoked && it.nodeId != cleanId }
        if (activeCount >= state.sharingLimits.maxParticipants) return state
        val existing = state.participants.firstOrNull { it.nodeId == cleanId }
        val updated = GatewayParticipant(
            nodeId = cleanId,
            label = label.trim().ifBlank { "Nexus Peer" },
            ipAddress = ipAddress.trim(),
            bytesTransferred = existing?.bytesTransferred ?: 0L,
            authorized = true,
            revoked = false,
            trustTier = ParticipantTrustTier.INTERNET_SHARED,
            joinedAtMs = existing?.joinedAtMs ?: nowMs
        )
        val list = state.participants.filterNot { it.nodeId == cleanId } + updated
        return state.copy(participants = list)
    }

    fun setParticipantTrustTier(
        state: NexusConnectivityGatewayState,
        nodeId: String,
        tier: ParticipantTrustTier
    ): NexusConnectivityGatewayState {
        val next = state.participants.map { p ->
            if (p.nodeId != nodeId) p
            else p.copy(
                trustTier = tier,
                authorized = tier == ParticipantTrustTier.LOCAL_MESH_ALLOWED || tier == ParticipantTrustTier.INTERNET_SHARED,
                revoked = tier == ParticipantTrustTier.REVOKED
            )
        }
        return state.copy(participants = next)
    }

    fun revokeParticipant(
        state: NexusConnectivityGatewayState,
        nodeId: String
    ): NexusConnectivityGatewayState = setParticipantTrustTier(state, nodeId, ParticipantTrustTier.REVOKED)

    fun recordTransferBytes(
        state: NexusConnectivityGatewayState,
        nodeId: String,
        deltaBytes: Long
    ): NexusConnectivityGatewayState {
        if (deltaBytes <= 0L) return state
        val nextParticipants = state.participants.map { p ->
            if (p.nodeId == nodeId) p.copy(bytesTransferred = p.bytesTransferred + deltaBytes) else p
        }
        val nextTotal = state.bytesTransferredTotal + deltaBytes
        val capBytes = state.sharingLimits.dataCapMb * 1024L * 1024L
        val capHit = capBytes > 0L && nextTotal >= capBytes
        val nextLimits = if (capHit) state.sharingLimits.copy(sharingEnabled = false) else state.sharingLimits
        return state.copy(
            participants = nextParticipants,
            bytesTransferredTotal = nextTotal,
            sharingLimits = nextLimits
        )
    }

    fun isAdminExposureBlocked(policy: GatewaySecurityPolicy): Boolean = !policy.exposeAdminPublicly
    fun isPrivateDeviceAccessBlocked(policy: GatewaySecurityPolicy): Boolean = !policy.allowPrivateDeviceAccess

    fun applyInterfaceSnapshot(
        state: NexusConnectivityGatewayState,
        interfaces: List<GatewayInterfaceStatus>,
        dongleJoined: Boolean,
        donglePeers: List<DongleKnownPeer>,
        airGapped: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): NexusConnectivityGatewayState {
        val (best, decision) = selectBestUpstream(interfaces, airGapped, state.sharingLimits.sharingEnabled)
        val mergedParticipants = donglePeers.fold(state.participants) { acc, peer ->
            if (acc.any { it.nodeId == peer.peerId }) acc
            else acc + GatewayParticipant(
                nodeId = peer.peerId,
                label = peer.label,
                ipAddress = peer.ipAddress,
                authorized = !state.securityPolicy.explicitSharingAuthorization,
                revoked = false,
                joinedAtMs = peer.lastSeenMs.takeIf { it > 0L } ?: nowMs
            )
        }
        val apStatus = when {
            airGapped -> "Air-Gap muted"
            dongleJoined -> "${state.dongleProfile.ssid} (${state.dongleProfile.gatewayIp} · ${state.dongleProfile.securityMode.label})"
            else -> "Standby — local mesh paths active"
        }
        return state.copy(
            interfaces = interfaces,
            activeUpstream = best,
            upstreamDecision = decision,
            localApActive = dongleJoined && !airGapped,
            localNetworkStatusLabel = apStatus,
            participants = mergedParticipants,
            startedAtMs = if (state.startedAtMs == 0L && dongleJoined) nowMs else state.startedAtMs
        )
    }
}

/**
 * Real Android ConnectivityManager interface reader (zero mock telemetry).
 * Detects active Cellular, Wi-Fi, Ethernet, Bluetooth PAN, and USB tethering links honestly.
 */
object AndroidGatewayInterfaceReader {
    fun readInterfaces(
        context: Context,
        dongleJoined: Boolean
    ): List<GatewayInterfaceStatus> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return listOf(
                GatewayInterfaceStatus(
                    GatewayAdapterType.WIFI_CLIENT,
                    "unavailable",
                    connected = false,
                    hasValidatedInternet = false,
                    note = "ConnectivityManager unavailable"
                )
            )
        val out = mutableListOf<GatewayInterfaceStatus>()
        @Suppress("DEPRECATION")
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        for (net in networks) {
            val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull() ?: continue
            val lp = runCatching { cm.getLinkProperties(net) }.getOrNull()
            val ifName = lp?.interfaceName.orEmpty().ifBlank { "net" }
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val downMbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0) / 1000.0
            val upMbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0) / 1000.0
            val adapter = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> GatewayAdapterType.ETHERNET
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> GatewayAdapterType.CELLULAR_4G_5G_ROUTER
                caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> GatewayAdapterType.BLUETOOTH_PAN
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> GatewayAdapterType.USB_TETHERING
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                    if (dongleJoined) GatewayAdapterType.WIFI_AP else GatewayAdapterType.WIFI_CLIENT
                android.os.Build.VERSION.SDK_INT >= 35 &&
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE) -> GatewayAdapterType.SATELLITE_FUTURE
                else -> GatewayAdapterType.WIFI_CLIENT
            }
            val quality = when {
                validated && downMbps >= 25.0 -> 92
                validated && downMbps >= 5.0 -> 78
                validated -> 64
                else -> 38
            }
            out += GatewayInterfaceStatus(
                adapterType = adapter,
                interfaceName = ifName,
                connected = true,
                hasValidatedInternet = validated,
                estimatedDownMbps = downMbps,
                estimatedUpMbps = upMbps,
                qualityScore = quality,
                note = if (validated) "NET_CAPABILITY_VALIDATED" else "Local link only (no validated internet)"
            )
        }
        return out
    }
}
