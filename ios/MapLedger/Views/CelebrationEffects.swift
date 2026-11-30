import SwiftUI

struct PurchaseFireworksOverlay: View {
    let triggerId: UUID?
    let accentColor: Color
    let categoryColor: Color

    @State private var burstStart: Date?
    @State private var seeds: [SparkParticle] = []

    struct SparkParticle: Identifiable {
        let id: Int
        let angle: Double
        let speed: Double
        let size: CGFloat
        let toneIdx: Int
    }

    var body: some View {
        TimelineView(.animation(paused: burstStart == nil)) { timeline in
            Canvas { context, size in
                guard let start = burstStart else { return }
                let elapsed = timeline.date.timeIntervalSince(start)
                let duration = 0.92
                guard elapsed >= 0, elapsed <= duration else {
                    Task { @MainActor in burstStart = nil }
                    return
                }

                let t = elapsed / duration
                let origin = CGPoint(x: size.width * 0.5, y: 120)
                let palette: [Color] = [
                    categoryColor,
                    accentColor,
                    Color(red: 0.84, green: 0.66, blue: 0.49),
                    Color(red: 0.78, green: 0.39, blue: 0.26),
                    Color(red: 0.49, green: 0.65, blue: 0.58),
                ]

                for s in seeds {
                    let dist = s.speed * (1.0 - pow(1.0 - t, 2.4))
                    let x = origin.x + cos(s.angle) * dist
                    let y = origin.y + sin(s.angle) * dist * 0.72 + (t * t * 76.0)
                    let alpha = max(0.0, 1.0 - pow(t, 1.6))
                    let r = s.size * CGFloat(1.0 - t * 0.45)
                    let rect = CGRect(x: x - r, y: y - r, width: r * 2, height: r * 2)
                    context.fill(Path(ellipseIn: rect), with: .color(palette[s.toneIdx % palette.count].opacity(alpha)))
                }
            }
        }
        .allowsHitTesting(false)
        .onChange(of: triggerId) { _, next in
            guard next != nil else { return }
            seeds = (0..<26).map { i in
                let baseAngle = (Double(i) / 26.0) * Double.pi * 2.0
                let jitter = Double((i * 37) % 19) * 0.02
                return SparkParticle(
                    id: i,
                    angle: baseAngle + jitter,
                    speed: Double(68 + (i * 23) % 88),
                    size: CGFloat(3.0 + Double(i % 3) * 1.4),
                    toneIdx: i
                )
            }
            burstStart = Date()
        }
    }
}

struct RippleTransitionModifier: ViewModifier {
    let trigger: Bool
    var originNormalized: CGPoint = CGPoint(x: 0.62, y: 0.08)

    @State private var rippleStart: Date?

    func body(content: Content) -> some View {
        content
            .overlay {
                TimelineView(.animation(paused: rippleStart == nil)) { timeline in
                    rippleRing(at: timeline.date)
                }
            }
            .onChange(of: trigger) { _, _ in
                rippleStart = Date()
            }
    }

    @ViewBuilder
    private func rippleRing(at date: Date) -> some View {
        GeometryReader { geo in
            let progress: CGFloat = {
                guard let start = rippleStart else { return 0 }
                let p = CGFloat(date.timeIntervalSince(start) / 0.72)
                if p >= 1 {
                    Task { @MainActor in rippleStart = nil }
                    return 0
                }
                return max(0, p)
            }()

            if progress > 0.001 && progress < 0.999 {
                let origin = CGPoint(x: geo.size.width * originNormalized.x, y: geo.size.height * originNormalized.y)
                let maxRadius = hypot(geo.size.width, geo.size.height) * 1.05
                let radius = maxRadius * progress
                Circle()
                    .strokeBorder(Color.white.opacity(0.5 * (1 - progress)), lineWidth: 3)
                    .frame(width: radius * 2, height: radius * 2)
                    .position(origin)
                    .blur(radius: 2)
            }
        }
        .allowsHitTesting(false)
    }
}

struct TidelineRevealModifier: ViewModifier {
    let triggerKey: String
    let animate: Bool
    let glowColor: Color

    @State private var startAt: Date?

    func body(content: Content) -> some View {
        TimelineView(.animation(paused: startAt == nil)) { timeline in
            let progress: CGFloat = {
                guard animate, let startAt else { return 1.0 }
                let elapsed = timeline.date.timeIntervalSince(startAt)
                let p = CGFloat(min(1.0, max(0.0, elapsed / 0.68)))
                if p >= 1.0 {
                    Task { @MainActor in self.startAt = nil }
                }
                return p
            }()

            content
                .overlay {
                    if progress < 0.995 {
                        GeometryReader { geo in
                            let x = max(0, min(geo.size.width, geo.size.width * progress))
                            LinearGradient(
                                colors: [.clear, glowColor.opacity(0.32), glowColor.opacity(0.60), .clear],
                                startPoint: .leading,
                                endPoint: .trailing
                            )
                            .frame(width: 28, height: geo.size.height)
                            .position(x: x, y: geo.size.height / 2)
                            .blur(radius: 4)
                        }
                        .allowsHitTesting(false)
                    }
                }
                .mask(alignment: .leading) {
                    GeometryReader { geo in
                        Rectangle()
                            .frame(width: progress >= 0.995 ? geo.size.width : max(1, geo.size.width * progress))
                    }
                }
        }
        .onAppear {
            if animate { startAt = Date() }
        }
        .onChange(of: triggerKey) { _, _ in
            if animate { startAt = Date() }
        }
    }
}
