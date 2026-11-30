package com.mapledger.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.mapledger.app.data.Category
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.data.Expense
import com.mapledger.app.data.FxRateStore
import com.mapledger.app.data.InstallmentEngine
import com.mapledger.app.place.Place
import com.mapledger.app.place.formatDistance
import com.mapledger.app.ui.components.*
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.sin

/** Amount input rules: up to 9 integer digits and 2 decimals (when decimals allowed). Returns null when the key is rejected. */
internal fun applyKey(cur: String, key: String, allowDecimals: Boolean = true): String? = when (key) {
    "del" -> if (cur.isEmpty()) null else cur.dropLast(1)
    "." -> when {
        !allowDecimals -> null
        cur.contains('.') -> null
        cur.isEmpty() -> "0."
        else -> "$cur."
    }
    else -> {
        val dot = cur.indexOf('.')
        when {
            dot >= 0 && cur.length - dot > 2 -> null
            dot < 0 && cur.length >= 9 -> null
            cur == "0" -> key
            else -> cur + key
        }
    }
}

internal fun toCents(s: String): Long = s.toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: 0L

private fun formatEditableAmount(cents: Long, zeroDecimals: Boolean): String {
    if (cents <= 0L) return ""
    return if (zeroDecimals) {
        (cents / 100L).toString()
    } else {
        val whole = cents / 100L
        val dec = (cents % 100L).toInt()
        if (dec == 0) whole.toString()
        else if (dec % 10 == 0) "$whole.${dec / 10}"
        else String.format(Locale.US, "$whole.%02d", dec)
    }
}

private val sheetTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.CHINA) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun AmountSheet(
    place: Place?,
    editingExpense: Expense? = null,
    initialCategory: Category,
    autoCategory: Category,
    remembered: Boolean,
    primaryCurrency: String = "CNY",
    secondaryCurrency: String = "",
    fxStore: FxRateStore? = null,
    onDismiss: () -> Unit,
    onSave: (Long, Category, Long, String, String, Boolean, String, Int, Long?) -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val nameFocusRequester = remember { FocusRequester() }

    var shown by remember { mutableStateOf(place) }
    if (place != null) shown = place
    val visible = place != null

    val progress = remember { Animatable(0f) }
    val drag = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) { drag.snapTo(0f); progress.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 380f)) }
        else progress.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
    }
    if (!visible && progress.value == 0f && !progress.isRunning) return
    val target = shown ?: return

    val detectedLocal = remember(target.id, target.countryCode) {
        CurrencyCatalog.currencyForCountryCode(target.countryCode)
    }
    val initialCur = remember(target.id, editingExpense?.id, primaryCurrency, detectedLocal) {
        when {
            editingExpense != null -> CurrencyCatalog.normalize(editingExpense.currencyCode)
            detectedLocal != null && detectedLocal != primaryCurrency -> detectedLocal
            else -> CurrencyCatalog.normalize(primaryCurrency)
        }
    }

    val editKey = editingExpense?.id ?: -1L
    var amount by remember(target.id, editKey) {
        mutableStateOf(
            if (editingExpense != null) {
                val initInfo = CurrencyCatalog.info(initialCur)
                formatEditableAmount(editingExpense.effectiveOriginalCents, initInfo.zeroDecimals)
            } else ""
        )
    }
    var currencyCode by remember(target.id, editKey, initialCur) { mutableStateOf(initialCur) }
    var installmentCount by remember(target.id, editKey) { mutableIntStateOf(1) }
    var customPerPeriodCents by remember(target.id, editKey) { mutableStateOf<Long?>(null) }
    var category by remember(target.id, editKey, initialCategory) { mutableStateOf(initialCategory) }
    var selectedAt by remember(target.id, editKey) { mutableStateOf(editingExpense?.createdAt ?: System.currentTimeMillis()) }
    var note by remember(target.id, editKey) { mutableStateOf(editingExpense?.note ?: "") }
    var customName by remember(target.id, editKey) { mutableStateOf(editingExpense?.placeName ?: target.name) }
    var editingName by remember(target.id, editKey) { mutableStateOf(false) }
    var noteFocused by remember(target.id, editKey) { mutableStateOf(false) }
    var showDatePicker by remember(target.id, editKey) { mutableStateOf(false) }
    var showCurrencyPicker by remember(target.id, editKey) { mutableStateOf(false) }
    var showInstallmentSetup by remember(target.id, editKey) { mutableStateOf(false) }
    var saving by remember(target.id, editKey) { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val cents = toCents(amount)
    val curInfo = CurrencyCatalog.info(currencyCode)
    val hideKeypad = WindowInsets.isImeVisible || editingName || noteFocused
    val offerInstallment = editingExpense == null &&
        (InstallmentEngine.shouldOfferInstallment(cents, currencyCode, category) || installmentCount > 1)

    LaunchedEffect(curInfo.zeroDecimals) {
        if (curInfo.zeroDecimals && amount.contains('.')) {
            amount = amount.substringBefore('.')
        }
    }
    LaunchedEffect(editingName) {
        if (editingName) {
            runCatching { nameFocusRequester.requestFocus() }
        }
    }
    BackHandler(enabled = editingName) {
        editingName = false
        focus.clearFocus()
    }

    fun reject() {
        view.hapticReject(haptics)
        scope.launch { shake.snapTo(0f); shake.animateTo(1f, tween(380, easing = LinearEasing)) }
    }
    fun press(k: String) {
        if (saving) return
        val next = applyKey(amount, k, allowDecimals = !curInfo.zeroDecimals)
        if (next == null) reject() else { view.hapticTick(haptics); amount = next }
    }
    fun done() {
        if (saving) return
        if (cents <= 0) { reject(); return }
        focus.clearFocus()
        saving = true
        view.hapticConfirm(haptics)
        val finalName = customName.trim().ifEmpty { target.name }
        scope.launch {
            delay(380)
            onSave(cents, category, selectedAt, note.trim(), finalName, !target.isOnline, currencyCode, installmentCount, customPerPeriodCents)
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(p.scrim)
                .clickable(remember { MutableInteractionSource() }, null) { if (!saving) onDismiss() },
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .statusBarsPadding()
                .imePadding()
                .graphicsLayer {
                    translationY = (1f - progress.value) * size.height + drag.value
                }
                .glassSurface(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), strong = true, elevation = 24.dp)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState()),
        ) {
            // Header (drag handle + clean full-width title aligned to 20dp)
            Column(
                Modifier.fillMaxWidth().draggable(
                    rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(-20f)) } },
                    Orientation.Vertical,
                    onDragStopped = { v ->
                        if (drag.value > with(density) { 120.dp.toPx() } || v > 1800f) onDismiss()
                        else drag.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 500f), initialVelocity = v)
                    },
                ).padding(horizontal = 20.dp),
            ) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp, 5.dp).clip(CircleShape).background(p.text3.copy(alpha = 0.45f)))
                }
                if (!target.isOnline && editingName) {
                    Row(
                        Modifier.fillMaxWidth()
                            .height(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(p.surface2.copy(alpha = 0.65f))
                            .border(1.dp, p.accent.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f)) {
                            if (customName.isEmpty()) Text("地点名称", style = Type.body, color = p.text3, maxLines = 1)
                            BasicTextField(
                                value = customName,
                                onValueChange = { customName = it },
                                textStyle = Type.headline.copy(color = p.text),
                                singleLine = true,
                                cursorBrush = SolidColor(p.accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { editingName = false; focus.clearFocus() }),
                                modifier = Modifier.fillMaxWidth().focusRequester(nameFocusRequester),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).clickable {
                                editingName = false
                                focus.clearFocus()
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Check, "确认地点名称", tint = p.accent, modifier = Modifier.size(18.dp))
                        }
                    }
                } else {
                    Row(
                        Modifier.fillMaxWidth().clickable { if (!target.isOnline) editingName = true },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            customName.ifEmpty { target.name },
                            style = Type.title.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                            color = p.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!target.isOnline) {
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.Rounded.Edit, "修改地点名称", tint = p.text3, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                val sub = if (target.isOnline) {
                    "线上渠道"
                } else {
                    listOf(target.typeName, if (target.distanceM > 0) formatDistance(target.distanceM) else "")
                        .filter { it.isNotBlank() }.joinToString(" · ")
                }
                if (sub.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(sub, style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            // Hero Amount Stage (tapping exits text input and returns to keypad)
            val underlineColor by animateColorAsState(
                if (cents > 0) p.accent else p.text3.copy(alpha = 0.18f),
                tween(200),
                label = "amountBar",
            )
            Column(
                Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 24.dp)
                    .clickable(remember { MutableInteractionSource() }, null) {
                        editingName = false
                        focus.clearFocus()
                    }
                    .graphicsLayer {
                        val t = shake.value
                        translationX = if (t in 0.001f..0.999f) sin(t * Math.PI * 6).toFloat() * (1 - t) * 14.dp.toPx() else 0f
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val totalGlyphs = curInfo.symbol.length + amount.length.coerceAtLeast(1)
                val heroSize = when {
                    totalGlyphs >= 13 -> 30.sp
                    totalGlyphs >= 10 -> 36.sp
                    totalGlyphs >= 8 -> 42.sp
                    else -> 50.sp
                }
                val symbolSize = when {
                    totalGlyphs >= 13 -> 19.sp
                    totalGlyphs >= 10 -> 22.sp
                    else -> 25.sp
                }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    val altCurrency = when {
                        currencyCode != primaryCurrency -> primaryCurrency
                        detectedLocal != null && detectedLocal != primaryCurrency -> detectedLocal
                        secondaryCurrency.isNotEmpty() && secondaryCurrency != primaryCurrency -> secondaryCurrency
                        else -> ""
                    }
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(p.surface2.copy(alpha = 0.65f))
                            .border(0.6.dp, p.glassBorderStart.copy(alpha = 0.45f), CircleShape)
                            .combinedClickable(
                                onClick = {
                                    view.hapticTick(haptics)
                                    if (altCurrency.isNotEmpty()) currencyCode = altCurrency
                                    else showCurrencyPicker = true
                                },
                                onLongClick = {
                                    view.hapticTick(haptics)
                                    showCurrencyPicker = true
                                },
                            )
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            curInfo.symbol,
                            style = Type.title.copy(fontSize = symbolSize, fontWeight = FontWeight.SemiBold),
                            color = if (cents > 0) p.accent else p.text3,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            "切换币种",
                            tint = if (cents > 0) p.accent.copy(alpha = 0.8f) else p.text3,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (amount.isEmpty()) {
                        Text(
                            "0",
                            style = Type.hero.copy(fontSize = heroSize, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            color = p.text3,
                            maxLines = 1,
                            softWrap = false,
                        )
                    } else {
                        TypingText(
                            amount,
                            Type.hero.copy(fontSize = heroSize, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                            p.text,
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(32.dp, 3.dp).clip(CircleShape).background(underlineColor))
            }

            // Contextual FX conversion + low-friction Installment pill (only appears when relevant)
            val isForeign = currencyCode != CurrencyCatalog.normalize(primaryCurrency)
            val showSubRow = (isForeign && cents > 0L) || offerInstallment
            AnimatedVisibility(visible = showSubRow) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isForeign && cents > 0L) {
                        val converted = fxStore?.convertCents(cents, currencyCode, primaryCurrency)
                            ?: CurrencyCatalog.convertCents(cents, currencyCode, primaryCurrency)
                        Text(
                            "≈ ${CurrencyCatalog.formatOriginal(converted, primaryCurrency)} $primaryCurrency",
                            style = Type.caption.copy(fontFeatureSettings = "tnum"),
                            color = p.text2,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (offerInstallment) {
                        val plan = InstallmentEngine.computePlan(cents, installmentCount, customPerPeriodCents)
                        val label = if (installmentCount > 1) {
                            "${installmentCount}期 · 每期${CurrencyCatalog.formatOriginal(plan.perPeriodAmounts.firstOrNull() ?: 0L, currencyCode)}"
                        } else {
                            "分期"
                        }
                        Row(
                            Modifier
                                .weight(1f, fill = false)
                                .clip(CircleShape)
                                .background(if (installmentCount > 1) p.accent.copy(alpha = 0.16f) else p.surface2.copy(alpha = 0.72f))
                                .clickable {
                                    view.hapticTick(haptics)
                                    editingName = false
                                    focus.clearFocus()
                                    showInstallmentSetup = true
                                }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.CreditCard,
                                null,
                                tint = if (installmentCount > 1) p.accent else p.text2,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                label,
                                style = Type.caption.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                                color = if (installmentCount > 1) p.accent else p.text2,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Categories
            val rowState = rememberLazyListState()
            LaunchedEffect(target.id) {
                val idx = Category.entries.indexOf(initialCategory)
                rowState.scrollToItem(if (idx >= 4) idx - 1 else 0)
            }
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(Category.entries, key = { it.name }) { c ->
                    CategoryChip(c, c == category) { view.hapticTick(haptics); category = c }
                }
            }
            val hint = when {
                category != initialCategory -> "已改为「${category.label}」，下次在这里会自动使用"
                remembered -> "按你上次在这里的选择：${category.label}"
                else -> ""
            }
            AnimatedVisibility(visible = hint.isNotEmpty()) {
                Text(hint, style = Type.caption, color = p.text3, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp))
            }

            Spacer(Modifier.height(10.dp))

            // Unified Single-Row Date + Note Frosted Glass Bar (aligned to 20dp)
            val dayLabel = relativeDay(selectedAt)
            val timeLabel = sheetTimeFmt.get()!!.format(Date(selectedAt))
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.58f))
                    .border(0.7.dp, p.glassBorderStart.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clickable {
                        view.hapticTick(haptics)
                        editingName = false
                        focus.clearFocus()
                        showDatePicker = true
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CalendarToday, null, tint = p.accent, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "$dayLabel $timeLabel",
                        style = Type.caption.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                        color = p.text,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                Box(Modifier.padding(horizontal = 10.dp).width(1.dp).height(18.dp).background(p.text3.copy(alpha = 0.22f)))

                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.EditNote,
                        null,
                        tint = if (note.isNotBlank()) p.accent else p.text3,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.weight(1f)) {
                        if (note.isEmpty()) {
                            Text(
                                "添加备注…",
                                style = Type.caption,
                                color = p.text3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = note,
                            onValueChange = { if (it.length <= 60) note = it },
                            singleLine = true,
                            textStyle = Type.caption.copy(color = p.text),
                            cursorBrush = SolidColor(p.accent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                            modifier = Modifier.fillMaxWidth().onFocusChanged { noteFocused = it.isFocused },
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = !hideKeypad,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    Spacer(Modifier.height(12.dp))
                    Keypad(
                        amountText = amount,
                        currencySymbol = curInfo.symbol,
                        isEditing = editingExpense != null,
                        canSave = cents > 0,
                        saving = saving,
                        onKey = ::press,
                        onDone = ::done,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                    )
                }
            }
            if (hideKeypad) {
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showDatePicker) {
        GlassDateTimePickerDialog(
            initialMillis = selectedAt,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                selectedAt = picked
                showDatePicker = false
            },
        )
    }
    if (showCurrencyPicker) {
        CurrencyPickerDialog(
            selectedCode = currencyCode,
            primaryCode = primaryCurrency,
            onSelect = { next ->
                currencyCode = next
                showCurrencyPicker = false
            },
            onDismiss = { showCurrencyPicker = false },
        )
    }
    if (showInstallmentSetup) {
        InstallmentSetupDialog(
            principalCents = cents.coerceAtLeast(100L),
            currencyCode = currencyCode,
            initialCount = installmentCount,
            initialCustomPerPeriodCents = customPerPeriodCents,
            onConfirm = { cnt, custom ->
                installmentCount = cnt
                customPerPeriodCents = custom
                showInstallmentSetup = false
            },
            onDismiss = { showInstallmentSetup = false },
        )
    }
}

@Composable
private fun CategoryChip(c: Category, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val selectedFg = if (ColorUtils.calculateLuminance(c.color.toArgb()) > 0.36) Color(0xFF1F1612) else Color.White
    val bg by animateColorAsState(if (selected) c.color else p.surface2.copy(alpha = 0.58f), spring(stiffness = 700f), label = "bg")
    val fg by animateColorAsState(if (selected) selectedFg else p.text2, spring(stiffness = 700f), label = "fg")
    val src = remember { MutableInteractionSource() }
    val baseModifier = Modifier.pressScale(src, 0.92f).height(34.dp).clip(CircleShape).background(bg)
    val chipModifier = if (selected) baseModifier else baseModifier.border(0.6.dp, p.glassBorderStart.copy(alpha = 0.45f), CircleShape)
    Row(
        chipModifier.clickable(src, null, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(c.icon, null, tint = if (selected) selectedFg else c.color, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(5.dp))
        Text(c.label, style = Type.caption.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium), color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun Keypad(
    amountText: String,
    currencySymbol: String,
    isEditing: Boolean,
    canSave: Boolean,
    saving: Boolean,
    onKey: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier,
) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "del"))
    val gap = 7.dp
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
            rows.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    r.forEach { k ->
                        Key(k, utility = (k == "." || k == "del"), Modifier.weight(1f).height(43.dp)) { onKey(k) }
                    }
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        DoneKey(amountText, currencySymbol, isEditing, canSave, saving, Modifier.fillMaxWidth().height(44.dp), onDone)
    }
}

@Composable
private fun Key(k: String, utility: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val idleAlpha = if (utility) 0.34f else 0.62f
    val bg by animateColorAsState(if (pressed) p.text3.copy(alpha = 0.28f) else p.surface2.copy(alpha = idleAlpha), tween(if (pressed) 40 else 180), label = "kbg")
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.pressScale(src, 0.94f).clip(shape).background(bg).clickable(src, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (k == "del") Icon(Icons.AutoMirrored.Rounded.Backspace, "删除", tint = p.text, modifier = Modifier.size(21.dp))
        else Text(k, style = Type.key.copy(fontSize = 21.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"), color = p.text)
    }
}

@Composable
private fun DoneKey(amountText: String, currencySymbol: String, isEditing: Boolean, enabled: Boolean, saving: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    val active = enabled || saving
    val bg by animateColorAsState(if (active) p.accent else p.surface2.copy(alpha = 0.65f), spring(stiffness = 500f), label = "dbg")
    Box(
        modifier.pressScale(src, 0.96f).clip(CircleShape).background(bg).clickable(src, null, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(saving, transitionSpec = {
            (scaleIn(spring(dampingRatio = 0.45f, stiffness = 500f), initialScale = 0.3f) + fadeIn(tween(120)))
                .togetherWith(scaleOut(tween(120), targetScale = 0.6f) + fadeOut(tween(100)))
        }, label = "done") { s ->
            if (s) {
                Icon(Icons.Rounded.Check, "已完成", tint = p.onAccent, modifier = Modifier.size(24.dp))
            } else if (enabled) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Check, null, tint = p.onAccent, modifier = Modifier.size(18.dp))
                    Text(
                        "${if (isEditing) "保存修改" else "保存"} · $currencySymbol$amountText",
                        style = Type.bodyStrong.copy(fontFeatureSettings = "tnum"),
                        color = p.onAccent,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text("输入金额后保存", style = Type.body.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium), color = p.text3, maxLines = 1, softWrap = false)
            }
        }
    }
}
