import SwiftUI

/// Live breathing 5-fold aperiodic quasicrystal backdrop + Inverse Cymatics standing-wave interference.
struct CortexBackdropView: View {
    let resonance: Float
    let coherence: Float
    let tempo: Float
    let cymaticsEnabled: Bool

    @State private var touchPoint: CGPoint? = nil
    @State private var touchTime: Date = .distantPast

    var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate * Double(tempo)
            Canvas { context, size in
                let bg = Gradient(colors: [
                    Color(red: 0.03, green: 0.05, blue: 0.09),
                    Color(red: 0.04, green: 0.08, blue: 0.14),
                    Color(red: 0.02, green: 0.04, blue: 0.08)
                ])
                context.fill(
                    Path(CGRect(origin: .zero, size: size)),
                    with: .linearGradient(bg, startPoint: .zero, endPoint: CGPoint(x: size.width, y: size.height))
                )

                let cx = size.width * 0.5
                let cy = size.height * 0.42
                let maxR = max(size.width, size.height) * 0.65

                // 5-fold aperiodic radial lattice
                let breath = 1.0 + 0.06 * sin(t * 1.1)
                for family in 0..<5 {
                    let angle = Double(family) * Double.pi / 5.0 + t * 0.03
                    let dx = cos(angle)
                    let dy = sin(angle)
                    let nx = -dy
                    let ny = dx
                    for k in -6...6 {
                        let ratio = Double(k) * 58.0 * breath + Double(family % 2) * 19.0
                        let px = cx + nx * ratio
                        let py = cy + ny * ratio
                        var path = Path()
                        path.move(to: CGPoint(x: px - dx * maxR, y: py - dy * maxR))
                        path.addLine(to: CGPoint(x: px + dx * maxR, y: py + dy * maxR))
                        let alpha = 0.06 + 0.09 * Double(resonance) * (0.5 + 0.5 * sin(t + Double(k) * 0.6))
                        context.stroke(
                            path,
                            with: .color(Color(red: 0.25, green: 0.85, blue: 0.95).opacity(alpha)),
                            lineWidth: 1.0
                        )
                    }
                }

                // Inverse Cymatics standing-wave interference rings
                if cymaticsEnabled {
                    let ringCount = 6
                    for i in 1...ringCount {
                        let r = Double(i) * (36.0 + 14.0 * Double(coherence)) + sin(t * 1.6 + Double(i)) * 8.0
                        var wave = Path()
                        let steps = 72
                        for s in 0...steps {
                            let theta = Double(s) / Double(steps) * Double.pi * 2.0
                            let mod = 1.0 + 0.08 * Double(resonance) * sin(theta * 5.0 + t * 2.0 + Double(i))
                            let x = cx + cos(theta) * r * mod
                            let y = cy + sin(theta) * r * mod
                            if s == 0 { wave.move(to: CGPoint(x: x, y: y)) }
                            else { wave.addLine(to: CGPoint(x: x, y: y)) }
                        }
                        let col = i % 2 == 0
                            ? Color(red: 0.62, green: 0.42, blue: 1.0)
                            : Color(red: 0.16, green: 0.92, blue: 0.78)
                        context.stroke(
                            wave,
                            with: .color(col.opacity(0.18 + 0.12 * Double(resonance))),
                            lineWidth: 1.2
                        )
                    }
                }

                // Reactive touch ripple
                if let pt = touchPoint {
                    let age = timeline.date.timeIntervalSince(touchTime)
                    if age < 2.2 {
                        let radius = age * 140.0
                        let alpha = max(0.0, 1.0 - age / 2.2) * 0.45
                        let rect = CGRect(x: pt.x - radius, y: pt.y - radius, width: radius * 2, height: radius * 2)
                        context.stroke(
                            Path(ellipseIn: rect),
                            with: .color(Color.cyan.opacity(alpha)),
                            lineWidth: 2.0
                        )
                    }
                }
            }
        }
        .ignoresSafeArea()
        .gesture(
            DragGesture(minimumDistance: 0)
                .onChanged { value in
                    touchPoint = value.location
                    touchTime = Date()
                }
        )
    }
}
