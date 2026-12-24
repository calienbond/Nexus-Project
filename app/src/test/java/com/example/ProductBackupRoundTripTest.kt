package com.example

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LocalForgeDatabase
import com.example.data.local.LocalForgeRepository
import com.example.data.local.NcmStateStore
import com.example.data.local.ProductBackupManager
import com.example.data.local.ProductBackupSnapshot
import com.example.data.model.ChatMessageEntity
import com.example.data.model.EngramDomain
import com.example.data.model.EngramEntity
import com.example.data.model.ForgeProjectEntity
import com.example.data.model.GgufModelEntity
import com.example.data.model.ModelRole
import com.example.data.model.ProjectTarget
import com.example.engine.NcmState
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalRingEntry
import com.example.forge.ToroidalRingState
import com.example.forge.ToroidalSliceConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProductBackupRoundTripTest {

    private lateinit var app: Application
    private lateinit var db: LocalForgeDatabase
    private lateinit var repository: LocalForgeRepository
    private lateinit var ncmStore: NcmStateStore

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, LocalForgeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LocalForgeRepository(db)
        ncmStore = NcmStateStore(app)
    }

    @After
    fun tearDown() {
        db.close()
        File(app.filesDir, "workspaces").deleteRecursively()
        File(app.filesDir, "iterations").deleteRecursively()
    }

    @Test
    fun zipExportContainsIterationsWorkspacesAndSkipsGgufBinaries() = runTest {
        val wsDir = File(app.filesDir, "workspaces/proj_1").apply { mkdirs() }
        File(wsDir, "index.html").writeText("<h1>Time Machine</h1>")
        File(wsDir, "fake_weights.gguf").writeText("binary-weights-placeholder")

        val snap = ProductBackupSnapshot(
            appVersionName = "5.1",
            exportedAtMs = 1_760_000_000_000L,
            messages = listOf(
                ChatMessageEntity(
                    id = "m1",
                    sessionId = "primary_router_session",
                    isUser = true,
                    content = "Hello Electricity"
                ),
                ChatMessageEntity(
                    id = "m2",
                    sessionId = "primary_router_session",
                    isUser = false,
                    content = "60 Hz humming steady.",
                    thinkingContent = "Check harmonic preset.",
                    roleUsed = ModelRole.MAIN.key,
                    modelName = "SmolLM2",
                    tokensPerSec = 14.5f
                )
            ),
            models = listOf(
                GgufModelEntity(
                    id = "old_id",
                    displayName = "Tuned Coder",
                    fileName = "qwen2.5-coder.gguf",
                    filePath = "/old/path/qwen2.5-coder.gguf",
                    fileSizeBytes = 1024L,
                    role = ModelRole.CODER.key,
                    temperature = 0.25f,
                    systemPrompt = "Custom tuned prompt"
                )
            ),
            engrams = listOf(
                EngramEntity(
                    id = "e1",
                    title = "Toroidal Context",
                    summary = "Uses Q4 cylinder slicing",
                    domain = EngramDomain.ARCHITECTURE.key,
                    keywords = "toroid,cylinder"
                )
            ),
            projects = listOf(
                ForgeProjectEntity(
                    id = "proj_1",
                    name = "Time Machine",
                    packageName = "com.forged.timemachine",
                    targetType = ProjectTarget.WEB_APP.key
                )
            ),
            ncmState = NcmState(resonance = 0.88f, cycleCount = 7),
            toroidalConfig = ToroidalSliceConfig(quantLevel = RepoQuantLevel.Q2_SKELETON, chopAppleTops = true),
            toroidalRing = ToroidalRingState(
                entries = listOf(ToroidalRingEntry(1, "Slice repo", "Edit view", listOf("App.kt"))),
                lapCount = 2,
                repostAnchor = "Keep DB version 2"
            )
        )

        ProductBackupManager.saveVersionIteration(app, snap, label = "Initial Iter")

        val out = ByteArrayOutputStream()
        ProductBackupManager.exportProductZipToStream(app, snap, out)
        val zipBytes = out.toByteArray()
        assertTrue(zipBytes.isNotEmpty())

        val entries = mutableListOf<String>()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries.add(e.name)
                zis.closeEntry()
                e = zis.nextEntry
            }
        }

        assertTrue(entries.contains("localforge_backup.json"))
        assertTrue(entries.contains("transcript.md"))
        assertTrue(entries.contains("modified_gguf_configs.json"))
        assertTrue(entries.contains("iterations_manifest.json"))
        assertTrue(entries.contains("README_EXPORT.txt"))
        assertTrue(entries.contains("workspaces/proj_1/index.html"))
        assertTrue(entries.any { it.startsWith("iterations/") && it.endsWith("snapshot_meta.json") })
        assertFalse(entries.any { it.endsWith(".gguf") })

        // Pre-populate an existing local GGUF binary & message to verify non-destructive merge & filePath relinking
        val realBinary = File(app.filesDir, "qwen2.5-coder.gguf").apply { writeText("gguf") }
        val existingModel = GgufModelEntity(
            id = "device_id_42",
            displayName = "Original Name",
            fileName = "qwen2.5-coder.gguf",
            filePath = realBinary.absolutePath,
            fileSizeBytes = realBinary.length(),
            role = ModelRole.MAIN.key,
            systemPrompt = "Default"
        )
        repository.saveModel(existingModel)
        repository.saveMessage(
            ChatMessageEntity(
                id = "keep_me",
                sessionId = "primary_router_session",
                isUser = true,
                content = "Pre-existing message must stay"
            )
        )

        // Wipe workspace & iterations to prove ZIP restore brings them back
        File(app.filesDir, "workspaces").deleteRecursively()
        File(app.filesDir, "iterations").deleteRecursively()

        val result = ProductBackupManager.restoreFromZipStream(
            context = app,
            inputStream = ByteArrayInputStream(zipBytes),
            repository = repository,
            ncmStore = ncmStore,
            existingModels = repository.getAllModelsSnapshot()
        )

        assertEquals(2, result.messagesRestored)
        assertEquals(1, result.modelsRelinked)
        assertEquals(0, result.modelsAdded)
        assertEquals(1, result.engramsRestored)
        assertEquals(1, result.projectsRestored)
        assertTrue(result.workspaceFilesRestored >= 1)
        assertTrue(result.iterationFilesRestored >= 1)
        assertEquals(RepoQuantLevel.Q2_SKELETON, result.toroidalConfig?.quantLevel)
        assertEquals(2, result.toroidalRing?.lapCount)

        // Non-destructive retention check
        val allMsgs = repository.getAllMessagesSnapshot()
        assertEquals(3, allMsgs.size)
        assertTrue(allMsgs.any { it.id == "keep_me" })

        // Relinked GGUF retains real on-device binary path while restoring modified prompt/role/temp
        val mergedModels = repository.getAllModelsSnapshot()
        assertEquals(1, mergedModels.size)
        assertEquals("device_id_42", mergedModels.first().id)
        assertEquals(realBinary.absolutePath, mergedModels.first().filePath)
        assertEquals("Custom tuned prompt", mergedModels.first().systemPrompt)
        assertEquals(ModelRole.CODER.key, mergedModels.first().role)
        assertEquals(0.25f, mergedModels.first().temperature, 0.001f)

        // Restored NCM & workspace file checks
        assertEquals(0.88f, ncmStore.state.first().resonance, 0.001f)
        assertTrue(File(app.filesDir, "workspaces/proj_1/index.html").exists())
        assertTrue(ProductBackupManager.listIterations(app).isNotEmpty())
    }
}
