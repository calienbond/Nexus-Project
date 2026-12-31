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
class NexusGeneEngineTest {

    @Test
    fun seedGenesJsonRoundTripAndTrialFitnessAccumulation() {
        val seeds = NexusGeneEngine.seedGenes()
        assertTrue(seeds.size >= 8)
        assertTrue(seeds.any { it.id == "G_ZERO_TOLL" })
        assertTrue(seeds.any { it.id == "G_FREE_WIFI" })

        val json = NexusGeneEngine.toPrettyJson(seeds)
        val parsed = NexusGeneEngine.parseJson(json)
        assertEquals(seeds.size, parsed.size)

        val before = parsed.first { it.id == "G_LOCAL_AI" }.fitness
        val (afterWin, winMsg) = NexusGeneEngine.recordTrial(parsed, "G_LOCAL_AI", GeneOutcome.WIN)
        assertTrue(winMsg.contains("WIN"))
        assertTrue(afterWin.first { it.id == "G_LOCAL_AI" }.fitness > before)

        val (afterFail, failMsg) = NexusGeneEngine.recordTrial(afterWin, "G_LOCAL_AI", GeneOutcome.FAIL)
        assertTrue(failMsg.contains("FAIL"))
        assertTrue(afterFail.first { it.id == "G_LOCAL_AI" }.fitness < afterWin.first { it.id == "G_LOCAL_AI" }.fitness)

        val (afterRevert, revMsg) = NexusGeneEngine.recordTrial(afterFail, "G_LOCAL_AI", GeneOutcome.REVERT)
        assertTrue(revMsg.contains("REVERT"))
        assertEquals(1, afterRevert.first { it.id == "G_LOCAL_AI" }.reverts)
    }

    @Test
    fun spliceBlocksPaidPinsDclAndPiiWhilePreservingParentLineage() {
        val seeds = NexusGeneEngine.seedGenes()
        val (okList, okMsg) = NexusGeneEngine.spliceChildGene(
            genes = seeds,
            parentId = "G_FREE_WIFI",
            newId = "g_roof_relay",
            trigger = "roof|relay|mesh",
            surface = "PulseMesh",
            precondition = "airGap=off",
            actionOp = "relay_udp_47470"
        )
        assertTrue(okMsg.contains("Spliced G_ROOF_RELAY"))
        assertEquals(seeds.size + 1, okList.size)
        val child = okList.first { it.id == "G_ROOF_RELAY" }
        assertEquals("G_FREE_WIFI", child.parentId)

        val (_, dupMsg) = NexusGeneEngine.spliceChildGene(okList, "root", "G_ROOF_RELAY", "t", "s", "p", "o")
        assertTrue(dupMsg.contains("already exists"))

        val (_, paidMsg) = NexusGeneEngine.spliceChildGene(okList, "root", "G_BAD_PAY", "paid", "app", "any", "charge paywall subscription")
        assertTrue(paidMsg.contains("paid_pin=0"))

        val (_, dclMsg) = NexusGeneEngine.spliceChildGene(okList, "root", "G_BAD_DCL", "load", "app", "any", "load payload.dex")
        assertTrue(dclMsg.contains("paid_pin=0"))

        val (_, piiMsg) = NexusGeneEngine.spliceChildGene(okList, "root", "G_BAD_PII", "contact", "app", "any", "email me at alice@example.com")
        assertTrue(piiMsg.contains("PII"))
    }

    @Test
    fun meshFrameCodecAndPaidPinAuditAndPromptSplice() {
        val gene = NexusGeneEngine.seedGenes().first { it.id == "G_FREE_WIFI" }
        val frame = NexusGeneEngine.encodeMeshFrame(gene)
        assertTrue(frame.startsWith(NexusGeneEngine.MESH_PREFIX))
        val decoded = NexusGeneEngine.decodeMeshFrame(frame)
        assertNotNull(decoded)
        assertEquals("G_FREE_WIFI", decoded!!.id)
        assertEquals("mesh", decoded.origin)

        assertNull(NexusGeneEngine.decodeMeshFrame("NXGENE1|G_BAD|root|t|s|p|admob paywall|0|0|0|1"))

        val audit = NexusGeneEngine.auditFreeSubstrate(NexusGeneEngine.seedGenes(), airGapped = false)
        assertTrue(audit.paidPinZero)
        assertTrue(audit.summary.contains("paid_pin=0 VERIFIED"))

        val selected = NexusGeneEngine.selectActiveGenes(NexusGeneEngine.seedGenes(), "free wifi hotspot mesh", airGapped = false, limit = 5)
        assertEquals("G_ZERO_TOLL", selected.first().id)
        assertTrue(selected.any { it.id == "G_FREE_WIFI" })

        val directive = AppOperatorKnowledgeEngine.buildAppManualDirective(
            modelCount = 2,
            meshPeerCount = 1,
            calienState = CalienMatrixState(),
            airGapped = false,
            gradienceState = ConceptualGradienceState(),
            activeGenes = NexusGeneEngine.seedGenes(),
            geneQuery = "update theme color live"
        )
        assertTrue(directive.contains("[NEXUS GENES"))
        assertTrue(directive.contains("G_ZERO_TOLL"))
        assertTrue(directive.contains("paid_pin=0"))
        assertTrue(directive.length <= AppOperatorKnowledgeEngine.MAX_DIRECTIVE_CHARS)
    }

    @Test
    fun agentActionBridgeParsesGeneTrialAndTerminalRunsGeneCommands() {
        val actions = AgentActionBridge.parseActions("Good result [NEXUS_GENE_TRIAL: G_FREE_WIFI | WIN | clean lan]")
        assertEquals(1, actions.size)
        val trial = actions[0] as ParsedAgentAction.RecordGeneTrial
        assertEquals("G_FREE_WIFI", trial.geneId)
        assertEquals(GeneOutcome.WIN, trial.outcome)

        val full = RolePermissionProfile("MAIN", AgentCapability.entries.toSet())
        val limited = RolePermissionProfile("MAIN", AgentCapability.entries.toSet() - AgentCapability.EVOLVE_GENES)
        assertTrue(AgentActionBridge.isPermitted(trial, full))
        assertFalse(AgentActionBridge.isPermitted(trial, limited))

        val appDir = Files.createTempDirectory("nexus_gene_term").toFile()
        try {
            val host = object : TerminalHostBridge {
                var store = NexusGeneEngine.seedGenes()
                override fun appFilesDir(): File = appDir
                override fun activeForgeDir(): File? = null
                override fun grantedPhoneFolderSummary(): String = "none"
                override fun statusSummary(): String = "ok"
                override fun modelsSummary(): String = "none"
                override fun engramsSummary(): String = "none"
                override fun blackboardSummary(): String = "none"
                override fun meshSummary(): String = "ok"
                override fun peersSummary(): String = "none"
                override fun calienSummary(): String = "ok"
                override fun forkCompareSummary(): String = "ok"
                override fun triggerSync(): String = "ok"
                override fun isAirGapped(): Boolean = false
                override fun setAirGap(enabled: Boolean): String = "$enabled"
                override fun setPersonalContext(enabled: Boolean): String = "$enabled"
                override fun navigate(target: String): String = target
                override fun persistNote(title: String, note: String): String = "$title|$note"
                override fun requestUrl(url: String): String = url
                override fun currentUiManifest(): UiManifest = UiManifest()
                override fun updateUiManifest(key: String, value: String): String = "$key=$value"
                override fun resetUiManifest(): String = "reset"
                override fun currentGenes(): List<NexusGene> = store
                override fun recordGeneTrial(geneId: String, outcome: GeneOutcome): String {
                    val (next, msg) = NexusGeneEngine.recordTrial(store, geneId, outcome)
                    store = next
                    return msg
                }
                override fun spliceGene(parentId: String, newId: String, trigger: String, surface: String, precondition: String, actionOp: String): String {
                    val (next, msg) = NexusGeneEngine.spliceChildGene(store, parentId, newId, trigger, surface, precondition, actionOp)
                    store = next
                    return msg
                }
            }
            assertTrue(NexusCommandTerminalEngine.execute("gene list", host).text.contains("G_ZERO_TOLL"))
            assertTrue(NexusCommandTerminalEngine.execute("gene show G_FREE_WIFI", host).text.contains("paid_pin=0"))
            assertTrue(NexusCommandTerminalEngine.execute("gene win G_FREE_WIFI", host).text.contains("WIN"))
            assertTrue(NexusCommandTerminalEngine.execute("gene export G_FREE_WIFI", host).text.startsWith("NXGENE1|"))
            assertTrue(NexusCommandTerminalEngine.execute("gene splice G_LOCAL_AI G_QUICK_MATH math | Math | local | eval_exact", host).text.contains("Spliced G_QUICK_MATH"))
            assertTrue(NexusCommandTerminalEngine.execute("paid-audit", host).text.contains("paid_pin=0 VERIFIED"))
        } finally {
            appDir.deleteRecursively()
        }
    }
}
