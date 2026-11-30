package com.mapledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapledger.app.data.CurrencyCatalog
import com.mapledger.app.data.TransitHubs
import com.mapledger.app.data.TransitMode
import com.mapledger.app.place.Place
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val ticketTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

@Composable
fun TransitTicketDialog(
    primaryCurrency: String = "CNY",
    onSearchHubs: suspend (String, TransitMode) -> List<Place>,
    onDismiss: () -> Unit,
    onSave: (TransitMode, Place, Place, String, Long, Long, String) -> Unit,
) {
    val p = LocalPalette.current
    val view = LocalView.current
    val haptics = LocalHapticsEnabled.current
    val primSym = CurrencyCatalog.symbolFor(primaryCurrency)

    var mode by remember { mutableStateOf(TransitMode.FLIGHT) }
    var origin by remember { mutableStateOf<Place?>(TransitHubs.suggest(TransitMode.FLIGHT, "").firstOrNull()) }
    var dest by remember { mutableStateOf<Place?>(null) }
    var tripCode by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var selectedAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var note by remember { mutableStateOf("") }
    var pickingFor by remember { mutableStateOf<String?>(null) } // "origin" or "dest"
    var showDatePicker by remember { mutableStateOf(false) }
    var errText by remember { mutableStateOf<String?>(null) }

    val modeColor = Color(mode.colorLong)
    val cents = amountText.trim().toBigDecimalOrNull()?.movePointRight(2)?.toLong() ?: 0L

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(p.scrim).imePadding().clickable(onClick = onDismiss)) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(18.dp)
                    .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 24.dp)
                    .clickable(enabled = false) {}
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("记录出行票据", style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Mode pills
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransitMode.entries.forEach { m ->
                        val active = mode == m
                        val mCol = Color(m.colorLong)
                        Row(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(if (active) mCol else p.surface2)
                                .clickable {
                                    view.hapticTick(haptics)
                                    mode = m
                                    if (origin == null || origin?.id?.startsWith("hub:") == true) {
                                        origin = TransitHubs.suggest(m, "").firstOrNull()
                                    }
                                },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                when (m) {
                                    TransitMode.FLIGHT -> Icons.Rounded.Flight
                                    TransitMode.TRAIN -> Icons.Rounded.Train
                                    TransitMode.BUS -> Icons.Rounded.DirectionsBus
                                },
                                null,
                                tint = if (active) Color.White else p.text2,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(m.shortLabel, style = Type.caption.copy(color = if (active) Color.White else p.text), maxLines = 1, softWrap = false)
                        }
                    }
                }

                // Origin <-> Dest
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RouteStopBox(
                        label = "出发地",
                        value = origin?.name ?: "选择起点",
                        accent = modeColor,
                        modifier = Modifier.weight(1f),
                    ) { pickingFor = "origin" }

                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(modeColor.copy(alpha = 0.14f))
                            .clickable {
                                view.hapticTick(haptics)
                                val tmp = origin
                                origin = dest
                                dest = tmp
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, "对调", tint = modeColor, modifier = Modifier.size(18.dp))
                    }

                    RouteStopBox(
                        label = "目的地",
                        value = dest?.name ?: "点击选择终点",
                        accent = modeColor,
                        modifier = Modifier.weight(1f),
                    ) { pickingFor = "dest" }
                }

                val o = origin
                val d = dest
                if (o != null && d != null) {
                    val km = (o.point.distanceTo(d.point) / 1000.0).roundToInt()
                    Text("直线航程约 $km km", style = Type.caption.copy(fontFeatureSettings = "tnum"), color = p.text2, maxLines = 1, softWrap = false)
                }

                // Trip code + Amount
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(p.surface2).padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (tripCode.isEmpty()) {
                            Text(
                                when (mode) {
                                    TransitMode.FLIGHT -> "航班号(可选)"
                                    TransitMode.TRAIN -> "车次(可选)"
                                    TransitMode.BUS -> "班次(可选)"
                                },
                                style = Type.caption,
                                color = p.text3,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        BasicTextField(
                            value = tripCode,
                            onValueChange = { tripCode = it },
                            textStyle = Type.bodyStrong.copy(color = p.text),
                            singleLine = true,
                            cursorBrush = SolidColor(modeColor),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Box(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(p.surface2).padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        if (amountText.isEmpty()) Text("票价 $primSym", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicTextField(
                            value = amountText,
                            onValueChange = { amountText = it },
                            textStyle = Type.bodyStrong.copy(color = p.text, fontFeatureSettings = "tnum"),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            cursorBrush = SolidColor(modeColor),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(p.surface2)
                        .clickable { showDatePicker = true }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.CalendarToday, null, tint = modeColor, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "出发时间：${ticketTimeFmt.get()!!.format(Date(selectedAt))}",
                        style = Type.caption.copy(fontFeatureSettings = "tnum"),
                        color = p.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface2).padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    if (note.isEmpty()) Text("备注（舱位/座位/报销）", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        value = note,
                        onValueChange = { note = it },
                        textStyle = Type.body.copy(color = p.text),
                        singleLine = true,
                        cursorBrush = SolidColor(modeColor),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                errText?.let { Text(it, style = Type.caption, color = p.danger) }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clip(CircleShape)
                        .background(modeColor)
                        .clickable {
                            val ori = origin
                            val dst = dest
                            when {
                                ori == null || dst == null -> {
                                    errText = "请选择出发地与目的地"
                                    view.hapticReject(haptics)
                                }
                                ori.id == dst.id -> {
                                    errText = "出发地与目的地不能相同"
                                    view.hapticReject(haptics)
                                }
                                cents <= 0L -> {
                                    errText = "请输入大于 0 的票价"
                                    view.hapticReject(haptics)
                                }
                                else -> {
                                    view.hapticConfirm(haptics)
                                    onSave(mode, ori, dst, tripCode.trim(), cents, selectedAt, note.trim())
                                }
                            }
                        }
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "保存${mode.shortLabel}票据并生成航线",
                        style = Type.bodyStrong.copy(color = Color.White),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (pickingFor != null) {
        HubPickerDialog(
            title = if (pickingFor == "origin") "选择出发站点" else "选择到达站点",
            mode = mode,
            accent = modeColor,
            onSearch = onSearchHubs,
            onDismiss = { pickingFor = null },
            onSelect = { picked ->
                if (pickingFor == "origin") origin = picked else dest = picked
                pickingFor = null
            },
        )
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
}

@Composable
private fun RouteStopBox(label: String, value: String, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(p.surface2)
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Text(label, style = Type.caption, color = accent, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(3.dp))
        Text(value, style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HubPickerDialog(
    title: String,
    mode: TransitMode,
    accent: Color,
    onSearch: suspend (String, TransitMode) -> List<Place>,
    onDismiss: () -> Unit,
    onSelect: (Place) -> Unit,
) {
    val p = LocalPalette.current
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(TransitHubs.suggest(mode, "")) }

    LaunchedEffect(query, mode) {
        val base = TransitHubs.suggest(mode, query)
        results = base
        val q = query.trim()
        if (q.length >= 2) {
            delay(300)
            val remote = onSearch(q, mode)
            if (remote.isNotEmpty()) {
                val seen = base.map { it.id }.toMutableSet()
                results = base + remote.filter { seen.add(it.id) }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(p.scrim.copy(alpha = 0.25f)).imePadding().clickable(onClick = onDismiss)) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .fillMaxHeight(0.75f)
                    .padding(18.dp)
                    .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 20.dp)
                    .clickable(enabled = false) {}
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier.size(32.dp).clip(CircleShape).background(p.surface2),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp)) }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().clip(CircleShape).background(p.surface2).padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    if (query.isEmpty()) Text("搜城市 / 机场 / 高铁站 / 汽车站", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        textStyle = Type.body.copy(color = p.text),
                        singleLine = true,
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(results, key = { it.id }) { hub ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onSelect(hub) }
                                .padding(horizontal = 10.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.FlightTakeoff, null, tint = accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(hub.name, style = Type.bodyStrong, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (hub.address.isNotBlank()) {
                                    Text(hub.address, style = Type.caption, color = p.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
