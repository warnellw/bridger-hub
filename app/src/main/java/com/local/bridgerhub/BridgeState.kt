package com.local.bridgerhub

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

data class PendingHandoff(
    val number: String,
    val createdAtElapsedMs: Long,
    val expiresAtElapsedMs: Long,
    val launchDispatched: Boolean = false,
)

data class LastCallInfo(
    val number: String,
    val shortCode: String?,
    val source: String,
    val timestampMs: Long,
)

data class VoicemailInfo(
    val count: Int,
    val preview: String,
    val timestampMs: Long,
)

data class MissedCallInfo(
    val count: Int,
    val preview: String,
    val timestampMs: Long,
)

data class AlertItem(
    val key: String,
    val title: String,
    val body: String,
    val phoneNumber: String?,
    val timestampMs: Long,
)

enum class HubAccentColor(
    val key: String,
    val label: String,
    val strokeColor: Int,
    val fillColor: Int,
    val countColor: Int,
    val labelColor: Int,
) {
    AMBER("amber", "Amber", 0xFFF59E0B.toInt(), 0xFF3D2004.toInt(), 0xFFFCD34D.toInt(), 0xFFFDE68A.toInt()),
    CORAL("coral", "Coral", 0xFFFC5C4F.toInt(), 0xFF3C0E18.toInt(), 0xFFFDB689.toInt(), 0xFFFFDCC4.toInt()),
    CYAN("cyan", "Cyan", 0xFF06B6D4.toInt(), 0xFF06303B.toInt(), 0xFF67E8F9.toInt(), 0xFFA5F3FC.toInt()),
    EMERALD("emerald", "Green", 0xFF10B981.toInt(), 0xFF053324.toInt(), 0xFF6EE7B7.toInt(), 0xFFA7F3D0.toInt()),
    VIOLET("violet", "Violet", 0xFFA855F7.toInt(), 0xFF2B1045.toInt(), 0xFFD8B4FE.toInt(), 0xFFE9D5FF.toInt()),
    WHITE("white", "White", 0xFFF8FAFC.toInt(), 0xFF1F2937.toInt(), 0xFFFFFFFF.toInt(), 0xFFE2E8F0.toInt());

    companion object {
        fun fromKey(key: String?): HubAccentColor {
            if (key == "crimson") return CORAL
            return entries.firstOrNull { it.key == key } ?: AMBER
        }
    }
}

enum class VoicemailFlashPattern(val key: String, val label: String) {
    BLINK("blink", "Blink"),
    DOUBLE("double", "Double"),
    SLOW_PULSE("slow_pulse", "Slow Pulse"),
    FAST_PULSE("fast_pulse", "Fast Pulse");

    companion object {
        fun fromKey(key: String?): VoicemailFlashPattern {
            return entries.firstOrNull { it.key == key } ?: SLOW_PULSE
        }
    }
}

enum class HubNightScheduleMode(val key: String, val label: String) {
    SUNSET_SUNRISE("sun", "Sunset–Sunrise"),
    CUSTOM("custom", "Custom");

    companion object {
        fun fromKey(key: String?): HubNightScheduleMode {
            return entries.firstOrNull { it.key == key } ?: SUNSET_SUNRISE
        }
    }
}

object BridgeState {
    const val TAG = "BridgerHub"
    const val GOOGLE_VOICE_PACKAGE = "com.google.android.apps.googlevoice"
    const val DEFAULT_HANDOFF_DELAY_MS = 400L
    const val DEFAULT_TEST_NUMBER = "5550100"
    const val PENDING_TTL_MS = 10_000L

    private const val PREFS_NAME = "bridger_hub_prefs"
    private const val KEY_HANDOFF_DELAY_MS = "handoff_delay_ms"
    private const val KEY_TEST_NUMBER = "test_number"
    private const val KEY_LAST_CALL_NUMBER = "last_call_number"
    private const val KEY_LAST_CALL_SHORT_CODE = "last_call_short_code"
    private const val KEY_LAST_CALL_SOURCE = "last_call_source"
    private const val KEY_LAST_CALL_TS = "last_call_ts"
    private const val KEY_LAST_BT_DEVICE = "last_bt_device"
    private const val KEY_VM_COUNT = "vm_count"
    private const val KEY_VM_PREVIEW = "vm_preview"
    private const val KEY_VM_TS = "vm_ts"
    private const val KEY_VM_FLASH_ENABLED = "vm_flash_enabled"
    private const val KEY_VM_FLASH_BRIGHTNESS = "vm_flash_brightness"
    private const val KEY_VM_FLASH_INTERVAL_MS = "vm_flash_interval_ms"
    private const val KEY_VM_FLASH_PATTERN = "vm_flash_pattern"
    private const val KEY_MISSED_COUNT = "missed_count"
    private const val KEY_MISSED_PREVIEW = "missed_preview"
    private const val KEY_MISSED_TS = "missed_ts"
    private const val KEY_WEATHER_QUERY = "weather_query"
    private const val KEY_WEATHER_LAT = "weather_lat"
    private const val KEY_WEATHER_LON = "weather_lon"
    private const val KEY_WEATHER_NAME = "weather_name"
    private const val KEY_WEATHER_TEMP_F = "weather_temp_f"
    private const val KEY_WEATHER_COND = "weather_cond"
    private const val KEY_WEATHER_WMO = "weather_wmo"
    private const val KEY_WEATHER_UPDATED_MS = "weather_updated_ms"
    private const val KEY_WEATHER_SUNRISE_MIN = "weather_sunrise_min"
    private const val KEY_WEATHER_SUNSET_MIN = "weather_sunset_min"
    private const val KEY_WEATHER_FEELS_F = "weather_feels_f"
    private const val KEY_WEATHER_HIGH_F = "weather_high_f"
    private const val KEY_WEATHER_LOW_F = "weather_low_f"
    private const val KEY_WEATHER_PRECIP_PCT = "weather_precip_pct"
    private const val KEY_WEATHER_HOURLY_JSON = "weather_hourly_json"
    private const val KEY_WEATHER_DAILY_JSON = "weather_daily_json"
    private const val KEY_HEALTH_ALERTS_ENABLED = "health_alerts_enabled"
    private const val KEY_HUB_BRIGHTNESS_PCT = "hub_brightness_pct"
    private const val KEY_HUB_AUTO_BRIGHTNESS = "hub_auto_brightness"
    private const val KEY_HUB_USE_24H = "hub_use_24h"
    private const val KEY_HUB_USE_CELSIUS = "hub_use_celsius"
    private const val KEY_HUB_NIGHT_ENABLED = "hub_night_enabled"
    private const val KEY_HUB_NIGHT_MODE = "hub_night_mode"
    private const val KEY_HUB_NIGHT_START_MIN = "hub_night_start_min"
    private const val KEY_HUB_NIGHT_END_MIN = "hub_night_end_min"
    private const val KEY_HUB_NIGHT_BRIGHTNESS_PCT = "hub_night_brightness_pct"
    private const val KEY_HUB_NIGHT_PAUSE_ALERTS = "hub_night_pause_alerts"
    private const val KEY_HUB_NIGHT_BLACKOUT = "hub_night_blackout"
    private const val KEY_HUB_SCREEN_PULSE = "hub_screen_pulse"
    private const val KEY_HUB_ACCENT_COLOR = "hub_accent_color"
    private const val KEY_HUB_PULSE_DURATION_MS = "hub_pulse_duration_ms"
    private const val KEY_VM_ITEMS_JSON = "vm_items_json"
    private const val KEY_MISSED_ITEMS_JSON = "missed_items_json"

    const val DEFAULT_VM_FLASH_BRIGHTNESS = 10
    const val DEFAULT_VM_FLASH_INTERVAL_MS = 5_000L
    const val DEFAULT_HUB_BRIGHTNESS_PCT = 35
    const val DEFAULT_HUB_NIGHT_BRIGHTNESS_PCT = 5
    const val DEFAULT_HUB_NIGHT_START_MIN = 22 * 60 // 10:00 PM
    const val DEFAULT_HUB_NIGHT_END_MIN = 7 * 60 // 7:00 AM
    const val DEFAULT_HUB_PULSE_DURATION_MS = 1_350L

    private const val LOG_FILE_NAME = "bridger_hub.log"
    private const val MAX_LOG_ENTRIES = 500
    private const val MAX_LOG_FILE_BYTES = 64 * 1024L

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val logBuffer = ArrayDeque<String>(MAX_LOG_ENTRIES)
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private var initialized = false
    private var logFile: File? = null
    private var pendingHandoff: PendingHandoff? = null

    @Volatile
    private var logListener: (() -> Unit)? = null

    private val stateListeners = CopyOnWriteArraySet<() -> Unit>()

    fun init(context: Context) {
        val appContext = context.applicationContext
        val fileToLoad: File? = synchronized(lock) {
            if (initialized) return
            initialized = true
            val file = File(appContext.filesDir, LOG_FILE_NAME)
            logFile = file
            file
        }
        if (fileToLoad != null && fileToLoad.exists()) {
            try {
                val lines = fileToLoad.readLines()
                val tail = if (lines.size > MAX_LOG_ENTRIES) lines.takeLast(MAX_LOG_ENTRIES) else lines
                synchronized(lock) {
                    val existing = logBuffer.toList()
                    logBuffer.clear()
                    for (line in tail) {
                        if (logBuffer.size >= MAX_LOG_ENTRIES) logBuffer.removeFirst()
                        logBuffer.addLast(line)
                    }
                    for (line in existing) {
                        if (logBuffer.size >= MAX_LOG_ENTRIES) logBuffer.removeFirst()
                        logBuffer.addLast(line)
                    }
                }
                notifyLogListener()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to load persisted log file", t)
            }
        }
    }

    fun getHandoffDelayMs(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_HANDOFF_DELAY_MS, DEFAULT_HANDOFF_DELAY_MS).coerceIn(0L, 10_000L)
    }

    fun setHandoffDelayMs(context: Context, delayMs: Long) {
        init(context)
        val clamped = delayMs.coerceIn(0L, 10_000L)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_HANDOFF_DELAY_MS, clamped)
            .apply()
        log("Saved handoff delay: ${clamped}ms")
    }

    fun getTestNumber(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_TEST_NUMBER, DEFAULT_TEST_NUMBER).orEmpty().ifBlank { DEFAULT_TEST_NUMBER }
    }

    fun setTestNumber(context: Context, number: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TEST_NUMBER, number.trim())
            .apply()
    }

    fun recordLastCall(context: Context, number: String, shortCode: String?, source: String) {
        val now = System.currentTimeMillis()
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_CALL_NUMBER, number)
            .putString(KEY_LAST_CALL_SHORT_CODE, shortCode)
            .putString(KEY_LAST_CALL_SOURCE, source)
            .putLong(KEY_LAST_CALL_TS, now)
            .apply()
    }

    fun getLastCall(context: Context): LastCallInfo? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val number = prefs.getString(KEY_LAST_CALL_NUMBER, null)?.takeIf { it.isNotBlank() } ?: return null
        val ts = prefs.getLong(KEY_LAST_CALL_TS, 0L)
        if (ts <= 0L) return null
        return LastCallInfo(
            number = number,
            shortCode = prefs.getString(KEY_LAST_CALL_SHORT_CODE, null)?.takeIf { it.isNotBlank() },
            source = prefs.getString(KEY_LAST_CALL_SOURCE, "Bridge").orEmpty(),
            timestampMs = ts,
        )
    }

    fun setLastBtDeviceName(context: Context, name: String?) {
        val cleaned = name?.trim().orEmpty()
        if (cleaned.isEmpty()) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_BT_DEVICE, cleaned)
            .apply()
    }

    fun getLastBtDeviceName(context: Context): String? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_BT_DEVICE, null)
            ?.takeIf { it.isNotBlank() }
    }

    fun setVoicemailInfo(context: Context, count: Int, preview: String, timestampMs: Long) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VM_COUNT, count.coerceAtLeast(0))
            .putString(KEY_VM_PREVIEW, preview)
            .putLong(KEY_VM_TS, timestampMs)
            .apply()
        notifyStateListeners()
    }

    fun getVoicemailInfo(context: Context): VoicemailInfo {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VoicemailInfo(
            count = prefs.getInt(KEY_VM_COUNT, 0).coerceAtLeast(0),
            preview = prefs.getString(KEY_VM_PREVIEW, "").orEmpty(),
            timestampMs = prefs.getLong(KEY_VM_TS, 0L),
        )
    }

    fun isVoicemailFlashEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_VM_FLASH_ENABLED, false)
    }

    fun setVoicemailFlashEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_VM_FLASH_ENABLED, enabled)
            .apply()
        log("Voicemail LED pulse ${if (enabled) "enabled" else "disabled"}")
        notifyStateListeners()
    }

    fun getVoicemailFlashBrightnessPct(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_VM_FLASH_BRIGHTNESS, DEFAULT_VM_FLASH_BRIGHTNESS)
            .coerceIn(1, 100)
    }

    fun setVoicemailFlashBrightnessPct(context: Context, pct: Int) {
        val clamped = pct.coerceIn(1, 100)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_VM_FLASH_BRIGHTNESS, clamped)
            .apply()
    }

    fun getVoicemailFlashIntervalMs(context: Context): Long {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_VM_FLASH_INTERVAL_MS, DEFAULT_VM_FLASH_INTERVAL_MS)
            .coerceIn(1_000L, 15_000L)
    }

    fun setVoicemailFlashIntervalMs(context: Context, intervalMs: Long) {
        val clamped = intervalMs.coerceIn(1_000L, 15_000L)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_VM_FLASH_INTERVAL_MS, clamped)
            .apply()
    }

    fun getVoicemailFlashPattern(context: Context): VoicemailFlashPattern {
        val key = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_VM_FLASH_PATTERN, VoicemailFlashPattern.SLOW_PULSE.key)
        return VoicemailFlashPattern.fromKey(key)
    }

    fun setVoicemailFlashPattern(context: Context, pattern: VoicemailFlashPattern) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_VM_FLASH_PATTERN, pattern.key)
            .apply()
        log("Voicemail LED pattern set to ${pattern.label}")
    }

    fun setMissedCallInfo(context: Context, count: Int, preview: String, timestampMs: Long) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_MISSED_COUNT, count.coerceAtLeast(0))
            .putString(KEY_MISSED_PREVIEW, preview)
            .putLong(KEY_MISSED_TS, timestampMs)
            .apply()
        notifyStateListeners()
    }

    fun getMissedCallInfo(context: Context): MissedCallInfo {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return MissedCallInfo(
            count = prefs.getInt(KEY_MISSED_COUNT, 0).coerceAtLeast(0),
            preview = prefs.getString(KEY_MISSED_PREVIEW, "").orEmpty(),
            timestampMs = prefs.getLong(KEY_MISSED_TS, 0L),
        )
    }

    fun getWeatherLocationQuery(context: Context): String {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WEATHER_QUERY, "")
            .orEmpty()
            .trim()
    }

    fun setWeatherLocationQuery(context: Context, query: String) {
        val cleaned = query.trim()
        val editor = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEATHER_QUERY, cleaned)
            .remove(KEY_WEATHER_LAT)
            .remove(KEY_WEATHER_LON)
            .remove(KEY_WEATHER_NAME)
            .remove(KEY_WEATHER_UPDATED_MS)
        if (cleaned.isEmpty()) {
            editor
                .remove(KEY_WEATHER_TEMP_F)
                .remove(KEY_WEATHER_COND)
                .remove(KEY_WEATHER_WMO)
                .remove(KEY_WEATHER_FEELS_F)
                .remove(KEY_WEATHER_HIGH_F)
                .remove(KEY_WEATHER_LOW_F)
                .remove(KEY_WEATHER_PRECIP_PCT)
                .remove(KEY_WEATHER_HOURLY_JSON)
                .remove(KEY_WEATHER_DAILY_JSON)
                .remove(KEY_WEATHER_SUNRISE_MIN)
                .remove(KEY_WEATHER_SUNSET_MIN)
        }
        editor.apply()
        notifyStateListeners()
    }

    fun setWeatherCoords(context: Context, lat: Double, lon: Double, resolvedName: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEATHER_LAT, lat.toString())
            .putString(KEY_WEATHER_LON, lon.toString())
            .putString(KEY_WEATHER_NAME, resolvedName)
            .apply()
    }

    fun getWeatherLat(context: Context): Double? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WEATHER_LAT, null)
            ?.toDoubleOrNull()
    }

    fun getWeatherLon(context: Context): Double? {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WEATHER_LON, null)
            ?.toDoubleOrNull()
    }

    fun getWeatherResolvedName(context: Context): String {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WEATHER_NAME, "")
            .orEmpty()
    }

    fun setWeatherInfo(context: Context, info: WeatherInfo) {
        val hourlyArr = JSONArray()
        for (h in info.hourly) {
            hourlyArr.put(
                JSONObject()
                    .put("h", h.hourOfDay)
                    .put("t", h.tempF)
                    .put("c", h.wmoCode)
                    .put("p", h.precipPct),
            )
        }
        val dailyArr = JSONArray()
        for (d in info.daily) {
            dailyArr.put(
                JSONObject()
                    .put("iso", d.isoDate)
                    .put("lbl", d.dayLabel)
                    .put("c", d.wmoCode)
                    .put("hi", d.highF)
                    .put("lo", d.lowF)
                    .put("p", d.precipPct),
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WEATHER_NAME, info.locationName)
            .putInt(KEY_WEATHER_TEMP_F, info.tempF)
            .putString(KEY_WEATHER_COND, info.condition)
            .putInt(KEY_WEATHER_WMO, info.wmoCode)
            .putLong(KEY_WEATHER_UPDATED_MS, info.updatedAtMs)
            .putInt(KEY_WEATHER_SUNRISE_MIN, info.sunriseMinuteOfDay)
            .putInt(KEY_WEATHER_SUNSET_MIN, info.sunsetMinuteOfDay)
            .putInt(KEY_WEATHER_FEELS_F, info.feelsLikeF)
            .putInt(KEY_WEATHER_HIGH_F, info.todayHighF)
            .putInt(KEY_WEATHER_LOW_F, info.todayLowF)
            .putInt(KEY_WEATHER_PRECIP_PCT, info.todayPrecipPct)
            .putString(KEY_WEATHER_HOURLY_JSON, hourlyArr.toString())
            .putString(KEY_WEATHER_DAILY_JSON, dailyArr.toString())
            .apply()
        notifyStateListeners()
    }

    fun getWeatherInfo(context: Context): WeatherInfo {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val hourly = mutableListOf<HourlyForecastItem>()
        val hourlyRaw = prefs.getString(KEY_WEATHER_HOURLY_JSON, null).orEmpty()
        if (hourlyRaw.isNotBlank()) {
            try {
                val arr = JSONArray(hourlyRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    hourly.add(
                        HourlyForecastItem(
                            hourOfDay = o.optInt("h", 0),
                            tempF = o.optInt("t", 0),
                            wmoCode = o.optInt("c", 0),
                            precipPct = o.optInt("p", 0),
                        ),
                    )
                }
            } catch (_: Throwable) {
                // Ignored
            }
        }
        val daily = mutableListOf<DailyForecastItem>()
        val dailyRaw = prefs.getString(KEY_WEATHER_DAILY_JSON, null).orEmpty()
        if (dailyRaw.isNotBlank()) {
            try {
                val arr = JSONArray(dailyRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    daily.add(
                        DailyForecastItem(
                            isoDate = o.optString("iso"),
                            dayLabel = o.optString("lbl"),
                            wmoCode = o.optInt("c", 0),
                            highF = o.optInt("hi", 0),
                            lowF = o.optInt("lo", 0),
                            precipPct = o.optInt("p", 0),
                        ),
                    )
                }
            } catch (_: Throwable) {
                // Ignored
            }
        }
        return WeatherInfo(
            locationName = prefs.getString(KEY_WEATHER_NAME, "").orEmpty(),
            tempF = prefs.getInt(KEY_WEATHER_TEMP_F, 0),
            condition = prefs.getString(KEY_WEATHER_COND, "").orEmpty(),
            wmoCode = prefs.getInt(KEY_WEATHER_WMO, 0),
            updatedAtMs = prefs.getLong(KEY_WEATHER_UPDATED_MS, 0L),
            sunriseMinuteOfDay = prefs.getInt(KEY_WEATHER_SUNRISE_MIN, -1),
            sunsetMinuteOfDay = prefs.getInt(KEY_WEATHER_SUNSET_MIN, -1),
            feelsLikeF = prefs.getInt(KEY_WEATHER_FEELS_F, Int.MIN_VALUE),
            todayHighF = prefs.getInt(KEY_WEATHER_HIGH_F, Int.MIN_VALUE),
            todayLowF = prefs.getInt(KEY_WEATHER_LOW_F, Int.MIN_VALUE),
            todayPrecipPct = prefs.getInt(KEY_WEATHER_PRECIP_PCT, -1),
            hourly = hourly,
            daily = daily,
        )
    }

    fun isHealthAlertsEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HEALTH_ALERTS_ENABLED, true)
    }

    fun setHealthAlertsEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HEALTH_ALERTS_ENABLED, enabled)
            .apply()
        notifyStateListeners()
    }

    fun isHubAutoBrightness(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_AUTO_BRIGHTNESS, true)
    }

    fun setHubAutoBrightness(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_AUTO_BRIGHTNESS, enabled)
            .apply()
        notifyStateListeners()
    }

    fun isHubUse24Hour(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_USE_24H, false)
    }

    fun setHubUse24Hour(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_USE_24H, enabled)
            .apply()
        notifyStateListeners()
    }

    fun isHubUseCelsius(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_USE_CELSIUS, false)
    }

    fun setHubUseCelsius(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_USE_CELSIUS, enabled)
            .apply()
        notifyStateListeners()
    }

    fun isHubNightModeEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_NIGHT_ENABLED, false)
    }

    fun setHubNightModeEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_NIGHT_ENABLED, enabled)
            .apply()
        notifyStateListeners()
    }

    fun getHubNightScheduleMode(context: Context): HubNightScheduleMode {
        val key = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HUB_NIGHT_MODE, HubNightScheduleMode.SUNSET_SUNRISE.key)
        return HubNightScheduleMode.fromKey(key)
    }

    fun setHubNightScheduleMode(context: Context, mode: HubNightScheduleMode) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HUB_NIGHT_MODE, mode.key)
            .apply()
        notifyStateListeners()
    }

    fun getHubNightStartMinute(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_HUB_NIGHT_START_MIN, DEFAULT_HUB_NIGHT_START_MIN)
            .coerceIn(0, 1439)
    }

    fun setHubNightStartMinute(context: Context, minuteOfDay: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HUB_NIGHT_START_MIN, minuteOfDay.coerceIn(0, 1439))
            .apply()
        notifyStateListeners()
    }

    fun getHubNightEndMinute(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_HUB_NIGHT_END_MIN, DEFAULT_HUB_NIGHT_END_MIN)
            .coerceIn(0, 1439)
    }

    fun setHubNightEndMinute(context: Context, minuteOfDay: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HUB_NIGHT_END_MIN, minuteOfDay.coerceIn(0, 1439))
            .apply()
        notifyStateListeners()
    }

    fun getHubNightBrightnessPct(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_HUB_NIGHT_BRIGHTNESS_PCT, DEFAULT_HUB_NIGHT_BRIGHTNESS_PCT)
            .coerceIn(1, 50)
    }

    fun setHubNightBrightnessPct(context: Context, pct: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HUB_NIGHT_BRIGHTNESS_PCT, pct.coerceIn(1, 50))
            .apply()
        notifyStateListeners()
    }

    fun isHubNightPauseAlerts(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_NIGHT_PAUSE_ALERTS, true)
    }

    fun setHubNightPauseAlerts(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_NIGHT_PAUSE_ALERTS, enabled)
            .apply()
        notifyStateListeners()
    }

    fun isHubNightBlackout(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_NIGHT_BLACKOUT, false)
    }

    fun setHubNightBlackout(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_NIGHT_BLACKOUT, enabled)
            .apply()
        notifyStateListeners()
    }

    /** Returns Pair(startMinuteOfDay, endMinuteOfDay) for the currently configured night schedule. */
    fun getEffectiveNightWindow(context: Context): Pair<Int, Int> {
        val mode = getHubNightScheduleMode(context)
        if (mode == HubNightScheduleMode.SUNSET_SUNRISE) {
            val w = getWeatherInfo(context)
            if (w.hasSunTimes) {
                return w.sunsetMinuteOfDay to w.sunriseMinuteOfDay
            }
        }
        return getHubNightStartMinute(context) to getHubNightEndMinute(context)
    }

    /** True when Night Mode is enabled and the current local time falls inside the night window. */
    fun isCurrentlyInNightMode(context: Context): Boolean {
        if (!isHubNightModeEnabled(context)) return false
        val (startMin, endMin) = getEffectiveNightWindow(context)
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (startMin == endMin) {
            false
        } else if (startMin < endMin) {
            nowMin in startMin until endMin
        } else {
            // Spans midnight (e.g. 17:06 -> 08:03 or 22:00 -> 07:00)
            nowMin >= startMin || nowMin < endMin
        }
    }

    fun getHubBrightnessPct(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_HUB_BRIGHTNESS_PCT, DEFAULT_HUB_BRIGHTNESS_PCT)
            .coerceIn(5, 100)
    }

    fun setHubBrightnessPct(context: Context, pct: Int) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HUB_BRIGHTNESS_PCT, pct.coerceIn(5, 100))
            .apply()
        notifyStateListeners()
    }

    fun isHubScreenPulseEnabled(context: Context): Boolean {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HUB_SCREEN_PULSE, true)
    }

    fun setHubScreenPulseEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_HUB_SCREEN_PULSE, enabled)
            .apply()
        notifyStateListeners()
    }

    fun getHubAccentColor(context: Context): HubAccentColor {
        val key = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_HUB_ACCENT_COLOR, HubAccentColor.AMBER.key)
        return HubAccentColor.fromKey(key)
    }

    fun setHubAccentColor(context: Context, color: HubAccentColor) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HUB_ACCENT_COLOR, color.key)
            .apply()
        log("Hub accent color set to ${color.label}")
        notifyStateListeners()
    }

    fun getHubPulseDurationMs(context: Context): Long {
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_HUB_PULSE_DURATION_MS, DEFAULT_HUB_PULSE_DURATION_MS)
            .coerceIn(400L, 4_000L)
    }

    fun setHubPulseDurationMs(context: Context, durationMs: Long) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_HUB_PULSE_DURATION_MS, durationMs.coerceIn(400L, 4_000L))
            .apply()
        notifyStateListeners()
    }

    fun setVoicemailItems(context: Context, items: List<AlertItem>) {
        saveAlertItems(context, KEY_VM_ITEMS_JSON, items)
    }

    fun getVoicemailItems(context: Context): List<AlertItem> {
        return loadAlertItems(context, KEY_VM_ITEMS_JSON)
    }

    fun setMissedCallItems(context: Context, items: List<AlertItem>) {
        saveAlertItems(context, KEY_MISSED_ITEMS_JSON, items)
    }

    fun getMissedCallItems(context: Context): List<AlertItem> {
        return loadAlertItems(context, KEY_MISSED_ITEMS_JSON)
    }

    private fun saveAlertItems(context: Context, key: String, items: List<AlertItem>) {
        val arr = JSONArray()
        for (item in items) {
            val obj = JSONObject()
                .put("key", item.key)
                .put("title", item.title)
                .put("body", item.body)
                .put("phone", item.phoneNumber.orEmpty())
                .put("ts", item.timestampMs)
            arr.put(obj)
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, arr.toString())
            .apply()
    }

    private fun loadAlertItems(context: Context, key: String): List<AlertItem> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null)
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<AlertItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                result.add(
                    AlertItem(
                        key = obj.optString("key"),
                        title = obj.optString("title"),
                        body = obj.optString("body"),
                        phoneNumber = obj.optString("phone").takeIf { it.isNotBlank() },
                        timestampMs = obj.optLong("ts", 0L),
                    ),
                )
            }
            result
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun addStateListener(listener: () -> Unit) {
        stateListeners.add(listener)
    }

    fun removeStateListener(listener: () -> Unit) {
        stateListeners.remove(listener)
    }

    fun notifyStatusChanged() {
        notifyStateListeners()
    }

    private fun notifyStateListeners() {
        if (stateListeners.isEmpty()) return
        val dispatch = {
            for (listener in stateListeners) {
                listener.invoke()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatch()
        } else {
            mainHandler.post(dispatch)
        }
    }

    fun setPendingHandoff(number: String, ttlMs: Long = PENDING_TTL_MS): PendingHandoff {
        val now = SystemClock.elapsedRealtime()
        val handoff = PendingHandoff(
            number = number,
            createdAtElapsedMs = now,
            expiresAtElapsedMs = now + ttlMs,
            launchDispatched = false,
        )
        synchronized(lock) {
            pendingHandoff = handoff
        }
        log("Pending handoff armed for \"$number\" (ttl=${ttlMs}ms, waiting for launch)")
        return handoff
    }

    fun markLaunchDispatched(number: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            val current = pendingHandoff
            if (current != null && current.number == number) {
                pendingHandoff = current.copy(
                    expiresAtElapsedMs = now + PENDING_TTL_MS,
                    launchDispatched = true,
                )
            }
        }
    }

    fun getActivePendingHandoff(): PendingHandoff? {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            val current = pendingHandoff ?: return null
            if (now > current.expiresAtElapsedMs) {
                pendingHandoff = null
                log("Pending handoff for \"${current.number}\" expired")
                return null
            }
            return current
        }
    }

    fun getReadyPendingHandoff(): PendingHandoff? {
        val current = getActivePendingHandoff() ?: return null
        return if (current.launchDispatched) current else null
    }

    fun consumePendingHandoff(): PendingHandoff? {
        val now = SystemClock.elapsedRealtime()
        synchronized(lock) {
            val current = pendingHandoff ?: return null
            pendingHandoff = null
            if (now > current.expiresAtElapsedMs) {
                log("Pending handoff for \"${current.number}\" expired before consumption")
                return null
            }
            return current
        }
    }

    fun clearPendingHandoff(reason: String) {
        val cleared = synchronized(lock) {
            val prev = pendingHandoff
            pendingHandoff = null
            prev
        }
        if (cleared != null) {
            log("Cleared pending handoff for \"${cleared.number}\" ($reason)")
        }
    }

    fun log(message: String) {
        Log.i(TAG, message)
        appendLog("I", message)
    }

    fun logWarn(message: String, tr: Throwable? = null) {
        if (tr != null) Log.w(TAG, message, tr) else Log.w(TAG, message)
        val suffix = tr?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
        appendLog("W", message + suffix)
    }

    fun logError(message: String, tr: Throwable? = null) {
        if (tr != null) Log.e(TAG, message, tr) else Log.e(TAG, message)
        val suffix = tr?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
        appendLog("E", message + suffix)
    }

    fun getLogsText(): String {
        synchronized(lock) {
            return logBuffer.joinToString("\n")
        }
    }

    fun clearLogs(context: Context? = null) {
        val file = synchronized(lock) {
            logBuffer.clear()
            logFile ?: context?.applicationContext?.let { File(it.filesDir, LOG_FILE_NAME) }
        }
        if (file != null) {
            ioExecutor.execute {
                try {
                    if (file.exists()) file.writeText("")
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to clear persisted log file", t)
                }
            }
        }
        notifyLogListener()
    }

    fun setLogListener(listener: (() -> Unit)?) {
        logListener = listener
    }

    private fun appendLog(level: String, message: String) {
        val formatted: String
        val file: File?
        val snapshotForRotation: List<String>?
        synchronized(lock) {
            val ts = timeFormat.format(Date())
            formatted = "$ts $level $message"
            if (logBuffer.size >= MAX_LOG_ENTRIES) {
                logBuffer.removeFirst()
            }
            logBuffer.addLast(formatted)
            file = logFile
            snapshotForRotation = if (file != null && file.length() > MAX_LOG_FILE_BYTES) {
                logBuffer.toList()
            } else {
                null
            }
        }
        if (file != null) {
            ioExecutor.execute {
                try {
                    if (snapshotForRotation != null) {
                        val tmp = File(file.parentFile, "$LOG_FILE_NAME.tmp")
                        tmp.writeText(snapshotForRotation.joinToString("\n") + "\n")
                        if (!tmp.renameTo(file)) {
                            file.writeText(snapshotForRotation.joinToString("\n") + "\n")
                            tmp.delete()
                        }
                    } else {
                        file.appendText(formatted + "\n")
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed to persist log entry", t)
                }
            }
        }
        notifyLogListener()
    }

    private fun notifyLogListener() {
        val listener = logListener ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener.invoke()
        } else {
            mainHandler.post { logListener?.invoke() }
        }
    }
}
