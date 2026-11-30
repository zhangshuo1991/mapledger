package com.mapledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mapledger.app.data.Category
import com.mapledger.app.data.OnlineChannels
import com.mapledger.app.data.OnlineChannels.toPlace
import com.mapledger.app.place.Place
import com.mapledger.app.ui.theme.LocalHapticsEnabled
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnlineChannelPickerDialog(
    customChannels: List<Place>,
    visits: (String) -> Int,
    onDismiss: () -> Unit,
    onSelect: (Place) -> Unit,
) {
    val p = LocalPalette.current
    val haptics = LocalHapticsEnabled.current
    val view = LocalView.current
    var customInput by remember { mutableStateOf("") }

    fun submitCustom() {
        val trimmed = customInput.trim()
        if (trimmed.isEmpty()) return
        view.hapticTick(haptics)
        onSelect(OnlineChannels.customPlace(trimmed))
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .imePadding()
                .padding(horizontal = 20.dp)
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 22.dp)
                .padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(p.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.ShoppingBag, null, tint = p.accent, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("线上记一笔", style = Type.headline, color = p.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("不占地图坐标，完整计入账本与报告", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(p.surface2.copy(alpha = 0.8f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "关闭", tint = p.text2, modifier = Modifier.size(16.dp))
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface2.copy(alpha = 0.72f))
                    .border(0.75.dp, p.hairline, RoundedCornerShape(14.dp))
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (customInput.isEmpty()) {
                        Text("输入其他平台，如 闲鱼、Steam…", style = Type.caption, color = p.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    BasicTextField(
                        value = customInput,
                        onValueChange = { if (it.length <= 24) customInput = it },
                        singleLine = true,
                        textStyle = Type.body.copy(color = p.text),
                        cursorBrush = SolidColor(p.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitCustom() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val canSubmit = customInput.trim().isNotEmpty()
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .clip(CircleShape)
                        .background(if (canSubmit) p.accent else p.surface2)
                        .clickable(enabled = canSubmit) { submitCustom() }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "去记账",
                        style = Type.caption,
                        color = if (canSubmit) p.onAccent else p.text3,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OnlineChannels.presets.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { preset ->
                            val place = remember(preset.id) { preset.toPlace() }
                            val count = visits(preset.id)
                            ChannelTile(
                                name = preset.name,
                                category = preset.defaultCategory,
                                count = count,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    view.hapticTick(haptics)
                                    onSelect(place)
                                },
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }

                if (customChannels.isNotEmpty()) {
                    Text("常用自定义", style = Type.caption, color = p.text3)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        customChannels.forEach { place ->
                            val src = remember { MutableInteractionSource() }
                            Row(
                                modifier = Modifier
                                    .pressScale(src, 0.95f)
                                    .clip(CircleShape)
                                    .background(p.surface2.copy(alpha = 0.72f))
                                    .border(0.75.dp, p.hairline, CircleShape)
                                    .clickable(src, null) {
                                        view.hapticTick(haptics)
                                        onSelect(place)
                                    }
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CategoryBadge(place.category, 20.dp, 11.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(place.name, style = Type.caption, color = p.text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelTile(
    name: String,
    category: Category,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val src = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressScale(src, 0.96f)
            .clip(RoundedCornerShape(16.dp))
            .background(p.surface2.copy(alpha = 0.65f))
            .border(0.75.dp, p.hairline, RoundedCornerShape(16.dp))
            .clickable(src, null, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(category, 32.dp, 16.dp)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = Type.bodyStrong, color = p.text, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            Text(
                if (count > 0) "已记 $count 笔" else category.label,
                style = Type.caption.copy(fontFeatureSettings = "tnum"),
                color = if (count > 0) p.accent else p.text3,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
