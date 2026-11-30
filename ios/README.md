# MapLedger iOS (SwiftUI + Apple MapKit + Metal + SwiftData)

原生 iOS 18+ / iOS 26 地图记账应用，主打 **iOS 26 Liquid Glass**、**5 个自定义 Metal GPU 着色器** 与 **100% 本地 0ms 足迹剧场**：

- **原生地图与周边发现**：基于 Apple `MapKit`（中国内地底层为高德数据，**免配置 API Key**），支持「纯净足迹」纯 SwiftUI 涟漪切换模式。
- **Liquid Glass 沉浸体验**：iOS 26 SDK 编译自动启用 `.glassEffect`、`GlassEffectContainer`、`.glassEffectID` 与 `.scrollEdgeEffectStyle(.soft)`，iOS 18 自动回退到系统半透明材质与高光描边。
- **0ms 本地足迹剧场与 17 种全息消费人格**：零云端 AI、零联网等待、零隐私上传；点开即刻收起为底部 Liquid Glass Cinema Dock 播放矢量柴犬/猫咪/旅人漫游，结束后以纯 SwiftUI 潮汐光幕升起 3D 陀螺仪全息人格卡片（支持近7天/本月/全部实时切换与高清海报分享）。
- **完整双轨记账**：线下地点记在地图坐标上，淘宝/京东等线上消费无坐标入账，不污染地图与轨迹，完整参与账本筛选、CSV/JSON 导出与足迹剧场分析。

## 在 Mac 上打开并运行到真机

1. 将本仓库同步到 Mac（或只复制 `ios/` 目录）。
2. 双击打开 `ios/MapLedger.xcodeproj`（无需执行 pod/SPM 安装，零第三方依赖）。
3. 在 Xcode 顶部选择目标 `MapLedger` → 选中 `Signing & Capabilities` → 选择你的 **Team**（免费 Apple ID Personal Team 即可安装到真机 7 天）。
4. 用数据线或无线调试连接你的 iPhone，按 `⌘ + R` 编译安装。
