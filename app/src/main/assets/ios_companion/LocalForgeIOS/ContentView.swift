import SwiftUI

struct ContentView: View {
    @EnvironmentObject var core: LocalForgeCore
    @State private var airLinkDraft = "PING IOS SYNC"
    @State private var relayDraft = "Align context weights across nodes"
    @State private var seedDraft = ""

    var body: some View {
        ZStack {
            CortexBackdropView(
                resonance: core.scalars.resonance,
                coherence: core.scalars.coherence,
                tempo: core.scalars.tempo,
                cymaticsEnabled: core.cymaticsEnabled
            )

            ScrollView {
                VStack(spacing: 14) {
                    headerCard
                    airLinkCard
                    swarmCard
                    controlsCard
                    pairSyncCard
                    relayCard
                    blackboardCard
                }
                .padding()
            }
        }
    }

    private var headerCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("LOCALFORGE · iOS VESSEL")
                .font(.caption.bold())
                .foregroundColor(.cyan)
            Text(core.scalars.hudSummary)
                .font(.system(.caption, design: .monospaced))
                .foregroundColor(.white.opacity(0.9))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.cyan.opacity(0.35), lineWidth: 1))
    }

    private var airLinkCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Label("CROSS-DEVICE ACOUSTIC AIR-LINK", systemImage: "waveform")
                    .font(.caption.bold())
                    .foregroundColor(.mint)
                Spacer()
                if core.modem.isListening || core.modem.isTransmitting {
                    Text(core.modem.isTransmitting ? "TX" : "RX LIVE")
                        .font(.caption2.bold())
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Color.mint.opacity(0.25), in: Capsule())
                }
            }
            Text(core.modem.statusNote)
                .font(.caption2)
                .foregroundColor(.secondary)

            Picker("Band", selection: $core.modem.selectedBand) {
                ForEach(AcousticBand.allCases) { band in
                    Text(band.label).tag(band)
                }
            }
            .pickerStyle(.segmented)

            if core.modem.isListening {
                ProgressView(value: core.modem.lastSignalRatio)
                    .tint(.mint)
            }

            TextField("Message to Galaxy A16 / iPhone (max 48 chars)", text: $airLinkDraft)
                .textFieldStyle(.roundedBorder)
                .onChange(of: airLinkDraft) { newVal in
                    if newVal.count > 48 { airLinkDraft = String(newVal.prefix(48)) }
                }

            HStack(spacing: 10) {
                Button {
                    core.modem.transmit(airLinkDraft)
                } label: {
                    Label("Transmit", systemImage: "antenna.radiowaves.left.and.right")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .tint(.cyan)
                .disabled(airLinkDraft.trimmingCharacters(in: .whitespaces).isEmpty || core.modem.isTransmitting)

                Button {
                    core.modem.toggleListening()
                } label: {
                    Label(core.modem.isListening ? "Stop RX" : "Listen RX", systemImage: "mic.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .tint(.mint)
            }

            if !core.modem.lastReceivedText.isEmpty {
                Text("Last RX: \(core.modem.lastReceivedText)")
                    .font(.system(.caption2, design: .monospaced))
                    .foregroundColor(.mint)
            }
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.mint.opacity(0.45), lineWidth: 1))
    }

    private var swarmCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("COUPLED PHASE SWARM")
                    .font(.caption.bold())
                    .foregroundColor(.purple)
                Spacer()
                Text(String(format: "R=%.2f · %@", core.swarm.orderR, core.swarm.regime))
                    .font(.caption2.monospaced())
                    .foregroundColor(.purple)
            }
            HStack(spacing: 14) {
                Canvas { context, size in
                    let r = min(size.width, size.height) * 0.42
                    let c = CGPoint(x: size.width / 2, y: size.height / 2)
                    context.stroke(
                        Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)),
                        with: .color(.purple.opacity(0.35)),
                        lineWidth: 2
                    )
                    let pts: [(Float, Color)] = [
                        (core.swarm.phaseMain, .cyan),
                        (core.swarm.phaseCoder, .mint),
                        (core.swarm.phaseReasoning, .purple),
                        (core.swarm.phaseMirror, .orange)
                    ]
                    for (theta, col) in pts {
                        let px = c.x + CGFloat(cos(theta)) * r
                        let py = c.y + CGFloat(sin(theta)) * r
                        var line = Path()
                        line.move(to: c)
                        line.addLine(to: CGPoint(x: px, y: py))
                        context.stroke(line, with: .color(col.opacity(0.6)), lineWidth: 2)
                        context.fill(Path(ellipseIn: CGRect(x: px - 5, y: py - 5, width: 10, height: 10)), with: .color(col))
                    }
                }
                .frame(width: 72, height: 72)

                VStack(alignment: .leading, spacing: 6) {
                    Text(String(format: "Coupling K = %.2f · Step #%d", core.swarm.couplingK, core.swarm.stepCount))
                        .font(.caption2)
                    Slider(value: $core.swarm.couplingK, in: 0.1...2.0)
                        .tint(.purple)
                }
            }
            HStack(spacing: 10) {
                Button("Step Swarm") { core.stepSwarm() }
                    .buttonStyle(.borderedProminent)
                    .tint(.purple)
                    .frame(maxWidth: .infinity)
                Button("Creative Offset") { core.divergeSwarm() }
                    .buttonStyle(.bordered)
                    .frame(maxWidth: .infinity)
            }
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.purple.opacity(0.4), lineWidth: 1))
    }

    private var controlsCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Toggle("Emergent Voice (AVSpeechSynthesizer)", isOn: $core.emergentSpeakEnabled)
            Toggle("CoreMotion Hardware Sensors", isOn: Binding(
                get: { core.motionEnabled },
                set: { core.toggleMotion($0) }
            ))
            Toggle("Inverse Cymatics Overlay", isOn: $core.cymaticsEnabled)
            if core.motionEnabled {
                Text(String(format: "Accel %.2f g · Mag %.1f µT · Energy %d%%", core.accelMag, core.magMicroTesla, Int(core.sensorEnergy * 100)))
                    .font(.system(.caption2, design: .monospaced))
                    .foregroundColor(.cyan)
            }
            Text(core.lastSpokenLine)
                .font(.caption2)
                .foregroundColor(.secondary)
        }
        .font(.caption)
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
    }

    private var pairSyncCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("PAIRED SYNC: \(core.pair.labelA) ⇄ \(core.pair.labelB)")
                .font(.caption.bold())
                .foregroundColor(.cyan)
            Text(String(format: "Curiosity %.2f · Lorentz γ = %.2fx · Sync #%d\nSeed: %@", core.pair.curiosity, core.pair.lorentzGamma, core.pair.perturbationCount, core.pair.seedNote))
                .font(.caption2)
            TextField("Update seed note", text: $seedDraft)
                .textFieldStyle(.roundedBorder)
            HStack(spacing: 8) {
                Button("Curiosity +0.1") { core.perturbPair(curiosityDelta: 0.1, gammaDelta: 0, seed: seedDraft) }
                    .buttonStyle(.bordered)
                Button("γ +0.25x") { core.perturbPair(curiosityDelta: 0, gammaDelta: 0.25, seed: seedDraft) }
                    .buttonStyle(.bordered)
                Button("Dampen") { core.perturbPair(curiosityDelta: -0.1, gammaDelta: -0.25, seed: seedDraft) }
                    .buttonStyle(.bordered)
            }
            .font(.caption2)
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
    }

    private var relayCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("RELATIVISTIC RELAY QUEUE")
                .font(.caption.bold())
                .foregroundColor(.orange)
            Picker("Distance", selection: $core.relayPreset) {
                ForEach(RelayDistancePreset.allCases) { preset in
                    Text(preset.rawValue).tag(preset)
                }
            }
            .pickerStyle(.segmented)
            TextField("Delayed signal payload", text: $relayDraft)
                .textFieldStyle(.roundedBorder)
            Button("Transmit via \(core.relayPreset.rawValue)") {
                if !relayDraft.trimmingCharacters(in: .whitespaces).isEmpty {
                    core.sendRelay(payload: relayDraft)
                }
            }
            .buttonStyle(.borderedProminent)
            .tint(.orange)
            .frame(maxWidth: .infinity)

            let now = Date()
            ForEach(core.relayQueue.suffix(3).reversed()) { msg in
                let status = msg.isDelivered(now) ? "DELIVERED" : String(format: "IN FLIGHT (%.1fs)", msg.remainingSec(now))
                Text("• [\(status)] \(msg.fromAgent)→\(msg.toAgent): \(msg.payload)")
                    .font(.caption2.monospaced())
                    .foregroundColor(msg.isDelivered(now) ? .mint : .orange)
            }
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
    }

    private var blackboardCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("SHARED BLACKBOARD (\(core.blackboard.count)/16)")
                    .font(.caption.bold())
                Spacer()
                Button("Clear") { core.clearBlackboard() }
                    .font(.caption2)
            }
            if core.blackboard.isEmpty {
                Text("Empty — Air-Link packets, Swarm steps, and Relays appear here.")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            } else {
                ForEach(core.blackboard.suffix(6).reversed()) { entry in
                    Text("[\(entry.source.uppercased())] \(entry.summary)")
                        .font(.system(.caption2, design: .monospaced))
                        .lineLimit(2)
                }
            }
        }
        .padding(14)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 16))
    }
}
