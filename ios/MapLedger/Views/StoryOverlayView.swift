import SwiftUI
import UIKit

struct StoryOverlayView: View {
    let state: StoryUiState
    let containerHeight: CGFloat
    var bottomSafeInset: CGFloat = 0
    let accentColor: Color
    let hapticsEnabled: Bool
    let walkerAvatar: WalkerAvatar
    let onSwitchScope: (FootprintScope) -> Void
    let onStartSampleWalk: () -> Void
    let onPlay: () -> Void
    let onPause: () -> Void
    let onStep: (Int) -> Void
    let onJumpToStop: (Int) -> Void
    let onFitRoute: () -> Void
    let onOpenPlace: (String) -> Void
    let onSharePoster: (UIImage?) -> Void
    let onCycleWalker: () -> Void
    let onClose: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Namespace private var dockNS
    @State private var fullScreen = false
    @State private var userExpandedReport = false
    @State private var motionTilt = MotionTiltService()

    private var cardSurfaceFill: Color {
        colorScheme == .dark ? Color.white.opacity(0.11) : Color.white.opacity(0.84)
    }

    private var cardBorderColor: Color {
        colorScheme == .dark ? Color.white.opacity(0.20) : Color.white.opacity(0.75)
    }

    private var cardShadowColor: Color {
        Color.black.opacity(colorScheme == .dark ? 0.22 : 0.05)
    }

    private var isCinemaCollapsed: Bool {
        (state.replay?.playing == true) && !userExpandedReport && !fullScreen
    }

    var body: some View {
        let rs = state.replay

        AdaptiveGlassGroup(spacing: 10) {
            VStack(spacing: 10) {
                if !fullScreen, let rs, !rs.stops.isEmpty, (rs.playing || rs.showHud) {
                    LiveTrajectoryHudCard(
                        replay: rs,
                        accentColor: accentColor,
                        onTap: {
                            Haptics.tick(hapticsEnabled)
                            let stop = rs.stops[min(rs.currentIndex, rs.stops.count - 1)]
                            onOpenPlace(stop.placeId)
                        }
                    )
                    .adaptiveGlassID("cinemaHudCard", in: dockNS)
                    .padding(.horizontal, 16)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }

                if isCinemaCollapsed {
                    cinemaControlDock
                        .padding(.horizontal, 12)
                        .padding(.bottom, max(18, bottomSafeInset + 8))
                        .adaptiveGlassID("storyMainSurface", in: dockNS)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                } else {
                    fullReportSheet(rs)
                        .adaptiveGlassID("storyMainSurface", in: dockNS)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
        }
        .animation(.spring(response: 0.42, dampingFraction: 0.84), value: isCinemaCollapsed)
        .animation(.spring(response: 0.35, dampingFraction: 0.85), value: rs?.showHud)
        .onChange(of: state.replay?.playing ?? false) { _, playing in
            if playing { userExpandedReport = false }
        }
        .onAppear { motionTilt.start() }
        .onDisappear { motionTilt.stop() }
    }

    private var cinemaControlDock: some View {
        HStack(spacing: 5) {
            Button {
                Haptics.tick(hapticsEnabled)
                onStep(-1)
            } label: {
                Image(systemName: "backward.frame.fill")
                    .font(.caption.weight(.semibold))
                    .frame(width: 30, height: 30)
                    .background(Color.secondary.opacity(0.14), in: Circle())
                    .frame(minWidth: 36, minHeight: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onPause()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "pause.fill")
                        .font(.caption2.weight(.bold))
                    Text("暂停")
                        .font(.caption.weight(.semibold))
                }
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(Color.white)
                .padding(.horizontal, 11)
                .frame(height: 32)
                .background(accentColor, in: Capsule())
                .modifier(LiquidBadgeSheenModifier(active: true))
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onStep(1)
            } label: {
                Image(systemName: "forward.frame.fill")
                    .font(.caption.weight(.semibold))
                    .frame(width: 30, height: 30)
                    .background(Color.secondary.opacity(0.14), in: Circle())
                    .frame(minWidth: 36, minHeight: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Spacer(minLength: 2)

            Button {
                Haptics.tick(hapticsEnabled)
                onCycleWalker()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: walkerAvatar == .traveler ? "figure.walk" : "pawprint.fill")
                        .font(.caption2)
                        .foregroundStyle(accentColor)
                    Text(walkerAvatar.rawValue)
                        .font(.caption.weight(.medium))
                }
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .padding(.horizontal, 8)
                .frame(height: 32)
                .background(Color.secondary.opacity(0.14), in: Capsule())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                withAnimation(.spring(response: 0.4, dampingFraction: 0.84)) {
                    userExpandedReport = true
                }
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: "chevron.up")
                        .font(.caption2.weight(.bold))
                    Text("报告")
                        .font(.caption.weight(.semibold))
                }
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(accentColor)
                .padding(.horizontal, 9)
                .frame(height: 32)
                .background(accentColor.opacity(0.14), in: Capsule())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onClose()
            } label: {
                Image(systemName: "xmark")
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
                    .frame(width: 30, height: 30)
                    .background(Color.secondary.opacity(0.14), in: Circle())
                    .frame(minWidth: 36, minHeight: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .mapLedgerGlass(in: Capsule(), strong: true, interactive: true)
    }

    private func fullReportSheet(_ rs: ReplayState?) -> some View {
        VStack(spacing: 0) {
            Capsule()
                .fill(Color.secondary.opacity(0.45))
                .frame(width: 36, height: 4)
                .padding(.top, 9)
                .padding(.bottom, 8)

            HStack(spacing: 8) {
                ZStack {
                    Circle().fill(accentColor.opacity(0.14)).frame(width: 32, height: 32)
                    Image(systemName: "point.topleft.down.to.point.bottomright.curvepath.fill")
                        .font(.subheadline)
                        .foregroundStyle(accentColor)
                }
                Text("足迹剧场")
                    .font(.headline)
                    .lineLimit(1)

                if let report = state.report, !report.isEmpty {
                    Text(report.persona.rarity.rawValue)
                        .font(.caption2.weight(.black))
                        .foregroundStyle(Color.white)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2.5)
                        .background(
                            LinearGradient(
                                colors: [report.persona.palette.primary, report.persona.palette.secondary],
                                startPoint: .leading,
                                endPoint: .trailing
                            ),
                            in: Capsule()
                        )
                }

                Spacer()

                headerBtn(systemName: fullScreen ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right") {
                    Haptics.tick(hapticsEnabled)
                    withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) {
                        fullScreen.toggle()
                    }
                }
                headerBtn(systemName: "xmark") {
                    Haptics.tick(hapticsEnabled)
                    onClose()
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 10)

            scopeBar
                .padding(.horizontal, 16)
                .padding(.bottom, 10)

            if let rs, !rs.stops.isEmpty {
                pinnedReplayBar(rs)
                    .padding(.horizontal, 16)
                    .padding(.bottom, 10)
            }

            Divider().opacity(0.28)

            ScrollView {
                if let report = state.report {
                    if report.isEmpty {
                        emptyReportCard(report)
                            .padding(16)
                            .padding(.bottom, max(24, bottomSafeInset + 16))
                    } else {
                        VStack(alignment: .leading, spacing: 12) {
                            HoloPersonaCard(
                                persona: report.persona,
                                periodText: report.periodText,
                                animateNarrative: true,
                                motionTiltX: motionTilt.tiltX,
                                motionTiltY: motionTilt.tiltY
                            )

                            metricsGrid(report.metrics)

                            if !report.categories.isEmpty {
                                categoryBarCard(report.categories)
                            }

                            Text("消费时间轴")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(.secondary)
                                .padding(.top, 2)

                            timelineList(report.timeline, replayState: rs)

                            sharePosterButton(report)
                                .padding(.top, 4)
                        }
                        .padding(16)
                        .padding(.bottom, max(24, bottomSafeInset + 16))
                        .id("\(report.id.uuidString)_\(state.revealTrigger)")
                        .modifier(TidelineRevealModifier(
                            triggerKey: "\(report.id.uuidString)_\(state.revealTrigger)",
                            animate: true,
                            glowColor: report.persona.palette.primary
                        ))
                    }
                }
            }
            .adaptiveSoftScrollEdge()
        }
        .frame(maxWidth: .infinity)
        .frame(height: fullScreen ? containerHeight * 0.92 : min(containerHeight * 0.56, 480))
        .mapLedgerGlass(in: UnevenRoundedRectangle(topLeadingRadius: 28, topTrailingRadius: 28, style: .continuous), strong: true)
        .ignoresSafeArea(edges: .bottom)
    }

    @ViewBuilder
    private var scopeBar: some View {
        if state.sampleMode {
            HStack(spacing: 8) {
                HStack(spacing: 5) {
                    Image(systemName: "sparkles")
                        .font(.caption2.weight(.bold))
                    Text("上海示例漫游")
                        .font(.caption.weight(.semibold))
                }
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .foregroundStyle(accentColor)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(accentColor.opacity(0.14), in: Capsule())

                Spacer()

                Button {
                    Haptics.tick(hapticsEnabled)
                    onSwitchScope(.month)
                } label: {
                    Text("返回我的足迹")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(.primary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(Color.secondary.opacity(0.14), in: Capsule())
                }
                .buttonStyle(.plain)
            }
        } else {
            HStack(spacing: 4) {
                ForEach(FootprintScope.allCases) { scope in
                    let active = state.scope == scope
                    Button {
                        Haptics.tick(hapticsEnabled)
                        withAnimation(.spring(response: 0.32, dampingFraction: 0.78)) {
                            onSwitchScope(scope)
                        }
                    } label: {
                        Text(scope.rawValue)
                            .font(.caption.weight(active ? .semibold : .medium))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                            .foregroundStyle(active ? .primary : .secondary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 30)
                            .background {
                                if active {
                                    Capsule()
                                        .fill(colorScheme == .dark ? Color.white.opacity(0.16) : Color.white.opacity(0.90))
                                        .overlay(Capsule().strokeBorder(Color.white.opacity(0.42), lineWidth: 0.75))
                                        .shadow(color: Color.black.opacity(0.08), radius: 4, y: 1)
                                        .matchedGeometryEffect(id: "storyScopePill", in: dockNS)
                                }
                            }
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(3)
            .background(Color.secondary.opacity(0.12), in: Capsule())
        }
    }

    private func emptyReportCard(_ report: FootprintReport) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 10) {
                ZStack {
                    Circle().fill(accentColor.opacity(0.14)).frame(width: 40, height: 40)
                    Image(systemName: report.persona.symbol)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(accentColor)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(report.persona.badge)
                        .font(.headline)
                    Text(report.persona.tagline)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            Text(report.persona.narrative)
                .font(.subheadline)
                .foregroundStyle(.primary.opacity(0.86))

            HStack(spacing: 10) {
                Button {
                    Haptics.tick(hapticsEnabled)
                    onStartSampleWalk()
                } label: {
                    Text("体验上海示例漫游")
                        .font(.caption.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 14)
                        .frame(height: 36)
                        .background(accentColor, in: Capsule())
                        .modifier(LiquidBadgeSheenModifier(active: true))
                }
                .buttonStyle(.plain)

                if report.hasOtherScopeData {
                    Button {
                        Haptics.tick(hapticsEnabled)
                        onSwitchScope(.all)
                    } label: {
                        Text("查看全部记录")
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .foregroundStyle(.primary)
                            .padding(.horizontal, 14)
                            .frame(height: 36)
                            .background(Color.secondary.opacity(0.14), in: Capsule())
                    }
                    .buttonStyle(.plain)
                } else {
                    Button {
                        Haptics.tick(hapticsEnabled)
                        onClose()
                    } label: {
                        Text("去记一笔")
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .foregroundStyle(.primary)
                            .padding(.horizontal, 14)
                            .frame(height: 36)
                            .background(Color.secondary.opacity(0.14), in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(cardSurfaceFill, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 22, style: .continuous).strokeBorder(cardBorderColor, lineWidth: 0.85))
        .shadow(color: cardShadowColor, radius: 8, y: 3)
    }

    private func metricsGrid(_ metrics: [FootprintMetric]) -> some View {
        HStack(spacing: 8) {
            ForEach(metrics.prefix(3)) { m in
                VStack(alignment: .leading, spacing: 3) {
                    Text(m.label)
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                    Text(m.value)
                        .font(.subheadline.weight(.bold).monospacedDigit())
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.75)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 10)
                .padding(.vertical, 8)
                .background(Color.secondary.opacity(0.08), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.field, style: .continuous))
            }
        }
    }

    private func categoryBarCard(_ categories: [FootprintCategoryShare]) -> some View {
        let totalPct = max(1.0, categories.reduce(0.0) { $0 + Double($1.percent) })
        return VStack(alignment: .leading, spacing: 10) {
            GeometryReader { geo in
                HStack(spacing: 2) {
                    ForEach(categories) { item in
                        RoundedRectangle(cornerRadius: 4)
                            .fill(item.category.color)
                            .frame(width: max(4, geo.size.width * CGFloat(item.percent) / CGFloat(totalPct)))
                    }
                }
            }
            .frame(height: 8)
            .clipShape(Capsule())

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 12) {
                    ForEach(categories) { item in
                        HStack(spacing: 5) {
                            Circle().fill(item.category.color).frame(width: 8, height: 8)
                            Text("\(item.label) \(item.percent)% (\(item.amountText))")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
            }
        }
        .padding(12)
        .background(Color.secondary.opacity(0.06), in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous))
    }

    private func timelineList(_ timeline: [FootprintTimelineEntry], replayState: ReplayState?) -> some View {
        VStack(spacing: 8) {
            ForEach(timeline) { entry in
                let isActive = replayState?.stops.indices.contains(replayState?.currentIndex ?? -1) == true
                    && replayState?.stops[replayState!.currentIndex].placeId == entry.placeId

                Button {
                    Haptics.tick(hapticsEnabled)
                    if let stopIdx = entry.replayStopIndex {
                        onJumpToStop(stopIdx)
                    } else {
                        onOpenPlace(entry.placeId)
                    }
                } label: {
                    HStack(spacing: 10) {
                        CategoryBadgeView(category: entry.category, size: 36, filled: isActive)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(entry.index). \(entry.placeName)")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            Text(entry.subtitle)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                            if !entry.note.isEmpty {
                                Text("“\(entry.note)”")
                                    .font(.system(.caption, design: .serif).italic())
                                    .foregroundStyle(accentColor)
                                    .lineLimit(1)
                            }
                        }
                        Spacer()
                        Text(entry.badge)
                            .font(.caption2.weight(.medium))
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                            .layoutPriority(1)
                            .foregroundStyle(isActive ? Color.white : accentColor)
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(
                                isActive ? accentColor : accentColor.opacity(0.14),
                                in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tag, style: .continuous)
                            )
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 10)
                    .background(cardSurfaceFill, in: RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.tile, style: .continuous)
                            .strokeBorder(isActive ? accentColor.opacity(0.7) : cardBorderColor, lineWidth: isActive ? 1.4 : 0.8)
                    )
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func sharePosterButton(_ report: FootprintReport) -> some View {
        Button {
            Haptics.tick(hapticsEnabled)
            let image = PersonaPosterRenderer.render(report: report, walkerAvatar: walkerAvatar)
            onSharePoster(image)
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "photo.badge.arrow.down.fill")
                    .font(.subheadline.weight(.semibold))
                Text("分享全息人格海报")
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundStyle(Color.white)
            .frame(maxWidth: .infinity)
            .frame(height: 44)
            .background(
                LinearGradient(
                    colors: [report.persona.palette.primary, report.persona.palette.secondary],
                    startPoint: .leading,
                    endPoint: .trailing
                ),
                in: Capsule()
            )
            .modifier(LiquidBadgeSheenModifier(active: true))
        }
        .buttonStyle(.plain)
    }

    private func headerBtn(systemName: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                .frame(width: 32, height: 32)
                .background(Color.secondary.opacity(0.12), in: Circle())
        }
        .buttonStyle(.plain)
    }

    private func pinnedReplayBar(_ rs: ReplayState) -> some View {
        HStack(spacing: 6) {
            Button {
                Haptics.tick(hapticsEnabled)
                onStep(-1)
            } label: {
                Image(systemName: "backward.frame.fill")
                    .font(.caption)
                    .frame(width: 30, height: 30)
                    .background(Color.secondary.opacity(0.12), in: Circle())
                    .frame(minWidth: 36, minHeight: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                userExpandedReport = false
                if rs.playing {
                    onPause()
                } else {
                    onPlay()
                }
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: rs.playing ? "pause.fill" : "play.fill")
                        .font(.caption.weight(.semibold))
                    Text(rs.playing ? "暂停" : "播放轨迹")
                        .font(.subheadline.weight(.semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                .foregroundStyle(Color.white)
                .frame(maxWidth: .infinity)
                .frame(height: 34)
                .background(accentColor, in: Capsule())
                .modifier(LiquidBadgeSheenModifier(active: true))
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onStep(1)
            } label: {
                Image(systemName: "forward.frame.fill")
                    .font(.caption)
                    .frame(width: 30, height: 30)
                    .background(Color.secondary.opacity(0.12), in: Circle())
                    .frame(minWidth: 36, minHeight: 36)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onCycleWalker()
            } label: {
                HStack(spacing: 4) {
                    Image(systemName: walkerAvatar == .traveler ? "figure.walk" : "pawprint.fill")
                        .font(.caption2)
                        .foregroundStyle(accentColor)
                    Text(walkerAvatar.rawValue)
                        .font(.caption.weight(.medium))
                }
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .padding(.horizontal, 9)
                .frame(height: 32)
                .background(Color.secondary.opacity(0.12), in: Capsule())
            }
            .buttonStyle(.plain)

            Button {
                Haptics.tick(hapticsEnabled)
                onFitRoute()
            } label: {
                Text("全览")
                    .font(.caption.weight(.medium))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(.primary)
                    .padding(.horizontal, 10)
                    .frame(height: 32)
                    .background(Color.secondary.opacity(0.12), in: Capsule())
            }
            .buttonStyle(.plain)
        }
    }
}

private struct HoloPersonaCard: View {
    let persona: ConsumptionPersona
    let periodText: String
    let animateNarrative: Bool
    let motionTiltX: Double
    let motionTiltY: Double

    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let totalTiltX = max(-1.0, min(1.0, motionTiltX))
        let totalTiltY = max(-1.0, min(1.0, motionTiltY))

        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
            let t = Float(timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1000.0))
            VStack(alignment: .leading, spacing: 9) {
                HStack(spacing: 6) {
                    HStack(spacing: 5) {
                        Image(systemName: persona.symbol)
                            .font(.caption2.weight(.bold))
                        Text(persona.badge)
                            .font(.caption.weight(.bold))
                    }
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .foregroundStyle(persona.palette.badgeTint)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .background(persona.palette.badgeTint.opacity(0.14), in: Capsule())

                    Text(persona.rarity.rawValue)
                        .font(.caption2.weight(.black))
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 3)
                        .background(
                            LinearGradient(
                                colors: [persona.palette.primary, persona.palette.secondary],
                                startPoint: .leading,
                                endPoint: .trailing
                            ),
                            in: Capsule()
                        )

                    Spacer(minLength: 4)

                    if !periodText.isEmpty {
                        Text(periodText)
                            .font(.caption2.monospacedDigit())
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.72)
                    }
                }

                Text(persona.tagline)
                    .font(.system(.headline, design: .serif))
                    .foregroundStyle(.primary)

                TypewriterTextView(fullText: persona.narrative, animate: animateNarrative)
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background {
                RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous)
                    .fill(colorScheme == .dark ? Color(red: 0.15, green: 0.13, blue: 0.11) : Color(red: 0.992, green: 0.984, blue: 0.968))
                    .visualEffect { inner, proxy in
                        inner.colorEffect(
                            ShaderLibrary.holographicFoil(
                                .float2(Float(proxy.size.width), Float(proxy.size.height)),
                                .float2(Float(totalTiltX), Float(totalTiltY)),
                                .float(t),
                                .color(persona.palette.primary),
                                .color(persona.palette.secondary)
                            )
                        )
                    }
                    .clipShape(RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous))
            }
            .overlay {
                RoundedRectangle(cornerRadius: DesignMetrics.CornerRadius.card, style: .continuous)
                    .strokeBorder(
                        LinearGradient(
                            colors: [
                                Color.white.opacity(0.75),
                                persona.palette.primary.opacity(0.55),
                                persona.palette.secondary.opacity(0.45),
                                Color.white.opacity(0.28),
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        ),
                        lineWidth: 1.2
                    )
            }
            .shadow(
                color: persona.palette.primary.opacity(0.16),
                radius: 12,
                x: CGFloat(totalTiltX * -5),
                y: CGFloat(5 + totalTiltY * 3)
            )
            .rotation3DEffect(.degrees(totalTiltX * 6.5), axis: (x: 0, y: 1, z: 0), perspective: 0.65)
            .rotation3DEffect(.degrees(totalTiltY * -5.5), axis: (x: 1, y: 0, z: 0), perspective: 0.65)
        }
    }
}

private struct LiveTrajectoryHudCard: View {
    let replay: ReplayState
    let accentColor: Color
    let onTap: () -> Void

    var body: some View {
        let stop = replay.stops[min(replay.currentIndex, replay.stops.count - 1)]
        Button(action: onTap) {
            HStack(spacing: 12) {
                CategoryBadgeView(category: stop.category, size: 36, filled: true)
                VStack(alignment: .leading, spacing: 2) {
                    Text(stop.displayTitle)
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.primary)
                        .lineLimit(1)
                    let tripHint = stop.tripCode.isEmpty ? (stop.transitMode?.shortLabel ?? "") : "\(stop.transitMode?.shortLabel ?? "") \(stop.tripCode)"
                    let subLine = tripHint.isEmpty
                        ? "第 \(replay.currentIndex + 1)/\(replay.stops.count) 站 · \(LedgerFormatter.mdTime(stop.createdAt))"
                        : "\(tripHint) · \(LedgerFormatter.mdTime(stop.createdAt))"
                    Text(subLine)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                    if !stop.note.isEmpty {
                        Text("“\(stop.note)”")
                            .font(.caption2.italic())
                            .foregroundStyle(accentColor)
                            .lineLimit(1)
                    }
                }
                Spacer()
                Text("¥\(LedgerFormatter.money(cents: stop.amountCents, trimZeros: true))")
                    .font(.subheadline.weight(.bold).monospacedDigit())
                    .foregroundStyle(accentColor)
                    .contentTransition(.numericText())
            }
            .id(stop.id)
            .transition(.asymmetric(insertion: .move(edge: .bottom).combined(with: .opacity), removal: .opacity))
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 20, style: .continuous), strong: true, interactive: true)
        }
        .buttonStyle(.plain)
        .animation(.spring(response: 0.34, dampingFraction: 0.82), value: stop.id)
    }
}

private struct TypewriterTextView: View {
    let fullText: String
    let animate: Bool
    @State private var shownCount: Int = 0

    var body: some View {
        let displayed = (!animate || shownCount >= fullText.count)
            ? fullText
            : String(fullText.prefix(shownCount))
        Text(displayed)
            .font(.subheadline)
            .foregroundStyle(.primary.opacity(0.88))
            .contentShape(Rectangle())
            .onTapGesture {
                shownCount = fullText.count
            }
            .task(id: fullText) {
                if !animate {
                    shownCount = fullText.count
                    return
                }
                shownCount = 0
                let total = fullText.count
                guard total > 0 else { return }
                for i in 1...total {
                    if Task.isCancelled { return }
                    shownCount = i
                    try? await Task.sleep(for: .milliseconds(22))
                }
            }
    }
}
