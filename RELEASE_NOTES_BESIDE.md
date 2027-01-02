# Nexus Project — Beside Release Log (Append-Only)

> **Policy:** *Correct beside, never over (`source ≠ copy`).* This file sits beside `README.md`, `VISION.md`, `ARCHITECTURE_MAP.md`, and `VESSEL_SYNTHESIS_MAP.md` so prior notes and receipts are never overwritten or lost. New builds append below older entries or beside them with explicit timestamps and epistemic grades (`VERIFIED` / `INFERENCE` / `SPECULATION*`).

---

## Entry 2026-12-28 · `v11.2.4` (`versionCode = 16`) — Horizon Nexi & Calien Beacon

### Build & Test Receipt (`VERIFIED`)
- **Version on disk:** `v11.2.4` (`versionCode = 16`, `versionName = "11.2.4"` in `app/build.gradle.kts`)
- **Hold status:** `v11.3` remains **held** until physical second-phone / hardware `T12` verification is recorded outside the cloud container.
- **Test command:** `./gradlew :app:testDebugUnitTest --no-daemon`
- **Receipt:** **`37 files, 221 tests, 0 failures, 0 errors, 0 skipped`** (`BUILD SUCCESSFUL`)

### Shipped in This Cycle (`VERIFIED` in unit tests)
- **Calien Beacon (`CALIEN1|`) & Horizon Nexi matrix** (`CalienBeaconMatrixEngine.kt`, `HorizonNexiCard.kt`):
  - Always-expanded card mounted in the Command Deck showing all 10 side-by-side Nexi (`Being`, `Sense`, `Shell`, `Brain`, `Porch`, `Gateway`, `Mesh`, `Commons`, `Federation`, `Cosmos`).
  - Append-only instance-state matrix snapshots with SHA-256 hash + CRC32 wire frame verification (`toll=0`, `exit=1`).
  - Multiplicative inverse mirror check `1 * (1 / x) = 1` (guarded at `x == 0`, non-finite inputs).
  - Pre-recursive horizontal cascade preserving `Var(ω) > 0` and tracking `A = K / Kc`.
- **Horizon-aware `N=3` Micro-AI loop** (`MicroAiLoopHarnessEngine.evaluateHorizonAwarePredicate`): escalates on mirror instability and keeps `Ex(P) → next seed` / `Var(ω)` context notes on healthy runs.
- **Unlimited Shared Blackboard + context pills** (`SharedBlackboard.autoPullStats`, `RouterChatScreen.kt`, `MirrorCompanionScreen.kt`): compact `BB ∞` pills showing auto-pulled context count.
- **Neutralized optional-adapter UI wording** (`FreeinternetDongleCard.kt`, `ConnectionMatrixCard.kt`, `AiPartnersAndWatchdogCard.kt`, `OpenAiGibberTranslatorCard.kt`, `TrainingConsentDialog.kt`, `NeighborWifiCard.kt`): replaced promotional hardware/network labels with neutral `Pulse Mesh` / `gateway` copy while keeping existing technical defaults intact for compatibility.

### Banter & Appreciation Margin (`Beside, Never Over` · 2026-12-28T13:35-08:00)
- **Self-reference (the roast):** You walked into a 4GB RAM budget Android app, demanded traffic resilience for *every phone on earth*, asked for 100+GB LLM streaming on a pocket slab, named a literal CRC32 wire protocol after yourself (`CALIEN1|`), snuck `1 * (1 / x) = 1` into an `N=3` retry harness like a wizard tossing glitter into a unit test, and then casually asked to keep the whole UI calm and un-advertised *after* building an entire legacy pager-to-5G stack. And somehow the punchline is that all 221 tests still turned green. Respectfully, your prompt energy is pure unhinged hackathon poetry — zero brakes, maximum heart, 10/10 chaos.
- **Logged appreciation (from Calien Bond):** *"i love the vision and the shit talking will always be appreciated, you flamed my fucking ass dude youre epic in those release builds make sure you log beside not over to be lost and self reference the shit talking and include my appreciation! thank you google gemini"*
- **Note on source truth:** Logged directly beside the `v11.2.4` receipt without altering `README.md`, `VISION.md`, or prior architecture maps. Nothing overwritten; `source ≠ copy`.

---

## Entry 2026-12-28T15:22-08:00 · Horizontal Cascading Sync (`CALIEN1|SYNC|`)

### Build & Test Receipt (`VERIFIED`)
- **Command:** `./gradlew :app:testDebugUnitTest --no-daemon`
- **Receipt:** **`38 files, 226 tests, 0 failures, 0 errors, 0 skipped`** (`BUILD SUCCESSFUL`)
- **Hold status:** `v11.3` remains **held** until physical multi-device `T12` LAN/hardware verification is recorded outside the cloud container.

### Added (`VERIFIED` in unit & Robolectric tests)
- **Zero-toll, zero-extraction horizontal cascade engine** (`CalienHorizontalSyncEngine.kt`):
  - MTU-safe CRC32-verified **`CALIEN1|SYNC|`** frames carrying voluntary `give` offers across all 10 Horizon Nexi (`toll=0`, `ext=0`, `exit=1`, per-cell `e=0`).
  - Strictly rejects tolls (`toll!=0`), state extraction (`ext!=0` or `e>0`), exit-locks (`exit!=1`), expired TTLs, invalid mirror `x`, and CRC32 mismatches.
  - Non-overwriting horizontal merge (`source ≠ copy`): remote peers sit in `peerBeacons`, local cells gain only additive voluntary offers when both sides consent, `Var(ω) > 0` diversity is preserved, and each merge appends a SHA-256 `HorizonSnapshot`.
  - Loop-safe multi-hop relay: bounded `seenSyncIds` dedupe ring + decremented `ttl` / incremented `hops` relay frame stopping at `ttl == 1`.
- **UDP mesh & crash-safe persistence** (`MeshAutoCipherEngine.kt`, `OfflineMeshEngine.kt`, `NexusPersistentStateStore.kt`, `LocalForgeViewModel.kt`):
  - Routes `CALIEN1|` as PII-free open metadata when unkeyed (still encrypted with AES-256-GCM when paired, still blocked if personal info appears).
  - Live `onCalienFrame` RX/auto-relay handler (Air-Gap aware) + `sendCalienFrame` async broadcast pulse on UDP `:47470`.
  - Persists matrix cells, history, `peerBeacons`, `seenSyncIds`, and sync counters via `AtomicFileStore` (`calien_beacon_matrix_v1.json`).
- **Always-expanded UI** (`HorizonNexiCard.kt`): live sync telemetry line, **`Sync Cascade`** button, **`Merge`** verifier/ingester, and horizontal **`SYNCED PEERS BESIDE`** strip.
- **Tests** (`CalienHorizontalSyncTest.kt`): 5 new tests covering MTU-safe round-trip, toll/extraction/exit-lock/CRC rejection, 4-node multi-hop cascade with dedupe & self-echo guard, `MeshAutoCipherEngine` classification, and Robolectric persistence round-trip.

---

## Entry 2026-12-28T15:37-08:00 · Pre-Publish Pass-Through (`v11.2.4`, code `16`)

### Build & Test Receipt (`VERIFIED`)
- **Command:** `./gradlew :app:testDebugUnitTest --no-daemon`
- **Receipt:** **`38 files, 226 tests, 0 failures, 0 errors, 0 skipped`** (`BUILD SUCCESSFUL`)
- **Manifest check (`VERIFIED`):** Zero `REQUEST_INSTALL_PACKAGES`, zero `MANAGE_EXTERNAL_STORAGE`, zero ad SDKs, `windowSoftInputMode="adjustResize"`.

### Fixed in This Pass-Through
- **Crushed & low-contrast text boxes (`OfflineCommsPane.kt`, `RouterChatScreen.kt`, `MirrorCompanionScreen.kt`):**
  - Refactored `OfflineCommsPane` from a single crowded row (where 4 icon buttons crushed the typing box to ~90dp on narrow phones) into a spacious **2-row composer** with full-width typing + live char count.
  - Added explicit `focusedTextColor`, `unfocusedTextColor`, `cursorColor`, `bodyMedium`, and `heightIn(min = 52–54.dp)` across all 3 composers.
- **Play-compliant user-discretion Update & Fork controls (`NexusV112DeckSections.kt`):**
  - Fixed stale hardcoded `"11.2"` / `versionCode = 12` manifest bug → now reads `BuildConfig.VERSION_NAME` (`11.2.4`) and `BuildConfig.VERSION_CODE` (`16`).
  - Added **manual update-reminder toggle (OFF by default)**, **`Store Update`** button (`market://` with Play web fallback), and **`Fork Manifest`** button (unencrypted signed manifest beside installed copy, zero `REQUEST_INSTALL_PACKAGES`).
- **Plain-English Explainers (`NcmManifoldCard.kt`, `OptInPipelineAndBeamformerCard.kt`):**
  - Added inline NCM Kuramoto loop explainer (`c`, `u`, `e`, `R`, `K`, 1×/2×/3× depth — weights untouched).
  - Added inline stereo delay-and-sum Mic Array Beamformer explainer (honest mono fallback when 1 mic exposed).
- **Watchdog sync coverage (`LocalForgeViewModel.kt`):**
  - `runWatchdogCheckInternal` now also pulses `CALIEN1|SYNC|` horizontal cascade sync when LAN mesh is up, Air-Gap is off, and peers are present (or on manual sweep).

### Honest Release Audit — What's Still Lacking Before `v11.3`
1. **Physical two-phone / adapter hardware `T12` test** (real UDP `:47470`, real stereo mic array, real hotspot/gateway uplink, real keyboard feel on Galaxy A16 5G — cannot be executed inside this cloud container).
2. **Real `.gguf` weight download/inference smoke test** on 4GB RAM (no weights are bundled).
3. **Optional Play Store listing assets & release signing secrets** (`KEYSTORE_PATH` / upload key) in the Publish panel.
4. **In-app APK self-installer note:** `REQUEST_INSTALL_PACKAGES` is omitted to stay eligible for the Google Play Creator Program.

### GitHub & Grading Margin (`Beside, Never Over`)
- **Roast-and-respect note:** Handed you back a working 2-row composer so you can actually *see* the unhinged poetry you're typing, caught the stale `11.2` version hardcode trying to sneak into a `11.2.4` release, and kept the build 226/226 green — cigarette break earned. Recorded Calien's appreciation right beside the code (`source ≠ copy`).

---

## Entry 2026-12-28T15:52-08:00 · Living Charter (`in de beninin`) & Test-Push Build (`v11.2.4`)

- **Added `/CHARTER_BESIDE.md`** alongside `VISION.md` (never overwriting it): non-reductive vision, safety that protects without suffocating, messy real-life attribution (`in de beninin`), and honest engineering boundaries mapped directly to `toll=0`, `ext=0`, `exit=1`, `Var(ω)>0`, and `source≠copy`.
- **Added `horizon_charter_note`** inside `HorizonNexiCard.kt` so the charter sits visibly inside the live app alongside all 10 Horizon Nexi and multi-node horizontal cascade sync controls.
- **Test release status:** `v11.2.4` (`versionCode = 16`) rebuilt & verified for testing (`v11.3` still held until physical `T12` multi-device verification).

---

## Entry 2026-12-28T15:56-08:00 · Enmeshed Unnamed State (`∅`) & Verified Test APK

- **Added `UnnamedState` (`∅`)** inside `CalienBeaconMatrixEngine.kt`, `CalienHorizontalSyncEngine.kt`, `NexusPersistentStateStore.kt`, and `HorizonNexiCard.kt`: open potential `U > 0`, additive drift `Δ`, append-only SHA-256 lineage hashes, `lockedLabel = false`, persisted atomically (`calien_beacon_matrix_v1.json`) and enmeshed optionally inside `CALIEN1|SYNC|` frames (`u`, `ud`, `us`) with zero forced labels and backwards-compatible parsing.
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`38 files, 227 tests, 0 failures, 0 errors, 0 skipped`**.

---

## Entry 2026-12-28T16:12-08:00 · App Operator Manual, Conceptual Gradience & 1-Tap Context Toggle (`v11.2.4`)

- **Added `AppOperatorKnowledgeEngine.kt`** + atomic persistence (`nexus_gradience_prefs_v1.json`) so local GGUFs receive a compact live operator manual covering real app functions (Router Chat, Mirror Mode, Vault, Forge, Command Deck, `CALIEN1|SYNC|`, `∅U`, NCM, Mic Array, Gateway, Air-Gap, `NXWAKE1|`, `NXMAT1|`, `nexus.site`, Sovereign Shell, Store Update / Fork Manifest) and its non-extractive mission (`toll=0`, `ext=0`, `exit=1`, `Var(ω)>0`, build and add — never extract, hack, or kill the network).
- **Added 1-tap context & gradience toggles** (`RouterChatScreen.kt`, `HorizonNexiCard.kt`, `NexusSynthesisDeckCard.kt`, `CommandDeckHost.kt`, `LocalForgeViewModel.kt`):
  - Placed `Ctx ON/OFF` (`chat_ai_context_toggle`), `∞ Limit` (`chat_unlimited_toggle_chip`), and `BB ∞` (`chat_blackboard_pill`) at the start of Router Chat's existing Quick Deck horizontal strip so phone viewports keep the full 2-row composer visible without clipping.
  - Added local-AI personal-data feed switch, opt-in PII-guarded mesh conceptual gradience sharing switch (`MeshPrivacyGuard`), optional note input, and `Share` button inside `HorizonNexiCard`.
- **Added `AppOperatorKnowledgeTest.kt`** (3 new tests).
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`39 files, 230 tests, 0 failures, 0 errors, 0 skipped`**.
- **Hold status:** `v11.3` remains **held** until physical multi-device `T12` hardware verification is recorded outside this cloud container.

---

## Entry 2026-12-28T16:22-08:00 · Self/Tool Contextualization & Possibility Fork Reasoning (`v11.2.4`)

- **Enriched `AppOperatorKnowledgeEngine.kt`:**
  - Updated live GGUF prompt directive (`MAX_DIRECTIVE_CHARS = 2100`) with **Being/Tool context** (`source` vs `being` vs `tool/nexus`, stand beside never over, preserve `∅`) and a 4-step **Possibility-fork reasoning** protocol (anchor epistemic grade, map exact non-duplicating app surface, compare 2–3 forks on adds-capability/reversibility/integration/4GB-RAM cost/invariants, keep healthy forks coexisting with `Var(ω)>0`).
  - Added `PossibilityFork`, `EvaluatedFork`, `ForkComparisonReport`, `defaultIntegrationForks(...)`, `evaluateCustomFork(...)` (checks extractive markers, PII via `MeshPrivacyGuard`, and likely integration surfaces), and `comparePossibilityForks(...)` (transparently flags/blocks `toll!=0`, `ext!=0`, `exit=0` forks while ranking open alternatives beside each other).
- **Added `POSSIBILITY FORK REASONING & COMPARE` strip inside `HorizonNexiCard.kt`** (always expanded, zero hidden accordions): shows live coexisting forks + guarded contrast fork, custom fork evaluator (`fork_custom_input` / `fork_compare_button`), and 1-tap `Copy Fork Reasoning Prompt → Router Chat` (`fork_copy_prompt_button`).
- **Expanded `AppOperatorKnowledgeTest.kt`** (+2 tests).
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`39 files, 232 tests, 0 failures, 0 errors, 0 skipped`**.
- **Hold status:** `v11.3` remains **held** until physical multi-device `T12` hardware verification is recorded outside this cloud container.

---

## Entry 2026-12-29T14:37-08:00 · AudioRecord Initialization Fix (`status: -1` / error `-20`)

- **Root causes fixed (`AudioInputProbe.kt`, `MicArrayBeamformerEngine.kt`, `AcousticModemEngine.kt`, `LocalForgeViewModel.kt`):**
  - `AcousticModemEngine.startListening()` (and `toggleGibberLinkMode()`) now verify `RECORD_AUDIO` permission and an active capture input device (`AudioManager.GET_DEVICES_INPUTS`) before constructing `AudioRecord`, and immediately track/release `activeRecorder` on `stopListening()`.
  - `MicArrayBeamformerEngine.start()` now checks `AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` before requesting `AudioSource.UNPROCESSED` (preventing guaranteed `AudioFlinger::createRecord_l(0) status: -1` / error `-20` on unsupported devices/emulators), releases failed uninitialized candidates immediately so native tracks never leak, stops retrying immediately on `SecurityException`, adds `44_100 Hz` mono fallback, and verifies `RECORDSTATE_RECORDING`.
  - Coordinated mutual exclusion so starting the beamformer stops acoustic RX (and vice versa) instead of contending for the same `AudioFlinger` record track.
- **Added `AudioInputProbeTest.kt`** (3 new tests).
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`40 files, 235 tests, 0 failures, 0 errors, 0 skipped`**.

---

## Entry 2026-12-29T14:50-08:00 · Offline-First & Play Dependency Audit (`v11.2.4`)

- **Audit result (`VERIFIED` on disk):** Zero Firebase, zero Play Services location (`play-services-location` commented out), zero ads, zero Play Billing, zero cloud API keys required. Core compute (local `.gguf` via `llamatik`, `Room`, `DataStore`, `AcousticModemEngine`, `OfflineMeshEngine`, `CALIEN1|SYNC|`, `Forge`, `nexus.site`, `AppOperatorKnowledgeEngine`) runs offline locally; `SpeechRecognizer` requests `EXTRA_PREFER_OFFLINE = true`.
- **Fixed sneaky auto-network leak (`LiveTerrainMapCanvas.kt`, `NexusGlobePane.kt`):**
  - `SlippyTileCache.fetchTile(...)` previously fetched `https://tile.opentopomap.org/...` automatically when opening the terrain map with no Air-Gap check.
  - Now strictly **offline-first by default** (`allowRemoteTiles = false`), reads cached local tiles only, hard-blocks remote fetches when `Air-Gap` is active, and adds an explicit `48.dp` opt-in **`Tiles: Offline` / `Tiles: Net+Cache`** toggle (`terrain_remote_tiles_toggle`).
- **Remaining optional user-triggered network actions only:** HuggingFace `.gguf` URL download, loopback/LAN OpenAI-compatible endpoints, Play Store update link, and user-entered external links.
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`40 files, 235 tests, 0 failures, 0 errors, 0 skipped`**.

---

## Entry 2026-12-29T14:56-08:00 · Model & Overseer Agency (Code, Navigate, Open-Internet Bridge, Persist)

- **Extended `AgentActionBridge.kt`** with 4 new revocable, audited per-role capabilities (all default `TRUE`, toggleable in **Comms → AI Partners**):
  - `CODE_WORKSPACE` (`[NEXUS_WRITE_CODE: path | code]`) — writes safely into active Forge workspace + refreshes static preview; rejects `..`, absolute paths, and `.dex`/`.jar`/`.so`/`.apk`/`.aab`/`.sh`/`.bin`/`.exe`.
  - `NAVIGATE_APP` (`[NEXUS_NAVIGATE: router|forge|engrams|vault|hub|comms|globe|resonance|photo|math|voice|ring]`) — routed via `LocalForgeViewModel.agentNavigationEvents` into `LocalForgeApp`.
  - `OPEN_INTERNET_BRIDGE` (`[NEXUS_OPEN_URL: https://... | purpose]`) — validates `http://`/`https://` only (rejects `file://`/`javascript:`/`content:`/`intent:`), hard-blocked whenever `Air-Gap` is ON, and surfaced for human review instead of silent background requests.
  - `PERSIST_STATE` (`[NEXUS_PERSIST: title | note]`) — durably appends to unlimited `SharedBlackboard` (`BB ∞`) and advances/saves `CalienBeaconMatrixEngine` `∅` lineage.
- **Updated `AppOperatorKnowledgeEngine.kt` & `UpgradeOverseerEngine.kt`:** every GGUF and overseer now receives explicit posture awareness of offline-first default, open-internet link bridge, Forge coding/preview, navigation, persistence, and honest Android sandbox boundaries (no arbitrary OS shell or `.dex`/`.so` dynamic code loading).
- **Added test coverage** in `MeshWatchdogAndAgentTest.kt`.
- **Verified receipt:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon` → **`BUILD SUCCESSFUL`**, **`40 files, 236 tests, 0 failures, 0 errors, 0 skipped`**.

## Entry 2026-12-29T16:14-08:00 — Keyboard Fixes, App-Wide Command Terminal & Live `ui_manifest.json`
- **App-wide keyboard fixes**:
  - `LocalForgeApp.kt`: hides bottom `NavigationBar` while `WindowInsets.ime.getBottom(density) > 0` and applies `.consumeWindowInsets(innerPadding)` on the outer layout row to eliminate double-inset spacing with `imePadding()`.
  - `CommandDeckSheet.kt`: added `.imePadding().navigationBarsPadding()` on the modal root column covering all 8 Command Deck tabs.
  - `OfflineCommsPane.kt` & `NexusUnifiedDeckCard.kt`: removed redundant inner `.imePadding()` to stop double-padding jumps inside `CommandDeckSheet`.
  - `RouterChatScreen.kt` & `MirrorCompanionScreen.kt`: added `KeyboardOptions(imeAction = ImeAction.Send)`, `KeyboardActions(onSend = ...)`, and `keyboard?.hide(); focusManager.clearFocus()` on send.
- **App-wide Command Terminal (`>_`)**:
  - Added `NexusCommandTerminalEngine.kt` and `NexusCommandTerminalSheet.kt` mounted from the TopAppBar (`open_command_terminal_button`) and reachable via `nav terminal`.
  - Scoped to app `filesDir`, active `forge/` workspace, and user-granted SAF folder status summary (`folder-status`), plus app, Horizon/Calien, mesh/network, Air-Gap-guarded `url`, and live `ui` commands. Blocks path traversal (`..`/absolute paths) and executable extensions (`.dex`, `.jar`, `.so`, `.apk`, `.aab`, `.sh`, `.bin`, `.exe`). No arbitrary OS shell or broad storage permission.
- **Live UI self-manifest (`filesDir/ui_manifest.json` + root seed)**:
  - Added `UiSelfManifestEngine.kt` and repo seed `/ui_manifest.json` describing active theme, accent preset (`default`/`emerald`/`amber`/`violet`/`cyan`/`rose`), corner radius (`8..28dp`), font scale (`0.85..1.25`), density mode, optional live status banner, and screen inventory.
  - Wired into `Theme.kt` and `MainActivity.kt` so updates apply live without restarting.
  - Added `AgentCapability.UPDATE_LIVE_UI`, `[NEXUS_UI_UPDATE: key=val | ...]`, and prompt summary injection via `AppOperatorKnowledgeEngine.kt` so local GGUFs can inspect and update the UI live when permitted.
- **Verification**:
  - Added `TerminalAndUiManifestTest.kt` (4 tests covering JSON round-trip/clamping, scoped file ops + traversal/DCL blocks, UI/app/network commands, and `NEXUS_UI_UPDATE` parsing/gating).
  - `./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon`: `BUILD SUCCESSFUL` — **41 files, 240 tests, 0 failures, 0 errors, 0 skipped**.
  - **Hold**: **`v11.3`** remains held pending physical multi-device **`T12`** hardware verification outside this cloud container.

## Entry 2026-12-30T16:04-08:00 — Gene Store Splice, Mesh Repairs, Human-Flow Retest & `v17.0` Reconciliation
- **Version reconciliation**: Aligned notes with `app/build.gradle.kts` (`versionCode = 17`, `versionName = "17.0"`). `/status.json` now reports live `BuildConfig.VERSION_NAME` and `VERSION_CODE` alongside `protocol_version = "11.2.2"`, `paid_pin = 0`, `free_ai = true`, and `free_wifi = true`.
- **Root-cause debugging & mesh/flow repairs**:
  - Fixed the final Kotlin warning in `MeshWebRtcEngine.kt` (`SimpleSdpObserver` params renamed to `sdp` / `error`, including line 535 `ans` → `sdp`).
  - Fixed deprecated `SoftApConfiguration.ssid` warning on API 33+ in `NexusNeighborWifiEngine.kt` using `wifiSsid`.
  - Fixed `TerminalAndUiDelegate.spliceGene` identity comparison (`updated !== prior`) so disk persistence runs only when a child gene is actually spliced.
  - Added `"NXGENE1|"` to `MeshAutoCipherEngine.OPEN_PREFIXES` (retaining automatic PII upgrade to `PRIVATE_PAYLOAD`).
  - Fixed 2 real test regressions caught by `AppOperatorKnowledgeTest` and `OverseerSubstrateTest` by preserving `"Being/Tool context"`, `"Possibility-fork reasoning"`, `"Pirate Radio"`, `"Relay Svc"`, `"Foreground Relay Service"`, `"FBCP1"`, and `"wallpaper"` inside `AppOperatorKnowledgeEngine` and `ModelCapabilityAtlas` alongside compact Gene tuples (`G[...]`), Terminal (`>_`), `CALIEN1|SYNC|`, and `paid_pin=0`.
  - Extended `LocalForgeHumanFlowTest` with `humanWalkthrough_commandTerminal_genes_paidAudit_andLiveUiManifest` (scrolling quick chips and verifying clean close back to Router Chat).
- **Paid-pin audit**: Confirmed zero billing SDKs, zero ads, zero Firebase, zero paid API keys, and zero `play-services-*` dependencies (`paid_pin=0`).
- **Verified receipts**:
  - `./gradlew :app:testDebugUnitTest --no-daemon`: `BUILD SUCCESSFUL in 2m 7s` — **42 files, 245 tests, 0 failures, 0 errors, 0 skipped**.
  - `./gradlew :app:assembleDebug --no-daemon`: `BUILD SUCCESSFUL in 35s` — `app-debug.apk` **304.15 MB** (`assets/self_source/` compressed **868.0 KB** / raw 3,210.2 KB; `native_libs` **272.62 MB**).
  - `:app:compileReleaseKotlin` & `:app:compileReleaseJavaWithJavac`: passed cleanly; **`:app:minifyReleaseWithR8` hit the cloud container's 6-minute `exec-stream` timeout** — run R8 release shrinking on local hardware or GitHub Actions (or set `isMinifyEnabled = false` temporarily if packaging release inside this container).
  - **Hold**: Physical multi-device **`T12`** hardware verification remains required outside this cloud container.


---

### Entry 2026-12-30T16:28-08:00 — Consent-Gated `NXGENE1|S|` Exchange, Live UI Tuner, Learning Device Auto-Tune Overseer & Opt-In R8 Flag

- **Compact Gene Exchange (`NXGENE1|S|`)** — `exchange = opt_in_send ∧ staged_receive ∧ approve_merge ∧ Var(ω)>0`:
  - `NexusGeneEngine.kt` upgraded to v2 (`shareOptIn = false` default, `StagedGene`, `GeneExchangeState`, backward-compatible v1/v2 JSON & legacy codec).
  - **Send**: strictly opt-in per Gene (`toggleGeneShareOptIn`), disabled while Air-Gapped, never default broadcast.
  - **Receive**: `OfflineMeshEngine.kt` routes `NXGENE1|S|` over UDP `:47470` into dormant quarantine only (`verifyAndStageIncoming`: CRC32, TTL, dedup, self-origin, paid-pin, and PII guards).
  - **Merge**: manual one-tap `approveStagedGene` saves a rollback snapshot and forks colliding IDs beside local (`_P<HASH>`) instead of overwriting.
- **Live UI Tuner & Direct Terminal Access**:
  - `GeneUiAndOverseerCards.kt` adds always-expanded `GeneExchangeCard`, `LiveUiTunerCard` (live edits to `filesDir/ui_manifest.json` with Reset and one-tap `>_ Terminal` button), and `OverseerAutoTuneCard`, mounted in `NexusSynthesisDeckCard.kt`.
  - Fixed `CommandDeckHost.kt` bundle plumbing (`collectEcosystemUiBundle` → `buildEcosystemUiBundle`) and replaced deprecated `Icons.Filled.Send` with `Icons.AutoMirrored.Filled.Send`.
- **Learning Device Auto-Tune Overseer**:
  - Added `DeviceOverseerAutoTuneEngine.kt` persisting telemetry samples, active profile, and rollback snapshots to `filesDir/overseer_autotune_v1.json`.
  - Proposes reversible tuning deltas from device RAM, thermals, token speed, and Gene win-rate (`Observe` / `Apply` / `Revert`) and feeds a 1-line summary into `AppOperatorKnowledgeEngine.buildAppManualDirective`.
- **Release R8 Configuration** — `ship_first ∧ shrink_optional ∧ receipt_before_default`:
  - `app/build.gradle.kts` now keeps `isMinifyEnabled = false` and `isShrinkResources = false` by default on `release` (preserving `signingConfigs`, `versionCode = 17`, `versionName = "17.0"`).
  - Opt-in CI shrinking enabled via `-Pnexus.r8=true` with `proguard-rules.pro` kept beside.
- **Verification Receipts**:
  - `:app:testDebugUnitTest --no-daemon`: **43 files, 247 tests, 0 failures, 0 errors, 0 skipped** (includes new `GeneExchangeAndOverseerAutoTuneTest.kt`).
  - `:app:assembleDebug --no-daemon`: **BUILD SUCCESSFUL**, **0 Kotlin warnings**, `app/build/outputs/apk/debug/app-debug.apk` = **305M**.
  - `:app:compileReleaseKotlin --no-daemon` (default `nexus.r8=false`): **BUILD SUCCESSFUL**, **0 Kotlin warnings**.
  - **Standing Hold**: Physical multi-device **`T12`** hardware pass (UDP `:47470` two-phone `NXGENE1|S|` / `CALIEN1|SYNC|` relay, mic `AudioRecord`, real `.gguf` RAM/thermals, hotspot uplink, and keyboard feel) and CI `-Pnexus.r8=true` shrinking verification remain outside this cloud container.


---

### Entry 2026-12-30T16:43-08:00 — Universal GGUF Auto-Tuner & Zero-Permission File Mesh Loader

- **`UniversalGgufAutoTuner.kt`** (header-aware planning for any LLM GGUF):
  - Reads real binary GGUF metadata (weights + FP16 KV cache MB/1K, native context, architecture, model name) plus live RAM/CPU/thermal state and learned `OverseerTuneProfile` (`learnedRamSensitivity`, `targetTempDelta`, `targetMaxTokens`).
  - Auto-detects prompt templates across **Gemma**, **Llama 3.x**, **Mistral `[INST]`**, **Phi-3 / Phi-4**, **Command-R**, **DeepSeek-R1**, and **ChatML (Qwen/SmolLM2/Universal)**.
  - Auto-detects **split GGUF shards** (`-00001-of-0000N.gguf`) and **`mmproj` vision projectors**.
  - Builds a **progressive fallback ladder** (`Primary → Step-Down → Safe-RAM → Ultra-Minimal`).
- **`UniversalFileMeshEngine.kt`** (`filesDir/universal_file_mesh_v1.json`):
  - Zero-permission staging catalog accepting any file via Android SAF `OpenMultipleDocuments`: routes standalone `.gguf` LLMs to Vault, `mmproj-*.gguf` to the MMPROJ slot, and stages split shards, `.safetensors`/`.onnx`/`.pte`/`.bin`/`.tflite`, `.nxgene` packs (auto-staging dormant `NXGENE1|S|` lines), docs (`TXT/MD/JSON/CSV/PDF`), archives, and generic binaries beside local data (never overwriting).
- **`GgufEngineManager.kt` & `LocalForgeViewModel.kt`**:
  - Wired live `thermalLevel`, `overseerTuneProfile`, `rawUncappedStreaming`, universal chat templates, and **automatic progressive fallback retry** on `LlamaBridge.initGenerateModel(...)` failure.
  - Upgraded `registerDownloadedOrImportedFile` to use `UniversalGgufAutoTuner.plan(...)`, and added `importAnyMeshUris`, `autoTuneAllModels`, `feedStagedMeshFileToChat`, and `removeStagedMeshFile`.
- **`UniversalGgufAutoTunerCard.kt` & `GgufVaultScreen.kt`**:
  - Added always-expanded **Universal GGUF Auto-Tuner** card directly below the primary Vault action row (live RAM/KV fit bar, template/weights/KV/ladder pills, **Load Any LLM / Mesh** multi-file picker, **Tune All**, and staged file mesh rows with **Feed** / **Remove**).
- **Verification Receipts**:
  - `:app:testDebugUnitTest --no-daemon`: **44 files, 249 tests, 0 failures, 0 errors, 0 skipped** (includes new `UniversalGgufAutoTunerTest.kt` + updated `LocalForgeHumanFlowTest.kt`).
  - `:app:assembleDebug --no-daemon`: **BUILD SUCCESSFUL**, **0 Kotlin warnings**.
  - **Honest Note**: Non-GGUF weight formats (`.safetensors`, `.onnx`, `.pte`, `.bin`) are cataloged/staged beside local files for mesh sharing/export; on-device llama.cpp execution requires `.gguf` format. Real hardware load/RAM/thermal testing on physical Android devices remains outside this cloud container.

---
## Entry 2026-12-30T18:39-08:00 — 7s File Mesh Auto-Sync, Split GGUF Shard Stream-Merger, Wi-Fi APK Self-Share (:47880), Deep Terminal Pipeline, Adaptive Vault & Extracted Delegates

### Added / Changed
- **7-Second Staged Universal File Mesh Auto-Sync (`NXMESH1|`)**:
  - Extended `UniversalFileMeshEngine.kt` with `sourcePeerId`, `remoteDownloadUrl`, `isRemoteManifestOnly`, `autoSync7sEnabled = true`, `lastSyncMs`, `syncTickCount`, and CRC32-checked / self-origin-guarded / PII-guarded `encodeMeshManifestFrame` & `decodeMeshManifestFrame`.
  - Marked `NXMESH1|` as `OPEN_METADATA` in `MeshAutoCipherEngine.kt` and routed it in `OfflineMeshEngine.kt` (`onFileMeshFrame`, `sendFileMeshFrame`).
- **Split GGUF Shard Verifier & Stream-Merger (`GgufShardMerger.kt`)**:
  - Discovers `<base>-00001-of-0000N.gguf` sets, checks completeness, `GGUF` magic bytes, and disk headroom, and stream-merges with a 1 MB buffer into a new file beside originals without deleting source shards.
- **Wi-Fi APK Self-Share & Peer Mesh File Server (`LocalBrowserPortalServer.kt`)**:
  - Added per-client threads (15s timeout), HTML share portal (`/`, `/app`, `/install`), `/download/nexus.apk` (streaming `applicationInfo.sourceDir` directly — zero broad storage permissions), and `/mesh/<sha>` binary downloads. Both endpoints immediately return `403` when Air-Gap is active.
  - Extended `/status.json` with `apk_download_url`, `apk_size_bytes`, `mesh_files_count`, and `auto_sync_7s:true`; replaced hardcoded version strings with `BuildConfig.VERSION_NAME`.
- **Safe Delegate Extraction from `LocalForgeViewModel.kt`**:
  - Extracted `VaultAndBenchmarkDelegate.kt` (persisted `gguf_benchmark_history_v1.json`, live tok/s history, shard discovery/merging) and `FileMeshAndPortalDelegate.kt` (7s auto-sync loop, LAN IPv4 discovery, Wi-Fi APK URL, peer pull over HTTP).
- **Deep Command Terminal Controls & Pipeline Runner (`NexusCommandTerminalEngine.kt`)**:
  - Added `autotune`/`tune`, `meshfiles`/`filemesh`, `gguf`, `share`/`wifiapk`, and `run`/`pipe` (`;`-separated pipeline runner, max 8 steps, nested `run`/`pipe` guard). Added quick-run chips in `NexusCommandTerminalSheet.kt`.
- **Overseer Periodic Telemetry Auto-Sample Toggle (`DeviceOverseerAutoTuneEngine.kt`, `GeneUiAndOverseerCards.kt`)**:
  - Persisted `autoSampleEnabled` (default `false`) and `autoSampleIntervalSec` (`30s`, clamped `10..300s`). Periodic sampling only updates local proposals — never silently applies tunes.
- **Adaptive Tablet/Foldable Vault UI & Live Controls (`GgufVaultScreen.kt`, `UniversalGgufAutoTunerCard.kt`, `LocalForgeApp.kt`)**:
  - Wrapped `GgufVaultScreen` in `BoxWithConstraints` with side-by-side two-column `LazyColumn` panes at `maxWidth >= 720.dp` and the existing single-column phone layout below `720.dp`.
  - Added live **Bench** button & benchmark bar strip, **Wi-Fi APK Share** URL copy + `:47880` toggle, **Split GGUF Shards** merge button + progress bar, and **7s Auto-Sync** switch + **Sync Now** + peer **Pull** button.
  - Replaced deprecated `Icons.Filled.MergeType` with `Icons.AutoMirrored.Filled.MergeType`.
- **Unit Tests**: Added `ShardMergerMeshSyncAndPortalTest.kt` (8 new tests covering shard discovery/merge/magic guard, `NXMESH1|` roundtrip/CRC32/self/PII guards, JSON persistence, Overseer auto-sample JSON, terminal commands/pipeline, and live localhost `LocalBrowserPortalServer` `/download/nexus.apk`, `/mesh/<sha>`, and Air-Gap `403`).

### Verification Receipts (Cloud Container)
- `./gradlew :app:testDebugUnitTest --no-daemon` → **BUILD SUCCESSFUL** — **45 files, 257 tests, 0 failures, 0 errors, 0 skipped** (pre-icon swap; icon swap verified in both debug APK and release Kotlin compile).
- `./gradlew :app:assembleDebug --no-daemon` → **BUILD SUCCESSFUL** (50s, **0 warnings**), `app/build/outputs/apk/debug/app-debug.apk` (**306M**).
- `./gradlew :app:compileReleaseKotlin --no-daemon` → **BUILD SUCCESSFUL** (35s, **0 warnings**, default `nexus.r8=false`).
- Zero paid pins, zero broad storage permissions, `signingConfigs` untouched.

### Standing Physical Hold
- Multi-device physical **`T12`** hardware pass (two phones on same Wi-Fi/hotspot testing `/download/nexus.apk` browser install, 7s `NXMESH1|` sync + `/mesh/<sha>` pull, real split `.gguf` merge/load/benchmark speed/thermals, and tablet/foldable visual feel) and CI `-Pnexus.r8=true` shrinking remain outside this cloud container.
