package com.mapledger.app.ui.screens

import android.content.Intent
import android.widget.Toast
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapledger.app.BuildConfig
import com.mapledger.app.data.*
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasLocationPermission: Boolean,
    expenseCount: Int,
    fxLastUpdatedMillis: Long = 0L,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRefreshFx: () -> Unit = {},
    onPinSmallWidget: () -> Unit = {},
    onPinMediumWidget: () -> Unit = {},
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onClearOverrides: () -> Unit,
    onClearAllExpenses: () -> Unit,
    onBack: () -> Unit,
    weatherPreview: com.mapledger.app.data.WeatherPreview = com.mapledger.app.data.WeatherPreview.LIVE,
    weatherStatus: String? = null,
    onWeatherPreview: (com.mapledger.app.data.WeatherPreview) -> Unit = {},
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    var versionTaps by remember { mutableStateOf(0) }
    var showWeatherLab by remember { mutableStateOf(weatherPreview != com.mapledger.app.data.WeatherPreview.LIVE) }
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current

    var showBudgetDialog by remember { mutableStateOf(false) }
    var showPrimaryCurrencyPicker by remember { mutableStateOf(false) }
    var showSecondaryCurrencyPicker by remember { mutableStateOf(false) }
    var confirmClearOverrides by remember { mutableStateOf(false) }
    var confirmClearExpenses by remember { mutableStateOf(false) }

    AmbientGlassBackground {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar("设置", onBack)
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 40.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "sec_ui") {
                    SettingsSection("外观与玻璃态") {
                        SettingLabel("主题模式")
                        SegmentedRow(
                            options = ThemeMode.entries,
                            selected = settings.themeMode,
                            label = { it.label },
                            onSelect = { m -> view.hapticTick(haptics); onUpdateSettings { it.copy(themeMode = m) } },
                        )
                        Spacer(Modifier.height(14.dp))
                        SettingLabel("主题强调色")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            AccentPreset.entries.forEach { preset ->
                                val selected = settings.accent == preset
                                val swatch = Color(if (p.dark) preset.darkColor else preset.lightColor)
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape)
                                        .background(swatch)
                                        .then(
                                            if (selected) Modifier.border(2.5.dp, p.text, CircleShape)
                                            else Modifier
                                        )
                                        .clickable {
                                            view.hapticTick(haptics)
                                            onUpdateSettings { it.copy(accent = preset) }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) Icon(Icons.Rounded.Check, preset.label, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        GlassSwitchRow(
                            title = "实时毛玻璃模糊",
                            subtitle = "Android 12+ 启用实时模糊，低版本自动降级为半透明",
                            checked = settings.glassBlurEnabled,
                            onCheckedChange = { b -> view.hapticTick(haptics); onUpdateSettings { it.copy(glassBlurEnabled = b) } },
                        )
                        Spacer(Modifier.height(4.dp))
                        GlassSwitchRow(
                            title = "电影级动效",
                            subtitle = "落针涟漪、小票折叠入账、液态转场、电影回放、倾斜光泽；系统「移除动画」时自动关闭",
                            checked = settings.effectsEnabled,
                            onCheckedChange = { b -> view.hapticTick(haptics); onUpdateSettings { it.copy(effectsEnabled = b) } },
                        )
                        Spacer(Modifier.height(4.dp))
                        GlassSwitchRow(
                            title = "天气氛围（彩蛋）",
                            subtitle = (weatherStatus?.let { "$it · " } ?: "") + "下雨、起雾、大雪时地图上会有对应效果，可「擦一擦」；需开启电影级动效",
                            checked = settings.weatherAmbience,
                            onCheckedChange = { b -> view.hapticTick(haptics); onUpdateSettings { it.copy(weatherAmbience = b) } },
                        )
                        if (showWeatherLab) {
                            Spacer(Modifier.height(8.dp))
                            SettingLabel("天气预览（隐藏彩蛋）")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                com.mapledger.app.data.WeatherPreview.entries.forEach { wp ->
                                    val sel = wp == weatherPreview
                                    Text(
                                        wp.label,
                                        style = Type.caption.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (sel) p.onAccent else p.text2,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (sel) p.accent else p.accent.copy(alpha = 0.10f))
                                            .clickable { view.hapticTick(haptics); onWeatherPreview(wp) }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "sec_map") {
                    SettingsSection("地图与搜索") {
                        SettingLabel("周边地点搜索半径")
                        val radii = listOf(500, 800, 1500)
                        SegmentedRow(
                            options = radii,
                            selected = settings.searchRadiusM,
                            label = { if (it >= 1000) "${it / 1000.0}km" else "${it}m" },
                            onSelect = { r -> view.hapticTick(haptics); onUpdateSettings { it.copy(searchRadiusM = r) } },
                        )
                        Spacer(Modifier.height(14.dp))
                        SettingLabel("地图底图模式")
                        SegmentedRow(
                            options = MapStyleMode.entries,
                            selected = settings.mapStyle,
                            label = { it.label },
                            onSelect = { s -> view.hapticTick(haptics); onUpdateSettings { it.copy(mapStyle = s) } },
                        )
                        Spacer(Modifier.height(14.dp))
                        GlassSwitchRow(
                            title = "纯净模式（只看消费足迹）",
                            subtitle = "隐藏底图商业 POI 与底部推荐列表",
                            checked = settings.pureMapMode,
                            onCheckedChange = { b -> view.hapticTick(haptics); onUpdateSettings { it.copy(pureMapMode = b) } },
                        )
                        Spacer(Modifier.height(10.dp))
                        SettingLabel("轨迹漫游角色")
                        SegmentedRow(
                            options = WalkerAvatar.entries,
                            selected = settings.walkerAvatar,
                            label = { "${it.emoji} ${it.label}" },
                            onSelect = { w -> view.hapticTick(haptics); onUpdateSettings { it.copy(walkerAvatar = w) } },
                        )
                    }
                }

                item(key = "sec_currency") {
                    val primaryInfo = CurrencyCatalog.info(settings.primaryCurrency)
                    val secCode = settings.secondaryCurrency
                    val secInfo = secCode.takeIf { it.isNotBlank() }?.let { CurrencyCatalog.info(it) }
                    SettingsSection("币种与汇率") {
                        ActionRowItem(
                            title = "主记账币种",
                            subtitle = "${primaryInfo.symbol} ${primaryInfo.code} · ${primaryInfo.nameZh}",
                            icon = Icons.Rounded.CurrencyExchange,
                        ) { showPrimaryCurrencyPicker = true }
                        DividerHairline()
                        ActionRowItem(
                            title = "旅行/常用副币种",
                            subtitle = secInfo?.let { "${it.symbol} ${it.code} · ${it.nameZh}" } ?: "未设置（自动按所在国家/地区识别）",
                            icon = Icons.Rounded.Public,
                        ) { showSecondaryCurrencyPicker = true }
                        DividerHairline()
                        val fxSubtitle = if (fxLastUpdatedMillis > 0L) {
                            val fmt = java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA)
                            "最近同步：${fmt.format(java.util.Date(fxLastUpdatedMillis))}"
                        } else {
                            "内置离线基准汇率（点击尝试在线同步）"
                        }
                        ActionRowItem(
                            title = "刷新实时汇率",
                            subtitle = fxSubtitle,
                            icon = Icons.Rounded.Refresh,
                        ) {
                            view.hapticTick(haptics)
                            onRefreshFx()
                        }
                    }
                }

                item(key = "sec_ledger") {
                    val curSym = CurrencyCatalog.symbolFor(settings.primaryCurrency)
                    SettingsSection("记账与预算") {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { view.hapticTick(haptics); showBudgetDialog = true }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("月度预算目标", style = Type.bodyStrong, color = p.text)
                                Text(
                                    if (settings.monthlyBudgetCents > 0) "$curSym${formatMoney(settings.monthlyBudgetCents, trimZeros = true)} / 期" else "未设置（点击设定）",
                                    style = Type.caption,
                                    color = p.text2,
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, null, tint = p.text3)
                        }
                        DividerHairline()
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("账单周期", style = Type.bodyStrong, color = p.text)
                                Text("每月 ${settings.billingStartDay} 日起算账单月", style = Type.caption, color = p.text2)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                StepButton("-") {
                                    view.hapticTick(haptics)
                                    onUpdateSettings { it.copy(billingStartDay = (it.billingStartDay - 1).coerceIn(1, 28)) }
                                }
                                Text(
                                    "${settings.billingStartDay}日",
                                    style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"),
                                    color = p.text,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                StepButton("+") {
                                    view.hapticTick(haptics)
                                    onUpdateSettings { it.copy(billingStartDay = (it.billingStartDay + 1).coerceIn(1, 28)) }
                                }
                            }
                        }
                        DividerHairline()
                        GlassSwitchRow(
                            title = "触觉震动反馈",
                            subtitle = "按键、选店、完成记账时的轻触反馈",
                            checked = settings.hapticsEnabled,
                            onCheckedChange = { b -> onUpdateSettings { it.copy(hapticsEnabled = b) } },
                        )
                    }
                }

                item(key = "sec_widgets") {
                    SettingsSection("桌面小组件与快捷方式") {
                        ActionRowItem(
                            title = "添加 2×2 轻记小组件到桌面",
                            subtitle = "显示本月累计支出，一键打卡当前位置或线上消费",
                            icon = Icons.Rounded.Widgets,
                            onClick = { view.hapticTick(haptics); onPinSmallWidget() },
                        )
                        DividerHairline()
                        ActionRowItem(
                            title = "添加 4×2 快捷记账小组件到桌面",
                            subtitle = "更大视图展示账期总览与双快捷入口",
                            icon = Icons.Rounded.DashboardCustomize,
                            onClick = { view.hapticTick(haptics); onPinMediumWidget() },
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "长按桌面应用图标也可直接呼出「当前位置记一笔」与「线上记一笔」快捷入口，绝不做支付拦截或弹窗打扰。",
                            style = Type.caption,
                            color = p.text3,
                        )
                    }
                }

                item(key = "sec_privacy") {
                    SettingsSection("离线隐私") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(34.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Lock, null, tint = p.accent, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("账本 100% 本地存储", style = Type.bodyStrong, color = p.text)
                                Text(
                                    "所有消费足迹、金额与备注仅保存在你的设备中，不上传、不调用云端 AI；只有地图与地点搜索（高德）、汇率刷新和天气彩蛋（open-meteo，仅约 10 公里精度的大致位置）会联网，且不发送账单内容。",
                                    style = Type.caption,
                                    color = p.text2,
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf("零上传", "0ms 瞬开", "本地 $expenseCount 条").forEach { tag ->
                                Text(
                                    tag,
                                    style = Type.caption.copy(color = p.accent, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(p.accent.copy(alpha = 0.12f))
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }

                item(key = "sec_data") {
                    SettingsSection("数据、隐私与关于") {
                        ActionRowItem("导出全部账单 (CSV)", "共 $expenseCount 笔 · Excel 可直接打开", Icons.Rounded.TableChart, onClick = onExportCsv)
                        DividerHairline()
                        ActionRowItem("导出全部账单 (JSON)", "包含完整坐标、时间与备注", Icons.Rounded.Code, onClick = onExportJson)
                        DividerHairline()
                        ActionRowItem("清除地点分类记忆", "恢复使用高德 POI 默认分类", Icons.Rounded.RestartAlt) { confirmClearOverrides = true }
                        DividerHairline()
                        ActionRowItem("清空所有账单记录", "此操作不可撤销", Icons.Rounded.DeleteForever, danger = true) { confirmClearExpenses = true }
                        DividerHairline()
                        ActionRowItem(
                            title = if (hasLocationPermission) "定位权限：已开启" else "定位权限：未开启（点此前往设置）",
                            subtitle = "用于查找附近店铺与当前城市",
                            icon = Icons.Rounded.MyLocation,
                        ) {
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
                            }
                        }
                        DividerHairline()
                        ActionRowItem(
                            title = "《高德地图开放平台隐私权政策》",
                            subtitle = "",
                            icon = Icons.Rounded.Policy,
                        ) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://lbs.amap.com/pages/privacy/"))) }
                        }
                        DividerHairline()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                                    versionTaps++
                                    if (versionTaps >= 7 && !showWeatherLab) {
                                        showWeatherLab = true
                                        view.hapticTick(haptics)
                                        Toast.makeText(ctx, "已解锁天气预览彩蛋（外观分区）", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("MapLedger 版本", style = Type.caption, color = p.text2, maxLines = 1, softWrap = false)
                            Text("v${BuildConfig.VERSION_NAME}", style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }

    if (showBudgetDialog) {
        BudgetDialog(
            currentCents = settings.monthlyBudgetCents,
            currencyCode = settings.primaryCurrency,
            onDismiss = { showBudgetDialog = false },
            onSave = { cents ->
                onUpdateSettings { it.copy(monthlyBudgetCents = cents) }
                showBudgetDialog = false
            },
        )
    }
    if (showPrimaryCurrencyPicker) {
        CurrencyPickerDialog(
            selectedCode = settings.primaryCurrency,
            primaryCode = settings.primaryCurrency,
            allowClearOption = false,
            title = "选择主记账币种",
            onSelect = { code ->
                onUpdateSettings { it.copy(primaryCurrency = code) }
                showPrimaryCurrencyPicker = false
            },
            onDismiss = { showPrimaryCurrencyPicker = false },
        )
    }
    if (showSecondaryCurrencyPicker) {
        CurrencyPickerDialog(
            selectedCode = settings.secondaryCurrency,
            primaryCode = settings.primaryCurrency,
            allowClearOption = true,
            title = "选择旅行/常用副币种",
            onSelect = { code ->
                onUpdateSettings { it.copy(secondaryCurrency = code) }
                showSecondaryCurrencyPicker = false
            },
            onDismiss = { showSecondaryCurrencyPicker = false },
        )
    }
    if (confirmClearOverrides) {
        ConfirmDialog(
            title = "清除地点分类记忆？",
            body = "之后在已修改过分类的地点记账，将重新使用系统自动推断的分类。",
            confirmLabel = "清除",
            onDismiss = { confirmClearOverrides = false },
            onConfirm = { onClearOverrides(); confirmClearOverrides = false },
        )
    }
    if (confirmClearExpenses) {
        ConfirmDialog(
            title = "清空所有账单记录？",
            body = "将永久删除本地保存的全部 $expenseCount 笔消费记录，无法找回。",
            confirmLabel = "确认清空",
            danger = true,
            onDismiss = { confirmClearExpenses = false },
            onConfirm = { onClearAllExpenses(); confirmClearExpenses = false },
        )
    }
}

@Composable
fun GlassTopBar(title: String, onBack: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(58.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).pressScale(src, 0.88f)
                .glassSurface(CircleShape, elevation = 8.dp)
                .clickable(src, null) { view.hapticTick(haptics); onBack() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = p.text, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(title, style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth()
            .glassSurface(RoundedCornerShape(24.dp), elevation = 10.dp)
            .padding(18.dp),
    ) {
        Text(title, style = Type.caption, color = p.accent)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun SettingLabel(text: String) {
    val p = LocalPalette.current
    Text(text, style = Type.bodyStrong, color = p.text)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun <T> SegmentedRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface2.copy(alpha = 0.65f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { opt ->
            val active = opt == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                    .background(if (active) p.accent else Color.Transparent)
                    .clickable { onSelect(opt) }
                    .padding(horizontal = 6.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label(opt),
                    style = Type.caption.copy(fontSize = 12.5.sp),
                    color = if (active) p.onAccent else p.text2,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun GlassSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = Type.bodyStrong, color = p.text)
            Text(subtitle, style = Type.caption, color = p.text2)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                uncheckedThumbColor = p.text2,
                uncheckedTrackColor = p.surface2,
                uncheckedBorderColor = p.hairline,
            ),
        )
    }
}

@Composable
private fun DividerHairline() {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(0.5.dp).background(LocalPalette.current.hairline))
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
            contentAlignment = Alignment.Center,
        ) { Text(text, style = Type.bodyStrong, color = p.text, maxLines = 1, softWrap = false) }
    }
}

@Composable
private fun GlassInputField(
    label: String,
    value: String,
    placeholder: String,
    isPassword: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    val p = LocalPalette.current
    Column {
        Text(label, style = Type.caption, color = p.text2)
        Spacer(Modifier.height(5.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(p.surface2.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (value.isEmpty()) Text(placeholder, style = Type.body.copy(fontSize = 14.sp), color = p.text3)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Type.body.copy(fontSize = 14.sp, color = p.text),
                cursorBrush = SolidColor(p.accent),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ActionRowItem(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (danger) p.danger else p.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.bodyStrong, color = if (danger) p.danger else p.text)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = Type.caption, color = p.text2)
            }
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = p.text3, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun BudgetDialog(
    currentCents: Long,
    currencyCode: String = "CNY",
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit,
) {
    val p = LocalPalette.current
    val curSym = CurrencyCatalog.symbolFor(currencyCode)
    var text by remember {
        mutableStateOf(if (currentCents > 0) (currentCents / 100.0).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } else "")
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .imePadding()
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("设置月度预算", style = Type.headline, color = p.text)
            Text("输入每期预算金额（$curSym），留空或填 0 表示关闭预算提醒。", style = Type.caption, color = p.text2)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.72f))
                    .border(0.75.dp, p.hairline, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(curSym, style = Type.headline, color = p.text2)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (text.isEmpty()) Text("例如 3000", style = Type.body, color = p.text3, maxLines = 1)
                    BasicTextField(
                        value = text,
                        onValueChange = { if (it.length <= 10) text = it.filter { ch -> ch.isDigit() || ch == '.' } },
                        singleLine = true,
                        textStyle = Type.headline.copy(color = p.text, fontFeatureSettings = "tnum"),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.surface2)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", style = Type.bodyStrong, color = p.text2, maxLines = 1, softWrap = false) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.accent)
                        .clickable {
                            val cents = text.toBigDecimalOrNull()?.movePointRight(2)?.toLong()?.coerceAtLeast(0L) ?: 0L
                            onSave(cents)
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("保存", style = Type.bodyStrong, color = p.onAccent, maxLines = 1, softWrap = false) }
            }
        }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    danger: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val p = LocalPalette.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = Type.headline, color = p.text)
            Text(body, style = Type.body, color = p.text2)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.surface2)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", style = Type.bodyStrong, color = p.text2, maxLines = 1, softWrap = false) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(if (danger) p.danger else p.accent)
                        .clickable(onClick = onConfirm),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        confirmLabel,
                        style = Type.bodyStrong,
                        color = if (danger) Color.White else p.onAccent,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
