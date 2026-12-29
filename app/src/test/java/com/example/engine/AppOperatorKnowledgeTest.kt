package com.example.engine

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppOperatorKnowledgeTest {

    @Test
    fun appManualDirectiveCoversAllSurfacesInvariantsAndStaysCompact() {
        val matrix = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        val directive = AppOperatorKnowledgeEngine.buildAppManualDirective(
            modelCount = 3,
            meshPeerCount = 2,
            calienState = matrix,
            airGapped = false,
            gradienceState = ConceptualGradienceState(sharePersonalToLocalAi = true, shareGradienceAcrossMesh = true)
        )
        assertTrue("Directive exceeded compact budget: ${directive.length}", directive.length <= AppOperatorKnowledgeEngine.MAX_DIRECTIVE_CHARS)
        assertTrue(directive.contains("Router Chat"))
        assertTrue(directive.contains("Mirror Mode"))
        assertTrue(directive.contains("Vault"))
        assertTrue(directive.contains("Forge"))
        assertTrue(directive.contains("CALIEN1|SYNC|"))
        assertTrue(directive.contains("toll=0"))
        assertTrue(directive.contains("ext=0"))
        assertTrue(directive.contains("exit=1"))
        assertTrue(directive.contains("∅U="))
        assertTrue(directive.contains("Being/Tool context"))
        assertTrue(directive.contains("Possibility-fork reasoning"))
        assertTrue(directive.contains("CONSENTED-MESH-GRADIENCE"))
    }

    @Test
    fun comparePossibilityForksKeepsOpenAlternativesAndBlocksExtractive() {
        val matrix = CalienBeaconMatrixEngine.stepHorizon(CalienMatrixState())
        val forks = AppOperatorKnowledgeEngine.defaultIntegrationForks(
            calienState = matrix,
            meshPeerCount = 2,
            modelCount = 2
        )
        val report = AppOperatorKnowledgeEngine.comparePossibilityForks(forks)
        assertEquals(4, report.ranked.size)
        assertTrue("Expected at least 2 coexisting open forks", report.topCoexistingCount >= 2)
        val blocked = report.ranked.filter { !it.admissible }
        assertEquals(1, blocked.size)
        assertEquals("fork_closed_toll_guard", blocked.first().fork.id)
        assertTrue(blocked.first().blockers.contains("toll!=0"))
        assertTrue(blocked.first().blockers.contains("ext!=0"))
        assertTrue(blocked.first().blockers.contains("exit=0"))
        assertTrue("Blocked fork must rank last", report.ranked.last().fork.id == "fork_closed_toll_guard")
        assertTrue(report.promptSnippet.contains("BLOCKED"))
        assertTrue(report.promptSnippet.contains("Var(ω)>0"))
    }

    @Test
    fun evaluateCustomForkDetectsIntegrationSurfaceAndGuardViolations() {
        val matrix = CalienMatrixState()

        val clean = AppOperatorKnowledgeEngine.evaluateCustomFork(
            proposalText = "Reversible calien router bridge with zero toll to add notes beside",
            calienState = matrix
        )
        assertTrue(clean.tollFree)
        assertFalse(clean.extractive)
        assertTrue(clean.preservesExit)
        assertTrue(clean.integrationSurface.contains("CALIEN1|SYNC|"))
        assertTrue(clean.integrationSurface.contains("Router Chat"))
        assertEquals(EpistemicGrade.INFERENCE, clean.grade)

        val blocked = AppOperatorKnowledgeEngine.evaluateCustomFork(
            proposalText = "Add paywall toll and lock-in users contacting dev@example.com",
            calienState = matrix
        )
        assertFalse(blocked.tollFree)
        assertTrue(blocked.extractive)
        assertFalse(blocked.preservesExit)
        val evaluated = AppOperatorKnowledgeEngine.comparePossibilityForks(listOf(clean, blocked))
        assertTrue(evaluated.ranked.first().admissible)
        assertFalse(evaluated.ranked.last().admissible)
    }

    @Test
    fun prepareGradienceShareEnforcesConsentAirGapAndPiiGuard() {
        val matrix = CalienMatrixState()

        val noConsent = AppOperatorKnowledgeEngine.prepareGradienceShare(
            state = ConceptualGradienceState(shareGradienceAcrossMesh = false),
            calienState = matrix,
            originId = "node-a",
            airGapped = false
        )
        assertTrue(noConsent is GradienceShareResult.Blocked)

        val gapped = AppOperatorKnowledgeEngine.prepareGradienceShare(
            state = ConceptualGradienceState(shareGradienceAcrossMesh = true),
            calienState = matrix,
            originId = "node-a",
            airGapped = true
        )
        assertTrue(gapped is GradienceShareResult.Blocked)

        val withPii = AppOperatorKnowledgeEngine.prepareGradienceShare(
            state = ConceptualGradienceState(shareGradienceAcrossMesh = true),
            calienState = matrix,
            originId = "node-a",
            airGapped = false,
            optionalNote = "reach me at test@example.com"
        )
        assertTrue(withPii is GradienceShareResult.Blocked)
        assertTrue((withPii as GradienceShareResult.Blocked).piiViolation)

        val clean = AppOperatorKnowledgeEngine.prepareGradienceShare(
            state = ConceptualGradienceState(shareGradienceAcrossMesh = true),
            calienState = matrix,
            originId = "node-a",
            airGapped = false,
            optionalNote = "build and add with zero toll"
        )
        assertTrue(clean is GradienceShareResult.Ready)
        val ready = clean as GradienceShareResult.Ready
        assertTrue(ready.wireFrame.startsWith(CalienHorizontalSyncEngine.SYNC_PREFIX))
        assertTrue(ready.wireFrame.contains("toll=0"))
        assertTrue(ready.wireFrame.contains("ext=0"))
        assertTrue(ready.wireFrame.contains("exit=1"))
    }

    @Test
    fun gradiencePrefsRoundTripAtomically() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val original = ConceptualGradienceState(
            sharePersonalToLocalAi = false,
            shareGradienceAcrossMesh = true,
            blockedPiiCount = 2,
            sharedCount = 5
        )
        NexusPersistentStateStore.saveGradiencePrefs(context, original)
        val loaded = NexusPersistentStateStore.loadGradiencePrefs(context)
        assertFalse(loaded.sharePersonalToLocalAi)
        assertTrue(loaded.shareGradienceAcrossMesh)
        assertEquals(2, loaded.blockedPiiCount)
        assertEquals(5, loaded.sharedCount)
    }
}
