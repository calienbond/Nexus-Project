package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.engine.GgufMetadataParser
import com.example.engine.HarmonyPreset
import com.example.engine.HarmonySynthState
import com.example.engine.NcmCouplingEngine
import com.example.engine.NcmState
import com.example.forge.CodeBlockExtractor
import com.example.forge.LocalImageHelper
import com.example.forge.RepoQuantLevel
import com.example.forge.ToroidalRepoSlicer
import com.example.forge.ToroidalRingState
import com.example.forge.ToroidalSliceConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalForgeHumanFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun humanWalkthrough_allFourTabs_mirrorMode_voiceAndToroidalControls() {
        composeRule.waitForIdle()

        // 1. Router Chat tab: voice channels, image adder, mic, routing modes, theme & mirror toggle
        composeRule.onNodeWithTag("voice_channel_standard").assertIsDisplayed()
        composeRule.onNodeWithTag("voice_channel_electricity").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_ambient_hum_button").assertIsDisplayed().performClick() // stop hum cleanly
        composeRule.onNodeWithTag("chat_tts_toggle_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("chat_add_image_button").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_mic_button").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_prompt_input").assertIsDisplayed().performTextInput("Hello LocalForge")
        composeRule.onNodeWithTag("route_chip_ncm_loop").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Toggle theme & Mirror Mode
        composeRule.onNodeWithTag("toggle_theme_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toggle_mirror_mode_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("toggle_mirror_mode_button").performClick()
        composeRule.waitForIdle()

        // 2. App Forge tab: Files, Add Image, Fork Self dialog, Toroidal Slicer controls
        composeRule.onNodeWithTag("nav_app_forge").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("forge_add_image_button").assertIsDisplayed()
        composeRule.onNodeWithTag("forge_new_project_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("forge_fork_self_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Open AI Coder sub-tab & verify Toroidal Repo Slicer chips
        composeRule.onNodeWithTag("forge_tab_2").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("forge_quant_q2_skeleton").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("forge_chop_tops_chip").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("forge_toroid_repost_chip").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 3. Engrams + NCM + Harmony Freq Synth tab (scroll down like a human to reach synth card)
        composeRule.onNodeWithTag("nav_engrams").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("engrams_lazy_list").performScrollToNode(hasTestTag("harmony_play_button"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("harmony_play_button").assertIsDisplayed()
        composeRule.onNodeWithTag("engrams_lazy_list").performScrollToNode(hasTestTag("harmony_preset_electricity"))
        composeRule.onNodeWithTag("harmony_preset_electricity").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("harmony_preset_timewarp").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // 4. GGUF Vault tab
        composeRule.onNodeWithTag("nav_gguf_vault").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vault_import_button").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_catalog_button").assertIsDisplayed()
        composeRule.onNodeWithTag("vault_custom_url_button").assertIsDisplayed()
        composeRule.onNodeWithTag("autotuner_card").assertIsDisplayed()
        composeRule.onNodeWithTag("autotuner_load_any_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun humanWalkthrough_commandTerminal_genes_paidAudit_andLiveUiManifest() {
        composeRule.waitForIdle()

        // Open the app-wide Command Terminal from TopAppBar like a human
        composeRule.onNodeWithTag("open_command_terminal_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Run quick chips for genes and paid_pin=0 audit
        composeRule.onNodeWithTag("terminal_quick_gene_list").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("terminal_quick_paid-audit").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("terminal_quick_ui_show").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Close cleanly back to the main screen
        composeRule.onNodeWithTag("terminal_close_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat_prompt_input").assertIsDisplayed()
    }

    @Test
    fun binaryGgufDeepInspector_parsesRealHeaderKvAndTensorTable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File(context.cacheDir, "synthetic_qwen_test.gguf")
        writeSyntheticGgufV3(tempFile)

        val result = GgufMetadataParser.inspectDeep(tempFile)
        tempFile.delete()

        assertTrue("Valid GGUF expected: ${result.errorMessage}", result.isValidGguf)
        assertEquals(3, result.version)
        assertEquals("qwen2", result.architecture)
        assertEquals("Qwen2.5-Test-1.5B", result.modelName)
        assertEquals("Q4_K_M", result.quantization)
        assertEquals(28, result.blockCount)
        assertEquals(1536, result.embeddingLength)
        assertEquals(12, result.headCount)
        assertEquals(2, result.headCountKv)
        assertEquals(32768, result.nativeContextLength)
        assertTrue(result.hasChatTemplate)
        assertEquals(2, result.tensorTypeHistogram["Q6_K"])
        assertEquals(1, result.tensorTypeHistogram["Q4_K"])
        assertNotNull(result.estimatedKvCacheMbPer1k)
        assertEquals(28.0f, result.estimatedKvCacheMbPer1k!!, 0.2f)
        assertTrue(result.topCapPrecisionNote?.contains("Embd: Q6_K") == true)
    }

    @Test
    fun toroidalRepoSlicer_chopsTops_coresCylinder_quantizesReasoning_andWrapsRing() {
        val bloatedKotlin = buildString {
            appendLine("/*")
            appendLine(" * Multi-line license header")
            appendLine(" * Copyright 2026")
            appendLine(" */")
            appendLine("package com.example.demo")
            repeat(20) { i -> appendLine("import androidx.compose.foundation.layout.Dummy$i") }
            appendLine()
            appendLine("fun unrelatedHelper() {")
            repeat(15) { appendLine("    println(\"noise line\")") }
            appendLine("}")
            appendLine()
            appendLine("fun calculateVoltageDrop(current: Float, resistance: Float): Float {")
            appendLine("    return current * resistance")
            appendLine("}")
        }

        val config = ToroidalSliceConfig(
            quantLevel = RepoQuantLevel.Q4_CYLINDER,
            chopAppleTops = true,
            toroidRepostEnabled = true,
            maxRingSlots = 3
        )
        val packed = ToroidalRepoSlicer.packForForge(
            prompt = "Fix calculateVoltageDrop formula",
            activeFilePath = "app/src/main/java/com/example/demo/Circuit.kt",
            activeFileContent = bloatedKotlin,
            repoFiles = listOf("app/src/main/java/com/example/demo/Other.kt" to "class Other { fun ping() {} }"),
            archMap = "# Map\n- Circuit.kt",
            ringState = ToroidalRingState(),
            config = config
        )

        assertTrue("Expected top-cap bytes chopped", packed.choppedTopChars > 400)
        assertTrue("Matched function must survive cylinder slice", packed.activeFileSlice.contains("calculateVoltageDrop"))
        assertTrue("Unrelated function should be cored", packed.activeFileSlice.contains("[CORED RING]"))

        val rawReasoning = """
            <think>Hmm let me ponder this slowly for 500 words...</think>
            Sure! Here is a step-by-step plan:
            - Update Circuit.kt fun calculateVoltageDrop
            - Keep resistance non-negative
        """.trimIndent()
        val quantPlan = ToroidalRepoSlicer.quantizeReasoningForCoder(rawReasoning)
        assertFalse("Should strip <think> sprawl", quantPlan.contains("ponder"))
        assertFalse("Should chop verbal top filler", quantPlan.startsWith("Sure!"))
        assertTrue(quantPlan.contains("calculateVoltageDrop"))

        var ring = ToroidalRingState()
        repeat(5) { pass ->
            ring = ToroidalRepoSlicer.advanceToroidRing(
                current = ring,
                prompt = "Pass $pass edit",
                quantizedPlan = quantPlan,
                touchedFiles = listOf("Circuit.kt"),
                packed = packed,
                maxSlots = 3
            )
        }
        assertEquals(2, ring.lapCount)
        assertEquals(3, ring.entries.size)
        assertTrue(ring.repostAnchor.isNotBlank())
    }

    @Test
    fun harmonyRelativityMath_and_localImageHelper_workEndToEnd() = runTest {
        assertEquals(1.000f, HarmonySynthState(velocityFractionC = 0.0f).lorentzGamma, 0.005f)
        assertEquals(1.155f, HarmonySynthState(velocityFractionC = 0.5f).lorentzGamma, 0.005f)
        assertEquals(2.294f, HarmonySynthState(velocityFractionC = 0.9f).lorentzGamma, 0.005f)
        assertEquals(7.089f, HarmonySynthState(velocityFractionC = 0.99f).lorentzGamma, 0.02f)
        assertEquals(60f, HarmonyPreset.ELECTRICITY_60HZ.baseHz, 0.01f)

        val ncmNext = NcmCouplingEngine.stepManifold(
            current = NcmState(),
            promptText = "Explain voltage resonance",
            outputText = "Voltage drives current across impedance.",
            recalledEngrams = emptyList(),
            allEngrams = emptyList()
        )
        assertTrue(ncmNext.resonance in 0f..1f)

        // Verify CodeBlockExtractor multi-file parsing
        val patches = CodeBlockExtractor.extract(
            "```kotlin:app/src/main/java/com/example/Test.kt\npackage com.example\nclass Test\n```",
            "Fallback.kt"
        )
        assertEquals(1, patches.size)
        assertEquals("app/src/main/java/com/example/Test.kt", patches.first().relativePath)

        // Verify LocalImageHelper decodes and imports a real PNG image without crashing
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcPng = File(context.cacheDir, "sample_photo.png")
        val bmp = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF22AAEE.toInt())
        FileOutputStream(srcPng).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        bmp.recycle()

        val uri = Uri.fromFile(srcPng)
        val cacheRes = LocalImageHelper.importPickedImageToCache(context, uri, "test_img_1")
        assertTrue("Cache import failed: ${cacheRes.exceptionOrNull()}", cacheRes.isSuccess)
        val summary = cacheRes.getOrThrow()
        assertEquals(64, summary.widthPx)
        assertEquals(48, summary.heightPx)
        assertTrue(summary.toPromptContext().contains("64x48px"))

        val wsDir = File(context.cacheDir, "test_ws").apply { mkdirs() }
        val wsRes = LocalImageHelper.importPickedImageToWorkspace(context, uri, wsDir)
        assertTrue("Workspace import failed: ${wsRes.exceptionOrNull()}", wsRes.isSuccess)
        assertTrue(wsRes.getOrThrow().first.startsWith("assets/"))

        srcPng.delete()
        wsDir.deleteRecursively()
    }

    private fun writeSyntheticGgufV3(file: File) {
        val out = ByteArrayOutputStream()
        fun u32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun u64(v: Long) = out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        fun f32(v: Float) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(v).array())
        fun str(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            u64(b.size.toLong())
            out.write(b)
        }
        fun kvStr(k: String, v: String) { str(k); u32(8); str(v) }
        fun kvU32(k: String, v: Int) { str(k); u32(4); u32(v) }
        fun kvF32(k: String, v: Float) { str(k); u32(6); f32(v) }

        out.write("GGUF".toByteArray(Charsets.US_ASCII))
        u32(3) // version
        u64(3) // tensor count
        u64(9) // kv count

        kvStr("general.architecture", "qwen2")
        kvStr("general.name", "Qwen2.5-Test-1.5B")
        kvU32("general.file_type", 15) // Q4_K_M
        kvU32("qwen2.context_length", 32768)
        kvU32("qwen2.block_count", 28)
        kvU32("qwen2.embedding_length", 1536)
        kvU32("qwen2.attention.head_count", 12)
        kvU32("qwen2.attention.head_count_kv", 2)
        kvStr("tokenizer.chat_template", "{% for m in messages %}{{ m.content }}{% endfor %}")

        // Tensor Info Table: 3 tensors (Q6_K=14, Q4_K=12, Q6_K=14)
        fun tensor(name: String, dims: LongArray, ggmlType: Int, offset: Long) {
            str(name); u32(dims.size); dims.forEach { u64(it) }; u32(ggmlType); u64(offset)
        }
        tensor("token_embd.weight", longArrayOf(1536, 151936), 14, 0L)
        tensor("blk.0.attn_q.weight", longArrayOf(1536, 1536), 12, 1024L)
        tensor("output.weight", longArrayOf(1536, 151936), 14, 2048L)

        file.writeBytes(out.toByteArray())
    }
}
