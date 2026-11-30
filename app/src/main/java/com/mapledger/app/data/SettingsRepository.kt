package com.mapledger.app.data

import android.content.Context
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

enum class AccentPreset(val label: String, val lightColor: Long, val darkColor: Long) {
    TERRACOTTA("赤陶暖橙", 0xFFC86442, 0xFFDF7D5B),
    MINT("松烟青绿", 0xFF3F7D63, 0xFF5CA184),
    BLUE("钢笔靛蓝", 0xFF4B678E, 0xFF7290BA),
    AMBER("焦糖琥珀", 0xFFB87D2F, 0xFFD69C4E),
    ROSE("干枯玫瑰", 0xFFB85D6F, 0xFFD47B8D),
}

enum class MapStyleMode(val label: String) {
    STANDARD("标准"),
    SATELLITE("卫星"),
}

enum class WalkerAvatar(val label: String, val emoji: String) {
    SHIBA("柴犬", "🐶"),
    CAT("小猫", "🐱"),
    TRAVELER("旅人", "🚶");

    fun next(): WalkerAvatar = entries[(ordinal + 1) % entries.size]
}

@Immutable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentPreset = AccentPreset.TERRACOTTA,
    val glassBlurEnabled: Boolean = true,
    val searchRadiusM: Int = 800,
    val mapStyle: MapStyleMode = MapStyleMode.STANDARD,
    val pureMapMode: Boolean = false,
    val walkerAvatar: WalkerAvatar = WalkerAvatar.SHIBA,
    val monthlyBudgetCents: Long = 0L,
    val billingStartDay: Int = 1,
    val hapticsEnabled: Boolean = true,
    val primaryCurrency: String = "CNY",
    val secondaryCurrency: String = "",
    /** Cinematic motion effects (replay camera, receipt, pin drop, liquid morph, tilt glass). */
    val effectsEnabled: Boolean = true,
    /** Easter egg: rain / fog / snow ambience from the real local weather (Open-Meteo). */
    val weatherAmbience: Boolean = true,
)

/** SharedPreferences-backed repository exposing reactive [AppSettings]. */
class SettingsRepository private constructor(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        _settings.update { cur ->
            val next = transform(cur).sanitized()
            save(next)
            next
        }
    }

    private fun AppSettings.sanitized(): AppSettings = copy(
        searchRadiusM = searchRadiusM.takeIf { it in listOf(500, 800, 1500) } ?: 800,
        monthlyBudgetCents = monthlyBudgetCents.coerceAtLeast(0L),
        billingStartDay = billingStartDay.coerceIn(1, 28),
        primaryCurrency = CurrencyCatalog.normalize(primaryCurrency),
        secondaryCurrency = secondaryCurrency.trim().uppercase().takeIf { it.isNotEmpty() && it != CurrencyCatalog.normalize(primaryCurrency) } ?: "",
    )

    private fun load(): AppSettings {
        val rawAccent = prefs.getString(K_ACCENT, AccentPreset.TERRACOTTA.name)
        val accent = runCatching { AccentPreset.valueOf(rawAccent ?: "") }.getOrDefault(AccentPreset.TERRACOTTA)
        val primary = CurrencyCatalog.normalize(prefs.getString(K_PRIMARY_CURRENCY, "CNY") ?: "CNY")
        val rawSecondary = prefs.getString(K_SECONDARY_CURRENCY, "") ?: ""
        val secondary = rawSecondary.trim().uppercase().takeIf { it.isNotEmpty() && it != primary } ?: ""
        return AppSettings(
            themeMode = runCatching { ThemeMode.valueOf(prefs.getString(K_THEME, ThemeMode.SYSTEM.name)!!) }.getOrDefault(ThemeMode.SYSTEM),
            accent = accent,
            glassBlurEnabled = prefs.getBoolean(K_BLUR, true),
            searchRadiusM = prefs.getInt(K_RADIUS, 800).takeIf { it in listOf(500, 800, 1500) } ?: 800,
            mapStyle = runCatching { MapStyleMode.valueOf(prefs.getString(K_MAP_STYLE, MapStyleMode.STANDARD.name)!!) }.getOrDefault(MapStyleMode.STANDARD),
            pureMapMode = prefs.getBoolean(K_PURE_MODE, false),
            walkerAvatar = runCatching { WalkerAvatar.valueOf(prefs.getString(K_WALKER, WalkerAvatar.SHIBA.name)!!) }.getOrDefault(WalkerAvatar.SHIBA),
            monthlyBudgetCents = prefs.getLong(K_BUDGET, 0L).coerceAtLeast(0L),
            billingStartDay = prefs.getInt(K_BILLING_DAY, 1).coerceIn(1, 28),
            hapticsEnabled = prefs.getBoolean(K_HAPTICS, true),
            primaryCurrency = primary,
            secondaryCurrency = secondary,
            effectsEnabled = prefs.getBoolean(K_EFFECTS, true),
            weatherAmbience = prefs.getBoolean(K_WEATHER, true),
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(K_THEME, s.themeMode.name)
            .putString(K_ACCENT, s.accent.name)
            .putBoolean(K_BLUR, s.glassBlurEnabled)
            .putInt(K_RADIUS, s.searchRadiusM)
            .putString(K_MAP_STYLE, s.mapStyle.name)
            .putBoolean(K_PURE_MODE, s.pureMapMode)
            .putString(K_WALKER, s.walkerAvatar.name)
            .putLong(K_BUDGET, s.monthlyBudgetCents)
            .putInt(K_BILLING_DAY, s.billingStartDay)
            .putBoolean(K_HAPTICS, s.hapticsEnabled)
            .putString(K_PRIMARY_CURRENCY, s.primaryCurrency)
            .putString(K_SECONDARY_CURRENCY, s.secondaryCurrency)
            .putBoolean(K_EFFECTS, s.effectsEnabled)
            .putBoolean(K_WEATHER, s.weatherAmbience)
            .apply()
    }

    companion object {
        @Volatile private var instance: SettingsRepository? = null
        fun get(context: Context): SettingsRepository = instance ?: synchronized(this) {
            instance ?: SettingsRepository(context).also { instance = it }
        }

        private const val PREFS_NAME = "mapledger_settings"
        private const val K_THEME = "theme_mode"
        private const val K_ACCENT = "accent"
        private const val K_BLUR = "glass_blur"
        private const val K_RADIUS = "search_radius"
        private const val K_MAP_STYLE = "map_style"
        private const val K_PURE_MODE = "pure_map_mode"
        private const val K_WALKER = "walker_avatar"
        private const val K_BUDGET = "monthly_budget_cents"
        private const val K_BILLING_DAY = "billing_start_day"
        private const val K_HAPTICS = "haptics"
        private const val K_PRIMARY_CURRENCY = "primary_currency"
        private const val K_SECONDARY_CURRENCY = "secondary_currency"
        private const val K_EFFECTS = "motion_effects"
        private const val K_WEATHER = "weather_ambience"
    }
}
