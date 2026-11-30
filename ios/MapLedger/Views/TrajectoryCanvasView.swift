import MapKit
import SwiftUI

enum VectorWalkerRenderer {
    static func draw(
        avatar: WalkerAvatar,
        in context: inout GraphicsContext,
        at origin: CGPoint,
        facingRight: Bool,
        isMoving: Bool,
        time: TimeInterval,
        accentColor: Color,
        scale: CGFloat = 1.0
    ) {
        let strideFreq = isMoving ? 14.0 : 4.2
        let phase = time * strideFreq
        let bounce = isMoving ? abs(sin(phase)) * -4.2 : sin(phase) * -1.2
        let shadowScale = isMoving ? (0.82 + 0.18 * (1.0 - abs(sin(phase)))) : 1.0

        let shadowRect = CGRect(
            x: origin.x - 13 * scale * shadowScale,
            y: origin.y + (3.5 - 3.5 * shadowScale) * scale,
            width: 26 * scale * shadowScale,
            height: 7 * scale * shadowScale
        )
        context.fill(Path(ellipseIn: shadowRect), with: .color(Color.black.opacity(0.26)))

        context.drawLayer { ctx in
            ctx.translateBy(x: origin.x, y: origin.y - 6 * scale + bounce * scale)
            ctx.scaleBy(x: (facingRight ? 1 : -1) * scale, y: scale)

            switch avatar {
            case .shiba:
                drawShiba(context: &ctx, phase: phase, isMoving: isMoving, time: time)
            case .cat:
                drawCat(context: &ctx, phase: phase, isMoving: isMoving, time: time)
            case .traveler:
                drawTraveler(context: &ctx, phase: phase, isMoving: isMoving, accentColor: accentColor)
            }
        }
    }

    private static func drawShiba(context: inout GraphicsContext, phase: Double, isMoving: Bool, time: TimeInterval) {
        let fur = Color(red: 0.91, green: 0.56, blue: 0.22)
        let cream = Color(red: 0.99, green: 0.95, blue: 0.86)
        let scarf = Color(red: 0.90, green: 0.27, blue: 0.30)
        let ink = Color(red: 0.16, green: 0.14, blue: 0.13)

        let legSwing = isMoving ? CGFloat(sin(phase)) * 4.5 : 0
        let tailWag = CGFloat(sin(time * 9.0)) * 3.0

        var tail = Path()
        tail.move(to: CGPoint(x: -10, y: -3))
        tail.addQuadCurve(to: CGPoint(x: -16, y: -12 + tailWag), control: CGPoint(x: -18, y: -4))
        context.stroke(tail, with: .color(fur), style: StrokeStyle(lineWidth: 4.2, lineCap: .round))

        drawLimb(context: &context, x: -7 - legSwing * 0.8, yStart: 2, yEnd: 10, color: fur.opacity(0.8))
        drawLimb(context: &context, x: 5 + legSwing * 0.8, yStart: 2, yEnd: 10, color: fur.opacity(0.8))

        context.fill(Path(roundedRect: CGRect(x: -12, y: -6, width: 22, height: 12), cornerRadius: 6), with: .color(fur))
        context.fill(Path(roundedRect: CGRect(x: -7, y: 0, width: 14, height: 6), cornerRadius: 3), with: .color(cream))

        drawLimb(context: &context, x: -5 + legSwing, yStart: 3, yEnd: 10.5, color: cream)
        drawLimb(context: &context, x: 7 - legSwing, yStart: 3, yEnd: 10.5, color: cream)

        context.fill(Path(roundedRect: CGRect(x: 4, y: -7.5, width: 8, height: 5), cornerRadius: 2.5), with: .color(scarf))
        var ribbon = Path()
        ribbon.move(to: CGPoint(x: 5, y: -5))
        ribbon.addLine(to: CGPoint(x: -2, y: -1 + CGFloat(sin(time * 8)) * 1.5))
        context.stroke(ribbon, with: .color(scarf), style: StrokeStyle(lineWidth: 3, lineCap: .round))

        context.fill(Path(roundedRect: CGRect(x: 4, y: -18, width: 15, height: 14), cornerRadius: 7), with: .color(fur))
        context.fill(Path(roundedRect: CGRect(x: 11, y: -12, width: 9, height: 7.5), cornerRadius: 3.8), with: .color(cream))

        var earL = Path()
        earL.move(to: CGPoint(x: 6, y: -16))
        earL.addLine(to: CGPoint(x: 8, y: -23))
        earL.addLine(to: CGPoint(x: 11.5, y: -17))
        earL.closeSubpath()
        context.fill(earL, with: .color(fur))

        var earR = Path()
        earR.move(to: CGPoint(x: 12, y: -16.5))
        earR.addLine(to: CGPoint(x: 14.5, y: -22.5))
        earR.addLine(to: CGPoint(x: 17, y: -15.5))
        earR.closeSubpath()
        context.fill(earR, with: .color(fur))

        context.fill(Path(ellipseIn: CGRect(x: 13.5, y: -13.5, width: 2.3, height: 2.3)), with: .color(ink))
        context.fill(Path(ellipseIn: CGRect(x: 18.2, y: -10.5, width: 2.8, height: 2.2)), with: .color(ink))
    }

    private static func drawCat(context: inout GraphicsContext, phase: Double, isMoving: Bool, time: TimeInterval) {
        let coat = Color(red: 0.30, green: 0.35, blue: 0.45)
        let cream = Color(red: 0.96, green: 0.96, blue: 0.98)
        let bell = Color(red: 0.96, green: 0.77, blue: 0.25)
        let ink = Color(red: 0.14, green: 0.15, blue: 0.18)

        let legSwing = isMoving ? CGFloat(sin(phase)) * 4.5 : 0
        let tailWave = CGFloat(sin(time * 7.5)) * 3.5

        var tail = Path()
        tail.move(to: CGPoint(x: -10, y: -2))
        tail.addCurve(to: CGPoint(x: -17, y: -15 + tailWave), control1: CGPoint(x: -17, y: -2), control2: CGPoint(x: -13, y: -14))
        context.stroke(tail, with: .color(coat), style: StrokeStyle(lineWidth: 3.4, lineCap: .round))

        drawLimb(context: &context, x: -7 - legSwing * 0.8, yStart: 2, yEnd: 10, color: coat.opacity(0.75))
        drawLimb(context: &context, x: 5 + legSwing * 0.8, yStart: 2, yEnd: 10, color: coat.opacity(0.75))

        context.fill(Path(roundedRect: CGRect(x: -11, y: -5.5, width: 21, height: 11), cornerRadius: 5.5), with: .color(coat))
        drawLimb(context: &context, x: -5 + legSwing, yStart: 3, yEnd: 10.5, color: cream)
        drawLimb(context: &context, x: 7 - legSwing, yStart: 3, yEnd: 10.5, color: cream)

        context.fill(Path(ellipseIn: CGRect(x: 4.5, y: -17.5, width: 14, height: 13)), with: .color(coat))
        context.fill(Path(ellipseIn: CGRect(x: 11, y: -12, width: 7.5, height: 6.5)), with: .color(cream))

        var ear1 = Path()
        ear1.move(to: CGPoint(x: 6, y: -15))
        ear1.addLine(to: CGPoint(x: 7.5, y: -23))
        ear1.addLine(to: CGPoint(x: 11, y: -17))
        ear1.closeSubpath()
        context.fill(ear1, with: .color(coat))

        var ear2 = Path()
        ear2.move(to: CGPoint(x: 12.5, y: -16))
        ear2.addLine(to: CGPoint(x: 15, y: -23))
        ear2.addLine(to: CGPoint(x: 17, y: -14.5))
        ear2.closeSubpath()
        context.fill(ear2, with: .color(coat))

        context.fill(Path(ellipseIn: CGRect(x: 10, y: -6.5, width: 4.5, height: 4.5)), with: .color(bell))
        context.fill(Path(ellipseIn: CGRect(x: 13.5, y: -13, width: 2.4, height: 2.4)), with: .color(ink))
    }

    private static func drawTraveler(context: inout GraphicsContext, phase: Double, isMoving: Bool, accentColor: Color) {
        let pack = Color(red: 0.78, green: 0.52, blue: 0.30)
        let skin = Color(red: 0.99, green: 0.84, blue: 0.72)
        let pants = Color(red: 0.20, green: 0.25, blue: 0.34)

        let legSwing = isMoving ? CGFloat(sin(phase)) * 5.0 : 0
        let armSwing = isMoving ? CGFloat(sin(phase)) * 4.0 : 0

        context.fill(Path(roundedRect: CGRect(x: -9.5, y: -11, width: 7, height: 11), cornerRadius: 3), with: .color(pack))
        drawLimb(context: &context, x: -1 - legSwing, yStart: 1, yEnd: 11, color: pants.opacity(0.8))
        drawLimb(context: &context, x: 2 + legSwing, yStart: 1, yEnd: 11, color: pants)

        context.fill(Path(roundedRect: CGRect(x: -4, y: -11.5, width: 10, height: 13), cornerRadius: 4.5), with: .color(accentColor))

        var arm = Path()
        arm.move(to: CGPoint(x: 2, y: -9))
        arm.addLine(to: CGPoint(x: 3.5 - armSwing, y: -1))
        context.stroke(arm, with: .color(Color.white.opacity(0.92)), style: StrokeStyle(lineWidth: 2.8, lineCap: .round))

        context.fill(Path(ellipseIn: CGRect(x: -3.5, y: -22.5, width: 11, height: 11)), with: .color(skin))
        var cap = Path()
        cap.addArc(center: CGPoint(x: 2, y: -18.5), radius: 5.8, startAngle: .degrees(180), endAngle: .degrees(0), clockwise: false)
        context.fill(cap, with: .color(accentColor))
        context.fill(Path(roundedRect: CGRect(x: 4, y: -19, width: 6, height: 2.2), cornerRadius: 1), with: .color(accentColor))
    }

    private static func drawLimb(context: inout GraphicsContext, x: CGFloat, yStart: CGFloat, yEnd: CGFloat, color: Color) {
        var p = Path()
        p.move(to: CGPoint(x: x * 0.75, y: yStart))
        p.addLine(to: CGPoint(x: x, y: yEnd))
        context.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: 3.0, lineCap: .round))
    }
}

enum VectorVehicleRenderer {
    static func draw(
        mode: TransitMode,
        in context: inout GraphicsContext,
        at origin: CGPoint,
        angleRadians: Double,
        altitudeProgress: Double,
        time: TimeInterval
    ) {
        let lift = mode == .flight ? sin(altitudeProgress * .pi) : 0.0
        let shadowOffset = mode == .flight ? CGFloat(6.0 + lift * 22.0) : 4.0
        let shadowScale = mode == .flight ? CGFloat(1.0 - lift * 0.25) : 1.0

        context.fill(
            Path(ellipseIn: CGRect(
                x: origin.x - 11 * shadowScale,
                y: origin.y + shadowOffset - 3.5 * shadowScale,
                width: 22 * shadowScale,
                height: 7 * shadowScale
            )),
            with: .color(Color.black.opacity(mode == .flight ? 0.22 : 0.28))
        )

        let bodyScale = mode == .flight ? CGFloat(1.0 + lift * 0.34) : 1.0
        context.drawLayer { ctx in
            ctx.translateBy(x: origin.x, y: origin.y - CGFloat(lift * 10.0))
            ctx.rotate(by: Angle(radians: angleRadians))
            ctx.scaleBy(x: bodyScale, y: bodyScale)

            switch mode {
            case .flight:
                drawFlight(context: &ctx, color: mode.color, time: time)
            case .train:
                drawTrain(context: &ctx, color: mode.color)
            case .bus:
                drawBus(context: &ctx, color: mode.color)
            }
        }
    }

    private static func drawFlight(context: inout GraphicsContext, color: Color, time: TimeInterval) {
        // Contrail dots
        for k in 1...3 {
            let x = -14 - CGFloat(k) * 6.5 - CGFloat((time * 24).truncatingRemainder(dividingBy: 5.0))
            let r = CGFloat(2.8 - Double(k) * 0.55)
            context.fill(
                Path(ellipseIn: CGRect(x: x - 0.8, y: -r - 0.8, width: (r + 0.8) * 2, height: (r + 0.8) * 2)),
                with: .color(Color.black.opacity(0.22 - Double(k) * 0.05))
            )
            context.fill(
                Path(ellipseIn: CGRect(x: x, y: -r, width: r * 2, height: r * 2)),
                with: .color(Color.white.opacity(0.82 - Double(k) * 0.16))
            )
        }
        // Swept wings
        var wings = Path()
        wings.move(to: CGPoint(x: 4, y: 0))
        wings.addLine(to: CGPoint(x: -6, y: -15))
        wings.addLine(to: CGPoint(x: -9, y: -15))
        wings.addLine(to: CGPoint(x: -3, y: 0))
        wings.addLine(to: CGPoint(x: -9, y: 15))
        wings.addLine(to: CGPoint(x: -6, y: 15))
        wings.closeSubpath()
        context.fill(wings, with: .color(color))

        // Tailplane
        var tail = Path()
        tail.move(to: CGPoint(x: -10, y: 0))
        tail.addLine(to: CGPoint(x: -14, y: -6.5))
        tail.addLine(to: CGPoint(x: -16, y: -6.5))
        tail.addLine(to: CGPoint(x: -13.5, y: 0))
        tail.addLine(to: CGPoint(x: -16, y: 6.5))
        tail.addLine(to: CGPoint(x: -14, y: 6.5))
        tail.closeSubpath()
        context.fill(tail, with: .color(color.opacity(0.9)))

        // Fuselage
        let fuselage = Path(roundedRect: CGRect(x: -15, y: -3.2, width: 31, height: 6.4), cornerRadius: 3.2)
        context.fill(fuselage, with: .color(Color.white))
        context.stroke(fuselage, with: .color(color), style: StrokeStyle(lineWidth: 1.5))
    }

    private static func drawTrain(context: inout GraphicsContext, color: Color) {
        let body = Path(roundedRect: CGRect(x: -15, y: -6, width: 30, height: 12), cornerRadius: 5.5)
        context.fill(body, with: .color(Color.white))
        context.stroke(body, with: .color(color), style: StrokeStyle(lineWidth: 2.0))
        context.fill(Path(roundedRect: CGRect(x: -11, y: -2.2, width: 17, height: 4.4), cornerRadius: 2.2), with: .color(color))
        context.fill(Path(roundedRect: CGRect(x: 9, y: -3.5, width: 4.5, height: 7), cornerRadius: 2), with: .color(Color(red: 0.16, green: 0.22, blue: 0.34)))
    }

    private static func drawBus(context: inout GraphicsContext, color: Color) {
        let body = Path(roundedRect: CGRect(x: -13, y: -7, width: 26, height: 14), cornerRadius: 4)
        context.fill(body, with: .color(color))
        context.fill(Path(roundedRect: CGRect(x: -9, y: -4.2, width: 16, height: 5), cornerRadius: 1.5), with: .color(Color.white.opacity(0.9)))
        context.fill(Path(ellipseIn: CGRect(x: -9, y: 5, width: 5, height: 5)), with: .color(Color(red: 0.14, green: 0.16, blue: 0.20)))
        context.fill(Path(ellipseIn: CGRect(x: 4, y: 5, width: 5, height: 5)), with: .color(Color(red: 0.14, green: 0.16, blue: 0.20)))
    }
}

struct VectorAvatarPreviewView: View {
    let avatar: WalkerAvatar
    let accentColor: Color
    var isMoving: Bool = true
    var scale: CGFloat = 1.15

    var body: some View {
        TimelineView(.animation(paused: !isMoving)) { timeline in
            let t = isMoving ? timeline.date.timeIntervalSinceReferenceDate : 0.0
            Canvas { context, size in
                VectorWalkerRenderer.draw(
                    avatar: avatar,
                    in: &context,
                    at: CGPoint(x: size.width * 0.5, y: size.height * 0.66),
                    facingRight: true,
                    isMoving: isMoving,
                    time: t,
                    accentColor: accentColor,
                    scale: scale
                )
            }
        }
    }
}

struct TrajectoryCanvasView: View {
    let stops: [ReplayStop]
    let replay: ReplayState
    let legFromIndex: Int
    let legToIndex: Int
    let legStartedAt: Date?
    let legDuration: Double
    let isMovingLeg: Bool
    let avatar: WalkerAvatar
    let accentColor: Color
    let proxy: MapProxy

    var body: some View {
        TimelineView(.animation) { timeline in
            let now = timeline.date
            let rawTime = now.timeIntervalSinceReferenceDate
            let shaderTime = Float(rawTime.truncatingRemainder(dividingBy: 1000.0))

            ZStack {
                Canvas { context, _ in
                    let screenPts = projectedStopPoints()
                    guard !screenPts.isEmpty else { return }

                    // Draw preview path across stops
                    if screenPts.count >= 2 {
                        var fullPath = Path()
                        fullPath.addLines(screenPts)
                        context.stroke(
                            fullPath,
                            with: .color(Color.black.opacity(0.14)),
                            style: StrokeStyle(lineWidth: 4.0, lineCap: .round, lineJoin: .round)
                        )
                        context.stroke(
                            fullPath,
                            with: .color(Color.primary.opacity(0.32)),
                            style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round, dash: [6, 6])
                        )
                    }

                    // Draw geodesic curves for transit legs (flight/train/bus)
                    for stop in stops {
                        if let mode = stop.transitMode,
                           let destCoord = stop.destCoord,
                           let p0 = proxy.convert(stop.coord.clCoordinate, to: .local),
                           let p1 = proxy.convert(destCoord.clCoordinate, to: .local) {
                            let arc = bezierArcPath(from: p0, to: p1, mode: mode)
                            context.stroke(
                                arc,
                                with: .color(mode.color.opacity(0.32)),
                                style: StrokeStyle(
                                    lineWidth: mode == .flight ? 2.6 : 3.2,
                                    lineCap: .round,
                                    dash: mode == .flight ? [7, 5] : []
                                )
                            )
                        }
                    }
                }

                Canvas { context, _ in
                    let screenPts = projectedStopPoints()
                    guard !screenPts.isEmpty else { return }

                    let frame = evaluateFrame(screenPts: screenPts, now: now)

                    if frame.walkedPoints.count >= 2 {
                        var walkedPath = Path()
                        walkedPath.addLines(frame.walkedPoints)
                        context.stroke(
                            walkedPath,
                            with: .color(accentColor.opacity(0.92)),
                            style: StrokeStyle(lineWidth: 4.8, lineCap: .round, lineJoin: .round)
                        )

                        for offset in [0.0, 0.5] {
                            let cometT = (rawTime * 0.48 + offset).truncatingRemainder(dividingBy: 1.0)
                            if let cometPt = pointAlongPolyline(frame.walkedPoints, fraction: cometT) {
                                let glowRect = CGRect(x: cometPt.x - 6, y: cometPt.y - 6, width: 12, height: 12)
                                context.fill(Path(ellipseIn: glowRect), with: .color(Color.white.opacity(0.88)))
                                let coreRect = CGRect(x: cometPt.x - 3, y: cometPt.y - 3, width: 6, height: 6)
                                context.fill(Path(ellipseIn: coreRect), with: .color(accentColor))
                            }
                        }
                    }

                    // Draw active transit arc when current stop is a transit leg
                    let curStop = stops[min(max(replay.currentIndex, 0), stops.count - 1)]
                    if let mode = curStop.transitMode,
                       let destCoord = curStop.destCoord,
                       let p0 = proxy.convert(curStop.coord.clCoordinate, to: .local),
                       let p1 = proxy.convert(destCoord.clCoordinate, to: .local) {
                        let arc = bezierArcPath(from: p0, to: p1, mode: mode)
                        context.stroke(
                            arc,
                            with: .color(mode.color.opacity(0.92)),
                            style: StrokeStyle(lineWidth: 4.0, lineCap: .round)
                        )
                        let flightProg = replay.playing
                            ? (rawTime * 0.55).truncatingRemainder(dividingBy: 1.0)
                            : 0.55
                        let sample = sampleQuadraticBezier(from: p0, to: p1, mode: mode, t: flightProg)
                        VectorVehicleRenderer.draw(
                            mode: mode,
                            in: &context,
                            at: sample.point,
                            angleRadians: sample.angle,
                            altitudeProgress: flightProg,
                            time: rawTime
                        )
                    } else {
                        if frame.isMoving, let prev = frame.prevWalkPos {
                            for k in 1...3 {
                                let f = CGFloat(k) * 0.14
                                let px = frame.walkerPos.x + (prev.x - frame.walkerPos.x) * f
                                let py = frame.walkerPos.y + (prev.y - frame.walkerPos.y) * f
                                let r = CGFloat(4.0 - Double(k) * 0.9)
                                context.fill(
                                    Path(ellipseIn: CGRect(x: px - r, y: py + 4 - r, width: r * 2, height: r * 2)),
                                    with: .color(accentColor.opacity(0.38 - Double(k) * 0.09))
                                )
                            }
                        }

                        VectorWalkerRenderer.draw(
                            avatar: avatar,
                            in: &context,
                            at: frame.walkerPos,
                            facingRight: frame.facingRight,
                            isMoving: frame.isMoving,
                            time: rawTime,
                            accentColor: accentColor,
                            scale: 1.05
                        )
                    }
                }
                .layerEffect(
                    ShaderLibrary.trajectoryAura(.float(shaderTime), .color(accentColor)),
                    maxSampleOffset: CGSize(width: 10, height: 10)
                )
            }
            .allowsHitTesting(false)
        }
    }

    private func projectedStopPoints() -> [CGPoint] {
        stops.compactMap { proxy.convert($0.coord.clCoordinate, to: .local) }
    }

    private func bezierControlPoint(from p0: CGPoint, to p1: CGPoint, mode: TransitMode) -> CGPoint {
        let midX = (p0.x + p1.x) * 0.5
        let midY = (p0.y + p1.y) * 0.5
        let dist = hypot(p1.x - p0.x, p1.y - p0.y)
        let archRatio: CGFloat = mode == .flight ? 0.34 : (mode == .train ? 0.16 : 0.10)
        return CGPoint(x: midX, y: midY - min(180, max(24, dist * archRatio)))
    }

    private func bezierArcPath(from p0: CGPoint, to p1: CGPoint, mode: TransitMode) -> Path {
        let ctrl = bezierControlPoint(from: p0, to: p1, mode: mode)
        var p = Path()
        p.move(to: p0)
        p.addQuadCurve(to: p1, control: ctrl)
        return p
    }

    private func sampleQuadraticBezier(from p0: CGPoint, to p1: CGPoint, mode: TransitMode, t: Double) -> (point: CGPoint, angle: Double) {
        let ctrl = bezierControlPoint(from: p0, to: p1, mode: mode)
        let u = CGFloat(min(1.0, max(0.0, t)))
        let oneMinusU = 1.0 - u
        let x = oneMinusU * oneMinusU * p0.x + 2 * oneMinusU * u * ctrl.x + u * u * p1.x
        let y = oneMinusU * oneMinusU * p0.y + 2 * oneMinusU * u * ctrl.y + u * u * p1.y
        let dx = 2 * oneMinusU * (ctrl.x - p0.x) + 2 * u * (p1.x - ctrl.x)
        let dy = 2 * oneMinusU * (ctrl.y - p0.y) + 2 * u * (p1.y - ctrl.y)
        return (CGPoint(x: x, y: y), atan2(Double(dy), Double(dx)))
    }

    private struct AnimFrame {
        let walkedPoints: [CGPoint]
        let walkerPos: CGPoint
        let prevWalkPos: CGPoint?
        let facingRight: Bool
        let isMoving: Bool
    }

    private func evaluateFrame(screenPts: [CGPoint], now: Date) -> AnimFrame {
        let safeCur = min(max(replay.currentIndex, 0), screenPts.count - 1)
        if isMovingLeg,
           let started = legStartedAt,
           screenPts.indices.contains(legFromIndex),
           screenPts.indices.contains(legToIndex) {
            let elapsed = max(0.0, now.timeIntervalSince(started))
            let linear = min(1.0, elapsed / max(0.25, legDuration))
            let eased = linear * linear * (3.0 - 2.0 * linear)
            let p0 = screenPts[legFromIndex]
            let p1 = screenPts[legToIndex]
            let cur = CGPoint(
                x: p0.x + (p1.x - p0.x) * eased,
                y: p0.y + (p1.y - p0.y) * eased
            )
            let prefix = Array(screenPts.prefix(legFromIndex + 1)) + [cur]
            return AnimFrame(
                walkedPoints: prefix,
                walkerPos: cur,
                prevWalkPos: p0,
                facingRight: p1.x >= p0.x,
                isMoving: linear < 0.99
            )
        }

        let facingRight: Bool = {
            if safeCur > 0 { return screenPts[safeCur].x >= screenPts[safeCur - 1].x }
            if safeCur + 1 < screenPts.count { return screenPts[safeCur + 1].x >= screenPts[safeCur].x }
            return true
        }()

        return AnimFrame(
            walkedPoints: Array(screenPts.prefix(safeCur + 1)),
            walkerPos: screenPts[safeCur],
            prevWalkPos: nil,
            facingRight: facingRight,
            isMoving: false
        )
    }

    private func pointAlongPolyline(_ pts: [CGPoint], fraction: Double) -> CGPoint? {
        guard pts.count >= 2 else { return pts.first }
        var totalLen: CGFloat = 0
        var segs: [CGFloat] = []
        for i in 1..<pts.count {
            let d = hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
            segs.append(d)
            totalLen += d
        }
        guard totalLen > 1 else { return pts.last }
        var target = totalLen * CGFloat(fraction)
        for i in 0..<segs.count {
            if target <= segs[i] || i == segs.count - 1 {
                let f = segs[i] > 0 ? (target / segs[i]) : 0
                return CGPoint(
                    x: pts[i].x + (pts[i + 1].x - pts[i].x) * f,
                    y: pts[i].y + (pts[i + 1].y - pts[i].y) * f
                )
            }
            target -= segs[i]
        }
        return pts.last
    }
}

struct ShopArrivalPulseView: View {
    let color: Color

    var body: some View {
        TimelineView(.animation) { timeline in
            let t = Float(timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1000.0))
            Circle()
                .fill(Color.clear)
                .frame(width: 68, height: 68)
                .visualEffect { content, proxy in
                    content.colorEffect(
                        ShaderLibrary.arrivalPulseRing(
                            .float(t),
                            .float2(Float(proxy.size.width), Float(proxy.size.height)),
                            .color(color)
                        )
                    )
                }
        }
        .allowsHitTesting(false)
    }
}

struct LiquidBadgeSheenModifier: ViewModifier {
    let active: Bool

    func body(content: Content) -> some View {
        if active {
            TimelineView(.animation) { timeline in
                let t = Float(timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1000.0))
                content
                    .visualEffect { inner, proxy in
                        inner.colorEffect(
                            ShaderLibrary.liquidBadgeSheen(
                                .float(t),
                                .float2(Float(proxy.size.width), Float(proxy.size.height))
                            )
                        )
                    }
            }
        } else {
            content
        }
    }
}
