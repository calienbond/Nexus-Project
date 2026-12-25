# Nexus Project

**FREE WIFI AND AI FOR ALL TO BE — being not optional.**

Built with Google AI Studio. Nexus Project is an Android prototype for a community-powered, offline-first learning and AI network. It combines local AI models, persistent learning context, and nearby-device communication in one app.

Built and tested on a Galaxy A16 5G (4GB RAM) — a budget-friendly device available at 【entity-Walmart¦canonical_name=Walmart】.

## What it does — verified in code 24 Dec

### Mesh core
- **UDP 47470 discovery** for nearby peers
- **Store-and-forward queue** with dedupe and expiry
- **Watchdog auto-reconnect** for fallen nodes with backoff 15s → 300s
- **Live test:** 4-node mesh verified, swarmR 0.52

### Connectivity paths
- **Dongle path:** Freeinternet detection, optional pipe, automatic reroute when absent, **Freewifi** broadcast name
- **Legacy chain:** PAGER → 1G → 2G → 3G → 4G → 5G → Wi-Fi mesh
- **Error correction:** BCH / CRC across legacy transports
- **Gibberlink:** Acoustic data-over-sound with peer-AI handshake. 8 core phrases × 12 languages offline, free-form translation via local GGUF
- **Local Wi-Fi:** Android LocalOnlyHotspot for local network sharing when supported

### On-device AI
- **Run AI locally:** Load or download compatible open-weight `.gguf` models and run with llama.cpp. No model is bundled.
- **Router:** Route work to Main, Coder, and Reasoning models, including Reason → Code workflow
- **Engrams:** Valid interactions evolve persistent memory. Recall reinforces. User feedback, token speed, and available RAM adjust runtime profiles. This does not train model weights or silently rewrite the app.
- **Overseer:** Free Being maths engine, GGUF slot pick-on-device, pirate radio mesh audio **off by default**
- **Mic listener:** Offline speech recognition. Transcripts are private by default, encrypted opt-in share only.
- **App Forge:** Local workspace for AI-assisted projects and source export

### Privacy and presence
- **Rotating anonymous node IDs**
- **Capability metadata only** — no personal broadcast
- **Globe / radar** view of nearby nodes
- **WebRTC P2P video**
- **Neighbor broadcast**

## Honest limits

- Constant-state Overseer is **not landed yet**
- Model weights are **not bundled** — you provide `.gguf` files in Vault
- Comms repair patch is **not pushed yet**
- LocalOnlyHotspot creates **local Wi-Fi, not internet**. Android does not let an ordinary app silently turn that hotspot into a cellular gateway. Sharing an uplink must be enabled separately in Android system hotspot settings and depends on device, carrier, and data plan.
- The mesh exchanges supported data among nearby peers. It does not by itself provide universal internet access.
- Local inference needs no paid AI API, but downloading







PRELOG README
# Nexus Project
built with Google Ai Studio
**Free Wi-Fi and AI for all to be.** Nexus Project is an Android prototype exploring a community-powered, offline-first learning and AI network. It combines local AI models, persistent learning context, and nearby-device communication in one app.

## What it does

- **Run AI on your device:** load or download compatible open-weight `.gguf` models and run them locally with llama.cpp. Chat can route work to Main, Coder, and Reasoning models, including a Reason → Code workflow.
- **Adapt with use:** valid interactions can evolve persistent engrams, recalling a memory reinforces it, and user feedback plus measured token speed and available RAM can adjust runtime profiles. This updates memory and runtime settings; it does **not** train model weights or silently rewrite the app.
- **Work with limited connectivity:** use offline math, local notes and memories, and nearby-device mesh features such as UDP discovery and store-and-forward messaging.
- **Share a local Wi-Fi network:** Android's LocalOnlyHotspot lets nearby devices join a local network when supported by the device.
- **Build and export:** App Forge provides a local workspace for AI-assisted projects, and the app can export its bundled source for further development.

## Getting started
built with galaxy a16 5g 4 gig ram budget friendly choice at Walmart.
1. Install the app on an Android device running Android 8.0 (API 26) or newer.
2. Open **Vault** and import a `.gguf` model from device storage, or download a compatible model while online. No model is bundled with the app.
3. Assign models to the available roles, then start a conversation in **Router**. Model size, available memory, storage, and device performance affect what will run well.
4. Explore **Engrams** for saved context and **Forge** for local project work.

## Wi-Fi and connectivity: important limits

The app's LocalOnlyHotspot creates **local Wi-Fi**, not an internet connection. Android does not let an ordinary app silently turn that hotspot into a cellular internet gateway; sharing an uplink must be enabled separately in Android's system hotspot settings and may depend on the device, carrier, and data plan. The mesh can exchange supported data among nearby peers, but it does not itself provide universal internet access.

Local model inference does not require a paid AI API, but users need to provide model files and a device capable of running them. Downloading models, syncing with the internet, or using online services requires connectivity. Voice recognition and text-to-speech availability depend on Android and installed services.

## Build from source

Requirements: JDK 17 and Android SDK components for the project's configured compile SDK.

```bash
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. The GitHub Actions workflow also builds the debug APK on pushes and manual runs.

## Project guides

- [Vision](VISION.md) — a community-owned path toward freer connectivity, computation, and learning.


- [Architecture map](ARCHITECTURE_MAP.md) — source layout and subsystem descriptions.
- [Vessel synthesis map](VESSEL_SYNTHESIS_MAP.md) — system topology, platform boundaries, and design principles.

Nexus Project is an evolving prototype. Hardware, Android version, permissions, model compatibility, and network conditions can affect feature availability.
