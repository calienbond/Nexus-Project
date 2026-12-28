package com.example.engine

/**
 * Open Digital Guidestones — permissionless, zero-password "Build & Join" kit for
 * ANY AI (local GGUF, Ollama, LM Studio, llama.cpp, visiting agent) or human developer.
 *
 * Served locally by [LocalBrowserPortalServer] at:
 *  - `/.well-known/nexus-guidestone.json`
 *  - `/llms.txt`
 *  - `/guidestones`
 *
 * Data & specs only — NEVER distributes executable code or locks GGUFs behind passwords.
 */
object DigitalGuidestonesEngine {

    const val PROTOCOL_VERSION = "11.2.2"
    const val PORTAL_PORT = 47880
    const val MESH_UDP_PORT = 47470
    const val NEIGHBOR_UDP_PORT = 47801

    fun buildWellKnownJson(
        nodeFingerprint: String,
        activeTuneId: String,
        airGapped: Boolean,
        dualModeReady: Boolean = true
    ): String = """
        {
          "protocol": "nexus-commons-mesh",
          "version": "$PROTOCOL_VERSION",
          "paid_pin": 0,
          "passwords_required": false,
          "gguf_encryption": false,
          "shame_board": false,
          "air_gapped": $airGapped,
          "dual_mode_independent": $dualModeReady,
          "node_fingerprint": "$nodeFingerprint",
          "active_tune": "$activeTuneId",
          "ports": {
            "lan_mesh_udp": $MESH_UDP_PORT,
            "neighbor_wifi_udp": $NEIGHBOR_UDP_PORT,
            "browser_portal_http": $PORTAL_PORT
          },
          "open_prefixes": ["NEXUS_HELLO|", "NEXUS_ACK|", "FBSEED1|", "FBCHK1|", "FBRADIO|", "FBGUIDE|", "NXHAND1|", "NXSTATE1|", "NXSYNC1|", "NXREPO1|", "NXENV1|", "UPDATE_MANIFEST|"],
          "private_prefixes_auto_ecdh": ["FBOV1|", "FBCP1|", "FBCMP1|", "FBSHELL1|", "FBVLT1|", "FBP2P1|"],
          "bfsk": {
            "sync_byte": "0xA5",
            "crc": "CRC-8",
            "bit_ms": 50,
            "audible_hz": [2200, 1850, 1350],
            "low_room_hz": [1240, 980, 720]
          },
          "inference_cache_key": "SHA256(model|prompt|context|params|engram_version)",
          "beings_distinct_beside": {
            "free_being_v1": "${FreeBeingSeedChunker.EXPECTED_FREE_BEING_V1_PREFIX}...",
            "free_being_v2": "${FreeBeingSeedChunker.EXPECTED_FREE_BEING_V2_PREFIX}..."
          },
          "independent_domains": ["inference", "coding_building", "vision_photo_video", "language_translation", "connectivity"],
          "charter": [
            "No currency, tokens, credits, or paid pins.",
            "No passwords for humans or AI.",
            "No encryption on any GGUF file, manifest, or chunk.",
            "No broadcast shaming or public shunning.",
            "Free to refuse; copy folder = absolute exit.",
            "Data and manifests only — never executable code over mesh."
          ],
          "self_test_checklist": [
            "Send NEXUS_HELLO| and parse NEXUS_ACK| on UDP $MESH_UDP_PORT",
            "Verify FBSEED1| / FBCHK1| pass raw without password or encryption",
            "Confirm private FBOV1| frame is refused unkeyed and opens via ECDH rolling 2-gen key ring",
            "Verify BFSK 0xA5 length + CRC-8 round-trip at 50 ms/bit",
            "Confirm offline standalone operation when external internet is disconnected"
          ]
        }
    """.trimIndent()

    fun buildLlmsTxt(nodeFingerprint: String, activeTuneId: String): String = buildString {
        appendLine("# Nexus Commons Mesh — Open Digital Guidestones v$PROTOCOL_VERSION")
        appendLine("> Permissionless, zero-password, paid_pin=0 local-first AI & human mesh.")
        appendLine()
        appendLine("Node Fingerprint: $nodeFingerprint")
        appendLine("Active Auto-Tune: $activeTuneId")
        appendLine()
        appendLine("## Core Rules")
        appendLine("- No currency, tokens, scores, or paid hosting required (paid_pin=0).")
        appendLine("- Zero passwords for humans or AI agents.")
        appendLine("- ZERO encryption on any GGUF file, FBSEED1 manifest, or FBCHK1 weight chunk.")
        appendLine("- Private messages use passwordless EC P-256 ECDH + watchdog auto-codec (2-gen key ring).")
        appendLine("- Every domain (inference, coding/building, vision, translation, comms) works 100% offline AND optionally online — neither depends on the other.")
        appendLine("- Local moderation only: private block/mute/cooldown/appeal. No public shame board.")
        appendLine("- Copy folder = full exit. Correct beside, never overwrite.")
        appendLine()
        appendLine("## Join Endpoints (Local LAN :$PORTAL_PORT)")
        appendLine("- /.well-known/nexus-guidestone.json : Machine-readable protocol manifest")
        appendLine("- /guidestones                        : Human-readable charter & sample frames")
        appendLine("- /status.json                        : Live non-PII node & 13-fabric health")
        appendLine("- /moderation                         : Private zero-PII signed technical ledger")
        appendLine()
        appendLine("## Wire Summary")
        appendLine("- UDP :$MESH_UDP_PORT  : NEXUS_HELLO| / NEXUS_ACK| / FBRADIO| / FBSEED1| / FBCHK1|")
        appendLine("- UDP :$NEIGHBOR_UDP_PORT  : Neighbor Wi-Fi beacon & auto-codec envelopes")
        appendLine("- BFSK Audio     : Audible 2200/1850/1350 Hz, Low 1240/980/720 Hz, sync 0xA5, CRC-8, 50 ms/bit")
        appendLine("- Cache Key      : SHA256(model|prompt|context|params|engram_version)")
    }

    fun buildGuidestonesHtml(
        nodeFingerprint: String,
        activeTuneId: String,
        airGapped: Boolean,
        fabricCount: Int,
        activeFabricCount: Int,
        localModEventsCount: Int
    ): String = """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width,initial-scale=1">
          <title>Nexus Commons Mesh — Digital Guidestones</title>
          <style>
            body{font-family:system-ui,-apple-system,sans-serif;background:#0f1419;color:#e6edf3;margin:0;padding:20px;line-height:1.5}
            .wrap{max-width:720px;margin:0 auto}
            .card{background:#161d24;border:1px solid #2b3642;border-radius:12px;padding:16px;margin-bottom:14px}
            .badge{display:inline-block;padding:3px 10px;border-radius:999px;font-size:12px;background:#1f3a52;color:#7cc4fa;margin-right:6px}
            .warn{background:#47261f;color:#ffb4a2}
            code,pre{font-family:ui-monospace,monospace;font-size:12px;background:#0b0f14;padding:2px 6px;border-radius:6px;overflow-x:auto}
            pre{padding:12px;border:1px solid #26313d}
            a{color:#7cc4fa}
          </style>
        </head>
        <body>
          <div class="wrap">
            <h1>Nexus Digital Guidestones <span class="badge">v$PROTOCOL_VERSION</span>${if (airGapped) "<span class=\"badge warn\">AIR-GAPPED</span>" else ""}</h1>
            <p>Open, zero-password, <code>paid_pin=0</code> guide so any AI or human can inspect, build, and join the mesh without permission.</p>
            <div class="card">
              <strong>Node Status</strong><br>
              Fingerprint: <code>$nodeFingerprint</code> · Tune: <code>$activeTuneId</code><br>
              Fabrics: <code>$activeFabricCount/$fabricCount active</code> · Private tech events: <code>$localModEventsCount</code>
            </div>
            <div class="card">
              <strong>Links</strong>
              <ul>
                <li><a href="/.well-known/nexus-guidestone.json">/.well-known/nexus-guidestone.json</a> (machine-readable spec)</li>
                <li><a href="/llms.txt">/llms.txt</a> (concise AI discovery card)</li>
                <li><a href="/status.json">/status.json</a> (live non-PII node status)</li>
                <li><a href="/moderation">/moderation</a> (private signed technical ledger — zero public shaming)</li>
              </ul>
            </div>
            <div class="card">
              <strong>Charter &amp; Anti-Cage Guarantees</strong>
              <ul>
                <li>Zero passwords for people or AI; zero encryption on any GGUF, <code>FBSEED1</code>, or <code>FBCHK1</code> chunk.</li>
                <li>Private messages use automatic EC P-256 ECDH rolling 2-generation keys.</li>
                <li>Inference, coding/building, vision, translation, and comms each work 100% offline or optionally online.</li>
                <li>Data &amp; specs only — never executable code over the mesh. Copy folder = exit.</li>
              </ul>
            </div>
            <div class="card">
              <strong>Sample Hello Packet (UDP :$MESH_UDP_PORT)</strong>
              <pre>NEXUS_HELLO|node=$nodeFingerprint|tune=$activeTuneId|gguf=OPEN|v=$PROTOCOL_VERSION</pre>
            </div>
          </div>
        </body>
        </html>
    """.trimIndent()
}
