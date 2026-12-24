import AVFoundation
import Combine
import CoreMotion
import Foundation

struct CoupledScalars {
    var coherence: Float = 0.72
    var resonance: Float = 0.68
    var sensorEnergy: Float = 0.0
    var swarmOrderR: Float = 0.68
    var tempo: Float = 1.0
    var harmonicRatio: Float = 1.0

    var hudSummary: String {
        let sensorPart = sensorEnergy > 0 ? " · Motion=\(Int(sensorEnergy * 100))%" : ""
        return String(format: "R=%.2f · C=%.2f · Swarm=%.2f%@", resonance, coherence, swarmOrderR, sensorPart)
    }
}

struct PersonaSwarmState {
    var phaseMain: Float = 0.1
    var phaseCoder: Float = 1.2
    var phaseReasoning: Float = 2.4
    var phaseMirror: Float = 3.8
    var couplingK: Float = 0.85
    var orderR: Float = 0.42
    var stepCount: Int = 0

    var regime: String {
        if orderR >= 0.82 { return "Phase Locked" }
        if orderR >= 0.55 { return "Harmonious" }
        return "Creative Friction"
    }

    mutating func step(dt: Float = 0.35) {
        let twoPi = Float.pi * 2.0
        let phases = [phaseMain, phaseCoder, phaseReasoning, phaseMirror]
        func delta(_ theta: Float, omega: Float) -> Float {
            var sum: Float = 0
            for p in phases { sum += sin(p - theta) }
            return omega + (couplingK / 4.0) * sum
        }
        func wrap(_ a: Float) -> Float {
            var r = a.truncatingRemainder(dividingBy: twoPi)
            if r < 0 { r += twoPi }
            return r
        }
        phaseMain = wrap(phaseMain + delta(phaseMain, omega: 0.16) * dt)
        phaseCoder = wrap(phaseCoder + delta(phaseCoder, omega: 0.21) * dt)
        phaseReasoning = wrap(phaseReasoning + delta(phaseReasoning, omega: 0.13) * dt)
        phaseMirror = wrap(phaseMirror + delta(phaseMirror, omega: 0.25) * dt)
        stepCount += 1
        recomputeOrder()
    }

    mutating func diverge() {
        phaseMain = 0.0
        phaseCoder = Float.pi * 0.5
        phaseReasoning = Float.pi
        phaseMirror = Float.pi * 1.5
        stepCount += 1
        recomputeOrder()
    }

    mutating func recomputeOrder() {
        let ps = [phaseMain, phaseCoder, phaseReasoning, phaseMirror]
        let cx = ps.reduce(Float(0)) { $0 + cos($1) } / 4.0
        let sy = ps.reduce(Float(0)) { $0 + sin($1) } / 4.0
        orderR = min(1.0, max(0.0, sqrt(cx * cx + sy * sy)))
    }
}

struct PairedNodeSync: Identifiable {
    let id: String
    let labelA: String
    let labelB: String
    var curiosity: Float
    var lorentzGamma: Float
    var seedNote: String
    var perturbationCount: Int = 0
}

enum RelayDistancePreset: String, CaseIterable, Identifiable {
    case earthMoon = "Earth → Moon"
    case earthMars = "Earth → Mars"
    case horizon = "Event Horizon"

    var id: String { rawValue }

    var delaySec: Double {
        switch self {
        case .earthMoon: return 1.3
        case .earthMars: return 4.5
        case .horizon: return 8.0
        }
    }
}

struct RelayMessage: Identifiable {
    let id = UUID()
    let fromAgent: String
    let toAgent: String
    let payload: String
    let deliverAt: Date

    func isDelivered(_ now: Date) -> Bool { now >= deliverAt }
    func remainingSec(_ now: Date) -> Double { max(0, deliverAt.timeIntervalSince(now)) }
}

struct BlackboardEntry: Identifiable, Codable {
    var id = UUID()
    let source: String
    let summary: String
    let timestamp: Date
}

final class LocalForgeCore: ObservableObject {
    @Published var scalars = CoupledScalars()
    @Published var swarm = PersonaSwarmState()
    @Published var pair = PairedNodeSync(
        id: "mirror-forge",
        labelA: "Mirror",
        labelB: "Forge",
        curiosity: 0.62,
        lorentzGamma: 1.0,
        seedNote: "Cross-device harmonic sync"
    )
    @Published var relayPreset: RelayDistancePreset = .earthMoon
    @Published var relayQueue: [RelayMessage] = []
    @Published var blackboard: [BlackboardEntry] = []
    @Published var activityLog: [String] = ["iOS Vessel ready — BFSK Air-Link active."]
    @Published var cymaticsEnabled = true
    @Published var motionEnabled = false
    @Published var emergentSpeakEnabled = false
    @Published var lastSpokenLine = "Emergent voice standby."
    @Published var sensorEnergy: Float = 0.0
    @Published var accelMag: Double = 0.0
    @Published var magMicroTesla: Double = 0.0

    let modem = AcousticModem()
    private let synthesizer = AVSpeechSynthesizer()
    private let motionManager = CMMotionManager()
    private var lastSpeakTime: Date = .distantPast
    private var relayTimer: Timer?
    private let storageKey = "localforge_ios_blackboard_v1"

    init() {
        loadBlackboard()
        modem.onPacketReceived = { [weak self] text in
            self?.handleIncomingAirLink(text)
        }
        recomputeScalars()
        relayTimer = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: true) { [weak self] _ in
            self?.checkRelayDeliveries()
        }
    }

    func recomputeScalars() {
        let r = min(1.0, max(0.15, 0.50 * swarm.orderR + 0.30 * pair.curiosity + 0.20 * sensorEnergy))
        let c = min(1.0, max(0.20, 0.65 * swarm.orderR + 0.35 * (1.0 - sensorEnergy * 0.4)))
        let t = min(1.8, max(0.55, 0.72 + 0.55 * r + 0.25 * sensorEnergy))
        let h = min(1.25, max(0.85, 0.88 + 0.24 * r + 0.08 * sensorEnergy))
        scalars = CoupledScalars(
            coherence: c,
            resonance: r,
            sensorEnergy: sensorEnergy,
            swarmOrderR: swarm.orderR,
            tempo: t,
            harmonicRatio: h
        )
    }

    func stepSwarm() {
        swarm.step()
        recomputeScalars()
        appendBlackboard(source: "swarm", summary: String(format: "Swarm step #%d R=%.2f (%@)", swarm.stepCount, swarm.orderR, swarm.regime))
        maybeSpeak("Swarm phase updated. Order R \(String(format: "%.2f", swarm.orderR)).")
    }

    func divergeSwarm() {
        swarm.diverge()
        recomputeScalars()
        log("Swarm set to creative offset (R=\(String(format: "%.2f", swarm.orderR)))")
    }

    func perturbPair(curiosityDelta: Float, gammaDelta: Float, seed: String?) {
        pair.curiosity = min(0.98, max(0.10, pair.curiosity + curiosityDelta))
        pair.lorentzGamma = min(5.0, max(1.0, pair.lorentzGamma + gammaDelta))
        if let s = seed?.trimmingCharacters(in: .whitespacesAndNewlines), !s.isEmpty {
            pair.seedNote = s
        }
        pair.perturbationCount += 1
        recomputeScalars()
        appendBlackboard(source: "sync", summary: String(format: "Pair #%d C=%.2f γ=%.2fx %@", pair.perturbationCount, pair.curiosity, pair.lorentzGamma, pair.seedNote))
    }

    func sendRelay(payload: String) {
        let msg = RelayMessage(
            fromAgent: "iOS",
            toAgent: "A16",
            payload: payload,
            deliverAt: Date().addingTimeInterval(relayPreset.delaySec)
        )
        relayQueue.append(msg)
        log("Relay queued (\(relayPreset.rawValue)): \(payload)")
    }

    private func checkRelayDeliveries() {
        let now = Date()
        var deliveredAny = false
        for msg in relayQueue where msg.isDelivered(now) {
            if !blackboard.contains(where: { $0.source == "relay" && $0.summary.contains(msg.payload) }) {
                appendBlackboard(source: "relay", summary: "\(msg.fromAgent)→\(msg.toAgent): \(msg.payload)")
                maybeSpeak("Relay delivered: \(msg.payload)")
                deliveredAny = true
            }
        }
        if deliveredAny { objectWillChange.send() }
    }

    func handleIncomingAirLink(_ text: String) {
        appendBlackboard(source: "airlink", summary: "RX: \(text)")
        log("Air-Link RX decoded: \"\(text)\"")
        maybeSpeak("Signal received from node: \(text)")
    }

    func toggleMotion(_ on: Bool) {
        motionEnabled = on
        if on {
            motionManager.accelerometerUpdateInterval = 0.2
            motionManager.magnetometerUpdateInterval = 0.25
            motionManager.startAccelerometerUpdates(to: .main) { [weak self] data, _ in
                guard let self = self, let a = data?.acceleration else { return }
                let mag = sqrt(a.x * a.x + a.y * a.y + a.z * a.z)
                self.accelMag = mag
                let delta = abs(mag - 1.0)
                self.sensorEnergy = Float(min(1.0, max(0.0, delta * 0.8 + (self.magMicroTesla > 0 ? min(0.4, self.magMicroTesla / 150.0) : 0))))
                self.recomputeScalars()
            }
            if motionManager.isMagnetometerAvailable {
                motionManager.startMagnetometerUpdates(to: .main) { [weak self] data, _ in
                    guard let self = self, let m = data?.magneticField else { return }
                    self.magMicroTesla = sqrt(m.x * m.x + m.y * m.y + m.z * m.z)
                }
            }
            log("CoreMotion sensors enabled")
        } else {
            motionManager.stopAccelerometerUpdates()
            motionManager.stopMagnetometerUpdates()
            sensorEnergy = 0
            recomputeScalars()
            log("CoreMotion sensors paused")
        }
    }

    func maybeSpeak(_ line: String) {
        guard emergentSpeakEnabled else { return }
        guard Date().timeIntervalSince(lastSpeakTime) >= 6.0 else { return }
        lastSpeakTime = Date()
        lastSpokenLine = line
        let utterance = AVSpeechUtterance(string: line)
        utterance.pitchMultiplier = min(1.5, max(0.7, scalars.harmonicRatio))
        utterance.rate = AVSpeechUtteranceDefaultSpeechRate * min(1.25, max(0.8, scalars.tempo * 0.9))
        synthesizer.speak(utterance)
    }

    func appendBlackboard(source: String, summary: String) {
        blackboard.append(BlackboardEntry(source: source, summary: summary, timestamp: Date()))
        if blackboard.count > 16 { blackboard.removeFirst(blackboard.count - 16) }
        if let encoded = try? JSONEncoder().encode(blackboard) {
            UserDefaults.standard.set(encoded, forKey: storageKey)
        }
        log("[\(source.uppercased())] \(summary)")
    }

    func clearBlackboard() {
        blackboard.removeAll()
        UserDefaults.standard.removeObject(forKey: storageKey)
        log("Shared blackboard cleared")
    }

    private func loadBlackboard() {
        if let data = UserDefaults.standard.data(forKey: storageKey),
           let decoded = try? JSONDecoder().decode([BlackboardEntry].self, from: data) {
            blackboard = decoded
        }
    }

    func log(_ line: String) {
        activityLog.insert(line, at: 0)
        if activityLog.count > 24 { activityLog.removeLast() }
    }
}
