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
