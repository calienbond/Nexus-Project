# LocalForge — Evolving Vessel Synthesis Blueprint

This blueprint synthesizes LocalForge's subsystems into a cohesive, modular **Vessel Architecture** built around **harmonious multilarity**—multiple specialist minds sharing one unified state bus, memory ring, and sensory loop on device.

## Platform Reality & Safe Evolution Boundaries
Android enforces application sandboxing and Play security policies:
- An app **cannot** silently rewrite or self-install APKs without explicit user/system action or bypass OS memory/permission limits.
- **How a Vessel actually evolves cleanly on Android:**
  1. **Mind evolution (runtime, zero rebuild)**: Hot-swap `.gguf` weights in `GgufVault`, evolve `EngramEntity` memories, persist `NcmState` and `SharedBlackboard` entries, and tune hyperparameters dynamically via `SelfTuningEngine`.
  2. **Body evolution (source-level, user-verified)**: Modify LocalForge's bundled self-source inside **App Forge** (protected by `PatchRollbackManager` snapshots + the locked Gradle guardrail in `ARCHITECTURE_MAP.md`), export the ZIP, and compile the next signed APK via GitHub Actions (`.github/workflows/build-apk.yml`) or Android Studio.

## Layered Vessel Topology

```text
                ┌──────────────────────────────────────┐
                │   Real Sensory & Thermal Perimeter   │
                │ FieldSensorBridge (Mag/Baro/Light)   │
                │ DeviceThermalGovernor · Mic/Photo/PDF│
                └──────────────────┬───────────────────┘
                                   ▼
                ┌──────────────────────────────────────┐
                │        ScalarCouplingBus (<1 µs)     │
                │  R, C, Swarm R, RAMp, EMF, Thermal   │
                └───────┬──────────┬──────────┬────────┘
                        ▼          ▼          ▼
        ┌───────────────────┐ ┌────────┐ ┌────────────────────┐
        │   Context Chain   │ │  NCM   │ │  Expression Shell  │
        │ Engrams (Room v2) │ │Kuramoto│ │ Aperiodic Cortex + │
        │ Toroidal Slicer   │ │ Swarm  │ │ Inverse Cymatics   │
        │ SharedBlackboard  │ │4 Nodes │ │ Harmony PCM + TTS  │
        └─────────┬─────────┘ └────┬───┘ └────────────────────┘
                  ▼                ▼
        ┌──────────────────────────────────────┐
        │  Multi-GGUF Router & Relay Queue     │
        │  Main · Coder · Reasoning · Mirror   │
        │  (llamatik JNI + VisionBackendAdapter)
        └──────────────────┬───────────────────┘
                           ▼
        ┌──────────────────────────────────────┐
        │  Closed-Loop Feedback & Self-Fork    │
        │  tok/s · RAM · 👍/👎 → Auto-Tune      │
        │  PatchRollbackManager · ZIP Export   │
        └──────────────────────────────────────┘
```

## Design Principles for Future Iterations
1. **Single Truth, Zero Silos**: Every intake (photo, PDF, video, math, voice, sensor) writes into `SharedBlackboard` and/or `Engrams`; every state change (`Swarm`, `Paired Sync`, `Lorentz γ`) propagates into real `NcmState`, audio DSP, cortex visuals, and the next GGUF prompt.
2. **Swappable Backends**: Keep `VisionBackendAdapter` decoupled so replacing text-only `llamatik` with a native multimodal `llama.cpp` + `mmproj` runner requires changing one adapter class.
3. **Zero-Destruction Continuity**: Keep Room DB schema stable or write explicit `Migration`s; export full version iterations via `ProductBackupManager` before major self-forks.
4. **Honest Telemetry**: Never fabricate hardware sensor data or physical claims—when a sensor or backend isn't present on a device, report it plainly and adapt gracefully.
