package com.example.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Optional, intermittent-safe Android runtime controller for the Freeinternet dongle
 * LAN path (`192.168.1.0/24`, gateway `192.168.1.100`, DHCP `200-254`, UDP/TCP `:47470`).
 *
 * - Never assumes internet/WAN on this path (`NET_CAPABILITY_INTERNET` NOT required).
 * - Binds dongle sockets directly to the Wi-Fi [Network] so LAN traffic stays on the
 *   dongle even when Android reports Limited Service / No SIM.
 * - Handles sudden join/drop gracefully without crashing, blocking, or spamming errors.
 * - Never replaces or blocks existing mesh paths; merges discovered peers into the shared table.
 */
class FreeinternetDongleEngine(
    private val context: Context,
    private val nodeIdProvider: () -> String,
    private val nodeLabelProvider: () -> String,
    private val onPeerDiscovered: (DongleKnownPeer) -> Unit,
    private val onHeardReceived: (nodeId: String, text: String, senderIp: String) -> Unit,
    private val passphraseProvider: () -> String = { "" },
    private val onGibberLinkReceived: (frame: GibberLinkProtocol.Frame, senderIp: String) -> Unit = { _, _ -> }
) {
    private val cm: ConnectivityManager? =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val queueFile = File(context.filesDir, DongleLanSpec.QUEUE_FILE_NAME)
    private val peersFile = File(context.filesDir, DongleLanSpec.PEERS_FILE_NAME)

    private val _state = MutableStateFlow(FreeinternetDongleState())
    val state: StateFlow<FreeinternetDongleState> = _state.asStateFlow()

    @Volatile
    private var dongleNetwork: Network? = null
    @Volatile
    private var wasEverJoined: Boolean = false
    @Volatile
    private var callbackRegistered: Boolean = false
    @Volatile
    private var tcpServerRunning: Boolean = false
    private var tcpServerSocket: ServerSocket? = null
    private val scanning = AtomicBoolean(false)
    @Volatile
    private var consecutiveEmptyScans: Int = 0
    @Volatile
    private var nextAllowedScanMs: Long = 0L

    private val wifiCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            evaluateNetwork(network, reason = "Wi-Fi available")
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            evaluateNetwork(network, capsOverride = networkCapabilities, reason = "capabilities updated")
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            evaluateNetwork(network, lpOverride = linkProperties, reason = "link properties updated")
        }

        override fun onLost(network: Network) {
            if (dongleNetwork == network) {
                handleDongleLost("Dongle Wi-Fi dropped — rerouting to other paths & store-forward.")
            } else {
                refreshPresenceInternal()
            }
        }
    }

    init {
        val (loadedQueue, expired) = MeshStoreForwardQueue.loadFromFile(queueFile)
        val loadedPeers = MeshStoreForwardQueue.loadKnownPeers(peersFile)
        _state.value = _state.value.copy(
            queuedMessages = loadedQueue,
            queuedMessageCount = loadedQueue.size,
            droppedExpiredCount = expired,
            knownPeers = loadedPeers,
            peerCount = loadedPeers.size
        )
        registerNetworkCallbackSafe()
        refreshPresenceInternal()
    }

    private fun registerNetworkCallbackSafe() {
        if (callbackRegistered) return
        val mgr = cm ?: return
        runCatching {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            mgr.registerNetworkCallback(req, wifiCallback)
            callbackRegistered = true
        }
    }

    fun refreshPresence(powerMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED) {
        refreshPresenceInternal()
        if (_state.value.isJoined && System.currentTimeMillis() >= nextAllowedScanMs) {
            triggerScanIfJoined(powerMode = powerMode, force = false)
        }
    }

    private fun refreshPresenceInternal() {
        val mgr = cm ?: return
        @Suppress("DEPRECATION")
        val allWifi = runCatching { mgr.allNetworks.toList() }.getOrDefault(emptyList())
            .filter { net ->
                runCatching {
                    mgr.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                }.getOrDefault(false)
            }
        val matchedNet = allWifi.firstOrNull { net -> isNetworkDongleCandidate(mgr, net) }
        if (matchedNet != null) {
            evaluateNetwork(matchedNet, reason = "periodic refresh")
        } else if (dongleNetwork != null || _state.value.isJoined) {
            handleDongleLost("Dongle LAN absent — existing mesh paths stay active.")
        } else {
            val sepUplink = hasSeparateRealInternetUplink(mgr, null)
            _state.value = _state.value.copy(
                hasSeparateRealUplink = sepUplink,
                uplinkClassification = if (sepUplink) DongleUplinkClassification.REAL_UPLINK else DongleUplinkClassification.NONE
            )
        }
    }

    private fun isNetworkDongleCandidate(mgr: ConnectivityManager, net: Network): Boolean {
        val caps = runCatching { mgr.getNetworkCapabilities(net) }.getOrNull()
        val lp = runCatching { mgr.getLinkProperties(net) }.getOrNull()
        val ssid = extractSsidSafely(caps)
        val gw = extractGatewayIpv4(lp)
        val ips = extractIpv4s(lp)
        return DongleDetectionHelper.evaluateDetection(
            rawSsid = ssid,
            gatewayIp = gw,
            localIpv4s = ips,
            wifiValidatedInternet = false,
            hasSeparateRealUplink = false
        ).isJoined
    }

    private fun evaluateNetwork(
        network: Network,
        capsOverride: NetworkCapabilities? = null,
        lpOverride: LinkProperties? = null,
        reason: String
    ) {
        val mgr = cm ?: return
        val caps = capsOverride ?: runCatching { mgr.getNetworkCapabilities(network) }.getOrNull()
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) return
        val lp = lpOverride ?: runCatching { mgr.getLinkProperties(network) }.getOrNull()
        val rawSsid = extractSsidSafely(caps)
        val gatewayIp = extractGatewayIpv4(lp)
        val wifiIps = extractIpv4s(lp).ifEmpty { OfflineMeshEngine.detectLocalIpv4Addresses() }
        val wifiValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val separateUplink = hasSeparateRealInternetUplink(mgr, network)

        val det = DongleDetectionHelper.evaluateDetection(
            rawSsid = rawSsid,
            gatewayIp = gatewayIp,
            localIpv4s = wifiIps,
            wifiValidatedInternet = wifiValidated,
            hasSeparateRealUplink = separateUplink
        )

        if (det.isJoined) {
            val newlyJoined = dongleNetwork != network || !_state.value.isJoined
            dongleNetwork = network
            wasEverJoined = true
            _state.value = _state.value.copy(
                presence = DonglePresenceState.JOINED_LOCAL_ONLY,
                isJoined = true,
                detectedBySsid = det.detectedBySsid,
                detectedByGatewayOrSubnet = det.detectedByGatewayOrSubnet,
                reportedSsid = DongleDetectionHelper.normalizeSsid(rawSsid).ifBlank { DongleLanSpec.SSID },
                gatewayIp = det.matchedGatewayIp.ifBlank { DongleLanSpec.GATEWAY_IP },
                deviceLanIp = det.matchedLocalIp,
                inDhcpPool = DongleDetectionHelper.isIpv4InDongleDhcpPool(det.matchedLocalIp),
                hasValidatedInternetOnWifi = wifiValidated,
                hasSeparateRealUplink = separateUplink,
                uplinkClassification = det.uplinkClassification,
                lastTransitionNote = if (newlyJoined) {
                    "Joined optional Freeinternet LAN (${det.matchedLocalIp.ifBlank { "192.168.1.x" }} · $reason). Local-only unless a separate uplink is active."
                } else {
                    _state.value.lastTransitionNote
                }
            )
            startTcpListenerSafe()
            if (newlyJoined) {
                nextAllowedScanMs = 0L
                broadcastSubnetHello()
                triggerScanIfJoined(PowerPrivacyMode.BALANCED, force = true)
            }
        } else if (dongleNetwork == network) {
            handleDongleLost("Left Freeinternet LAN — rerouted to other mesh paths.")
        } else {
            _state.value = _state.value.copy(
                hasSeparateRealUplink = separateUplink,
                uplinkClassification = if (separateUplink) DongleUplinkClassification.REAL_UPLINK else DongleUplinkClassification.NONE
            )
        }
    }

    private fun handleDongleLost(note: String) {
        dongleNetwork = null
        stopTcpListener()
        val mgr = cm
        val sepUplink = if (mgr != null) hasSeparateRealInternetUplink(mgr, null) else false
        _state.value = _state.value.copy(
            presence = if (wasEverJoined) DonglePresenceState.LOST_RECOVERING else DonglePresenceState.DORMANT,
            isJoined = false,
            detectedBySsid = false,
            detectedByGatewayOrSubnet = false,
            deviceLanIp = "",
            inDhcpPool = false,
            hasValidatedInternetOnWifi = false,
            hasSeparateRealUplink = sepUplink,
            uplinkClassification = if (sepUplink) DongleUplinkClassification.REAL_UPLINK else DongleUplinkClassification.NONE,
            scanInProgress = false,
            lastTransitionNote = note
        )
    }

    private fun hasSeparateRealInternetUplink(mgr: ConnectivityManager, exclude: Network?): Boolean {
        @Suppress("DEPRECATION")
        return runCatching {
            mgr.allNetworks.any { net ->
                if (net == exclude) return@any false
                val caps = mgr.getNetworkCapabilities(net) ?: return@any false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
        }.getOrDefault(false)
    }

    private fun extractSsidSafely(caps: NetworkCapabilities?): String {
        val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val ti = caps?.transportInfo
            if (ti is WifiInfo) runCatching { ti.ssid }.getOrNull() else null
        } else null
        if (!fromCaps.isNullOrBlank() && !fromCaps.contains("unknown", ignoreCase = true)) {
            return fromCaps
        }
        return runCatching {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            wm?.connectionInfo?.ssid.orEmpty()
        }.getOrDefault("")
    }

    private fun extractGatewayIpv4(lp: LinkProperties?): String = runCatching {
        lp?.routes.orEmpty().firstOrNull { route ->
            route.isDefaultRoute && route.gateway is Inet4Address
        }?.gateway?.hostAddress.orEmpty()
    }.getOrDefault("")

    private fun extractIpv4s(lp: LinkProperties?): List<String> = runCatching {
        lp?.linkAddresses.orEmpty().mapNotNull { la ->
            val addr = la.address
            if (addr is Inet4Address && !addr.isLoopbackAddress) addr.hostAddress else null
        }
    }.getOrDefault(emptyList())

    private fun startTcpListenerSafe() {
        if (tcpServerRunning) return
        tcpServerRunning = true
        thread(start = true, isDaemon = true, name = "NexusDongleTcpRx") {
            try {
                val ss = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(DongleLanSpec.PORT))
                }
                tcpServerSocket = ss
                while (tcpServerRunning && _state.value.isJoined) {
                    val sock = try {
                        ss.accept()
                    } catch (_: Throwable) {
                        break
                    }
                    handleIncomingTcpClient(sock)
                }
            } catch (_: Throwable) {
                // Dormant / port unavailable — never spam errors or block other mesh paths.
            } finally {
                tcpServerRunning = false
                runCatching { tcpServerSocket?.close() }
                tcpServerSocket = null
            }
        }
    }

    private fun stopTcpListener() {
        tcpServerRunning = false
        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
    }

    private fun handleIncomingTcpClient(sock: Socket) {
        thread(start = true, isDaemon = true, name = "NexusDongleTcpClient") {
            sock.use { s ->
                runCatching {
                    s.soTimeout = 1_000
                    val senderIp = s.inetAddress?.hostAddress.orEmpty()
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val line = reader.readLine()?.trim().orEmpty()
                    val hs = DongleHandshakeProtocol.parseHandshake(line)
                    val anonSelf = MeshPrivacyGuard.rotateAnonNodeId(nodeIdProvider())
                    if (hs != null && hs.nodeId != nodeIdProvider() && hs.nodeId != anonSelf) {
                        recordDiscoveredPeer(hs.nodeId, hs.label, senderIp, 0L)
                        if (!hs.isAck) {
                            val ack = DongleHandshakeProtocol.formatAck(
                                anonSelf,
                                MeshPrivacyGuard.BROADCAST_NAME,
                                MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
                            ) + "\n"
                            s.getOutputStream().write(ack.toByteArray(Charsets.UTF_8))
                            s.getOutputStream().flush()
                        }
                        return@runCatching
                    }
                    val heard = NexusMicProtocol.parseHeardPacket(line)
                    if (heard != null && heard.first != nodeIdProvider() && heard.first != anonSelf) {
                        val decoded = when (
                            val unwrapped = MeshAutoCipherEngine.unwrapInbound(
                                heard.second,
                                passphraseProvider(),
                                explicitClass = MeshAutoCipherEngine.FrameClass.PRIVATE_PAYLOAD
                            )
                        ) {
                            is MeshAutoCipherEngine.UnwrapResult.Decrypted -> unwrapped.plaintext
                            is MeshAutoCipherEngine.UnwrapResult.OpenMetadata -> unwrapped.plaintext
                            is MeshAutoCipherEngine.UnwrapResult.Rejected -> return@runCatching
                        }
                        onHeardReceived(heard.first, decoded, senderIp)
                        return@runCatching
                    }
                    if (line.startsWith("${GibberLinkProtocol.MAGIC}|") || line.startsWith("${GibberLinkProtocol.COMPACT_MAGIC}|")) {
                        val gl = GibberLinkProtocol.decodeAnyFrame(line, passphraseProvider())
                        val selfSuffix = anonSelf.removePrefix("anon-").take(6)
                        if (gl != null && gl.anonNodeId != anonSelf && !gl.anonNodeId.endsWith(selfSuffix)) {
                            onGibberLinkReceived(gl, senderIp)
                        }
                    }
                }
            }
        }
    }

    /** Sends an anonymous capability-only subnet broadcast + .100 unicast hello over the dongle-bound socket. */
    fun broadcastSubnetHello() {
        val net = dongleNetwork ?: return
        val anonId = MeshPrivacyGuard.rotateAnonNodeId(nodeIdProvider())
        val hello = DongleHandshakeProtocol.formatHello(
            anonId,
            MeshPrivacyGuard.BROADCAST_NAME,
            MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
        )
        val bytes = hello.toByteArray(Charsets.UTF_8)
        thread(start = true, isDaemon = true, name = "NexusDongleHelloTx") {
            runCatching {
                DatagramSocket().use { sock ->
                    runCatching { net.bindSocket(sock) }
                    sock.broadcast = true
                    sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.SUBNET_BROADCAST_IP), DongleLanSpec.PORT))
                    sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.GATEWAY_IP), DongleLanSpec.PORT))
                }
            }
        }
    }

    /**
     * Broadcasts `NEXUS_HEARD|anonNodeId|payload` on the dongle subnet + known peers.
     * Private by default: encrypts with AES-256-GCM when a shared passphrase is set,
     * and blocks plaintext broadcast unless [allowPlaintextBroadcast] is explicitly true.
     */
    fun sendHeardOverDongle(
        nodeId: String,
        text: String,
        allowPlaintextBroadcast: Boolean = false
    ): Boolean {
        val net = dongleNetwork ?: return false
        if (!_state.value.isJoined) return false
        val wirePayload = when (
            val wrapped = MeshAutoCipherEngine.wrapOutbound(
                text,
                passphraseProvider(),
                explicitClass = MeshAutoCipherEngine.FrameClass.PRIVATE_PAYLOAD
            )
        ) {
            is MeshAutoCipherEngine.WrapResult.Encrypted -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.OpenMetadata -> wrapped.wirePayload
            is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed -> {
                if (!allowPlaintextBroadcast) return false
                text
            }
        }
        val anonId = MeshPrivacyGuard.rotateAnonNodeId(nodeId)
        val wire = NexusMicProtocol.formatHeardPacket(anonId, wirePayload)
        val bytes = wire.toByteArray(Charsets.UTF_8)
        return runCatching {
            DatagramSocket().use { sock ->
                runCatching { net.bindSocket(sock) }
                sock.broadcast = true
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.SUBNET_BROADCAST_IP), DongleLanSpec.PORT))
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.GATEWAY_IP), DongleLanSpec.PORT))
                _state.value.knownPeers.forEach { p ->
                    runCatching {
                        sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(p.ipAddress), DongleLanSpec.PORT))
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    /** Sends a privacy-checked GibberLink frame over the optional dongle-bound socket. */
    fun sendGibberLinkOverDongle(rawFrame: String): Boolean {
        val net = dongleNetwork ?: return false
        if (!_state.value.isJoined) return false
        if (!GibberLinkProtocol.isSafeForMeshBroadcast(rawFrame)) return false
        val bytes = rawFrame.toByteArray(Charsets.UTF_8)
        return runCatching {
            DatagramSocket().use { sock ->
                runCatching { net.bindSocket(sock) }
                sock.broadcast = true
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.SUBNET_BROADCAST_IP), DongleLanSpec.PORT))
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.GATEWAY_IP), DongleLanSpec.PORT))
                _state.value.knownPeers.forEach { p ->
                    runCatching {
                        sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(p.ipAddress), DongleLanSpec.PORT))
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    /** Sends a raw mesh JSON payload over the dongle subnet + known peers; returns true if transmitted. */
    fun sendRawMeshOverDongle(rawJson: String): Boolean {
        val net = dongleNetwork ?: return false
        if (!_state.value.isJoined) return false
        val bytes = rawJson.toByteArray(Charsets.UTF_8)
        return runCatching {
            DatagramSocket().use { sock ->
                runCatching { net.bindSocket(sock) }
                sock.broadcast = true
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.SUBNET_BROADCAST_IP), DongleLanSpec.PORT))
                sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(DongleLanSpec.GATEWAY_IP), DongleLanSpec.PORT))
                _state.value.knownPeers.forEach { p ->
                    runCatching {
                        sock.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(p.ipAddress), DongleLanSpec.PORT))
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Polite, concurrency-capped DHCP-range scan (`192.168.1.200-254` plus `.100` forward)
     * on TCP & UDP `:47470` using the Nexus handshake. Respects Battery & Privacy Mode backoff.
     */
    fun triggerScanIfJoined(powerMode: PowerPrivacyMode = PowerPrivacyMode.BALANCED, force: Boolean = false) {
        val cur = _state.value
        val net = dongleNetwork ?: return
        if (!cur.isJoined) return
        val now = System.currentTimeMillis()
        if (!force && now < nextAllowedScanMs) return
        if (!scanning.compareAndSet(false, true)) return

        _state.value = cur.copy(scanInProgress = true)
        val targets = DongleDetectionHelper.buildProbeTargets(
            localIp = cur.deviceLanIp,
            knownPeerIps = cur.knownPeers.map { it.ipAddress }
        )
        val anonSelf = MeshPrivacyGuard.rotateAnonNodeId(nodeIdProvider())
        val helloFrame = DongleHandshakeProtocol.formatHello(
            anonSelf,
            MeshPrivacyGuard.BROADCAST_NAME,
            MeshPrivacyGuard.CapabilityMetadata().toCompactTag()
        )
        val helloBytes = helloFrame.toByteArray(Charsets.UTF_8)
        val helloLine = (helloFrame + "\n").toByteArray(Charsets.UTF_8)
        val foundCount = AtomicInteger(0)

        thread(start = true, isDaemon = true, name = "NexusDongleScan") {
            val pool = Executors.newFixedThreadPool(DongleLanSpec.MAX_CONCURRENT_PROBES)
            try {
                // Quick subnet UDP broadcast before probing individual DHCP leases
                runCatching {
                    DatagramSocket().use { sock ->
                        runCatching { net.bindSocket(sock) }
                        sock.broadcast = true
                        sock.send(DatagramPacket(helloBytes, helloBytes.size, InetAddress.getByName(DongleLanSpec.SUBNET_BROADCAST_IP), DongleLanSpec.PORT))
                    }
                }
                targets.forEach { ip ->
                    pool.execute {
                        if (!_state.value.isJoined || dongleNetwork != net) return@execute
                        if (probeHost(net, ip, helloBytes, helloLine)) {
                            foundCount.incrementAndGet()
                        }
                    }
                }
                pool.shutdown()
                pool.awaitTermination(12, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
                val found = foundCount.get()
                consecutiveEmptyScans = if (found > 0) 0 else (consecutiveEmptyScans + 1).coerceAtMost(5)
                val backoff = DongleDetectionHelper.computeScanBackoffMs(found, consecutiveEmptyScans, powerMode)
                val doneAt = System.currentTimeMillis()
                nextAllowedScanMs = doneAt + backoff
                _state.value = _state.value.copy(
                    scanInProgress = false,
                    lastScanCompletedMs = doneAt,
                    nextScanBackoffMs = backoff,
                    lastTransitionNote = if (found > 0) {
                        "Dongle scan found $found peer(s) on ${DongleLanSpec.SUBNET_CIDR}."
                    } else {
                        "Dongle scan quiet (backoff ${backoff / 1000}s)."
                    }
                )
                scanning.set(false)
            }
        }
    }

    private fun probeHost(net: Network, ip: String, helloUdp: ByteArray, helloTcpLine: ByteArray): Boolean {
        val t0 = System.currentTimeMillis()
        // 1) TCP :47470 handshake probe (works through .100 forward and direct peers)
        val tcpOk = runCatching {
            Socket().use { sock ->
                runCatching { net.bindSocket(sock) }
                sock.connect(InetSocketAddress(ip, DongleLanSpec.PORT), 300)
                sock.soTimeout = 350
                sock.getOutputStream().write(helloTcpLine)
                sock.getOutputStream().flush()
                val line = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8)).readLine().orEmpty()
                val hs = DongleHandshakeProtocol.parseHandshake(line)
                if (hs != null && hs.nodeId != nodeIdProvider()) {
                    recordDiscoveredPeer(hs.nodeId, hs.label, ip, System.currentTimeMillis() - t0)
                    true
                } else false
            }
        }.getOrDefault(false)
        if (tcpOk) return true

        // 2) Ephemeral UDP :47470 handshake probe
        return runCatching {
            DatagramSocket().use { sock ->
                runCatching { net.bindSocket(sock) }
                sock.soTimeout = 250
                val dest = InetAddress.getByName(ip)
                sock.send(DatagramPacket(helloUdp, helloUdp.size, dest, DongleLanSpec.PORT))
                val buf = ByteArray(256)
                val dp = DatagramPacket(buf, buf.size)
                sock.receive(dp)
                val raw = String(dp.data, 0, dp.length, Charsets.UTF_8)
                val hs = DongleHandshakeProtocol.parseHandshake(raw)
                if (hs != null && hs.nodeId != nodeIdProvider()) {
                    recordDiscoveredPeer(hs.nodeId, hs.label, dp.address?.hostAddress ?: ip, System.currentTimeMillis() - t0)
                    true
                } else false
            }
        }.getOrDefault(false)
    }

    @Synchronized
    fun recordDiscoveredPeer(peerId: String, label: String, ipAddress: String, rttMs: Long) {
        if (peerId.isBlank() || peerId == nodeIdProvider()) return
        val now = System.currentTimeMillis()
        val peer = DongleKnownPeer(
            peerId = peerId,
            label = label.ifBlank { peerId },
            ipAddress = ipAddress.ifBlank { DongleLanSpec.GATEWAY_IP },
            transportTag = DongleLanSpec.TRANSPORT_LABEL,
            lastSeenMs = now,
            lastRttMs = rttMs.coerceAtLeast(0L)
        )
        val cur = _state.value
        val next = (listOf(peer) + cur.knownPeers.filterNot { it.peerId == peerId })
            .take(DongleLanSpec.MAX_CLIENTS)
        MeshStoreForwardQueue.saveKnownPeers(peersFile, next)
        _state.value = cur.copy(
            knownPeers = next,
            peerCount = next.size,
            lastDiscoveryMs = now
        )
        onPeerDiscovered(peer)
    }

    @Synchronized
    fun enqueueForLaterDelivery(
        kind: String,
        payload: String,
        nodeId: String = nodeIdProvider(),
        id: String = UUID.randomUUID().toString().take(12)
    ): Boolean {
        val now = System.currentTimeMillis()
        val msg = DongleQueuedMessage(
            id = id,
            kind = kind,
            payload = payload,
            nodeId = nodeId,
            createdAtMs = now,
            expiresAtMs = now + DongleLanSpec.DEFAULT_SFW_TTL_MS
        )
        val cur = _state.value
        val (valid, expiredCount) = MeshStoreForwardQueue.pruneExpired(cur.queuedMessages, now)
        val (next, added) = MeshStoreForwardQueue.enqueue(valid, msg, now)
        MeshStoreForwardQueue.saveToFile(queueFile, next)
        _state.value = cur.copy(
            queuedMessages = next,
            queuedMessageCount = next.size,
            droppedExpiredCount = cur.droppedExpiredCount + expiredCount
        )
        return added
    }

    /**
     * Flushes queued store-and-forward messages whenever ANY path is available
     * (dongle LAN, existing LAN/Hotspot mesh, or real uplink fallback).
     */
    fun flushQueue(otherPathSender: (DongleQueuedMessage) -> Boolean) {
        val cur = _state.value
        if (cur.queuedMessages.isEmpty()) return
        val canUseDongle = cur.isJoined
        val now = System.currentTimeMillis()
        val (valid, expiredCount) = MeshStoreForwardQueue.pruneExpired(cur.queuedMessages, now)
        if (valid.isEmpty()) {
            MeshStoreForwardQueue.saveToFile(queueFile, emptyList())
            _state.value = cur.copy(
                queuedMessages = emptyList(),
                queuedMessageCount = 0,
                droppedExpiredCount = cur.droppedExpiredCount + expiredCount
            )
            return
        }
        thread(start = true, isDaemon = true, name = "NexusDongleQueueFlush") {
            val remaining = mutableListOf<DongleQueuedMessage>()
            var delivered = 0
            valid.forEach { msg ->
                val sent = when {
                    canUseDongle && msg.kind == "HEARD" -> sendHeardOverDongle(msg.nodeId, msg.payload)
                    canUseDongle && msg.kind == "MESH" -> sendRawMeshOverDongle(msg.payload)
                    else -> false
                } || otherPathSender(msg)
                if (sent) {
                    delivered++
                } else {
                    remaining += msg.copy(attempts = msg.attempts + 1)
                }
            }
            synchronized(this@FreeinternetDongleEngine) {
                MeshStoreForwardQueue.saveToFile(queueFile, remaining)
                val latest = _state.value
                _state.value = latest.copy(
                    queuedMessages = remaining,
                    queuedMessageCount = remaining.size,
                    deliveredFromQueueCount = latest.deliveredFromQueueCount + delivered,
                    droppedExpiredCount = latest.droppedExpiredCount + expiredCount,
                    lastTransitionNote = if (delivered > 0) {
                        "Delivered $delivered queued message(s) (${remaining.size} left)."
                    } else {
                        latest.lastTransitionNote
                    }
                )
            }
        }
    }

    fun release() {
        stopTcpListener()
        if (callbackRegistered) {
            runCatching { cm?.unregisterNetworkCallback(wifiCallback) }
            callbackRegistered = false
        }
    }
}
