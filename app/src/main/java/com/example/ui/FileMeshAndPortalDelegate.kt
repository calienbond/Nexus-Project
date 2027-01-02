package com.example.ui

import android.content.Context
import com.example.engine.DigitalGuidestonesEngine
import com.example.engine.StagedMeshFile
import com.example.engine.UniversalFileMeshEngine
import com.example.engine.UniversalFileMeshState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL

/**
 * Modular delegate extracted from `LocalForgeViewModel` managing:
 * - Universal File Mesh persistence & staging (beside, never over)
 * - Automatic 7-second LAN `NXMESH1|` manifest sync loop
 * - Incoming peer manifest ingest + Wi-Fi LAN HTTP pull
 * - Host Wi-Fi APK self-share URL & file resolution (`:47880/download/nexus.apk`)
 */
class FileMeshAndPortalDelegate {

    private val _state = MutableStateFlow(UniversalFileMeshState())
    val state: StateFlow<UniversalFileMeshState> = _state.asStateFlow()

    private val _wifiApkUrl = MutableStateFlow<String?>(null)
    val wifiApkUrl: StateFlow<String?> = _wifiApkUrl.asStateFlow()

    private var autoSyncJob: Job? = null

    fun loadPersisted(context: Context): UniversalFileMeshState {
        val loaded = UniversalFileMeshEngine.load(context)
        _state.value = loaded
        refreshWifiShareUrl()
        return loaded
    }

    fun updateState(context: Context, next: UniversalFileMeshState) {
        _state.value = next
        UniversalFileMeshEngine.save(context, next)
    }

    fun toggleAutoSync7s(context: Context, enabled: Boolean): UniversalFileMeshState {
        val next = _state.value.copy(
            autoSync7sEnabled = enabled,
            lastAction = if (enabled) "7s auto-sync enabled over LAN UDP :47470." else "7s auto-sync paused."
        )
        updateState(context, next)
        return next
    }

    fun findLocalBySha(sha256Short: String): StagedMeshFile? =
        _state.value.files.firstOrNull { !it.isRemoteManifestOnly && it.sha256Short.equals(sha256Short, ignoreCase = true) }

    fun hostApkFile(context: Context): File? = runCatching {
        File(context.applicationInfo.sourceDir).takeIf { it.exists() && it.canRead() }
    }.getOrNull()

    fun refreshWifiShareUrl(port: Int = DigitalGuidestonesEngine.PORTAL_PORT): String? {
        val ip = detectLanIpv4()
        val url = ip?.let { "http://$it:$port/download/nexus.apk" }
        _wifiApkUrl.value = url
        return url
    }

    fun detectLanIpv4(): String? = runCatching {
        val ifaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        ifaces
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
            ?.hostAddress
    }.getOrNull()

    /** Starts the cancellable 7-second auto-sync loop broadcasting local `NXMESH1|` manifests. */
    fun startAutoSyncLoop(
        context: Context,
        scope: CoroutineScope,
        isAllowedToSync: () -> Boolean,
        selfAnonIdProvider: () -> String,
        sendFrame: (String) -> Unit
    ) {
        if (autoSyncJob?.isActive == true) return
        autoSyncJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(UniversalFileMeshEngine.AUTO_SYNC_INTERVAL_MS)
                val cur = _state.value
                if (!cur.autoSync7sEnabled || !isAllowedToSync()) continue
                val locals = cur.files.filter { !it.isRemoteManifestOnly }.take(24)
                if (locals.isEmpty()) continue
                val selfId = selfAnonIdProvider()
                locals.forEach { entry ->
                    sendFrame(UniversalFileMeshEngine.encodeMeshManifestFrame(entry, selfId))
                }
                val next = cur.copy(
                    lastSyncMs = System.currentTimeMillis(),
                    syncTickCount = cur.syncTickCount + 1,
                    lastAction = "Auto-synced ${locals.size} mesh file manifest(s) (tick #${cur.syncTickCount + 1})."
                )
                updateState(context, next)
            }
        }
    }

    fun stopAutoSyncLoop() {
        autoSyncJob?.cancel()
        autoSyncJob = null
    }

    /** Manually triggers one immediate sync sweep across all local staged files. */
    fun syncNow(
        context: Context,
        selfAnonId: String,
        sendFrame: (String) -> Unit
    ): Int {
        val locals = _state.value.files.filter { !it.isRemoteManifestOnly }.take(32)
        locals.forEach { entry ->
            sendFrame(UniversalFileMeshEngine.encodeMeshManifestFrame(entry, selfAnonId))
        }
        val next = _state.value.copy(
            lastSyncMs = System.currentTimeMillis(),
            syncTickCount = _state.value.syncTickCount + 1,
            lastAction = "Synced ${locals.size} local file manifest(s) over LAN :47470."
        )
        updateState(context, next)
        return locals.size
    }

    /** Ingests a verified peer `NXMESH1|` manifest beside local entries (never overwriting). */
    fun ingestPeerFrame(
        context: Context,
        rawFrame: String,
        senderIp: String,
        selfAnonId: String
    ): StagedMeshFile? {
        val decoded = UniversalFileMeshEngine.decodeMeshManifestFrame(rawFrame, senderIp, selfAnonId) ?: return null
        val cur = _state.value
        val existingIdx = cur.files.indexOfFirst { it.sha256Short.equals(decoded.sha256Short, ignoreCase = true) }
        if (existingIdx >= 0) {
            val existing = cur.files[existingIdx]
            // Never downgrade a local file to a remote manifest
            if (!existing.isRemoteManifestOnly) return null
            if (existing.remoteDownloadUrl == decoded.remoteDownloadUrl) return null
            val updated = cur.files.toMutableList().apply { set(existingIdx, decoded) }
            updateState(context, cur.copy(files = updated))
            return decoded
        }
        val next = cur.copy(
            files = (listOf(decoded) + cur.files).take(120),
            lastAction = "Peer ${decoded.sourcePeerId} shared ${decoded.fileName} (pull ready over Wi-Fi)."
        )
        updateState(context, next)
        return decoded
    }

    /** Pulls a remote peer mesh file over LAN HTTP into `filesDir/universal_file_mesh/` beside locals. */
    suspend fun pullRemoteFile(context: Context, entry: StagedMeshFile): Result<StagedMeshFile> =
        withContext(Dispatchers.IO) {
            val urlStr = entry.remoteDownloadUrl ?: return@withContext Result.failure(IllegalStateException("No Wi-Fi download URL for ${entry.fileName}"))
            runCatching {
                val stagingDir = UniversalFileMeshEngine.stagingDir(context)
                val dest = UniversalFileMeshEngine.uniqueDestFile(stagingDir, entry.fileName)
                val conn = URL(urlStr).openConnection().apply {
                    connectTimeout = 5_000
                    readTimeout = 30_000
                }
                conn.getInputStream().use { input ->
                    dest.outputStream().use { out -> input.copyTo(out) }
                }
                val hash = UniversalFileMeshEngine.sha256Short(dest)
                val localEntry = entry.copy(
                    fileName = dest.name,
                    localPath = dest.absolutePath,
                    sizeBytes = dest.length(),
                    sha256Short = hash,
                    summary = UniversalFileMeshEngine.buildSummary(dest, entry.kind),
                    isRemoteManifestOnly = false
                )
                val cur = _state.value
                val replaced = cur.files.map { if (it.id == entry.id) localEntry else it }
                updateState(
                    context,
                    cur.copy(
                        files = replaced,
                        lastAction = "Pulled ${localEntry.fileName} from ${entry.sourcePeerId} over Wi-Fi."
                    )
                )
                localEntry
            }
        }
}
