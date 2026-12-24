import AVFoundation
import Combine
import Foundation

/// Exact wire-compatible BFSK acoustic bands shared with Android LocalForge AcousticModemEngine.
/// Frame format: 6 preamble symbols + [0xA5][len 1..48][UTF-8 payload][CRC-8 poly 0x07] + 2 tail symbols.
/// Duration-locked to 50 ms/bit (~20 baud) so 44.1 kHz Android and 48 kHz iOS devices interoperate seamlessly.
enum AcousticBand: String, CaseIterable, Identifiable {
    case audibleChime = "audible"
    case highChirp = "chirp"
    case harmonicLow = "low"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .audibleChime: return "Audible (1.35/1.85 kHz)"
        case .highChirp: return "High Chirp (3.4/4.2 kHz)"
        case .harmonicLow: return "Low Room (720/980 Hz)"
        }
    }

    var preambleHz: Double {
        switch self {
        case .audibleChime: return 2200.0
        case .highChirp: return 4800.0
        case .harmonicLow: return 1240.0
        }
    }

    var markHz: Double {
        switch self {
        case .audibleChime: return 1850.0
        case .highChirp: return 4200.0
        case .harmonicLow: return 980.0
        }
    }

    var spaceHz: Double {
        switch self {
        case .audibleChime: return 1350.0
        case .highChirp: return 3400.0
        case .harmonicLow: return 720.0
        }
    }
}

final class AcousticModem: ObservableObject {
    static let bitDurationSec: Double = 0.050 // 50 ms per symbol (~20 baud)
    static let maxPayloadBytes = 48
    static let syncByte: UInt8 = 0xA5
    static let preambleBits = 6

    @Published var selectedBand: AcousticBand = .audibleChime
    @Published var isTransmitting = false
    @Published var isListening = false
    @Published var lastSentText = ""
    @Published var lastReceivedText = ""
    @Published var lastSignalRatio: Float = 0.0
    @Published var statusNote = "Ready — offline BFSK link compatible with Android A16 & iOS."

    private var txEngine: AVAudioEngine?
    private var rxEngine: AVAudioEngine?
    private var pendingSamples: [Float] = []
    private var preambleHits = 0
    private var collecting = false
    private var collectedBits: [Int] = []
    private var expectedTotalBits = (maxPayloadBytes + 3) * 8

    var onPacketReceived: ((String) -> Void)?

    // MARK: - Protocol Framing & CRC-8 (poly 0x07)

    static func crc8(_ bytes: [UInt8]) -> UInt8 {
        var crc: Int = 0
        for b in bytes {
            crc ^= Int(b)
            for _ in 0..<8 {
                if (crc & 0x80) != 0 {
                    crc = ((crc << 1) ^ 0x07) & 0xFF
                } else {
                    crc = (crc << 1) & 0xFF
                }
            }
        }
        return UInt8(crc & 0xFF)
    }

    static func buildFrameBytes(_ text: String) -> [UInt8] {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        var payload = Array(trimmed.utf8)
        if payload.count > maxPayloadBytes {
            payload = Array(payload.prefix(maxPayloadBytes))
        }
        let crc = crc8(payload)
        var out: [UInt8] = [syncByte, UInt8(payload.count)]
        out.append(contentsOf: payload)
        out.append(crc)
        return out
    }

    static func modulateFrame(_ text: String, band: AcousticBand, sampleRate: Double = 44100.0) -> [Float] {
        let frame = buildFrameBytes(text)
        let bitSamples = max(64, Int((sampleRate * bitDurationSec).rounded()))
        let fade = max(16, bitSamples / 10)
        var out: [Float] = []
        out.reserveCapacity((preambleBits + frame.count * 8 + 2) * bitSamples)
        var phase: Double = 0.0

        func writeTone(freqHz: Double, amp: Double) {
            let inc = 2.0 * Double.pi * freqHz / sampleRate
            for i in 0..<bitSamples {
                let env: Double
                if i < fade {
                    env = Double(i) / Double(fade)
                } else if i >= bitSamples - fade {
                    env = Double(bitSamples - 1 - i) / Double(fade)
                } else {
                    env = 1.0
                }
                let sample = Float(sin(phase) * env * amp)
                out.append(sample)
                phase = (phase + inc).truncatingRemainder(dividingBy: 2.0 * Double.pi)
            }
        }

        for _ in 0..<preambleBits {
            writeTone(freqHz: band.preambleHz, amp: 0.72)
        }
        for byte in frame {
            for bit in stride(from: 7, through: 0, by: -1) {
                let isOne = ((byte >> bit) & 1) == 1
                writeTone(freqHz: isOne ? band.markHz : band.spaceHz, amp: 0.78)
            }
        }
        writeTone(freqHz: band.preambleHz, amp: 0.15)
        writeTone(freqHz: band.preambleHz, amp: 0.0)
        return out
    }

    static func goertzelPower(samples: ArraySlice<Float>, targetHz: Double, sampleRate: Double) -> Double {
        let count = samples.count
        guard count > 0 else { return 0 }
        let k = Int(0.5 + (Double(count) * targetHz) / sampleRate)
        let omega = (2.0 * Double.pi * Double(k)) / Double(count)
        let coeff = 2.0 * cos(omega)
        var q1 = 0.0
        var q2 = 0.0
        for s in samples {
            let q0 = coeff * q1 - q2 + Double(s)
            q2 = q1
            q1 = q0
        }
        return q1 * q1 + q2 * q2 - q1 * q2 * coeff
    }

    static func decodeFrameBits(_ bits: [Int]) -> String? {
        guard bits.count >= 24 else { return nil }
        func readByte(_ idx: Int) -> UInt8 {
            var v = 0
            let base = idx * 8
            for b in 0..<8 {
                v = (v << 1) | (bits[base + b] & 1)
            }
            return UInt8(v & 0xFF)
        }
        guard readByte(0) == syncByte else { return nil }
        let len = Int(readByte(1))
        guard (1...maxPayloadBytes).contains(len), bits.count >= (len + 3) * 8 else { return nil }
        var payload = [UInt8]()
        payload.reserveCapacity(len)
        for i in 0..<len {
            payload.append(readByte(2 + i))
        }
        let receivedCrc = readByte(2 + len)
        guard crc8(payload) == receivedCrc else { return nil }
        return String(bytes: payload, encoding: .utf8)
    }

    // MARK: - Transmit (AVAudioEngine)

    func transmit(_ text: String) {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !clean.isEmpty, !isTransmitting else { return }
        let band = selectedBand
        isTransmitting = true
        statusNote = "Transmitting \(clean.count) chars over \(band.label)…"

        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self = self else { return }
            do {
                let session = AVAudioSession.sharedInstance()
                try session.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth])
                try session.setActive(true)

                let sampleRate = session.sampleRate > 0 ? session.sampleRate : 44100.0
                let samples = Self.modulateFrame(clean, band: band, sampleRate: sampleRate)
                guard let format = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1),
                      let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(samples.count)) else {
                    throw NSError(domain: "LocalForge", code: -1, userInfo: [NSLocalizedDescriptionKey: "Audio buffer alloc failed"])
                }
                buffer.frameLength = AVAudioFrameCount(samples.count)
                if let ch = buffer.floatChannelData?[0] {
                    samples.withUnsafeBufferPointer { ptr in
                        ch.update(from: ptr.baseAddress!, count: samples.count)
                    }
                }

                let engine = AVAudioEngine()
                let player = AVAudioPlayerNode()
                engine.attach(player)
                engine.connect(player, to: engine.mainMixerNode, format: format)
                try engine.start()
                self.txEngine = engine

                player.scheduleBuffer(buffer, at: nil, options: []) {
                    DispatchQueue.main.async {
                        engine.stop()
                        self.txEngine = nil
                        self.isTransmitting = false
                        self.lastSentText = clean
                        self.statusNote = "Sent via \(band.label)"
                    }
                }
                player.play()
            } catch {
                DispatchQueue.main.async {
                    self.isTransmitting = false
                    self.statusNote = "TX error: \(error.localizedDescription)"
                }
            }
        }
    }

    // MARK: - Receive (AVAudioEngine Mic Tap + Goertzel)

    func toggleListening() {
        if isListening {
            stopListening()
        } else {
            startListening()
        }
    }

    func startListening() {
        guard !isListening else { return }
        let session = AVAudioSession.sharedInstance()
        session.requestRecordPermission { [weak self] granted in
            DispatchQueue.main.async {
                guard let self = self else { return }
                guard granted else {
                    self.statusNote = "Microphone permission required for Air-Link RX."
                    return
                }
                self.beginCapture()
            }
        }
    }

    private func beginCapture() {
        do {
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth])
            try session.setActive(true)

            let engine = AVAudioEngine()
            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            let sampleRate = format.sampleRate > 0 ? format.sampleRate : 44100.0
            let bitSamples = max(64, Int((sampleRate * Self.bitDurationSec).rounded()))
            let band = self.selectedBand

            pendingSamples.removeAll(keepingCapacity: true)
            preambleHits = 0
            collecting = false
            collectedBits.removeAll(keepingCapacity: true)

            input.installTap(onBus: 0, bufferSize: AVAudioFrameCount(bitSamples), format: format) { [weak self] pcm, _ in
                guard let self = self, let data = pcm.floatChannelData?[0] else { return }
                let count = Int(pcm.frameLength)
                self.pendingSamples.append(contentsOf: UnsafeBufferPointer(start: data, count: count))
                while self.pendingSamples.count >= bitSamples {
                    let chunk = self.pendingSamples[0..<bitSamples]
                    self.processSymbol(chunk, band: band, sampleRate: sampleRate)
                    self.pendingSamples.removeFirst(bitSamples)
                }
            }

            engine.prepare()
            try engine.start()
            rxEngine = engine
            isListening = true
            statusNote = "Listening on \(band.label)… play signal from Android A16 or iPhone"
        } catch {
            statusNote = "RX error: \(error.localizedDescription)"
        }
    }

    private func processSymbol(_ chunk: ArraySlice<Float>, band: AcousticBand, sampleRate: Double) {
        let pPre = Self.goertzelPower(samples: chunk, targetHz: band.preambleHz, sampleRate: sampleRate)
        let pMark = Self.goertzelPower(samples: chunk, targetHz: band.markHz, sampleRate: sampleRate)
        let pSpace = Self.goertzelPower(samples: chunk, targetHz: band.spaceHz, sampleRate: sampleRate)
        let peak = max(pPre, max(pMark, pSpace))
        let noiseFloor = (pPre + pMark + pSpace) / 3.0 + 0.0001
        let ratio = Float(min(3.0, max(0.0, peak / noiseFloor)) / 3.0)

        DispatchQueue.main.async {
            self.lastSignalRatio = ratio
        }

        if !collecting {
            if pPre > pMark * 1.45 && pPre > pSpace * 1.45 && pPre > 0.35 {
                preambleHits += 1
            } else if preambleHits >= 3 {
                collecting = true
                collectedBits.removeAll(keepingCapacity: true)
                collectedBits.append(pMark >= pSpace ? 1 : 0)
                expectedTotalBits = (Self.maxPayloadBytes + 3) * 8
            } else {
                preambleHits = 0
            }
        } else {
            collectedBits.append(pMark >= pSpace ? 1 : 0)
            if collectedBits.count == 16 {
                var len = 0
                for b in 8..<16 { len = (len << 1) | collectedBits[b] }
                if (1...Self.maxPayloadBytes).contains(len) {
                    expectedTotalBits = (len + 3) * 8
                } else {
                    collecting = false
                    preambleHits = 0
                    collectedBits.removeAll(keepingCapacity: true)
                }
            }
            if collectedBits.count >= expectedTotalBits {
                let decoded = Self.decodeFrameBits(collectedBits)
                collecting = false
                preambleHits = 0
                collectedBits.removeAll(keepingCapacity: true)
                if let msg = decoded {
                    DispatchQueue.main.async {
                        self.lastReceivedText = msg
                        self.statusNote = "RX decoded: \"\(msg)\""
                        self.onPacketReceived?(msg)
                    }
                }
            }
        }
    }

    func stopListening() {
        rxEngine?.inputNode.removeTap(onBus: 0)
        rxEngine?.stop()
        rxEngine = nil
        isListening = false
        statusNote = "RX standby"
    }
}
