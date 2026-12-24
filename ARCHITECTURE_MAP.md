# LocalForge — Self-Editing Architecture Map

This map describes every file inside **LocalForge** so both you and your local **Coder / Reasoning GGUF** models can understand, edit, and rebuild this app into a new APK.

## 0. Build Hygiene Guardrail (DO NOT OVERWRITE)
When generating self-edit patches in App Forge, **never overwrite or delete** these locked settings in `app/build.gradle.kts`:
```kotlin
android {
  namespace = "com.example"          // locked: matches source tree & R class
  compileSdk { version = release(37) { minorApiLevel = 0 } }
  defaultConfig {
    applicationId = "com.aistudio.localforge.qxmvpk" // locked: preserves Room DB & installed updates
    minSdk = 26
    targetSdk = 37
    versionCode = 7                  // only increment monotonically on releases
    versionName = "7.0"
  }
  // Keep signingConfigs ("release", "debugConfig") and buildTypes assignments intact.
}
```
Also **never re-add `fallbackToDestructiveMigration()`** to `LocalForgeDatabase` — keep Room `version = 2` and persist auxiliary caches (`shared_blackboard.json`, `paired_engrams.json`, `patch_rollbacks/`, `visual_library/index.json`, `mmproj_slot.json`) inside `filesDir`.

## 1. Entry Point & Adaptive App Shell
- `app/src/main/java/com/example/MainActivity.kt` — Activity entry point, edge-to-edge setup, theme binding, hosts `LocalForgeApp`.
- `app/src/main/java/com/example/ui/LocalForgeApp.kt` — Adaptive navigation shell (`NavigationBar` / `NavigationRail`), live engine status pill, Command Deck trigger, Mirror Mode toggle, and `AperiodicCortexBackdrop` with Inverse Cymatics.
- `app/src/main/java/com/example/ui/LocalForgeViewModel.kt` — Central MVVM coordinator wiring all real subsystems in one closed loop.

## 2. Closed-Loop Context Chain & Coupled Engines
- `app/src/main/java/com/example/engine/SharedBlackboard.kt` — Persistent 16-slot ring-buffer scratchpad (`filesDir/shared_blackboard.json`) shared across Ingest, Photo Lab, Math, Main, Coder, Reasoning, Mirror, and Distance Relay.
- `app/src/main/java/com/example/engine/ContextChainEngine.kt` — Unified closed-loop builder (`Ingest / Vision / @math → Engrams → Toroidal Slice → Shared Blackboard → Router`) and post-inference feedback handler (👍/👎, `tok/s`, RAM → `SelfTuningEngine` + `NcmState` Kuramoto angles).
- `app/src/main/java/com/example/engine/ScalarCouplingBus.kt` — Zero-allocation scalar coupling bus linking NCM, Phase Swarm `R`, live hardware sensor energy, thermal level, RAM pressure, `tok/s`, voice cadence, PCM synth, Toroidal budget, and cortex visuals.
- `app/src/main/java/com/example/engine/DeviceThermalGovernor.kt` — Reads Android `PowerManager.currentThermalStatus` (API 29+) + `BatteryManager` level to throttle backdrop density, Inverse Cymatics resolution, and Harmony PCM complexity.
- `app/src/main/java/com/example/engine/DistanceResonanceLab.kt` — Coupled 4-persona Kuramoto Phase Swarm (writes directly to `NcmState`), Paired Node State-Sync (updates real `NcmState`, `HarmonicAudioEngine` Lorentz `γ`, `SharedBlackboard`, and linked Room `EngramEntity`), and Relativistic Light-Speed Delay relay queue.
- `app/src/main/java/com/example/engine/FieldSensorBridge.kt` — Zero-permission real hardware `SensorManager` bridge (`TYPE_MAGNETIC_FIELD`, `TYPE_PRESSURE`, `TYPE_LIGHT`) with no fabricated fallback data.
- `app/src/main/java/com/example/engine/VisionBackendAdapter.kt` — Clean multimodal abstraction separating active telemetry-to-text (`llamatik:1.10.1`) from future native `mmproj` image embeddings.
- `app/src/main/java/com/example/engine/GgufEngineManager.kt`, `GgufMetadataParser.kt`, `GgufTaskRouter.kt`, `GgufDownloadManager.kt` — On-device `llama.cpp` JNI engine, binary header/tensor inspector, `@tag` router, and downloads/SAF import.
- `app/src/main/java/com/example/engine/HarmonicAudioEngine.kt` — Offline 44.1kHz stereo `AudioTrack` PCM synth coupled live to NCM/Swarm `R`, Lorentz `γ`, real sensor energy, and thermal governor.
- `app/src/main/java/com/example/engine/VoiceChannelEngine.kt` — On-device TTS + SpeechRecognizer voice tuner coupled to NCM resonance.
- `app/src/main/java/com/example/engine/OfflineMathEngine.kt` — Deterministic math & physics engine (`@math` auto-route + Math Lab).
- `app/src/main/java/com/example/engine/SelfTuningEngine.kt` & `MmprojRegistry.kt` — Recursive Self-Tuning Tank profiles and staged `mmproj` slot registry.

## 3. Evolving Contextual Engrams & NCM Recursive Coupling
- `app/src/main/java/com/example/engine/EngramEngine.kt` — Offline contextual memory recall, Hebbian strengthening, and evolution.
- `app/src/main/java/com/example/engine/NcmCouplingEngine.kt` — 4-node Kuramoto phase oscillator manifold feeding temperature/top-p/posture back into GGUF inference.
- `app/src/main/java/com/example/data/local/NcmStateStore.kt` — DataStore persistence for `NcmState`.

## 4. Local Persistence (Room v2), Backup & App Forge Workspace
- `app/src/main/java/com/example/data/local/LocalForgeDatabase.kt`, `LocalForgeRepository.kt`, `ProductBackupManager.kt` — Non-destructive Room v2 DB + ZIP/JSON backup/restore & version iterations.
- `app/src/main/java/com/example/forge/WorkspaceManager.kt`, `ToroidalRepoSlicer.kt`, `CodeBlockExtractor.kt`, `PatchRollbackManager.kt` — Multi-file workspaces, Toroidal quantization/reposting, fenced block extraction, and offline pre-patch snapshot diff/rollback.
- `app/src/main/java/com/example/forge/UniversalIngestEngine.kt`, `VisualMemoryEngine.kt`, `LocalImageHelper.kt` — Text/PDF/Video ingest, Photo Lab dHash/ExG learner, and API 28+ `ImageDecoder` loader.
- See `VESSEL_SYNTHESIS_MAP.md` for the master evolving-shell architectural blueprint.

## 5. Compose UI Screens & Components
- `app/src/main/java/com/example/ui/screens/RouterChatScreen.kt`, `AppForgeScreen.kt`, `EngramsScreen.kt`, `GgufVaultScreen.kt`, `MirrorCompanionScreen.kt`.
- `app/src/main/java/com/example/ui/components/AperiodicCortexBackdrop.kt`, `CommandDeckSheet.kt`, `ProductExportSheet.kt`, `ClipboardHelper.kt`, `RoleComponents.kt`, `NcmManifoldCard.kt`, `HarmonySynthCard.kt`.

## 6. Rebuilding Your Modified Self-Fork Into a New APK
1. Edit any file inside the **LocalForge (Self-Source)** workspace manually or via **AI Coder** (auto-captured by `PatchRollbackManager` for 1-tap Undo).
2. Tap **Export ZIP** (or **Share ZIP**).
3. Push the unzipped repo to GitHub (the bundled `.github/workflows/build-apk.yml` builds your new `.apk` automatically in Actions) or open it in Android Studio (`./gradlew assembleDebug`).
