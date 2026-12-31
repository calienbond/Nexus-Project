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
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
class TerminalAndUiManifestTest {

    private class FakeTerminalHost(
        private val filesDir: File,
        private val forgeDir: File?
    ) : TerminalHostBridge {
        var airGapped = false
        var personalCtx = true
        var lastNav = ""
        var lastPersist = ""
        var lastUrl = ""
        var manifest = UiManifest()

        override fun appFilesDir(): File = filesDir
        override fun activeForgeDir(): File? = forgeDir
        override fun grantedPhoneFolderSummary(): String = "SAF Downloads granted (read/write)"
        override fun statusSummary(): String = "Status OK"
        override fun modelsSummary(): String = "Models: 2"
        override fun engramsSummary(): String = "Engrams: 5"
        override fun blackboardSummary(): String = "Blackboard: 12"
        override fun meshSummary(): String = "Mesh active"
        override fun peersSummary(): String = "Peers: 1"
        override fun calienSummary(): String = "Calien horizon ready"
        override fun forkCompareSummary(): String = "Forks compared"
        override fun triggerSync(): String = "Sync triggered"
        override fun isAirGapped(): Boolean = airGapped
        override fun setAirGap(enabled: Boolean): String {
            airGapped = enabled
            return "Air-Gap set to $enabled"
        }
        override fun setPersonalContext(enabled: Boolean): String {
            personalCtx = enabled
            return "Personal context set to $enabled"
        }
        override fun navigate(target: String): String {
            lastNav = target
            return "Navigated to $target"
        }
        override fun persistNote(title: String, note: String): String {
            lastPersist = "$title|$note"
            return "Persisted $title"
        }
        override fun requestUrl(url: String): String {
            lastUrl = url
            return if (airGapped) "Blocked by Air-Gap" else "Requested $url"
        }
        override fun currentUiManifest(): UiManifest = manifest
        override fun updateUiManifest(key: String, value: String): String {
            val (next, note) = UiSelfManifestEngine.applyPatch(manifest, key, value, actor = "terminal")
            manifest = next
            return note
        }
        override fun resetUiManifest(): String {
            manifest = UiManifest(updatedBy = "terminal")
            return "UI manifest reset."
        }
    }

    @Test
    fun uiManifestJsonRoundTripAndPatchClamping() {
        val initial = UiManifest(
            themeMode = "light",
            accentPreset = "emerald",
            cornerRadiusDp = 22,
            fontScale = 1.15f,
            densityMode = "compact",
            statusBanner = "Live Horizon",
            updatedAtMs = 123456L,
            updatedBy = "terminal"
        )
        val json = UiSelfManifestEngine.toPrettyJson(initial)
        val decoded = UiSelfManifestEngine.parseJson(json)
        assertNotNull(decoded)
        assertEquals("light", decoded!!.themeMode)
        assertEquals("emerald", decoded.accentPreset)
        assertEquals(22, decoded.cornerRadiusDp)
        assertEquals(1.15f, decoded.fontScale, 0.001f)
        assertEquals("compact", decoded.densityMode)
        assertEquals("Live Horizon", decoded.statusBanner)
        assertEquals("terminal", decoded.updatedBy)

        val (clampedLow, _) = UiSelfManifestEngine.applyPatch(decoded, "corners", "2")
        assertEquals(8, clampedLow.cornerRadiusDp)
        val (clampedHigh, _) = UiSelfManifestEngine.applyPatch(clampedLow, "corners", "99")
        assertEquals(28, clampedHigh.cornerRadiusDp)

        val (fontLow, _) = UiSelfManifestEngine.applyPatch(clampedHigh, "fontScale", "0.2")
        assertEquals(0.85f, fontLow.fontScale, 0.001f)
        val (fontHigh, _) = UiSelfManifestEngine.applyPatch(fontLow, "fontScale", "4.0")
        assertEquals(1.25f, fontHigh.fontScale, 0.001f)

        val (invalidTheme, errMsg) = UiSelfManifestEngine.applyPatch(fontHigh, "theme", "neon")
        assertEquals("light", invalidTheme.themeMode)
        assertTrue(errMsg.contains("Invalid theme"))

        val (clearedBanner, _) = UiSelfManifestEngine.applyPatch(fontHigh, "banner", "clear")
        assertEquals("", clearedBanner.statusBanner)

        val summary = UiSelfManifestEngine.toPromptSummary(fontHigh)
        assertTrue(summary.contains("ui_manifest.json"))
        assertTrue(summary.contains("emerald"))
        assertTrue(summary.contains("28dp"))
    }

    @Test
    fun terminalScopedFileOperationsAndSecurityBlocks() {
        val appDir = Files.createTempDirectory("nexus_app_test").toFile()
        val forgeDir = Files.createTempDirectory("nexus_forge_test").toFile()
        try {
            val host = FakeTerminalHost(appDir, forgeDir)

            assertTrue(NexusCommandTerminalEngine.execute("help", host).text.contains("NEXUS COMMAND TERMINAL"))
            assertTrue(NexusCommandTerminalEngine.execute("clear", host).clearHistory)
            assertTrue(NexusCommandTerminalEngine.execute("pwd", host).text.contains("SAF Downloads granted"))
            assertEquals("SAF Downloads granted (read/write)", NexusCommandTerminalEngine.execute("folder-status", host).text)

            val writeApp = NexusCommandTerminalEngine.execute("write notes/hello.txt Hello Nexus", host)
            assertTrue(writeApp.text.contains("Wrote"))
            assertEquals("Hello Nexus", NexusCommandTerminalEngine.execute("cat notes/hello.txt", host).text)
            assertTrue(NexusCommandTerminalEngine.execute("ls notes", host).text.contains("hello.txt"))
            assertTrue(NexusCommandTerminalEngine.execute("find hello", host).text.contains("app/notes/hello.txt"))

            val writeForge = NexusCommandTerminalEngine.execute("write forge/index.html <h1>Forge</h1>", host)
            assertTrue(writeForge.text.contains("Wrote"))
            assertEquals("<h1>Forge</h1>", NexusCommandTerminalEngine.execute("cat forge/index.html", host).text)
            assertTrue(NexusCommandTerminalEngine.execute("tree", host).text.contains("index.html"))

            assertTrue(NexusCommandTerminalEngine.execute("rm notes/hello.txt", host).text.contains("Deleted"))
            assertTrue(NexusCommandTerminalEngine.execute("cat notes/hello.txt", host).text.contains("File not found"))

            // Path traversal & absolute paths must be blocked
            assertNull(NexusCommandTerminalEngine.resolveScopedFile(appDir, "../escape.txt"))
            assertNull(NexusCommandTerminalEngine.resolveScopedFile(appDir, "/etc/passwd"))
            assertTrue(NexusCommandTerminalEngine.execute("write ../evil.txt nope", host).text.contains("Blocked unsafe path"))
            assertTrue(NexusCommandTerminalEngine.execute("cat /etc/passwd", host).text.contains("Blocked unsafe path"))
            assertTrue(NexusCommandTerminalEngine.execute("write forge/../evil.txt nope", host).text.contains("Blocked unsafe Forge path"))

            // Executable extensions must be blocked
            assertTrue(NexusCommandTerminalEngine.execute("write payload.dex bad", host).text.contains("Blocked executable extension"))
            assertTrue(NexusCommandTerminalEngine.execute("write libbad.so bad", host).text.contains("Blocked executable extension"))
            assertTrue(NexusCommandTerminalEngine.execute("write script.sh bad", host).text.contains("Blocked executable extension"))
            assertTrue(NexusCommandTerminalEngine.execute("write app.apk bad", host).text.contains("Blocked executable extension"))
            assertTrue(NexusCommandTerminalEngine.execute("write patch.jar bad", host).text.contains("Blocked executable extension"))
        } finally {
            appDir.deleteRecursively()
            forgeDir.deleteRecursively()
        }
    }

    @Test
    fun terminalUiAppAndNetworkCommands() {
        val appDir = Files.createTempDirectory("nexus_cmd_test").toFile()
        try {
            val host = FakeTerminalHost(appDir, null)

            assertTrue(NexusCommandTerminalEngine.execute("ui set accent cyan", host).text.contains("accentPreset → cyan"))
            assertEquals("cyan", host.manifest.accentPreset)
            assertTrue(NexusCommandTerminalEngine.execute("ui show", host).text.contains("accent=cyan"))
            assertTrue(NexusCommandTerminalEngine.execute("ui json", host).text.contains("\"accentPreset\": \"cyan\""))
            assertTrue(NexusCommandTerminalEngine.execute("ui reset", host).text.contains("reset"))
            assertEquals("default", host.manifest.accentPreset)

            assertTrue(NexusCommandTerminalEngine.execute("ctx off", host).text.contains("false"))
            assertFalse(host.personalCtx)
            assertTrue(NexusCommandTerminalEngine.execute("airgap on", host).text.contains("true"))
            assertTrue(host.airGapped)
            assertTrue(NexusCommandTerminalEngine.execute("url https://example.org", host).text.contains("Blocked by Air-Gap"))

            assertTrue(NexusCommandTerminalEngine.execute("nav hub", host).text.contains("hub"))
            assertEquals("hub", host.lastNav)
            assertTrue(NexusCommandTerminalEngine.execute("persist Idea | Keep exploring", host).text.contains("Persisted Idea"))
            assertEquals("Idea|Keep exploring", host.lastPersist)
        } finally {
            appDir.deleteRecursively()
        }
    }

    @Test
    fun agentActionBridgeParsesAndGatesUpdateLiveUi() {
        val actions = AgentActionBridge.parseActions(
            "Updating style now [NEXUS_UI_UPDATE: accent=emerald | corners=20 | fontScale=1.1 | banner=Calm]"
        )
        assertEquals(1, actions.size)
        val uiAction = actions[0] as ParsedAgentAction.UpdateLiveUi
        assertEquals("emerald", uiAction.patches["accent"])
        assertEquals("20", uiAction.patches["corners"])
        assertEquals("1.1", uiAction.patches["fontScale"])
        assertEquals("Calm", uiAction.patches["banner"])

        val fullProfile = RolePermissionProfile("MAIN", AgentCapability.entries.toSet())
        val restricted = RolePermissionProfile("MAIN", AgentCapability.entries.toSet() - AgentCapability.UPDATE_LIVE_UI)
        assertTrue(AgentActionBridge.isPermitted(uiAction, fullProfile))
        assertFalse(AgentActionBridge.isPermitted(uiAction, restricted))
    }
}
