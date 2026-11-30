package com.mapledger.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mapledger.app.ui.components.AmbientGlassBackground
import com.mapledger.app.ui.components.glassSurface
import com.mapledger.app.ui.components.pressScale
import com.mapledger.app.ui.theme.LocalPalette
import com.mapledger.app.ui.theme.Type

@Composable
fun PrivacyScreen(onAgree: () -> Unit, onDecline: () -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 220f)) }

    AmbientGlassBackground {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp)
                .graphicsLayer { alpha = enter.value; translationY = (1 - enter.value) * 40.dp.toPx() },
        ) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(48.dp))
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(p.accent),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Place, null, tint = p.onAccent, modifier = Modifier.size(34.dp)) }
                Spacer(Modifier.height(24.dp))
                Text("欢迎使用地图记账", style = Type.title.copy(fontSize = Type.title.fontSize * 1.2f), color = p.text)
                Spacer(Modifier.height(8.dp))
                Text("在地图上点一下，记下你的城市生活足迹。", style = Type.body, color = p.text2)
                Spacer(Modifier.height(24.dp))

                Column(
                    Modifier.fillMaxWidth()
                        .glassSurface(RoundedCornerShape(24.dp), strong = true, elevation = 12.dp)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Point(Icons.Rounded.MyLocation, "位置信息", "用于定位你所在的位置并查找附近店铺。仅在使用应用时获取。")
                    Point(Icons.Rounded.PhoneAndroid, "本地存储", "每一笔账与手账备注默认只保存在这台手机上。")
                    Point(Icons.Rounded.CurrencyExchange, "汇率联网", "为换算外币，应用会从 open.er-api.com 获取公开汇率（约每 12 小时一次，可在设置中手动刷新）。请求不包含你的账单、位置或任何个人信息。")
                    Point(Icons.Rounded.Cloud, "天气彩蛋", "开启「天气氛围」后，应用会把约 10 公里精度的大致位置发送给 open-meteo.com 获取当前天气（约 30 分钟一次，无需账号），用于在地图上显示雨、雾、雪效果。请求不包含账单内容，可在设置中随时关闭。")
                    Point(Icons.Rounded.Map, "高德地图 SDK", "地图、定位和地点搜索由高德开放平台提供，SDK 会按其隐私政策收集必要的设备与位置信息。")
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    "阅读《高德地图开放平台隐私权政策》",
                    style = Type.caption, color = p.accent,
                    modifier = Modifier.clickable {
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://lbs.amap.com/pages/privacy/"))) }
                    }.padding(vertical = 8.dp),
                )
            }
            val src = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxWidth().height(48.dp).pressScale(src, 0.97f).clip(RoundedCornerShape(14.dp))
                    .background(p.accent).clickable(src, null, onClick = onAgree),
                contentAlignment = Alignment.Center,
            ) { Text("同意并继续", style = Type.headline, color = p.onAccent, maxLines = 1, softWrap = false) }
            Text(
                "不同意", style = Type.body, color = p.text2, textAlign = TextAlign.Center, maxLines = 1, softWrap = false,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onDecline).padding(vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun Point(icon: ImageVector, title: String, body: String) {
    val p = LocalPalette.current
    Row {
        Box(Modifier.size(36.dp).clip(CircleShape).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = p.accent, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = Type.bodyStrong, color = p.text)
            Spacer(Modifier.height(3.dp))
            Text(body, style = Type.caption.copy(lineHeight = Type.caption.fontSize * 1.45f), color = p.text2)
        }
    }
}
