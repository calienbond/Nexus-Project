package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class ShardMergerMeshSyncAndPortalTest {

    private fun tempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile()

    @Test
    fun shardDiscovery_detectsIncompleteAndCompleteSets() {
        val dir = tempDir("nexus_shards_disc")
        try {
            val s1 = File(dir, "llama-00001-of-00002.gguf").apply { writeBytes("GGUFpart1".toByteArray()) }
            val s2 = File(dir, "llama-00002-of-00002.gguf").apply { writeBytes("part2".toByteArray()) }
            val partial = File(dir, "qwen-00001-of-00003.gguf").apply { writeBytes("GGUFq1".toByteArray()) }

            val staged = listOf(
                StagedMeshFile(
                    fileName = s1.name,
                    localPath = s1.absolutePath,
                    sizeBytes = s1.length(),
                    sha256Short = "aaa111",
                    kind = MeshFileKind.GGUF_SHARD,
                    summary = "shard 1"
                ),
                StagedMeshFile(
                    fileName = s2.name,
                    localPath = s2.absolutePath,
                    sizeBytes = s2.length(),
                    sha256Short = "bbb222",
                    kind = MeshFileKind.GGUF_SHARD,
                    summary = "shard 2"
                ),
                StagedMeshFile(
                    fileName = partial.name,
                    localPath = partial.absolutePath,
                    sizeBytes = partial.length(),
                    sha256Short = "ccc333",
                    kind = MeshFileKind.GGUF_SHARD,
                    summary = "partial"
                )
            )

            val sets = GgufShardMerger.discoverShardSets(staged)
            assertEquals(2, sets.size)

            val llamaSet = sets.first { it.baseName == "llama" }
            assertTrue(llamaSet.isComplete)
            assertTrue(llamaSet.missingIndices.isEmpty())

            val qwenSet = sets.first { it.baseName == "qwen" }
            assertFalse(qwenSet.isComplete)
            assertEquals(listOf(2, 3), qwenSet.missingIndices)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun shardMerge_streamMergesCompleteSetAndKeepsOriginals() {
        val dir = tempDir("nexus_shards_merge")
        val outDir = tempDir("nexus_shards_out")
        try {
            val part1Bytes = byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0)
            val part2Bytes = byteArrayOf(10, 20, 30, 40, 50)
            val s1 = File(dir, "tiny-00001-of-00002.gguf").apply { writeBytes(part1Bytes) }
            val s2 = File(dir, "tiny-00002-of-00002.gguf").apply { writeBytes(part2Bytes) }

            val status = GgufShardMerger.discoverShardSets(
                listOf(
                    StagedMeshFile(fileName = s1.name, localPath = s1.absolutePath, sizeBytes = s1.length(), sha256Short = "111111", kind = MeshFileKind.GGUF_SHARD, summary = ""),
                    StagedMeshFile(fileName = s2.name, localPath = s2.absolutePath, sizeBytes = s2.length(), sha256Short = "222222", kind = MeshFileKind.GGUF_SHARD, summary = "")
                )
            ).single()

            var lastProgress = 0f
            val res = GgufShardMerger.mergeShardSet(status, outDir) { lastProgress = it }
            assertTrue(res.success)
            assertNotNull(res.mergedFile)
            assertEquals((part1Bytes.size + part2Bytes.size).toLong(), res.bytesWritten)
            assertEquals(1f, lastProgress, 0.01f)
            assertTrue(res.mergedFile!!.readBytes().contentEquals(part1Bytes + part2Bytes))
            // Source shards stay beside the merged file (never auto-deleted)
            assertTrue(s1.exists())
            assertTrue(s2.exists())
        } finally {
            dir.deleteRecursively()
            outDir.deleteRecursively()
        }
    }

    @Test
    fun shardMerge_rejectsMissingGgufMagic() {
        val dir = tempDir("nexus_shards_bad")
        try {
            val s1 = File(dir, "bad-00001-of-00002.gguf").apply { writeBytes("NOPE1234".toByteArray()) }
            val s2 = File(dir, "bad-00002-of-00002.gguf").apply { writeBytes("5678".toByteArray()) }
            val status = GgufShardMerger.discoverShardSets(
                listOf(
                    StagedMeshFile(fileName = s1.name, localPath = s1.absolutePath, sizeBytes = s1.length(), sha256Short = "a", kind = MeshFileKind.GGUF_SHARD, summary = ""),
                    StagedMeshFile(fileName = s2.name, localPath = s2.absolutePath, sizeBytes = s2.length(), sha256Short = "b", kind = MeshFileKind.GGUF_SHARD, summary = "")
                )
            ).single()
            val res = GgufShardMerger.mergeShardSet(status, dir)
            assertFalse(res.success)
            assertTrue(res.message.contains("GGUF magic", ignoreCase = true))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fileMeshFrame_roundTripsAndRejectsTamperSelfAndPii() {
        val entry = StagedMeshFile(
            fileName = "notes_guide.md",
            localPath = "/tmp/notes_guide.md",
            sizeBytes = 2048L,
            sha256Short = "abcdef123456",
            kind = MeshFileKind.KNOWLEDGE_DOC,
            summary = "local doc"
        )
        val frame = UniversalFileMeshEngine.encodeMeshManifestFrame(entry, originAnonId = "PEER_A", hostPort = 47880)
        assertTrue(frame.startsWith(UniversalFileMeshEngine.MESH_FRAME_PREFIX))
        assertEquals(MeshAutoCipherEngine.FrameClass.OPEN_METADATA, MeshAutoCipherEngine.classifyFrame(frame))

        val decoded = UniversalFileMeshEngine.decodeMeshManifestFrame(frame, senderIp = "192.168.43.10", selfAnonId = "PEER_B")
        assertNotNull(decoded)
        assertEquals("notes_guide.md", decoded!!.fileName)
        assertEquals("abcdef123456", decoded.sha256Short)
        assertEquals("PEER_A", decoded.sourcePeerId)
        assertTrue(decoded.isRemoteManifestOnly)
        assertEquals("http://192.168.43.10:47880/mesh/abcdef123456", decoded.remoteDownloadUrl)

        // Reject self-origin
        assertNull(UniversalFileMeshEngine.decodeMeshManifestFrame(frame, senderIp = "192.168.43.10", selfAnonId = "PEER_A"))

        // Reject tampered CRC32
        val tampered = frame.replace("notes_guide.md", "evil_guide.md")
        assertNull(UniversalFileMeshEngine.decodeMeshManifestFrame(tampered, senderIp = "192.168.43.10", selfAnonId = "PEER_B"))

        // Reject PII in filename
        val piiEntry = entry.copy(fileName = "leak_user@example.com.md")
        val piiFrame = UniversalFileMeshEngine.encodeMeshManifestFrame(piiEntry, originAnonId = "PEER_A")
        assertNull(UniversalFileMeshEngine.decodeMeshManifestFrame(piiFrame, senderIp = "192.168.43.10", selfAnonId = "PEER_B"))
    }

    @Test
    fun fileMeshJson_roundTripsAutoSync7sAndTickCount() {
        val original = UniversalFileMeshState(
            files = listOf(
                StagedMeshFile(
                    fileName = "world.json",
                    localPath = "/data/world.json",
                    sizeBytes = 512L,
                    sha256Short = "deadbeef0102",
                    kind = MeshFileKind.KNOWLEDGE_DOC,
                    summary = "doc",
                    sourcePeerId = "PEER_Z",
                    remoteDownloadUrl = "http://10.0.0.2:47880/mesh/deadbeef0102",
                    isRemoteManifestOnly = true
                )
            ),
            autoSync7sEnabled = false,
            lastSyncMs = 123456789L,
            syncTickCount = 42,
            lastAction = "Synced 7s"
        )
        val parsed = UniversalFileMeshEngine.parseJson(UniversalFileMeshEngine.toJson(original))
        assertFalse(parsed.autoSync7sEnabled)
        assertEquals(123456789L, parsed.lastSyncMs)
        assertEquals(42, parsed.syncTickCount)
        assertEquals("PEER_Z", parsed.files.single().sourcePeerId)
        assertTrue(parsed.files.single().isRemoteManifestOnly)
    }

    @Test
    fun overseerProfileJson_roundTripsAutoSampleSettings() {
        val profile = OverseerTuneProfile(
            profileName = "Cool Saver (Learned)",
            autoSampleEnabled = true,
            autoSampleIntervalSec = 45
        )
        val parsed = DeviceOverseerAutoTuneEngine.parseJson(DeviceOverseerAutoTuneEngine.toPrettyJson(profile))
        assertTrue(parsed.autoSampleEnabled)
        assertEquals(45, parsed.autoSampleIntervalSec)
    }

    @Test
    fun terminalEngine_handlesAutotuneMeshfilesShareAndPipeline() {
        val dir = tempDir("nexus_term_pipe")
        try {
            var autoSyncFlag = true
            var portalRunning = false
            val host = object : TerminalHostBridge {
                override fun appFilesDir() = dir
                override fun activeForgeDir(): File? = null
                override fun grantedPhoneFolderSummary() = "none"
                override fun statusSummary() = "OK"
                override fun modelsSummary() = "1 model"
                override fun engramsSummary() = "0 engrams"
                override fun blackboardSummary() = "0 bb"
                override fun meshSummary() = "mesh ready"
                override fun peersSummary() = "0 peers"
                override fun calienSummary() = "calien ok"
                override fun forkCompareSummary() = "forks ok"
                override fun triggerSync() = "sync ok"
                override fun isAirGapped() = false
                override fun setAirGap(enabled: Boolean) = "airgap=$enabled"
                override fun setPersonalContext(enabled: Boolean) = "ctx=$enabled"
                override fun navigate(target: String) = "nav=$target"
                override fun persistNote(title: String, note: String) = "saved $title"
                override fun requestUrl(url: String) = "url=$url"
                override fun currentUiManifest() = UiManifest()
                override fun updateUiManifest(key: String, value: String) = "ui $key=$value"
                override fun resetUiManifest() = "ui reset"
                override fun autoTuneSummary() = "Plan: BALANCED"
                override fun setMeshFilesAutoSync7s(enabled: Boolean): String {
                    autoSyncFlag = enabled
                    return "7s autosync=$enabled"
                }
                override fun wifiApkShareStatus() = "portal=$portalRunning"
                override fun setPortalServerRunning(running: Boolean): String {
                    portalRunning = running
                    return "portal set=$running"
                }
            }

            assertTrue(NexusCommandTerminalEngine.execute("autotune show", host).text.contains("BALANCED"))
            assertTrue(NexusCommandTerminalEngine.execute("meshfiles autosync off", host).text.contains("false"))
            assertFalse(autoSyncFlag)

            val pipeOut = NexusCommandTerminalEngine.execute("run share start; share status; run nested", host).text
            assertTrue(portalRunning)
            assertTrue(pipeOut.contains("portal set=true"))
            assertTrue(pipeOut.contains("portal=true"))
            assertTrue(pipeOut.contains("Skipped nested pipeline"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun portalServer_servesWifiApkAndMeshFileAndRespectsAirGap() {
        val dir = tempDir("nexus_portal_test")
        val freePort = ServerSocket(0).use { it.localPort }
        var airGapped = false
        val apkBytes = "FAKE_APK_PAYLOAD_BYTES_FOR_UNIT_TEST".toByteArray()
        val meshBytes = "MESH_KNOWLEDGE_DOC".toByteArray()
        val apkFile = File(dir, "base.apk").apply { writeBytes(apkBytes) }
        val meshFile = File(dir, "doc.txt").apply { writeBytes(meshBytes) }
        val staged = StagedMeshFile(
            fileName = "doc.txt",
            localPath = meshFile.absolutePath,
            sizeBytes = meshFile.length(),
            sha256Short = "a1b2c3d4e5f6",
            kind = MeshFileKind.KNOWLEDGE_DOC,
            summary = "test doc"
        )

        val server = LocalBrowserPortalServer(
            port = freePort,
            apkFileProvider = { apkFile },
            meshFileResolver = { sha -> if (sha == staged.sha256Short) staged else null },
            stagedMeshListProvider = { listOf(staged) },
            statusProvider = {
                LocalBrowserPortalServer.PortalSnapshot(
                    nodeFingerprint = "NODE1234",
                    activeTuneId = "balanced",
                    airGapped = airGapped,
                    fabricCount = 1,
                    activeFabricCount = 1,
                    localModEventsSummary = emptyList()
                )
            }
        )
        try {
            assertTrue(server.start())

            // 1. /download/nexus.apk succeeds when open
            val apkConn = URL("http://127.0.0.1:$freePort/download/nexus.apk").openConnection() as HttpURLConnection
            assertEquals(200, apkConn.responseCode)
            assertTrue(apkConn.inputStream.readBytes().contentEquals(apkBytes))

            // 2. /mesh/<sha> succeeds when open
            val meshConn = URL("http://127.0.0.1:$freePort/mesh/${staged.sha256Short}").openConnection() as HttpURLConnection
            assertEquals(200, meshConn.responseCode)
            assertTrue(meshConn.inputStream.readBytes().contentEquals(meshBytes))

            // 3. /status.json exposes apk_download_url and auto_sync_7s
            val statusText = URL("http://127.0.0.1:$freePort/status.json").readText()
            assertTrue(statusText.contains("/download/nexus.apk"))
            assertTrue(statusText.contains("\"auto_sync_7s\":true"))

            // 4. Air-Gap immediately blocks both binary endpoints with 403
            airGapped = true
            val blockedApk = URL("http://127.0.0.1:$freePort/download/nexus.apk").openConnection() as HttpURLConnection
            assertEquals(403, blockedApk.responseCode)
            val blockedMesh = URL("http://127.0.0.1:$freePort/mesh/${staged.sha256Short}").openConnection() as HttpURLConnection
            assertEquals(403, blockedMesh.responseCode)
        } finally {
            server.stop()
            dir.deleteRecursively()
        }
    }
}
