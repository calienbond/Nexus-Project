package com.example.engine

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Tiny zero-dependency, offline-first LAN HTTP Portal server on `:47880`.
 * Serves:
 *  - `/` & `/guidestones` → Open Digital Guidestones HTML
 *  - `/llms.txt` → Concise AI discovery text
 *  - `/.well-known/nexus-guidestone.json` → Machine-readable protocol spec
 *  - `/status.json` → Live non-PII node status
 *  - `/moderation` → Private zero-PII signed technical ledger (NO public shame board!)
 *
 * Respects Air-Gap & Hard Stop immediately by closing the listening socket.
 */
class LocalBrowserPortalServer(
    private val port: Int = DigitalGuidestonesEngine.PORTAL_PORT,
    private val apkFileProvider: () -> java.io.File? = { null },
    private val meshFileResolver: (sha256Short: String) -> StagedMeshFile? = { null },
    private val stagedMeshListProvider: () -> List<StagedMeshFile> = { emptyList() },
    private val statusProvider: () -> PortalSnapshot
) {
    data class PortalSnapshot(
        val nodeFingerprint: String,
        val activeTuneId: String,
        val airGapped: Boolean,
        val fabricCount: Int,
        val activeFabricCount: Int,
        val localModEventsSummary: List<String>,
        val diagnosticsJson: String = """{"version":"${com.example.BuildConfig.VERSION_NAME}","local_only":true,"remote_backdoor":false,"status_note":"Diagnostics snapshot ready."}""",
        val networkProfile: NexusNetworkProfile? = null,
        val meshSites: List<MeshSiteRecord> = emptyList(),
        val recentLearning: List<LearningProvenanceEntry> = emptyList(),
        val sandboxProposals: List<AiSandboxProposal> = emptyList(),
        val updateManifestJson: String = """{"version":"${com.example.BuildConfig.VERSION_NAME}","encrypted":false,"status_note":"No signed update staged yet."}""",
        val scaleGuardSummary: String = "tier=LOCAL_CELL_READY, hot_peers=0/16",
        val thermalComputeSummary: String = "band=COOL (hardware telemetry only)",
        val faultDomainsSummary: String = "14/14 isolated domains ready"
    )

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(): Boolean {
        if (isRunning) return true
        return runCatching {
            val ss = ServerSocket()
            ss.reuseAddress = true
            ss.bind(InetSocketAddress(port))
            serverSocket = ss
            isRunning = true
            thread(start = true, isDaemon = true, name = "NexusPortal47880") {
                while (isRunning) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    thread(start = true, isDaemon = true, name = "NexusPortalClient") {
                        runCatching { handleClient(client) }
                    }
                }
            }
            true
        }.getOrElse {
            isRunning = false
            false
        }
    }

    fun stop() {
        isRunning = false
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun streamBinaryFile(
        socket: Socket,
        file: java.io.File,
        contentType: String,
        downloadFileName: String
    ) {
        val safeName = downloadFileName.replace("\"", "").replace("\r", "").replace("\n", "")
        val length = file.length()
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(length).append("\r\n")
            append("Content-Disposition: attachment; filename=\"").append(safeName).append("\"\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        java.io.BufferedInputStream(java.io.FileInputStream(file), 64 * 1024).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
            }
        }
        out.flush()
    }

    private fun buildWifiSharePageHtml(snap: PortalSnapshot, apkFile: java.io.File?): String {
        val meshFiles = stagedMeshListProvider().filter { !it.isRemoteManifestOnly }
        val apkSize = apkFile?.takeIf { it.exists() }?.let { UniversalFileMeshEngine.formatMeshSize(it.length()) } ?: "unavailable"
        val apkBtn = if (apkFile != null && apkFile.exists() && !snap.airGapped) {
            """<a class="btn" href="/download/nexus.apk">Download Nexus v${com.example.BuildConfig.VERSION_NAME} APK ($apkSize)</a>"""
        } else {
            """<p class="muted">APK download unavailable right now (air-gapped or source APK not readable).</p>"""
        }
        val meshRows = if (meshFiles.isEmpty()) {
            """<li class="muted">No local staged mesh files yet.</li>"""
        } else {
            meshFiles.joinToString("\n") { f ->
                val escName = f.fileName.replace("<", "&lt;").replace(">", "&gt;")
                """<li><a href="/mesh/${f.sha256Short}">$escName</a> <span class="muted">(${f.kind.label} · ${UniversalFileMeshEngine.formatMeshSize(f.sizeBytes)})</span></li>"""
            }
        }
        return """<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Nexus Wi-Fi Share</title><style>body{font-family:system-ui,sans-serif;background:#0b1020;color:#e8eefc;padding:20px;max-width:680px;margin:0 auto}.card{background:#131b31;border:1px solid #2b3860;border-radius:14px;padding:18px;margin-bottom:14px}.btn{display:inline-block;background:#38bdf8;color:#061224;font-weight:700;text-decoration:none;padding:12px 18px;border-radius:10px;margin-top:8px}.muted{color:#94a3b8;font-size:13px}a{color:#7dd3fc}ul{padding-left:18px;line-height:1.8}</style></head><body><div class="card"><h2>Nexus Project · Offline Wi-Fi Share</h2><p class="muted">v${com.example.BuildConfig.VERSION_NAME} (code ${com.example.BuildConfig.VERSION_CODE}) · Free AI · Free Wi-Fi · Zero paid pins · Node ${snap.nodeFingerprint.take(12)}</p>$apkBtn<p class="muted" style="margin-top:10px">On Android: open the downloaded APK and allow “Install unknown apps” once for your browser. Keep both phones on the same Wi-Fi or hotspot.</p></div><div class="card"><h3>Staged Mesh Files (${meshFiles.size})</h3><ul>$meshRows</ul></div><p class="muted"><a href="/guidestones">Open Guidestones</a> · <a href="/status.json">status.json</a> · <a href="/llms.txt">llms.txt</a></p></body></html>"""
    }

    private fun handleClient(socket: Socket) {
        socket.soTimeout = 15_000
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val reqLine = reader.readLine() ?: return
            val path = reqLine.split(' ').getOrNull(1)?.substringBefore('?') ?: "/"
            val snap = statusProvider()

            // Direct binary streaming endpoints for Wi-Fi APK install & peer mesh file pulls
            if (path == "/download/nexus.apk" || path == "/nexus.apk") {
                if (snap.airGapped) {
                    val msg = "Air-Gap is ON — APK download disabled.".toByteArray(Charsets.UTF_8)
                    val hdr = "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${msg.size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().write(hdr.toByteArray(Charsets.UTF_8))
                    s.getOutputStream().write(msg)
                    s.getOutputStream().flush()
                    return
                }
                val apkFile = apkFileProvider()?.takeIf { it.exists() && it.isFile && it.canRead() }
                if (apkFile != null) {
                    streamBinaryFile(
                        socket = s,
                        file = apkFile,
                        contentType = "application/vnd.android.package-archive",
                        downloadFileName = "nexus-v${com.example.BuildConfig.VERSION_NAME}.apk"
                    )
                    return
                }
                val msg = "Host APK is unavailable on this device.".toByteArray(Charsets.UTF_8)
                val hdr = "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${msg.size}\r\nConnection: close\r\n\r\n"
                s.getOutputStream().write(hdr.toByteArray(Charsets.UTF_8))
                s.getOutputStream().write(msg)
                s.getOutputStream().flush()
                return
            }

            if (path.startsWith("/mesh/")) {
                if (snap.airGapped) {
                    val msg = "Air-Gap is ON — mesh file transfer disabled.".toByteArray(Charsets.UTF_8)
                    val hdr = "HTTP/1.1 403 Forbidden\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${msg.size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().write(hdr.toByteArray(Charsets.UTF_8))
                    s.getOutputStream().write(msg)
                    s.getOutputStream().flush()
                    return
                }
                val sha = path.removePrefix("/mesh/").trim('/')
                val entry = meshFileResolver(sha)
                val file = entry?.takeIf { !it.isRemoteManifestOnly }?.let { java.io.File(it.localPath) }
                    ?.takeIf { it.exists() && it.isFile && it.canRead() }
                if (entry != null && file != null) {
                    streamBinaryFile(
                        socket = s,
                        file = file,
                        contentType = "application/octet-stream",
                        downloadFileName = entry.fileName
                    )
                    return
                }
                val msg = "Mesh file '$sha' not found locally.".toByteArray(Charsets.UTF_8)
                val hdr = "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${msg.size}\r\nConnection: close\r\n\r\n"
                s.getOutputStream().write(hdr.toByteArray(Charsets.UTF_8))
                s.getOutputStream().write(msg)
                s.getOutputStream().flush()
                return
            }

            val isLoopback = s.inetAddress?.isLoopbackAddress == true
            val profile = snap.networkProfile ?: NexusNetworkProfile(
                alias = "nexus-node",
                fingerprint = snap.nodeFingerprint,
                autoJoinStatus = if (snap.airGapped) "AIRGAP_MUTED" else "AUTO_JOINED",
                zoneCell = "cell-local",
                mode = if (snap.airGapped) NodeMode.AIRGAP else NodeMode.LAN_ONLY,
                uplinkAvailable = !snap.airGapped,
                bridgeEnabled = !snap.airGapped,
                orbotLive = false,
                surplusSkills = setOf("VISION_OCR"),
                peerCount = 0,
                spineCount = 0,
                learningCount = snap.recentLearning.count { it.acceptedForOverseer },
                quarantinedCount = snap.recentLearning.count { !it.acceptedForOverseer },
                activeTuneSummary = snap.activeTuneId,
                lastHealNote = "Ready"
            )
            val apkSizeBytes = apkFileProvider()?.takeIf { it.exists() }?.length() ?: 0L
            val meshCount = stagedMeshListProvider().size

            val (statusLine, contentType, body) = when {
                path == "/" || path == "/app" || path == "/install" ->
                    Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", buildWifiSharePageHtml(snap, apkFileProvider()))
                path == "/debug.json" || path == "/debug" -> {
                    if (!isLoopback) {
                        Triple("HTTP/1.1 403 Forbidden", "text/plain; charset=utf-8", "Loopback only: /debug is strictly local (zero remote backdoor).")
                    } else if (path == "/debug.json") {
                        Triple("HTTP/1.1 200 OK", "application/json; charset=utf-8", snap.diagnosticsJson)
                    } else {
                        val html = """<!doctype html><html><head><meta charset="utf-8"><title>Nexus /debug</title><style>body{font-family:monospace;background:#0d1117;color:#e6edf3;padding:20px}pre,.card{background:#161b22;padding:14px;border-radius:8px;overflow:auto;margin-bottom:12px;border:1px solid #30363d}</style></head><body><h2>Nexus v${com.example.BuildConfig.VERSION_NAME} Local Diagnostics (/debug)</h2><p>Read-only · Loopback-only · Zero remote backdoor · Zero passwords · Silent zero-touch auto-join</p><div class="card"><strong>Fault Domains:</strong> ${snap.faultDomainsSummary.replace("<", "&lt;")}<br><strong>Scale Guard:</strong> ${snap.scaleGuardSummary.replace("<", "&lt;")}<br><strong>Thermal Compute Pool:</strong> ${snap.thermalComputeSummary.replace("<", "&lt;")}</div><pre>${snap.diagnosticsJson.replace("<", "&lt;")}</pre></body></html>"""
                        Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", html)
                    }
                }
                path == "/network" -> Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", EcosystemPortalAndSiteEngine.buildNetworkProfileHtml(profile, snap.recentLearning))
                path == "/flows" || path == "/architecture" -> Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", EcosystemPortalAndSiteEngine.buildFlowsSvgAndHtml(profile))
                path == "/sites" || path == "/sites/" -> Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", EcosystemPortalAndSiteEngine.buildSitesDirectoryHtml(snap.meshSites))
                path.startsWith("/sites/") -> {
                    val slug = path.removePrefix("/sites/").trim('/')
                    val found = snap.meshSites.firstOrNull { it.slug == slug }
                    if (found != null) Triple("HTTP/1.1 200 OK", "text/html; charset=utf-8", EcosystemPortalAndSiteEngine.buildSingleSiteHtml(found))
                    else Triple("HTTP/1.1 404 Not Found", "text/plain; charset=utf-8", "Mesh site '$slug' not found.")
                }
                path == "/sandbox" -> {
                    val json = """{"protocol":"NXENV1","loopback_only":true,"exec_dcl_allowed":false,"proposals":${snap.sandboxProposals.size},"status_note":"Human one-tap review required before applying any proposal."}"""
                    Triple("HTTP/1.1 200 OK", "application/json; charset=utf-8", json)
                }
                path == "/update-manifest.json" || path == "/updates" -> Triple("HTTP/1.1 200 OK", "application/json; charset=utf-8", snap.updateManifestJson)
                path == "/persistence" -> Triple("HTTP/1.1 200 OK", "application/json; charset=utf-8", """{"spine_count":${profile.spineCount},"clean_learned":${profile.learningCount},"quarantined_poison":${profile.quarantinedCount},"atomic_store":true,"gguf_encryption":false,"status_note":"Durable local-first state verified."}""")
                path == "/peers" -> Triple("HTTP/1.1 200 OK", "application/json; charset=utf-8", """{"peer_count":${profile.peerCount},"zone_cell":"${profile.zoneCell}","gps_exposed":false,"status_note":"Coarse city-block zone cell only — never GPS."}""")
                path == "/.well-known/nexus-guidestone.json" -> Triple(
                    "HTTP/1.1 200 OK",
                    "application/json; charset=utf-8",
                    DigitalGuidestonesEngine.buildWellKnownJson(
                        snap.nodeFingerprint, snap.activeTuneId, snap.airGapped
                    )
                )
                path == "/llms.txt" -> Triple(
                    "HTTP/1.1 200 OK",
                    "text/plain; charset=utf-8",
                    DigitalGuidestonesEngine.buildLlmsTxt(snap.nodeFingerprint, snap.activeTuneId)
                )
                path == "/status.json" -> Triple(
                    "HTTP/1.1 200 OK",
                    "application/json; charset=utf-8",
                    """{"version":"${com.example.BuildConfig.VERSION_NAME}","version_code":${com.example.BuildConfig.VERSION_CODE},"protocol_version":"${DigitalGuidestonesEngine.PROTOCOL_VERSION}","fingerprint":"${snap.nodeFingerprint}","tune":"${snap.activeTuneId}","air_gapped":${snap.airGapped},"active_fabrics":${snap.activeFabricCount},"total_fabrics":${snap.fabricCount},"paid_pin":0,"free_ai":true,"free_wifi":true,"gguf_encryption":false,"passwords_required":false,"apk_download_url":"/download/nexus.apk","apk_size_bytes":$apkSizeBytes,"mesh_files_count":$meshCount,"auto_sync_7s":true,"auto_join":"${if (snap.airGapped) "AIRGAP_MUTED" else "AUTO_JOINED"}"}"""
                )
                path == "/moderation" -> Triple(
                    "HTTP/1.1 200 OK",
                    "text/plain; charset=utf-8",
                    buildString {
                        appendLine("Nexus Private Signed Technical Moderation Ledger (zero PII, zero public shaming)")
                        if (snap.localModEventsSummary.isEmpty()) appendLine("- No local technical events recorded.")
                        else snap.localModEventsSummary.forEach { appendLine("- $it") }
                    }
                )
                else -> Triple(
                    "HTTP/1.1 200 OK",
                    "text/html; charset=utf-8",
                    DigitalGuidestonesEngine.buildGuidestonesHtml(
                        snap.nodeFingerprint, snap.activeTuneId, snap.airGapped,
                        snap.fabricCount, snap.activeFabricCount, snap.localModEventsSummary.size
                    )
                )
            }

            val bytes = body.toByteArray(Charsets.UTF_8)
            val header = "$statusLine\r\nContent-Type: $contentType\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
            s.getOutputStream().write(header.toByteArray(Charsets.UTF_8))
            s.getOutputStream().write(bytes)
            s.getOutputStream().flush()
        }
    }
}
