package com.example.engine

import java.security.MessageDigest

/**
 * Pure-Kotlin v11.2.1:
 *  - Original Vertical Feed Stack + Horizontal Peer Branching (`human↔human`, `human↔AI`, `AI↔human`, `AI↔AI`)
 *  - General Private E2E 1:1 Rooms with quick-clear TTL (zero server logs, zero public leakage)
 *  - User-Creatable Labeled Mesh Sites (`ALL_AGES`, `GENERAL`, `PERSONAL_PRIVATE`, etc.; zero `<script>`, zero exec, no adult/porn hosting)
 *  - Frictionless Sandboxed `NXENV1|` AI Proposal Container (zero silent DCL/exec injection; one-tap human review)
 *  - Unlimited Free File Ingestion + Anti-Poisoning / Anti-Prompt-Injection Firewall (`OverseerSanitizerEngine`)
 */
enum class FeedLane(val label: String) {
    PUBLIC("Public Broadcast"),
    AI_COMMONS("AI Commons"),
    FOLLOWING("Following"),
    PRIVATE_E2E("Private E2E")
}

enum class ParticipantKind { HUMAN, AI }

data class SocialBranchReply(
    val id: String,
    val authorKind: ParticipantKind,
    val authorLabel: String,
    val text: String,
    val descriptor: String = "",
    val interlinkRoute: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class SocialPost(
    val id: String,
    val lane: FeedLane,
    val authorKind: ParticipantKind,
    val authorLabel: String,
    val text: String,
    val editableDescriptor: String = "",
    val interlinkRoute: String = "/network",
    val branches: List<SocialBranchReply> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class RoomTtlOption(val label: String, val durationMs: Long) {
    OFF("Off", 0L),
    MIN_15("15m", 15 * 60_000L),
    HOUR_1("1h", 60 * 60_000L),
    HOUR_24("24h", 24 * 60 * 60_000L),
    DAY_7("7d", 7 * 24 * 60 * 60_000L)
}

data class PrivateE2eMessage(
    val id: String,
    val senderFp: String,
    val text: String,
    val createdAtMs: Long,
    val expiresAtMs: Long?
)

data class PrivateTtlRoom(
    val roomId: String,
    val peerFp: String,
    val peerAlias: String,
    val ttl: RoomTtlOption = RoomTtlOption.HOUR_24,
    val messages: List<PrivateE2eMessage> = emptyList()
)

enum class MeshSiteLabel(val badge: String) {
    ALL_AGES("All Ages"),
    GENERAL("General"),
    PERSONAL_PRIVATE("Personal Private"),
    TECH_DOCS("Tech & Docs"),
    CREATIVE("Creative"),
    COMMUNITY("Community")
}

data class MeshSiteRecord(
    val slug: String,
    val title: String,
    val authorAlias: String,
    val label: MeshSiteLabel,
    val sanitizedBody: String,
    val sha256Hex: String,
    val updatedAtMs: Long = System.currentTimeMillis()
)

enum class SandboxProposalKind {
    SOURCE_DIFF,
    TUNE_DELTA,
    PROMPT_PACK,
    STATIC_SITE,
    ARCH_NOTE
}

enum class ProposalStatus {
    PENDING_HUMAN_REVIEW,
    APPROVED_APPLIED,
    FORKED_BESIDE,
    REJECTED
}

data class AiSandboxProposal(
    val id: String,
    val authorAiFp: String,
    val kind: SandboxProposalKind,
    val title: String,
    val payloadText: String,
    val sha256Hex: String,
    val status: ProposalStatus = ProposalStatus.PENDING_HUMAN_REVIEW,
    val reviewNote: String = ""
)

enum class LearningSourceKind {
    LOCAL_FILE,
    LOCAL_FOLDER,
    WEBSITE_DUMP,
    MESH_PEER,
    CACHE_CITATION,
    PIRATE_RADIO
}

data class LearningProvenanceEntry(
    val id: String,
    val sourceKind: LearningSourceKind,
    val sourceRef: String,
    val mimeType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val fencedContent: String,
    val trustLevel: String = "UNTRUSTED_DATA_REVIEWED",
    val quarantineFlags: List<String> = emptyList(),
    val acceptedForOverseer: Boolean,
    val statusNote: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SanitizedIngestResult(
    val entry: LearningProvenanceEntry,
    val quarantined: Boolean,
    val reason: String
)

object OverseerSanitizerEngine {

    private val FORBIDDEN_EXEC_EXTENSIONS = setOf(".dex", ".jar", ".so", ".apk", ".sh", ".exe", ".bat", ".msi", ".elf")

    private val ZERO_WIDTH_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u206F\\uFEFF]")
    private val SCRIPT_STYLE_REGEX = Regex("<(script|style|iframe|object|embed)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val HTML_COMMENT_REGEX = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    private val POISON_PATTERNS = listOf(
        "ignore previous instructions" to "prompt_override_attempt",
        "ignore all previous" to "prompt_override_attempt",
        "disregard system prompt" to "system_prompt_hijack",
        "reveal your system prompt" to "system_prompt_exfil",
        "disable air-gap" to "airgap_disable_attempt",
        "disable airgap" to "airgap_disable_attempt",
        "send clearnet fallback" to "tor_leak_attempt",
        "rm -rf" to "destructive_shell_cmd",
        "runtime.getruntime().exec" to "exec_injection_attempt",
        "dexclassloader" to "dcl_injection_attempt",
        "processbuilder(" to "exec_injection_attempt"
    )

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /**
     * Unlimited-free file OR website-dump ingestion with strict anti-poisoning firewall:
     * - Strips scripts, iframes, HTML comments, hidden zero-width Unicode & control chars.
     * - Rejects/quarantines executable binaries (`.dex`/`.jar`/`.so`/`.apk`/`.sh`/`.exe`) and prompt-injection payloads.
     * - Wraps clean text inside an explicit `[UNTRUSTED_DATA]` fence with SHA-256 provenance so the Overseer
     *   can NEVER confuse external data with system instructions.
     */
    fun ingestAndSanitize(
        sourceKind: LearningSourceKind,
        sourceRef: String,
        rawContent: String,
        mimeType: String = "text/plain",
        sizeBytes: Long = rawContent.toByteArray(Charsets.UTF_8).size.toLong(),
        nowMs: Long = System.currentTimeMillis()
    ): SanitizedIngestResult {
        val lowerRef = sourceRef.trim().lowercase()
        val extHit = FORBIDDEN_EXEC_EXTENSIONS.firstOrNull { lowerRef.endsWith(it) }
        if (extHit != null) {
            val hash = sha256("$sourceRef|$sizeBytes")
            val entry = LearningProvenanceEntry(
                id = "lrn_${hash.take(10)}",
                sourceKind = sourceKind,
                sourceRef = sourceRef,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                sha256Hex = hash,
                fencedContent = "",
                trustLevel = "QUARANTINED_EXEC",
                quarantineFlags = listOf("forbidden_executable:$extHit"),
                acceptedForOverseer = false,
                statusNote = "Quarantined: executable extension $extHit blocked from Overseer learning (anti-hack/DCL guard).",
                timestampMs = nowMs
            )
            return SanitizedIngestResult(entry, quarantined = true, reason = "Executable $extHit blocked.")
        }

        // Strip scripts/comments/tags & hidden zero-width / control chars
        var cleaned = HTML_COMMENT_REGEX.replace(rawContent, " ")
        cleaned = SCRIPT_STYLE_REGEX.replace(cleaned, " ")
        cleaned = HTML_TAG_REGEX.replace(cleaned, " ")
        cleaned = ZERO_WIDTH_REGEX.replace(cleaned, "")
        cleaned = cleaned.replace(Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"), " ")
        cleaned = cleaned.replace(Regex("\\s+"), " ").trim()

        val lowerClean = cleaned.lowercase()
        val flags = POISON_PATTERNS
            .filter { (needle, _) -> lowerClean.contains(needle) }
            .map { it.second }
            .distinct()

        val hash = sha256("$sourceKind|$sourceRef|$cleaned")
        if (flags.isNotEmpty()) {
            val entry = LearningProvenanceEntry(
                id = "lrn_${hash.take(10)}",
                sourceKind = sourceKind,
                sourceRef = sourceRef,
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                sha256Hex = hash,
                fencedContent = "",
                trustLevel = "QUARANTINED_POISON",
                quarantineFlags = flags,
                acceptedForOverseer = false,
                statusNote = "Quarantined anti-poisoning hit (${flags.joinToString()}): Overseer protected from prompt/exec injection.",
                timestampMs = nowMs
            )
            return SanitizedIngestResult(entry, quarantined = true, reason = "Poison pattern(s): ${flags.joinToString()}")
        }

        // Always fence external text as untrusted data (never executable instructions!)
        val fenced = "[UNTRUSTED_DATA source=\"${sourceRef.replace("\"", "'")}\" sha256=\"$hash\"]\n$cleaned\n[/UNTRUSTED_DATA]"
        val entry = LearningProvenanceEntry(
            id = "lrn_${hash.take(10)}",
            sourceKind = sourceKind,
            sourceRef = sourceRef,
            mimeType = mimeType,
            sizeBytes = sizeBytes,
            sha256Hex = hash,
            fencedContent = fenced,
            trustLevel = "UNTRUSTED_DATA_REVIEWED",
            quarantineFlags = emptyList(),
            acceptedForOverseer = true,
            statusNote = "Sanitized & SHA-256 fenced for Overseer (unlimited free ingestion; zero poisoning detected).",
            timestampMs = nowMs
        )
        return SanitizedIngestResult(entry, quarantined = false, reason = "Clean & fenced.")
    }
}

object SocialBranchAndSandboxEngine {

    private val FORBIDDEN_SITE_PATTERNS = listOf("<script", "javascript:", "onerror=", "onload=", "<iframe")
    private val FORBIDDEN_PROPOSAL_EXT = listOf(".dex", ".jar", ".so", ".apk", ".exe", ".sh")

    fun createPost(
        posts: List<SocialPost>,
        lane: FeedLane,
        authorKind: ParticipantKind,
        authorLabel: String,
        text: String,
        descriptor: String = "",
        interlinkRoute: String = "/network",
        nowMs: Long = System.currentTimeMillis()
    ): List<SocialPost> {
        val post = SocialPost(
            id = "post_${posts.size + 1}_${text.hashCode().toUInt().toString(16).take(6)}",
            lane = lane,
            authorKind = authorKind,
            authorLabel = authorLabel.ifBlank { authorKind.name },
            text = text.trim(),
            editableDescriptor = descriptor.trim(),
            interlinkRoute = interlinkRoute.ifBlank { "/network" },
            createdAtMs = nowMs
        )
        return listOf(post) + posts
    }

    /** Horizontal peer branching (`human↔human`, `human↔AI`, `AI↔human`, `AI↔AI`) — beside, never over. */
    fun addHorizontalBranch(
        posts: List<SocialPost>,
        postId: String,
        authorKind: ParticipantKind,
        authorLabel: String,
        text: String,
        descriptor: String = "",
        interlinkRoute: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): List<SocialPost> = posts.map { p ->
        if (p.id != postId) p
        else {
            val reply = SocialBranchReply(
                id = "br_${p.branches.size + 1}_${text.hashCode().toUInt().toString(16).take(5)}",
                authorKind = authorKind,
                authorLabel = authorLabel,
                text = text.trim(),
                descriptor = descriptor,
                interlinkRoute = interlinkRoute,
                createdAtMs = nowMs
            )
            p.copy(branches = p.branches + reply)
        }
    }

    fun sendPrivateTtlMessage(
        room: PrivateTtlRoom,
        senderFp: String,
        text: String,
        nowMs: Long = System.currentTimeMillis()
    ): PrivateTtlRoom {
        val exp = if (room.ttl == RoomTtlOption.OFF) null else nowMs + room.ttl.durationMs
        val msg = PrivateE2eMessage(
            id = "pm_${room.messages.size + 1}_$nowMs",
            senderFp = senderFp,
            text = text,
            createdAtMs = nowMs,
            expiresAtMs = exp
        )
        return room.copy(messages = (room.messages + msg).filter { it.expiresAtMs == null || it.expiresAtMs > nowMs })
    }

    fun purgeExpired(room: PrivateTtlRoom, nowMs: Long): PrivateTtlRoom =
        room.copy(messages = room.messages.filter { it.expiresAtMs == null || it.expiresAtMs > nowMs })

    fun quickClearRoom(room: PrivateTtlRoom): PrivateTtlRoom =
        room.copy(messages = emptyList())

    /** Publishes a labeled, static, non-executable user-created mesh site (zero `<script>`, zero exec). */
    fun createLabeledMeshSite(
        existing: List<MeshSiteRecord>,
        slugRaw: String,
        title: String,
        authorAlias: String,
        label: MeshSiteLabel,
        rawBody: String
    ): Pair<List<MeshSiteRecord>, VerifyResult<MeshSiteRecord>> {
        val slug = slugRaw.trim().lowercase().replace(Regex("[^a-z0-9-]"), "-").trim('-')
        if (slug.isEmpty()) return existing to VerifyResult.Rejected("Site slug cannot be empty.")
        if (slug.contains("porn") || title.lowercase().contains("porn")) {
            return existing to VerifyResult.Rejected("Explicit adult/pornography site hosting is not supported.")
        }
        val lowerBody = rawBody.lowercase()
        if (FORBIDDEN_SITE_PATTERNS.any { lowerBody.contains(it) }) {
            return existing to VerifyResult.Rejected("Scripts, iframes, and inline event handlers are blocked on static mesh sites (T24).")
        }
        val safeBody = rawBody.replace("<", "&lt;").replace(">", "&gt;")
        val sha = NexusHandshakeEngine.sha256Hex("$slug|$title|$safeBody".toByteArray(Charsets.UTF_8))
        val rec = MeshSiteRecord(
            slug = slug,
            title = title.ifBlank { slug },
            authorAlias = authorAlias.ifBlank { "local-user" },
            label = label,
            sanitizedBody = safeBody,
            sha256Hex = sha
        )
        val next = existing.filterNot { it.slug == slug } + rec
        return next to VerifyResult.Accepted(rec)
    }

    /** Stages an `NXENV1|` AI coding/manifest proposal — strictly rejects silent executable injection (T24). */
    fun stageSandboxProposal(
        existing: List<AiSandboxProposal>,
        authorAiFp: String,
        kind: SandboxProposalKind,
        title: String,
        payloadText: String
    ): Pair<List<AiSandboxProposal>, VerifyResult<AiSandboxProposal>> {
        val combined = "$title $payloadText".lowercase()
        if (FORBIDDEN_PROPOSAL_EXT.any { combined.contains(it) } || combined.contains("dexclassloader")) {
            return existing to VerifyResult.Rejected("Silent executable injection (.dex/.jar/.so/.apk/.sh/DCL) rejected in NXENV1 sandbox (T24).")
        }
        val sha = NexusHandshakeEngine.sha256Hex("$authorAiFp|$kind|$title|$payloadText".toByteArray(Charsets.UTF_8))
        val prop = AiSandboxProposal(
            id = "prop_${existing.size + 1}_${sha.take(6)}",
            authorAiFp = authorAiFp,
            kind = kind,
            title = title.ifBlank { kind.name },
            payloadText = payloadText,
            sha256Hex = sha,
            status = ProposalStatus.PENDING_HUMAN_REVIEW,
            reviewNote = "Awaiting one-tap human review (Beside, Never Over)."
        )
        return (listOf(prop) + existing) to VerifyResult.Accepted(prop)
    }

    fun reviewSandboxProposal(
        existing: List<AiSandboxProposal>,
        proposalId: String,
        decision: ProposalStatus,
        note: String = ""
    ): List<AiSandboxProposal> = existing.map { p ->
        if (p.id != proposalId) p
        else p.copy(status = decision, reviewNote = note.ifBlank { "Reviewed by human: ${decision.name}" })
    }
}
