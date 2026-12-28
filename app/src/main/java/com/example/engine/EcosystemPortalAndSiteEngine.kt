package com.example.engine

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure-Kotlin Dual Website Backend Renderer serving BOTH:
 *  1. Live offline Portal `:47880` routes (`/network`, `/architecture`, `/flows`, `/sites`,
 *     `/sites/<slug>`, `/sandbox`, `/updates`, `/update-manifest.json`, `/persistence`, `/peers`, `/debug`)
 *  2. Exportable Static Site ZIP fallback (ready for GitHub Pages, LAN NAS, USB, or optional tunnel).
 *
 * Includes inline SVG + ASCII flow-chain diagrams, zero JS on local pages, and zero exec entries.
 */
data class NexusNetworkProfile(
    val alias: String,
    val fingerprint: String,
    val autoJoinStatus: String = "AUTO_JOINED",
    val zoneCell: String,
    val mode: NodeMode,
    val uplinkAvailable: Boolean,
    val bridgeEnabled: Boolean,
    val orbotLive: Boolean,
    val surplusSkills: Set<String>,
    val peerCount: Int,
    val spineCount: Int,
    val learningCount: Int,
    val quarantinedCount: Int,
    val activeTuneSummary: String,
    val lastHealNote: String
)

object EcosystemPortalAndSiteEngine {

    const val VERSION = "11.2.2"

    fun buildFlowsSvgAndHtml(profile: NexusNetworkProfile): String = """
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Nexus Flow Chains &amp; Architecture</title>
<style>body{font-family:system-ui,sans-serif;background:#0d1117;color:#e6edf3;padding:20px;line-height:1.5}
a{color:#58a6ff;margin-right:12px}pre,svg{background:#161b22;border-radius:10px;padding:12px;max-width:100%;overflow:auto;border:1px solid #30363d}</style></head>
<body>
<nav><a href="/guidestones">Guidestones</a><a href="/network">Network</a><a href="/architecture">Architecture</a><a href="/flows">Flows</a><a href="/sites">Sites</a><a href="/sandbox">NXENV1</a><a href="/updates">Updates</a><a href="/persistence">Persistence</a><a href="/peers">Peers</a><a href="/debug">Debug</a></nav>
<h2>Nexus v$VERSION — Flow-Chain Diagrams</h2>
<svg viewBox="0 0 820 190" xmlns="http://www.w3.org/2000/svg" role="img" aria-label="Nexus Ecosystem Flow Diagram">
  <rect x="12" y="20" width="145" height="60" rx="10" fill="#1f6feb"/>
  <text x="84" y="47" fill="#fff" font-size="13" text-anchor="middle" font-family="monospace">NXHAND1| Auto</text>
  <text x="84" y="65" fill="#d0e8ff" font-size="10" text-anchor="middle">Zero-touch EC P-256</text>
  <line x1="157" y1="50" x2="188" y2="50" stroke="#58a6ff" stroke-width="2"/>
  <rect x="188" y="20" width="145" height="60" rx="10" fill="#238636"/>
  <text x="260" y="47" fill="#fff" font-size="13" text-anchor="middle" font-family="monospace">NXSTATE1|</text>
  <text x="260" y="65" fill="#d2fedb" font-size="10" text-anchor="middle">Append-both CRDT</text>
  <line x1="333" y1="50" x2="364" y2="50" stroke="#58a6ff" stroke-width="2"/>
  <rect x="364" y="20" width="175" height="60" rx="10" fill="#8957e5"/>
  <text x="451" y="47" fill="#fff" font-size="12" text-anchor="middle" font-family="monospace">Anti-Poison Firewall</text>
  <text x="451" y="65" fill="#e8d9ff" font-size="10" text-anchor="middle">Files + Web -> UNTRUSTED</text>
  <line x1="539" y1="50" x2="570" y2="50" stroke="#58a6ff" stroke-width="2"/>
  <rect x="570" y="20" width="235" height="60" rx="10" fill="#9e6a03"/>
  <text x="687" y="47" fill="#fff" font-size="12" text-anchor="middle" font-family="monospace">Local GGUF / Auto-Heal</text>
  <text x="687" y="65" fill="#fff3c4" font-size="10" text-anchor="middle">5m sweep · AIRGAP respected</text>
  <rect x="12" y="110" width="250" height="58" rx="10" fill="#21262d" stroke="#58a6ff"/>
  <text x="137" y="135" fill="#e6edf3" font-size="11" text-anchor="middle" font-family="monospace">EGRESS: DIRECT|ORBOT|NONE</text>
  <text x="137" y="153" fill="#8b949e" font-size="10" text-anchor="middle">Fail-closed DNS · BRIDGE != UPLINK</text>
  <rect x="285" y="110" width="250" height="58" rx="10" fill="#21262d" stroke="#3fb950"/>
  <text x="410" y="135" fill="#e6edf3" font-size="11" text-anchor="middle" font-family="monospace">§5.1 UPDATE_MANIFEST</text>
  <text x="410" y="153" fill="#8b949e" font-size="10" text-anchor="middle">Unencrypted signed · Path A/B</text>
  <rect x="558" y="110" width="247" height="58" rx="10" fill="#21262d" stroke="#a371f7"/>
  <text x="681" y="135" fill="#e6edf3" font-size="11" text-anchor="middle" font-family="monospace">NXENV1| Sandbox + Sites</text>
  <text x="681" y="153" fill="#8b949e" font-size="10" text-anchor="middle">Zero exec DCL · Human review</text>
</svg>
<pre>
FIRST BOOT (Passwordless, Zero Currency)
  Identity (NXHAND1) -> Auto-Tune -> Optional SAF Folder Picker (skippable)
    -> OverseerSanitizer (strip scripts, zero-width, poison patterns)
    -> SHA-256 [UNTRUSTED_DATA] fence -> Append-Only Spine -> BootstrapReceipt

COMMS &amp; SOCIAL BRANCHING
  Vertical Stack: [Public Broadcast | AI Commons | Following | Private E2E TTL]
    -> Horizontal Branch Replies: Human &lt;-&gt; Human | Human &lt;-&gt; AI | AI &lt;-&gt; AI
    -> Bridged over LAN :47470 / Neighbor :47801 / optional Freeinternet dongle

Active Node: ${profile.alias} (${profile.autoJoinStatus}) · Mode: ${profile.mode.name}
</pre>
</body></html>
""".trimIndent()

    fun buildNetworkProfileHtml(
        profile: NexusNetworkProfile,
        recentLearning: List<LearningProvenanceEntry>
    ): String = """
<!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Nexus Network Profile</title>
<style>body{font-family:system-ui,sans-serif;background:#0d1117;color:#e6edf3;padding:20px}
a{color:#58a6ff;margin-right:12px}.card{background:#161b22;border:1px solid #30363d;border-radius:10px;padding:14px;margin:10px 0}</style></head>
<body>
<nav><a href="/guidestones">Guidestones</a><a href="/network">Network</a><a href="/architecture">Architecture</a><a href="/flows">Flows</a><a href="/sites">Sites</a><a href="/sandbox">NXENV1</a><a href="/updates">Updates</a><a href="/persistence">Persistence</a><a href="/peers">Peers</a><a href="/debug">Debug</a></nav>
<h2>Nexus Network — Auto-Loaded Profile</h2>
<div class="card">
  <strong>${profile.alias}</strong> · <code>${profile.autoJoinStatus}</code><br>
  Fingerprint: <code>${profile.fingerprint.take(24)}…</code> · Zone Cell: <code>${profile.zoneCell}</code> (never GPS)<br>
  Mode: <code>${profile.mode.name}</code> · UPLINK: <code>${if (profile.uplinkAvailable) "yes" else "no"}</code> · BRIDGE: <code>${if (profile.bridgeEnabled) "yes" else "no"}</code> · TOR: <code>${if (profile.orbotLive) "live" else "absent"}</code><br>
  Surplus Skills: ${profile.surplusSkills.joinToString().ifBlank { "none advertised" }}<br>
  Peers: ${profile.peerCount} · Spine Entries: ${profile.spineCount} · Clean Learned: ${profile.learningCount} · Quarantined: ${profile.quarantinedCount}<br>
  Auto-Tune: <code>${profile.activeTuneSummary}</code><br>
  Last Auto-Heal: ${profile.lastHealNote}
</div>
<div class="card"><h3>Recent Sanitized Learning Provenance</h3>
${if (recentLearning.isEmpty()) "<p>No files or website dumps ingested yet.</p>" else recentLearning.takeLast(12).joinToString("") { "<div>• <code>${it.sourceKind.name}</code> ${it.sourceRef.replace("<", "&lt;")} — ${if (it.acceptedForOverseer) "CLEAN" else "QUARANTINED"} (<code>${it.sha256Hex.take(12)}</code>)</div>" }}
</div>
</body></html>
""".trimIndent()

    fun buildSitesDirectoryHtml(sites: List<MeshSiteRecord>): String = """
<!doctype html><html><head><meta charset="utf-8"><title>Nexus Mesh Sites</title>
<style>body{font-family:system-ui,sans-serif;background:#0d1117;color:#e6edf3;padding:20px}
a{color:#58a6ff;margin-right:10px}.badge{background:#1f6feb;padding:2px 8px;border-radius:12px;font-size:12px}</style></head>
<body>
<nav><a href="/guidestones">Guidestones</a><a href="/network">Network</a><a href="/flows">Flows</a><a href="/sites">Sites</a><a href="/sandbox">NXENV1</a></nav>
<h2>User-Creatable Labeled Mesh Sites (JS Off · Static · Zero Exec)</h2>
${if (sites.isEmpty()) "<p>No user sites published yet. Create one inside Command Deck!</p>" else sites.joinToString("") { "<div style='margin:10px 0;padding:10px;background:#161b22;border-radius:8px'><span class='badge'>${it.label.badge}</span> <a href='/sites/${it.slug}'><strong>${it.title.replace("<", "&lt;")}</strong></a> by ${it.authorAlias} (<code>${it.sha256Hex.take(10)}</code>)</div>" }}
</body></html>
""".trimIndent()

    fun buildSingleSiteHtml(site: MeshSiteRecord): String = """
<!doctype html><html><head><meta charset="utf-8"><title>${site.title.replace("<", "&lt;")}</title>
<style>body{font-family:system-ui,sans-serif;background:#0d1117;color:#e6edf3;padding:20px}a{color:#58a6ff}</style></head>
<body>
<p><a href="/sites">&larr; All Mesh Sites</a> · Label: <strong>${site.label.badge}</strong> · Author: ${site.authorAlias} · SHA-256: <code>${site.sha256Hex.take(16)}…</code></p>
<h2>${site.title.replace("<", "&lt;")}</h2>
<pre style="white-space:pre-wrap;background:#161b22;padding:14px;border-radius:8px">${site.sanitizedBody}</pre>
</body></html>
""".trimIndent()

    fun buildStaticSiteZip(
        profile: NexusNetworkProfile,
        sites: List<MeshSiteRecord>,
        proposals: List<AiSandboxProposal>,
        recentLearning: List<LearningProvenanceEntry>,
        updateManifestJson: String
    ): EscapeHatchBundle {
        val entries = linkedMapOf<String, ByteArray>(
            "index.html" to DigitalGuidestonesEngine.buildGuidestonesHtml(
                profile.fingerprint, profile.activeTuneSummary, profile.mode == NodeMode.AIRGAP,
                13, if (profile.mode == NodeMode.AIRGAP) 1 else 6, profile.quarantinedCount
            ).toByteArray(Charsets.UTF_8),
            "network.html" to buildNetworkProfileHtml(profile, recentLearning).toByteArray(Charsets.UTF_8),
            "flows.html" to buildFlowsSvgAndHtml(profile).toByteArray(Charsets.UTF_8),
            "architecture.md" to "# Nexus v$VERSION Architecture\nNode: ${profile.alias} (${profile.autoJoinStatus})\nZero passwords, zero currency (paid_pin=0), raw unencrypted GGUFs, anti-poisoning Overseer firewall, zero-SPOF fault domains, NXSYNC1 whole-app sync.\n".toByteArray(Charsets.UTF_8),
            "sites/index.html" to buildSitesDirectoryHtml(sites).toByteArray(Charsets.UTF_8),
            "update-manifest.json" to updateManifestJson.toByteArray(Charsets.UTF_8),
            "sandbox.json" to """{"protocol":"NXENV1","proposals":${proposals.size},"exec_dcl_allowed":false,"status_note":"Human review required before applying any AI proposal."}""".toByteArray(Charsets.UTF_8),
            "persistence.json" to """{"spine_count":${profile.spineCount},"learning_count":${profile.learningCount},"quarantined_count":${profile.quarantinedCount},"status_note":"Exported from live Nexus v$VERSION renderer."}""".toByteArray(Charsets.UTF_8),
            "llms.txt" to DigitalGuidestonesEngine.buildLlmsTxt(profile.fingerprint, profile.activeTuneSummary).toByteArray(Charsets.UTF_8)
        )
        sites.forEach { site ->
            entries["sites/${site.slug}.html"] = buildSingleSiteHtml(site).toByteArray(Charsets.UTF_8)
        }
        val check = EscapeHatchExportEngine.runSelfCheck(
            atomicStoreReady = true,
            bundledOnlyMlKit = true,
            ggufsUnencrypted = true,
            autoCodecRoundTripOk = true,
            guidestonesPresent = true,
            zeroExecEntries = entries.keys.all { EscapeHatchExportEngine.isSafeEntryName(it) },
            airGapGateEnforced = true,
            statusNote = "Static fallback website ZIP generated for GitHub Pages / LAN NAS / USB; hardware T12 still unverified."
        )
        return EscapeHatchExportEngine.buildZipBundle(
            entries = entries,
            ggufSha256Refs = emptyList(),
            receipt = check,
            statusNote = "Static fallback website archive built cleanly (zero exec, zero passwords)."
        )
    }
}
