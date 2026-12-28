package com.example.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Slice3DeltaApplyTest {

    @Test
    fun applyProfileEngramAndForgeDraftPreserveBasePromptAndSaveSnapshot() {
        val base = FreeBeingOverseerState(
            systemPrompt = "ORIGINAL_SYSTEM_PROMPT",
            latestEcosystemSummary = "eco-v1",
            activeVersionTag = "fb-v1.0"
        )

        val profileProp = OverseerCheckpointEngine.stageDeltaProposal(
            kind = "PROFILE",
            title = "Cool Battery Profile",
            summary = "Lower temp and cap output tokens.",
            proposedContent = "ctx=1024;temp=0.6"
        )
        val afterProfile = OverseerCheckpointEngine.applyProposal(base, profileProp)
        assertEquals("ORIGINAL_SYSTEM_PROMPT", afterProfile.systemPrompt)
        assertTrue(afterProfile.activeVersionTag.startsWith("profile-"))
        assertTrue(afterProfile.snapshots.isNotEmpty())

        val engramProp = OverseerCheckpointEngine.stageDeltaProposal(
            kind = "ENGRAM",
            title = "Memory Note",
            summary = "Append beside summary.",
            proposedContent = "user prefers quiet cool mode"
        )
        val afterEngram = OverseerCheckpointEngine.applyProposal(afterProfile, engramProp)
        assertTrue(afterEngram.latestEcosystemSummary.contains("eco-v1"))
        assertTrue(afterEngram.latestEcosystemSummary.contains("user prefers quiet cool mode"))

        val draftProp = OverseerCheckpointEngine.stageDeltaProposal(
            kind = "FORGE_DRAFT",
            title = "UI Patch Idea",
            summary = "Review beside workspace.",
            proposedContent = "// proposed diff"
        )
        val afterDraft = OverseerCheckpointEngine.applyProposal(afterEngram, draftProp)
        assertEquals("ORIGINAL_SYSTEM_PROMPT", afterDraft.systemPrompt)
        assertTrue(afterDraft.lastRecommendedAction.contains("no silent overwrite"))
    }
}
