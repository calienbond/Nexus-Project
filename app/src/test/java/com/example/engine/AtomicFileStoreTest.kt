package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AtomicFileStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("atomic_store_test").toFile()

    @Test
    fun writeCreatesTargetAndPreservesPriorVersionInBackup() {
        val dir = tempDir()
        try {
            val target = File(dir, "state.json")
            assertTrue(AtomicFileStore.writeTextAtomic(target, "{\"step\":1}").isSuccess)
            assertEquals("{\"step\":1}", target.readText())
            assertFalse(AtomicFileStore.tmpFileFor(target).exists())

            assertTrue(AtomicFileStore.writeTextAtomic(target, "{\"step\":2}").isSuccess)
            assertEquals("{\"step\":2}", target.readText())
            assertEquals("{\"step\":1}", AtomicFileStore.backupFileFor(target).readText())
            assertFalse(AtomicFileStore.tmpFileFor(target).exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptedPrimaryFallsBackToBackupUsingJsonValidator() {
        val dir = tempDir()
        try {
            val target = File(dir, "overseer.json")
            AtomicFileStore.writeTextAtomic(target, "{\"ok\":true,\"gen\":4}")
            AtomicFileStore.writeTextAtomic(target, "{\"ok\":true,\"gen\":5}")

            // Simulate sudden crash leaving truncated JSON in primary
            target.writeText("{\"ok\":true,\"gen\":", Charsets.UTF_8)

            val res = AtomicFileStore.readTextValidated(target) {
                AtomicFileStore.looksLikeCompleteJson(it)
            }
            assertTrue(res.recoveredFromBackup)
            assertEquals("{\"ok\":true,\"gen\":4}", res.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun strayTruncatedTmpDoesNotDamageLiveTarget() {
        val dir = tempDir()
        try {
            val target = File(dir, "journal.json")
            AtomicFileStore.writeTextAtomic(target, "[1,2,3]")

            // Simulate killed write that stopped mid-.tmp
            AtomicFileStore.tmpFileFor(target).writeText("[1,2,3,4", Charsets.UTF_8)

            val read = AtomicFileStore.readTextValidated(target) {
                AtomicFileStore.looksLikeCompleteJson(it)
            }
            assertFalse(read.recoveredFromBackup)
            assertEquals("[1,2,3]", read.content)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun missingBothReturnsNullAndRestoreBackupWorks() {
        val dir = tempDir()
        try {
            val missing = File(dir, "none.json")
            assertNull(AtomicFileStore.readTextOrBackup(missing))

            val target = File(dir, "restore_me.json")
            AtomicFileStore.writeTextAtomic(target, "{\"v\":1}")
            AtomicFileStore.writeTextAtomic(target, "{\"v\":2}")
            target.delete()

            assertEquals("{\"v\":1}", AtomicFileStore.readTextOrBackup(target))
            assertTrue(AtomicFileStore.restoreFromBackup(target))
            assertEquals("{\"v\":1}", target.readText())
            assertNotNull(AtomicFileStore.backupFileFor(target).takeIf { it.exists() })
        } finally {
            dir.deleteRecursively()
        }
    }
}
