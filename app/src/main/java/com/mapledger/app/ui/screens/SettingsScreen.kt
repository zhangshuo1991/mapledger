package com.mapledger.app.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mapledger.app.BuildConfig
import com.mapledger.app.data.*
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type

@Composable
fun SettingsScreen(
    settings: AppSettings,
    hasLocationPermission: Boolean,
    expenseCount: Int,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onClearOverrides: () -> Unit,
    onClearAllExpenses: () -> Unit,
    onBack: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current

    var showBudgetDialog by remember { mutableStateOf(false) }
    var confirmClearOverrides by remember { mutableStateOf(false) }
    var confirmClearExpenses by remember { mutableStateOf(false) }

    AmbientGlassBackground {
        Column(Modifier.fillMaxSize()) {
            GlassTopBar("设置", onBack)
            LazyColumn(
                Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 48.dp),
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
                            subtitle = "Android 12+ 启用实时高斯模糊，旧系统自动柔和半透明",
                            checked = settings.glassBlurEnabled,
                            onCheckedChange = { b -> view.hapticTick(haptics); onUpdateSettings { it.copy(glassBlurEnabled = b) } },
                        )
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
                    }
                }

                item(key = "sec_ledger") {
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
                                    if (settings.monthlyBudgetCents > 0) "¥${formatMoney(settings.monthlyBudgetCents, trimZeros = true)} / 期" else "未设置（点击设定）",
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
                                Text("账单月起始日", style = Type.bodyStrong, color = p.text)
                                Text("每月 ${settings.billingStartDay} 日开启新账期", style = Type.caption, color = p.text2)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                StepButton("-") {
                                    view.hapticTick(haptics)
                                    onUpdateSettings { it.copy(billingStartDay = (it.billingStartDay - 1).coerceIn(1, 28)) }
                                }
                                Text("${settings.billingStartDay}日", style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = p.text)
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

                item(key = "sec_a2ui") {
                    SettingsSection("AI 城市手账 · A2UI 协议") {
                        SettingLabel("运行模式")
                        SegmentedRow(
                            options = A2uiMode.entries,
                            selected = settings.a2uiMode,
                            label = { it.label },
                            onSelect = { m -> view.hapticTick(haptics); onUpdateSettings { it.copy(a2uiMode = m) } },
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "已预置 CloudBase 云端 A2UI Agent，也可替换为任意兼容 A2UI v0.9 (HTTP/SSE/NDJSON) 的自建服务端。本机不保存 LLM Key。",
                            style = Type.caption,
                            color = p.text2,
                        )
                        if (settings.a2uiMode == A2uiMode.REMOTE_AGENT) {
                            Spacer(Modifier.height(12.dp))
                            GlassInputField(
                                label = "Agent Endpoint URL",
                                value = settings.agentEndpointUrl,
                                placeholder = AppSettings.DEFAULT_CLOUDBASE_AGENT_URL,
                                onValueChange = { url -> onUpdateSettings { it.copy(agentEndpointUrl = url) } },
                            )
                            Spacer(Modifier.height(10.dp))
                            GlassInputField(
                                label = "Bearer Token（可选）",
                                value = settings.agentAuthToken,
                                placeholder = "可留空",
                                isPassword = true,
                                onValueChange = { tk -> onUpdateSettings { it.copy(agentAuthToken = tk) } },
                            )
                            Spacer(Modifier.height(10.dp))
                            GlassSwitchRow(
                                title = "附带手账备注",
                                subtitle = "请求 Agent 时是否包含每笔消费的文字备注",
                                checked = settings.agentShareNotes,
                                onCheckedChange = { b -> onUpdateSettings { it.copy(agentShareNotes = b) } },
                            )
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
                            subtitle = "地图、定位与搜索服务隐私说明",
                            icon = Icons.Rounded.Policy,
                        ) {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://lbs.amap.com/pages/privacy/"))) }
                        }
                        DividerHairline()
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("MapLedger 版本", style = Type.caption, color = p.text2)
                            Text("v${BuildConfig.VERSION_NAME}", style = Type.caption, color = p.text2)
                        }
                    }
                }
            }
        }
    }

    if (showBudgetDialog) {
        BudgetDialog(
            currentCents = settings.monthlyBudgetCents,
            onDismiss = { showBudgetDialog = false },
            onSave = { cents ->
                onUpdateSettings { it.copy(monthlyBudgetCents = cents) }
                showBudgetDialog = false
            },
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
        Text(title, style = Type.headline, color = p.text)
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
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(opt), style = Type.caption.copy(fontSize = 13.sp), color = if (active) p.onAccent else p.text2)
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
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
        Modifier.size(30.dp).clip(CircleShape).background(p.surface2).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = Type.bodyStrong, color = p.text) }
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
            Text(subtitle, style = Type.caption, color = p.text2)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = p.text3, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun BudgetDialog(currentCents: Long, onDismiss: () -> Unit, onSave: (Long) -> Unit) {
    var text by remember {
        mutableStateOf(if (currentCents > 0) (currentCents / 100.0).let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } else "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置月度预算") },
        text = {
            Column {
                Text("输入每期预算金额（元），留空或填 0 表示关闭预算提醒。", style = Type.caption)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 8) text = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    singleLine = true,
                    placeholder = { Text("例如 3000") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cents = text.toBigDecimalOrNull()?.movePointRight(2)?.toLong()?.coerceAtLeast(0L) ?: 0L
                onSave(cents)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, style = Type.body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (danger) p.danger else p.accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
