package com.mapledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.data.Expense
import com.mapledger.app.data.InstallmentEngine
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlin.math.roundToLong

@Composable
fun CurrencyPickerDialog(
    selectedCode: String,
    primaryCode: String,
    allowClearOption: Boolean = false,
    title: String = "选择币种",
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .padding(horizontal = 24.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp)) }
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (allowClearOption) {
                    item(key = "none") {
                        val active = selectedCode.isEmpty()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) p.accent.copy(alpha = 0.14f) else p.surface2.copy(alpha = 0.6f))
                                .clickable { view.hapticTick(haptics); onSelect("") }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("暂不设置副币种", style = Type.bodyStrong, color = if (active) p.accent else p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (active) Icon(Icons.Rounded.Check, null, tint = p.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                items(CurrencyCatalog.all, key = { it.code }) { cur ->
                    val active = cur.code == selectedCode
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) p.accent.copy(alpha = 0.14f) else p.surface2.copy(alpha = 0.6f))
                            .clickable { view.hapticTick(haptics); onSelect(cur.code) }
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            cur.symbol,
                            style = Type.headline.copy(fontFeatureSettings = "tnum"),
                            color = if (active) p.accent else p.text,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.widthIn(min = 48.dp).padding(end = 6.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text("${cur.code} · ${cur.nameZh}", style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (cur.code == primaryCode && !allowClearOption) {
                                Text("主币种", style = Type.caption, color = p.text3, maxLines = 1, softWrap = false)
                            }
                        }
                        if (active) Icon(Icons.Rounded.Check, null, tint = p.accent, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun InstallmentSetupDialog(
    principalCents: Long,
    currencyCode: String,
    initialCount: Int,
    initialCustomPerPeriodCents: Long?,
    onConfirm: (count: Int, customPerPeriodCents: Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val cur = CurrencyCatalog.info(currencyCode)

    var selectedCount by remember { mutableIntStateOf(if (initialCount > 1) initialCount else 6) }
    var customInput by remember {
        mutableStateOf(
            if (initialCustomPerPeriodCents != null && initialCustomPerPeriodCents > 0L)
                String.format(java.util.Locale.US, if (cur.zeroDecimals) "%.0f" else "%.2f", initialCustomPerPeriodCents / 100.0)
            else ""
        )
    }
    val customCents = customInput.toDoubleOrNull()?.let { (it * 100.0).roundToLong() }?.takeIf { it > 0L }
    val previewPlan = remember(principalCents, selectedCount, customCents) {
        InstallmentEngine.computePlan(principalCents, selectedCount, customCents)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .imePadding()
                .padding(horizontal = 22.dp)
                .widthIn(max = 390.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("分期计划", style = Type.headline, color = p.text)
                    Text("原价 ${CurrencyCatalog.formatOriginal(principalCents, currencyCode)}", style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp)) }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InstallmentEngine.quickCounts.forEach { cnt ->
                    val active = selectedCount == cnt
                    Box(
                        Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(CircleShape)
                            .background(if (active) p.accent else p.surface2)
                            .clickable { view.hapticTick(haptics); selectedCount = cnt },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${cnt}期", style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = if (active) p.onAccent else p.text, maxLines = 1, softWrap = false)
                    }
                }
            }

            val defaultPerStr = CurrencyCatalog.formatOriginal(
                InstallmentEngine.computePlan(principalCents, selectedCount, null).perPeriodAmounts.firstOrNull() ?: 0L,
                currencyCode,
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.72f))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("每期实付（留空默认免息 $defaultPerStr）", style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(cur.symbol, style = Type.headline, color = p.text2, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f)) {
                        if (customInput.isEmpty()) {
                            Text("若有息费，直接填结账页每期金额", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = customInput,
                            onValueChange = { v ->
                                if (v.length <= 10 && v.all { it.isDigit() || it == '.' }) customInput = v
                            },
                            singleLine = true,
                            textStyle = Type.headline.copy(color = p.text, fontFeatureSettings = "tnum"),
                            cursorBrush = SolidColor(p.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (customInput.isNotEmpty()) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).clickable { customInput = "" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "恢复免息", tint = p.text3, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Live fee summary
            val feeHint = if (previewPlan.feeCents > 0L) {
                "共还 ${CurrencyCatalog.formatOriginal(previewPlan.totalRepayCents, currencyCode)} · 含息费 ${CurrencyCatalog.formatOriginal(previewPlan.feeCents, currencyCode)} (+${previewPlan.feePercent}%)"
            } else {
                "0% 免息 · 分 ${selectedCount} 个月计入账单"
            }
            Text(
                feeHint,
                style = Type.caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                color = if (previewPlan.feeCents > 0L) p.accent else p.text2,
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.surface2)
                        .clickable { view.hapticTick(haptics); onConfirm(1, null) }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("不分期", style = Type.bodyStrong, color = p.text2, maxLines = 1, softWrap = false)
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(p.accent)
                        .clickable { view.hapticTick(haptics); onConfirm(selectedCount, customCents) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("确认 ${selectedCount} 期", style = Type.bodyStrong, color = p.onAccent, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
fun InstallmentManageDialog(
    targetExpense: Expense,
    groupExpenses: List<Expense>,
    onUpdateAmount: (newPerPeriodOriginalCents: Long, applyToRemaining: Boolean) -> Unit,
    onUpdateTotal: (newTotal: Int, perPeriodOriginalCents: Long) -> Unit,
    onSettleEarly: () -> Unit,
    onDeleteGroup: () -> Unit,
    onDismiss: () -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val cur = CurrencyCatalog.info(targetExpense.currencyCode)

    var amountStr by remember(targetExpense.id) {
        mutableStateOf(
            String.format(
                java.util.Locale.US,
                if (cur.zeroDecimals) "%.0f" else "%.2f",
                targetExpense.effectiveOriginalCents / 100.0,
            )
        )
    }
    var applyRemaining by remember { mutableStateOf(true) }
    var totalCount by remember(targetExpense.installmentGroupId) {
        mutableIntStateOf(targetExpense.installmentTotal.coerceIn(2, 36))
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val parsedCents = amountStr.toDoubleOrNull()?.let { (it * 100.0).roundToLong() } ?: 0L
    val remainingCount = groupExpenses.count { it.installmentIndex >= targetExpense.installmentIndex }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .imePadding()
                .padding(horizontal = 20.dp)
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(targetExpense.placeName, style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "第 ${targetExpense.installmentIndex}/${targetExpense.installmentTotal} 期 · 剩余 $remainingCount 期",
                        style = Type.caption.copy(fontFeatureSettings = "tnum"),
                        color = p.accent,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp)) }
                }
            }

            // Per-period amount editor
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.72f))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("调整每期金额（${cur.code}）", style = Type.caption, color = p.text2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(cur.symbol, style = Type.headline, color = p.text2, maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(6.dp))
                    BasicTextField(
                        value = amountStr,
                        onValueChange = { v ->
                            if (v.length <= 10 && v.all { it.isDigit() || it == '.' }) amountStr = v
                        },
                        singleLine = true,
                        textStyle = Type.title.copy(color = p.text, fontFeatureSettings = "tnum"),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "仅改本期", true to "同步更新剩余各期").forEach { (isRem, label) ->
                        val active = applyRemaining == isRem
                        Text(
                            label,
                            style = Type.caption,
                            color = if (active) p.onAccent else p.text2,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) p.accent else p.surface)
                                .clickable { view.hapticTick(haptics); applyRemaining = isRem }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Total period count stepper
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.72f))
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("总期数", style = Type.bodyStrong, color = p.text, modifier = Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable {
                            view.hapticTick(haptics)
                            totalCount = (totalCount - 1).coerceIn(2, 36)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(p.surface),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Remove, "减少期数", tint = p.text, modifier = Modifier.size(16.dp)) }
                    }
                    Text("${totalCount}期", style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"), color = p.text, maxLines = 1, softWrap = false)
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable {
                            view.hapticTick(haptics)
                            totalCount = (totalCount + 1).coerceIn(2, 36)
                        },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(p.surface),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Add, "增加期数", tint = p.text, modifier = Modifier.size(16.dp)) }
                    }
                }
            }

            // Save action
            val saveSrc = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .pressScale(saveSrc, 0.96f)
                    .clip(CircleShape)
                    .background(if (parsedCents > 0L) p.accent else p.surface2)
                    .clickable(saveSrc, null, enabled = parsedCents > 0L) {
                        view.hapticConfirm(haptics)
                        if (totalCount != targetExpense.installmentTotal) {
                            onUpdateTotal(totalCount, parsedCents)
                        } else {
                            onUpdateAmount(parsedCents, applyRemaining)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("保存分期修改", style = Type.bodyStrong, color = if (parsedCents > 0L) p.onAccent else p.text3, maxLines = 1, softWrap = false)
            }

            // Early settle & Delete group
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (remainingCount > 1) {
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .background(p.accent.copy(alpha = 0.14f))
                            .clickable { view.hapticConfirm(haptics); onSettleEarly() }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "结清余下${remainingCount}期",
                            style = Type.caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                            color = p.accent,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!confirmDelete) {
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .background(p.danger.copy(alpha = 0.12f))
                            .clickable { view.hapticTick(haptics); confirmDelete = true }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "删除整组分期",
                            style = Type.caption.copy(fontWeight = FontWeight.Medium),
                            color = p.danger,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(CircleShape)
                            .background(p.danger)
                            .clickable { view.hapticReject(haptics); onDeleteGroup() }
                            .padding(horizontal = 8.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "确认删除全部？",
                            style = Type.caption.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
