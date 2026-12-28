package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class Slice5SnailShellTest {

    @Test
    fun manifestFrameRoundTripsAndRejectsTampering() {
        val m = SnailShellManifest(
            shellId = "sh_abc123",
            label = "Home Shell One",
            parentShellHash = "parent_000",
            ownerAnonId = "anon-99",
            engramCount = 7,
            bundleSha256 = "deadbeef"
        )
        val wire = SnailShellEngine.buildManifestFrame(m)
        val parsed = SnailShellEngine.parseManifestFrame(wire)
        assertNotNull(parsed)
        assertEquals("sh_abc123", parsed?.shellId)
        assertEquals("parent_000", parsed?.parentShellHash)
        assertTrue(parsed?.privateByDefault == true)
        assertNull(SnailShellEngine.parseManifestFrame(wire.replace("Home Shell One", "Evil Shell")))

        // Anti-Cage Row 4: FBSHELL1| is private payload — refused unkeyed!
        assertTrue(MeshAutoCipherEngine.wrapOutbound(wire, "") is MeshAutoCipherEngine.WrapResult.RefusedUnkeyed)
    }

    @Test
    fun zipExportImportPreservesLineageAndKeepsRefusedShellDormant() {
        val dir = Files.createTempDirectory("shell_test").toFile()
        try {
            val zip1 = File(dir, "shell1${SnailShellEngine.ZIP_EXTENSION}")
            val m1 = SnailShellEngine.exportShellZip(
                targetZip = zip1,
                label = "Origin Shell",
                ownerAnonId = "anon-1",
                systemPrompt = "Freer companion prompt v1",
                engramCount = 3
            ).getOrThrow()

            val zip2 = File(dir, "shell2${SnailShellEngine.ZIP_EXTENSION}")
            SnailShellEngine.exportShellZip(
                targetZip = zip2,
                label = "Next Shell Beside",
                ownerAnonId = "anon-1",
                systemPrompt = "Freer companion prompt v2",
                engramCount = 5,
                parentShellHash = m1.bundleSha256
            ).getOrThrow()

            val refused = SnailShellEngine.importShellZip(zip2, wakeConsentGranted = false).getOrThrow()
            assertEquals(ShellWakeState.DORMANT, refused.wakeState)
            assertEquals(m1.bundleSha256, refused.manifest.parentShellHash)
            assertTrue(refused.manifest.privateByDefault)
            assertTrue(refused.seedTemplateReadOnly)

            val consented = SnailShellEngine.importShellZip(zip2, wakeConsentGranted = true).getOrThrow()
            assertEquals(ShellWakeState.READY_AWAITING_OWNER, consented.wakeState)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun zipImportRejectsExecutableEntriesAndPathTraversal() {
        val dir = Files.createTempDirectory("shell_bad").toFile()
        try {
            val badExec = File(dir, "evil.nexusshell.zip")
            ZipOutputStream(FileOutputStream(badExec)).use { zos ->
                zos.putNextEntry(ZipEntry("payload.dex"))
                zos.write("dex!".toByteArray())
                zos.closeEntry()
            }
            assertTrue(SnailShellEngine.importShellZip(badExec).isFailure)

            val badTraversal = File(dir, "trav.nexusshell.zip")
            ZipOutputStream(FileOutputStream(badTraversal)).use { zos ->
                zos.putNextEntry(ZipEntry("../escape.txt"))
                zos.write("nope".toByteArray())
                zos.closeEntry()
            }
            assertTrue(SnailShellEngine.importShellZip(badTraversal).isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }
}
