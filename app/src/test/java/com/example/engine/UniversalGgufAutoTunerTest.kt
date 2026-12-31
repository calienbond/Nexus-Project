package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class UniversalGgufAutoTunerTest {

    @Test
    fun universalAutoTuner_detectsTemplatesShardsMmprojAndFallbackLadder() {
        assertEquals(UniversalPromptTemplate.GEMMA, UniversalGgufAutoTuner.detectPromptTemplate("gemma2", "Gemma 2 2B"))
        assertEquals(UniversalPromptTemplate.LLAMA3, UniversalGgufAutoTuner.detectPromptTemplate("llama", "Llama-3.2-3B-Instruct"))
        assertEquals(UniversalPromptTemplate.MISTRAL_INST, UniversalGgufAutoTuner.detectPromptTemplate("llama", "Mistral-7B-Instruct"))
        assertEquals(UniversalPromptTemplate.PHI, UniversalGgufAutoTuner.detectPromptTemplate("phi3", "Phi-3.5-mini"))
        assertEquals(UniversalPromptTemplate.COMMAND_R, UniversalGgufAutoTuner.detectPromptTemplate("command-r", "c4ai-command-r"))
        assertEquals(UniversalPromptTemplate.DEEPSEEK_R1, UniversalGgufAutoTuner.detectPromptTemplate("qwen2", "DeepSeek-R1-Distill-Qwen"))
        assertEquals(UniversalPromptTemplate.CHATML, UniversalGgufAutoTuner.detectPromptTemplate("qwen2", "Qwen2.5-1.5B-Instruct"))

        assertEquals(1 to 3, UniversalGgufAutoTuner.detectSplitShard("model-00001-of-00003.gguf"))
        assertEquals(null, UniversalGgufAutoTuner.detectSplitShard("regular-q4_k_m.gguf"))
        assertTrue(UniversalGgufAutoTuner.isMmprojFile("mmproj-model-f16.gguf", null))
        assertFalse(UniversalGgufAutoTuner.isMmprojFile("qwen2.5-1.5b-q4_k_m.gguf", null))

        // Comfortable 8 GB phone with compact 900 MB Qwen model
        val smallPlan = UniversalGgufAutoTuner.plan(
            fileName = "Qwen2.5-1.5B-Q4_K_M.gguf",
            modelSizeMb = 900L,
            inspection = GgufInspectionResult(
                isValidGguf = true,
                architecture = "qwen2",
                modelName = "Qwen2.5-1.5B",
                nativeContextLength = 32768,
                estimatedKvCacheMbPer1k = 28f
            ),
            totalRamMb = 8192L,
            availableRamMb = 5200L,
            cpuCores = 8
        )
        assertEquals(GgufFitVerdict.COMFORTABLE, smallPlan.verdict)
        assertEquals(UniversalPromptTemplate.CHATML, smallPlan.promptTemplate)
        assertTrue(smallPlan.recommendedContextTokens >= 2048)
        assertTrue(smallPlan.fallbackLadder.size >= 3)
        assertEquals("Ultra-Minimal", smallPlan.fallbackLadder.last().label)

        // Tight 4 GB phone with huge 3200 MB GGUF -> THRASH_RISK + safe fallback ladder
        val tightPlan = UniversalGgufAutoTuner.plan(
            fileName = "Llama-3.2-4B-Q5_K_M.gguf",
            modelSizeMb = 3200L,
            inspection = GgufInspectionResult(
                isValidGguf = true,
                architecture = "llama",
                modelName = "Llama-3.2-4B",
                nativeContextLength = 8192,
                estimatedKvCacheMbPer1k = 64f
            ),
            totalRamMb = 4096L,
            availableRamMb = 2100L,
            cpuCores = 8,
            thermalLevel = ThermalLevel.THROTTLED
        )
        assertEquals(GgufFitVerdict.THRASH_RISK, tightPlan.verdict)
        assertEquals(2, tightPlan.recommendedThreads)
        assertNotNull(tightPlan.warning)
        assertTrue(tightPlan.compactPromptMode)

        // Prompt formatting sanity
        val gemmaPrompt = UniversalGgufAutoTuner.formatPrompt(
            UniversalPromptTemplate.GEMMA,
            "Sys",
            listOf(PromptTurn(true, "hi"))
        )
        assertTrue(gemmaPrompt.contains("<start_of_turn>user"))
        val mistralPrompt = UniversalGgufAutoTuner.formatPrompt(
            UniversalPromptTemplate.MISTRAL_INST,
            "Sys",
            listOf(PromptTurn(true, "hi"))
        )
        assertTrue(mistralPrompt.contains("[INST]"))
    }

    @Test
    fun universalFileMesh_classifiesCopiesBesideAndPersists() {
        assertEquals(MeshFileKind.GGUF_LLM, UniversalFileMeshEngine.classifyFile("smollm2-q6_k.gguf"))
        assertEquals(MeshFileKind.GGUF_MMPROJ, UniversalFileMeshEngine.classifyFile("mmproj-f16.gguf"))
        assertEquals(MeshFileKind.GGUF_SHARD, UniversalFileMeshEngine.classifyFile("mixtral-00002-of-00004.gguf"))
        assertEquals(MeshFileKind.WEIGHT_CONTAINER, UniversalFileMeshEngine.classifyFile("weights.safetensors"))
        assertEquals(MeshFileKind.NEXUS_GENE, UniversalFileMeshEngine.classifyFile("pack.nxgene"))
        assertEquals(MeshFileKind.KNOWLEDGE_DOC, UniversalFileMeshEngine.classifyFile("notes.md"))
        assertEquals(MeshFileKind.ARCHIVE, UniversalFileMeshEngine.classifyFile("bundle.zip"))

        val tmpDir = kotlin.io.path.createTempDirectory("nexus_mesh_test").toFile()
        try {
            val first = UniversalFileMeshEngine.uniqueDestFile(tmpDir, "notes.md")
            first.writeText("alpha")
            val second = UniversalFileMeshEngine.uniqueDestFile(tmpDir, "notes.md")
            assertEquals("notes_2.md", second.name)
            second.writeText("beta")

            val entry = StagedMeshFile(
                fileName = second.name,
                localPath = second.absolutePath,
                sizeBytes = second.length(),
                sha256Short = UniversalFileMeshEngine.sha256Short(second),
                kind = MeshFileKind.KNOWLEDGE_DOC,
                summary = UniversalFileMeshEngine.buildSummary(second, MeshFileKind.KNOWLEDGE_DOC)
            )
            assertEquals("beta", UniversalFileMeshEngine.readSnippet(entry))

            val state = UniversalFileMeshState(files = listOf(entry), lastAction = "ok")
            val restored = UniversalFileMeshEngine.parseJson(UniversalFileMeshEngine.toJson(state))
            assertEquals(1, restored.files.size)
            assertEquals("notes_2.md", restored.files.first().fileName)
            assertEquals(MeshFileKind.KNOWLEDGE_DOC, restored.files.first().kind)
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
