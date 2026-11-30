import SwiftUI

func onlineChannelColor(placeId: String, category: ExpenseCategory) -> Color {
    switch placeId {
    case "online:taobao": return Color(red: 1.00, green: 0.42, blue: 0.00)
    case "online:jd": return Color(red: 0.88, green: 0.15, blue: 0.11)
    case "online:pdd": return Color(red: 0.88, green: 0.18, blue: 0.14)
    case "online:meituan": return Color(red: 0.96, green: 0.62, blue: 0.04)
    case "online:eleme": return Color(red: 0.00, green: 0.59, blue: 1.00)
    case "online:douyin": return Color(red: 0.39, green: 0.40, blue: 0.95)
    case "online:hema": return Color(red: 0.02, green: 0.71, blue: 0.83)
    case "online:didi": return Color(red: 0.98, green: 0.45, blue: 0.09)
    case "online:appstore": return Color(red: 0.15, green: 0.39, blue: 0.92)
    case "online:utility": return Color(red: 0.06, green: 0.73, blue: 0.51)
    default: return category.color
    }
}

private final class BubbleNode: Identifiable {
    let id: String
    var name: String
    var category: ExpenseCategory
    var totalCents: Int64
    var visits: Int
    var color: Color
    var radius: CGFloat
    var x: CGFloat
    var y: CGFloat
    var vx: CGFloat
    var vy: CGFloat
    let phase: Double

    init(
        id: String,
        name: String,
        category: ExpenseCategory,
        totalCents: Int64,
        visits: Int,
        color: Color,
        radius: CGFloat,
        x: CGFloat,
        y: CGFloat,
        vx: CGFloat,
        vy: CGFloat,
        phase: Double
    ) {
        self.id = id
        self.name = name
        self.category = category
        self.totalCents = totalCents
        self.visits = visits
        self.color = color
        self.radius = radius
        self.x = x
        self.y = y
        self.vx = vx
        self.vy = vy
        self.phase = phase
    }
}

private final class BubblePhysicsEngine {
    var nodes: [BubbleNode] = []
    var draggedId: String?
    var dragStartPoint: CGPoint?
    var lastHapticTime: TimeInterval = 0
    var lastStepDate: Date?
    var elapsed: Double = 0
    private var lastSyncedSignature: String = ""

    func sync(items: [PlaceSummary], in size: CGSize, topSafe: CGFloat, bottomSafe: CGFloat) {
        guard size.width > 10, size.height > 10 else { return }
        let sig = items.map { "\($0.placeId):\($0.totalCents):\($0.visits):\($0.category)" }.joined(separator: "|") + "@\(Int(size.width))x\(Int(size.height))"
        guard sig != lastSyncedSignature else { return }
        lastSyncedSignature = sig

        let cx = size.width * 0.5
        let cy = max(topSafe + 60, (topSafe + (size.height - bottomSafe)) * 0.5)
        let maxCents = max(1, items.map(\.totalCents).max() ?? 1)
        let existing = Dictionary(uniqueKeysWithValues: nodes.map { ($0.id, $0) })

        let minR: CGFloat = 46
        let maxR: CGFloat = 84
        let singleR: CGFloat = 78

        nodes = items.enumerated().map { idx, item in
            let cat = item.expenseCategory
            let color = onlineChannelColor(placeId: item.placeId, category: cat)
            let ratio = sqrt(Double(item.totalCents) / Double(maxCents))
            let r = items.count == 1 ? singleR : minR + (maxR - minR) * CGFloat(max(0, min(1, ratio)))

            if let prev = existing[item.placeId] {
                prev.name = item.placeName
                prev.category = cat
                prev.totalCents = item.totalCents
                prev.visits = item.visits
                prev.color = color
                prev.radius = r
                return prev
            } else {
                let angle = Double(idx) * 2.39996
                let dist = idx == 0 ? 0.0 : Double(44 + idx * 22)
                let startX = min(max(14 + r, cx + CGFloat(cos(angle) * dist)), max(14 + r, size.width - 14 - r))
                let startY = min(max(topSafe + r, cy + CGFloat(sin(angle) * dist)), max(topSafe + r, size.height - bottomSafe - r))
                return BubbleNode(
                    id: item.placeId,
                    name: item.placeName,
                    category: cat,
                    totalCents: item.totalCents,
                    visits: item.visits,
                    color: color,
                    radius: r,
                    x: startX,
                    y: startY,
                    vx: CGFloat(cos(angle + 1.1) * 28.0),
                    vy: CGFloat(sin(angle + 1.1) * 28.0),
                    phase: Double(idx) * 1.17
                )
            }
        }
    }

    func step(at date: Date, in size: CGSize, topSafe: CGFloat, bottomSafe: CGFloat, hapticsEnabled: Bool) {
        guard size.width > 10, size.height > 10, !nodes.isEmpty else { return }
        let dt: CGFloat
        if let prev = lastStepDate {
            dt = CGFloat(min(0.033, max(0.001, date.timeIntervalSince(prev))))
        } else {
            dt = 1.0 / 60.0
        }
        lastStepDate = date
        elapsed += Double(dt)

        let leftBound: CGFloat = 14
        let rightBound = max(leftBound + 40, size.width - 14)
        let topBound = topSafe
        let bottomBound = max(topBound + 80, size.height - bottomSafe)
        let cx = (leftBound + rightBound) * 0.5
        let cy = (topBound + bottomBound) * 0.5
        let damp = pow(0.965, dt * 60.0)
        let minGap: CGFloat = 8

        for node in nodes {
            if node.id == draggedId { continue }
            let pullX = (cx - node.x) * 1.15
            let pullY = (cy - node.y) * 1.15
            let floatX = CGFloat(cos(elapsed * 1.15 + node.phase) * 28.0)
            let floatY = CGFloat(sin(elapsed * 0.92 + node.phase * 1.3) * 28.0)
            node.vx = (node.vx + (pullX + floatX) * dt) * damp
            node.vy = (node.vy + (pullY + floatY) * dt) * damp
            node.x += node.vx * dt
            node.y += node.vy * dt
        }

        // Elastic circle-circle collision
        let count = nodes.count
        for i in 0..<count {
            let a = nodes[i]
            for j in (i + 1)..<count {
                let b = nodes[j]
                var dx = b.x - a.x
                var dy = b.y - a.y
                var dist = hypot(dx, dy)
                let minDist = a.radius + b.radius + minGap
                if dist < minDist {
                    if dist < 0.001 {
                        dx = 1
                        dy = 0
                        dist = 1
                    }
                    let nx = dx / dist
                    let ny = dy / dist
                    let overlap = minDist - dist

                    let aFixed = (a.id == draggedId)
                    let bFixed = (b.id == draggedId)
                    let invMassA: CGFloat = aFixed ? 0 : 1.0 / (a.radius * a.radius)
                    let invMassB: CGFloat = bFixed ? 0 : 1.0 / (b.radius * b.radius)
                    let invSum = invMassA + invMassB
                    if invSum > 0 {
                        a.x -= nx * overlap * (invMassA / invSum)
                        a.y -= ny * overlap * (invMassA / invSum)
                        b.x += nx * overlap * (invMassB / invSum)
                        b.y += ny * overlap * (invMassB / invSum)

                        let rvx = b.vx - a.vx
                        let rvy = b.vy - a.vy
                        let velAlongNormal = rvx * nx + rvy * ny
                        if velAlongNormal < 0 {
                            let restitution: CGFloat = 0.78
                            let impulse = -(1.0 + restitution) * velAlongNormal / invSum
                            if !aFixed {
                                a.vx -= impulse * invMassA * nx
                                a.vy -= impulse * invMassA * ny
                            }
                            if !bFixed {
                                b.vx += impulse * invMassB * nx
                                b.vy += impulse * invMassB * ny
                            }
                            let nowT = date.timeIntervalSince1970
                            if -velAlongNormal > 240, nowT - lastHapticTime > 0.08 {
                                lastHapticTime = nowT
                                Haptics.tick(hapticsEnabled)
                            }
                        }
                    }
                }
            }
        }

        // Wall bounds
        for node in nodes {
            let minX = leftBound + node.radius
            let maxX = max(minX, rightBound - node.radius)
            let minY = topBound + node.radius
            let maxY = max(minY, bottomBound - node.radius)
            if node.x < minX {
                node.x = minX
                if node.vx < 0 { node.vx = -node.vx * 0.72 }
            } else if node.x > maxX {
                node.x = maxX
                if node.vx > 0 { node.vx = -node.vx * 0.72 }
            }
            if node.y < minY {
                node.y = minY
                if node.vy < 0 { node.vy = -node.vy * 0.72 }
            } else if node.y > maxY {
                node.y = maxY
                if node.vy > 0 { node.vy = -node.vy * 0.72 }
            }
        }
    }
}

struct OnlineBubbleCloudView: View {
    let summaries: [PlaceSummary]
    let periodLabel: String
    let accentColor: Color
    let hapticsEnabled: Bool
    let onOpenPlace: (String) -> Void
    let onAddOnline: () -> Void

    @State private var engine = BubblePhysicsEngine()
    @State private var activeDragId: String?

    private var onlineItems: [PlaceSummary] {
        summaries
            .filter { $0.isOnline && $0.totalCents > 0 }
            .sorted { $0.totalCents > $1.totalCents }
    }

    private var totalCents: Int64 {
        onlineItems.reduce(0) { $0 + $1.totalCents }
    }

    private var totalVisits: Int {
        onlineItems.reduce(0) { $0 + $1.visits }
    }

    var body: some View {
        let items = onlineItems
        let colorA = items.first.map { onlineChannelColor(placeId: $0.placeId, category: $0.expenseCategory) } ?? accentColor
        let colorB = items.count > 1
            ? onlineChannelColor(placeId: items[1].placeId, category: items[1].expenseCategory)
            : Color(red: 0.84, green: 0.66, blue: 0.49)

        GeometryReader { geo in
            let topSafe = geo.safeAreaInsets.top + 124
            let bottomSafe = geo.safeAreaInsets.bottom + 94

            ZStack {
                AmbientLiquidCanvas(accent: colorA)

                RadialGradient(
                    colors: [colorA.opacity(0.18), .clear],
                    center: .init(x: 0.22, y: 0.28),
                    startRadius: 10,
                    endRadius: geo.size.width * 0.8
                )
                .ignoresSafeArea()

                RadialGradient(
                    colors: [colorB.opacity(0.15), .clear],
                    center: .init(x: 0.80, y: 0.70),
                    startRadius: 10,
                    endRadius: geo.size.width * 0.75
                )
                .ignoresSafeArea()

                if items.isEmpty {
                    VStack(spacing: 12) {
                        ZStack {
                            Circle()
                                .fill(
                                    RadialGradient(
                                        colors: [accentColor.opacity(0.28), accentColor.opacity(0.08)],
                                        center: .center,
                                        startRadius: 6,
                                        endRadius: 46
                                    )
                                )
                                .frame(width: 86, height: 86)
                            Image(systemName: "cloud.fill")
                                .font(.system(size: 36))
                                .foregroundStyle(accentColor)
                        }
                        Text("还没有线上消费记录")
                            .font(.headline)
                        Text("淘宝、京东、外卖与会员订阅会在这里聚成可以拨弄的漂浮泡泡")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, 40)

                        Button {
                            Haptics.tick(hapticsEnabled)
                            onAddOnline()
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "plus")
                                    .font(.subheadline.weight(.bold))
                                Text("记一笔线上消费")
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                            }
                            .foregroundStyle(.white)
                            .padding(.horizontal, 20)
                            .padding(.vertical, 11)
                            .background(accentColor, in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .padding(.top, 6)
                    }
                } else {
                    VStack {
                        Text("\(periodLabel) 线上 · ¥\(LedgerFormatter.money(cents: totalCents, trimZeros: true)) · \(totalVisits) 笔")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 5)
                            .background(.ultraThinMaterial, in: Capsule())
                            .padding(.horizontal, 16)
                            .padding(.top, 102)
                        Spacer()
                    }

                    TimelineView(.animation) { timeline in
                        let _ = engine.sync(items: items, in: geo.size, topSafe: topSafe, bottomSafe: bottomSafe)
                        let _ = engine.step(at: timeline.date, in: geo.size, topSafe: topSafe, bottomSafe: bottomSafe, hapticsEnabled: hapticsEnabled)

                        ZStack {
                            ForEach(engine.nodes) { node in
                                let isDragging = activeDragId == node.id
                                let showCount = node.radius >= 60
                                let showTiny = node.radius < 52

                                ZStack {
                                    Circle()
                                        .fill(
                                            RadialGradient(
                                                colors: [node.color.opacity(0.78), node.color.opacity(0.95)],
                                                center: .init(x: 0.34, y: 0.30),
                                                startRadius: 4,
                                                endRadius: node.radius * 1.25
                                            )
                                        )
                                        .overlay(
                                            RadialGradient(
                                                colors: [Color.white.opacity(0.28), .clear],
                                                center: .init(x: 0.32, y: 0.26),
                                                startRadius: 2,
                                                endRadius: node.radius * 0.72
                                            )
                                            .clipShape(Circle())
                                        )
                                        .overlay(
                                            Circle()
                                                .strokeBorder(
                                                    LinearGradient(
                                                        colors: [Color.white.opacity(0.76), node.color.opacity(0.48)],
                                                        startPoint: .topLeading,
                                                        endPoint: .bottomTrailing
                                                    ),
                                                    lineWidth: isDragging ? 2.2 : 1.2
                                                )
                                        )
                                        .shadow(color: node.color.opacity(isDragging ? 0.34 : 0.18), radius: isDragging ? 14 : 8, y: 6)

                                    VStack(spacing: 2) {
                                        Image(systemName: node.category.symbolName)
                                            .font(.system(size: showTiny ? 15 : 19, weight: .semibold))
                                            .foregroundStyle(.white.opacity(0.96))
                                        Text(node.name)
                                            .font(.system(size: showTiny ? 11 : 13, weight: .semibold))
                                            .foregroundStyle(.white)
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.8)
                                        Text("¥\(LedgerFormatter.money(cents: node.totalCents, trimZeros: true))")
                                            .font(.system(size: showTiny ? 11 : 12, weight: .bold).monospacedDigit())
                                            .foregroundStyle(.white.opacity(0.96))
                                            .lineLimit(1)
                                            .minimumScaleFactor(0.8)
                                        if showCount {
                                            Text("\(node.visits) 笔")
                                                .font(.system(size: 10))
                                                .foregroundStyle(.white.opacity(0.88))
                                                .lineLimit(1)
                                        }
                                    }
                                    .shadow(color: Color.black.opacity(0.28), radius: 2, y: 1)
                                    .padding(.horizontal, 8)
                                }
                                .frame(width: node.radius * 2, height: node.radius * 2)
                                .scaleEffect(isDragging ? 1.07 : 1.0)
                                .position(x: node.x, y: node.y)
                                .gesture(
                                    DragGesture(minimumDistance: 0, coordinateSpace: .named("bubbleCloudSpace"))
                                        .onChanged { value in
                                            if engine.draggedId != node.id {
                                                engine.draggedId = node.id
                                                activeDragId = node.id
                                                engine.dragStartPoint = CGPoint(x: node.x, y: node.y)
                                                Haptics.tick(hapticsEnabled)
                                            }
                                            let minX = 14 + node.radius
                                            let maxX = max(minX, geo.size.width - 14 - node.radius)
                                            let minY = topSafe + node.radius
                                            let maxY = max(minY, geo.size.height - bottomSafe - node.radius)
                                            let cx = min(max(minX, value.location.x), maxX)
                                            let cy = min(max(minY, value.location.y), maxY)
                                            node.x = cx
                                            node.y = cy
                                            node.vx = max(-1400, min(1400, value.velocity.width * 0.55))
                                            node.vy = max(-1400, min(1400, value.velocity.height * 0.55))
                                        }
                                        .onEnded { value in
                                            engine.draggedId = nil
                                            activeDragId = nil
                                            let dist = hypot(value.translation.width, value.translation.height)
                                            if dist < 10 {
                                                Haptics.tick(hapticsEnabled)
                                                onOpenPlace(node.id)
                                            } else {
                                                node.vx = max(-1450, min(1450, value.velocity.width))
                                                node.vy = max(-1450, min(1450, value.velocity.height))
                                            }
                                        }
                                )
                            }
                        }
                        .coordinateSpace(name: "bubbleCloudSpace")
                    }

                    VStack {
                        Spacer()
                        Button {
                            Haptics.tick(hapticsEnabled)
                            onAddOnline()
                        } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "plus")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(accentColor)
                                Text("记一笔线上")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundStyle(.primary)
                            }
                            .padding(.horizontal, 18)
                            .frame(height: DesignMetrics.topControlHeight)
                            .mapLedgerGlass(in: Capsule(), strong: true, interactive: true)
                        }
                        .buttonStyle(.plain)
                        .padding(.bottom, 20)
                    }
                }
            }
        }
    }
}
