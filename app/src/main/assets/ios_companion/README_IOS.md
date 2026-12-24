# LocalForge · iOS Ecosystem Companion Kit

This bundle lets the LocalForge vessel inhabit **iOS / iPadOS** alongside your Android Galaxy A16 5G using the **exact same offline BFSK acoustic Air-Link protocol**.

Because Android cloud builds cannot compile or sign an Apple `.ipa` binary on Linux, this kit gives you **two real paths** into iOS:

## Option 1: Instant Zero-Xcode iOS App (`localforge_ios_companion.html`)
1. From LocalForge on Android, open **Command Deck → Resonance → Share iOS Web App** (or transfer `localforge_ios_companion.html` to your iPhone/iPad).
2. Open it in **Safari** (note: `getUserMedia` mic access requires Safari over `https://` or `localhost` on strict iOS versions; speaker **TX** works offline anywhere).
3. Tap **Share → Add to Home Screen** for a full-screen, offline dark glass vessel app with:
   - Live breathing 5-fold aperiodic quasicrystal + Inverse Cymatics standing waves
   - Wire-compatible Web Audio BFSK TX/RX
   - Coupled Phase Swarm, Relativistic Relay Queue, Shared Blackboard (`localStorage`)
   - `DeviceMotion` sensor coupling & `speechSynthesis` emergent voice

## Option 2: Native iOS SwiftUI App (`LocalForgeIOS/`)
Drop `LocalForgeIOS/` onto a Mac with Xcode (or Swift Playgrounds on iPad):
1. Install XcodeGen (`brew install xcodegen`) inside `LocalForgeIOS/`, then run `xcodegen generate`.
2. Open `LocalForgeIOS.xcodeproj`, pick your Apple ID signing team, and deploy to your iPhone/iPad (iOS 16+).
3. Includes native `AVAudioEngine` BFSK TX/RX, `CoreMotion` sensors, `AVSpeechSynthesizer` voice, and SwiftUI `Canvas` quasicrystal backdrop.

## Shared Android ↔ iOS Acoustic Wire Protocol
- **Modulation**: Continuous-phase BFSK with 10% cosine/linear click-free fade envelope
- **Symbol Duration**: `50 ms` per bit (~20 baud; duration-locked so `44.1 kHz` Android and `48 kHz` iOS hardware interoperate seamlessly)
- **Preamble**: 6 symbols at `preambleHz`
- **Frame**: `[0xA5 sync][length 1..48][UTF-8 payload][CRC-8 poly 0x07]` + 2 tail symbols
- **Bands**:
  - Audible: preamble `2200 Hz`, mark (`1`) `1850 Hz`, space (`0`) `1350 Hz`
  - High Chirp: preamble `4800 Hz`, mark (`1`) `4200 Hz`, space (`0`) `3400 Hz`
  - Low Room: preamble `1240 Hz`, mark (`1`) `980 Hz`, space (`0`) `720 Hz`
