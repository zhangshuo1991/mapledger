import SwiftUI

struct OnlineChannelSheet: View {
    let customChannels: [PlaceItem]
    let visits: (String) -> Int
    let accentColor: Color
    let hapticsEnabled: Bool
    let onDismiss: () -> Void
    let onSelect: (PlaceItem) -> Void

    @State private var customInput: String = ""

    private func submitCustom() {
        let trimmed = customInput.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        Haptics.tick(hapticsEnabled)
        onSelect(OnlineChannels.customPlace(trimmed))
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AmbientLiquidCanvas(accent: accentColor)

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        Text("不占地图坐标，完整计入账本与报告")
                            .font(.caption)
                            .foregroundStyle(.secondary)

                        HStack(spacing: 8) {
                            TextField("输入其他平台，如 闲鱼、Steam…", text: $customInput)
                                .textFieldStyle(.plain)
                                .submitLabel(.done)
                                .onSubmit { submitCustom() }
                            let canSubmit = !customInput.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                            Button("去记账") { submitCustom() }
                                .font(.caption.weight(.semibold))
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .foregroundStyle(canSubmit ? Color.white : .secondary)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 7)
                                .background(canSubmit ? accentColor : Color.secondary.opacity(0.16), in: Capsule())
                                .disabled(!canSubmit)
                        }
                        .padding(.horizontal, 14)
                        .frame(height: 46)
                        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 18, style: .continuous))

                        AdaptiveGlassGroup(spacing: 10) {
                            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                                ForEach(OnlineChannels.presets) { preset in
                                    let count = visits(preset.id)
                                    Button {
                                        Haptics.tick(hapticsEnabled)
                                        onSelect(preset.toPlace())
                                    } label: {
                                        HStack(spacing: 10) {
                                            CategoryBadgeView(category: preset.defaultCategory, size: 34)
                                            VStack(alignment: .leading, spacing: 2) {
                                                Text(preset.name)
                                                    .font(.subheadline.weight(.semibold))
                                                    .foregroundStyle(.primary)
                                                    .lineLimit(1)
                                                Text(count > 0 ? "已记 \(count) 笔" : preset.defaultCategory.label)
                                                    .font(.caption2)
                                                    .lineLimit(1)
                                                    .foregroundStyle(count > 0 ? accentColor : .secondary)
                                            }
                                            Spacer(minLength: 0)
                                        }
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 11)
                                        .mapLedgerGlass(in: RoundedRectangle(cornerRadius: 18, style: .continuous), interactive: true)
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }

                        if !customChannels.isEmpty {
                            Text("常用自定义")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .padding(.top, 4)

                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(customChannels) { place in
                                        Button {
                                            Haptics.tick(hapticsEnabled)
                                            onSelect(place)
                                        } label: {
                                            HStack(spacing: 6) {
                                                CategoryBadgeView(category: place.category, size: 22)
                                                Text(place.name)
                                                    .font(.caption.weight(.medium))
                                                    .lineLimit(1)
                                                    .foregroundStyle(.primary)
                                            }
                                            .padding(.horizontal, 12)
                                            .padding(.vertical, 7)
                                            .mapLedgerGlass(in: Capsule(), interactive: true)
                                        }
                                        .buttonStyle(.plain)
                                    }
                                }
                            }
                        }
                    }
                    .padding(16)
                }
                .adaptiveSoftScrollEdge()
            }
            .navigationTitle("线上记一笔")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        onDismiss()
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }
}
