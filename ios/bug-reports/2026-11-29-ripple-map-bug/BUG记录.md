# BUG 记录：MapKit 地图渲染回归（Metal 涟漪特效导致）

- 日期：2026-11-29
- 状态：已修复并验证

## 现象

MapLedger 首页地图区域整体显示为**黄色背景 + 巨大红色禁止符**（MapKit 渲染失败占位图），底部附近地点列表正常加载；纯净模式同样受影响。系统自带「地图」App 在同模拟器渲染正常，排除网络与环境问题。

## 复现环境

- Xcode 27 (27A266a)
- 模拟器：iPhone 18 Pro (iOS 27.0)、iPhone Air (iOS 26.5)，均稳定复现
- 触发条件：无需操作，启动即出现

## 根因

本次新增的 `RippleTransitionModifier`（`MapLedger/Views/CelebrationEffects.swift`）把 Metal `layerEffect`（`ShaderLibrary.rippleRefraction`）直接挂在 MapKit 地图容器上。即使 `isEnabled=false`，只要对 Map 附加 `visualEffect` 也会破坏 MapKit 的合成渲染管线。

A/B 验证：临时移除 `.modifier(RippleTransitionModifier(...))`（`RootMapView.swift` 地图 ZStack）后重建，地图立即恢复正常。

## 修复

`RippleTransitionModifier` 改为纯 SwiftUI 圆环叠加层：

- 不再对 Map 使用 `visualEffect/layerEffect`
- 以 overlay 方式绘制白色圆环，0.72s 扩散淡出，保留纯净模式切换的涟漪视觉
- 不拦截触摸（`allowsHitTesting(false)`）

## 验证

- 模拟器：地图、POI、纯净模式渲染恢复正常
- UI 自动化回归：11/11 全部通过（记账 / 账本 / 设置 / 纯净模式 / 选点 / 搜索 / AI 报告 / 示例漫游 / 空态）
- 真机：iPhone 17e 安装启动正常

## 证据

- 修复前：`01_home_yellow_bug.png`、`04_saved_toast_yellow_bug.png`、`10_pure_mode_yellow_bug.png`、`14b_story_yellow_bug.png`
- 修复后：见 `../test-screenshots/` 同名截图（01_home、04_saved_toast、10_pure_mode、14b_story_real_data_report）
