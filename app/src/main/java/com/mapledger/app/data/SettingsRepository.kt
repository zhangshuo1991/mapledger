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
    BLUE("深海蓝", 0xFF1F6FEB, 0xFF4C8DFF),
    IRIS("极光紫", 0xFF6E56CF, 0xFF9E8CFC),
    MINT("薄荷青", 0xFF0D9488, 0xFF2DD4BF),
    AMBER("暖日橙", 0xFFD97706, 0xFFF59E0B),
    ROSE("玫瑰粉", 0xFFE11D48, 0xFFFB7185),
}

enum class MapStyleMode(val label: String) {
    STANDARD("标准"),
    SATELLITE("卫星"),
}

enum class A2uiMode(val label: String) {
    LOCAL_DEMO("本地演示流"),
    REMOTE_AGENT("独立 Agent 后端"),
}

@Immutable
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val accent: AccentPreset = AccentPreset.BLUE,
    val glassBlurEnabled: Boolean = true,
    val searchRadiusM: Int = 800,
    val mapStyle: MapStyleMode = MapStyleMode.STANDARD,
    val monthlyBudgetCents: Long = 0L,
    val billingStartDay: Int = 1,
    val hapticsEnabled: Boolean = true,
    val a2uiMode: A2uiMode = A2uiMode.REMOTE_AGENT,
    val agentEndpointUrl: String = DEFAULT_CLOUDBASE_AGENT_URL,
    val agentAuthToken: String = "",
    val agentShareNotes: Boolean = true,
) {
    companion object {
        const val DEFAULT_CLOUDBASE_AGENT_URL =
            "https://liquid-beetle-d7g8y2gwfa2ed3e94-1251781880.ap-shanghai.app.tcloudbase.com/mapledger-a2ui"
    }
}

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
        agentEndpointUrl = agentEndpointUrl.trim(),
        agentAuthToken = agentAuthToken.trim(),
    )

    private fun load(): AppSettings = AppSettings(
        themeMode = runCatching { ThemeMode.valueOf(prefs.getString(K_THEME, ThemeMode.SYSTEM.name)!!) }.getOrDefault(ThemeMode.SYSTEM),
        accent = runCatching { AccentPreset.valueOf(prefs.getString(K_ACCENT, AccentPreset.BLUE.name)!!) }.getOrDefault(AccentPreset.BLUE),
        glassBlurEnabled = prefs.getBoolean(K_BLUR, true),
        searchRadiusM = prefs.getInt(K_RADIUS, 800).takeIf { it in listOf(500, 800, 1500) } ?: 800,
        mapStyle = runCatching { MapStyleMode.valueOf(prefs.getString(K_MAP_STYLE, MapStyleMode.STANDARD.name)!!) }.getOrDefault(MapStyleMode.STANDARD),
        monthlyBudgetCents = prefs.getLong(K_BUDGET, 0L).coerceAtLeast(0L),
        billingStartDay = prefs.getInt(K_BILLING_DAY, 1).coerceIn(1, 28),
        hapticsEnabled = prefs.getBoolean(K_HAPTICS, true),
        a2uiMode = runCatching { A2uiMode.valueOf(prefs.getString(K_A2UI_MODE, A2uiMode.REMOTE_AGENT.name)!!) }.getOrDefault(A2uiMode.REMOTE_AGENT),
        agentEndpointUrl = prefs.getString(K_AGENT_URL, null) ?: AppSettings.DEFAULT_CLOUDBASE_AGENT_URL,
        agentAuthToken = prefs.getString(K_AGENT_TOKEN, "").orEmpty(),
        agentShareNotes = prefs.getBoolean(K_SHARE_NOTES, true),
    )

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString(K_THEME, s.themeMode.name)
            .putString(K_ACCENT, s.accent.name)
            .putBoolean(K_BLUR, s.glassBlurEnabled)
            .putInt(K_RADIUS, s.searchRadiusM)
            .putString(K_MAP_STYLE, s.mapStyle.name)
            .putLong(K_BUDGET, s.monthlyBudgetCents)
            .putInt(K_BILLING_DAY, s.billingStartDay)
            .putBoolean(K_HAPTICS, s.hapticsEnabled)
            .putString(K_A2UI_MODE, s.a2uiMode.name)
            .putString(K_AGENT_URL, s.agentEndpointUrl)
            .putString(K_AGENT_TOKEN, s.agentAuthToken)
            .putBoolean(K_SHARE_NOTES, s.agentShareNotes)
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
        private const val K_BUDGET = "monthly_budget_cents"
        private const val K_BILLING_DAY = "billing_start_day"
        private const val K_HAPTICS = "haptics"
        private const val K_A2UI_MODE = "a2ui_mode"
        private const val K_AGENT_URL = "agent_url"
        private const val K_AGENT_TOKEN = "agent_token"
        const val K_SHARE_NOTES = "agent_share_notes"
    }
}
