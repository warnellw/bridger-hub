package com.local.bridgerhub

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

data class HourlyForecastItem(
    val hourOfDay: Int,
    val tempF: Int,
    val wmoCode: Int,
    val precipPct: Int,
) {
    fun formatHour(use24h: Boolean): String {
        val h = ((hourOfDay % 24) + 24) % 24
        return if (use24h) {
            String.format(Locale.US, "%02d:00", h)
        } else {
            val amPm = if (h < 12) "AM" else "PM"
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            "$h12 $amPm"
        }
    }
}

data class DailyForecastItem(
    val isoDate: String,
    val dayLabel: String,
    val wmoCode: Int,
    val highF: Int,
    val lowF: Int,
    val precipPct: Int,
)

data class WeatherInfo(
    val locationName: String,
    val tempF: Int,
    val condition: String,
    val wmoCode: Int,
    val updatedAtMs: Long,
    val sunriseMinuteOfDay: Int = -1,
    val sunsetMinuteOfDay: Int = -1,
    val feelsLikeF: Int = Int.MIN_VALUE,
    val todayHighF: Int = Int.MIN_VALUE,
    val todayLowF: Int = Int.MIN_VALUE,
    val todayPrecipPct: Int = -1,
    val hourly: List<HourlyForecastItem> = emptyList(),
    val daily: List<DailyForecastItem> = emptyList(),
) {
    val isValid: Boolean
        get() = updatedAtMs > 0L && condition.isNotEmpty()

    val hasSunTimes: Boolean
        get() = sunriseMinuteOfDay in 0..1439 && sunsetMinuteOfDay in 0..1439

    val hasHighLow: Boolean
        get() = todayHighF != Int.MIN_VALUE && todayLowF != Int.MIN_VALUE

    val hasForecast: Boolean
        get() = hasHighLow && daily.isNotEmpty()

    fun formatTemp(useCelsius: Boolean): String = WeatherService.formatTempWithUnit(tempF, useCelsius)

    fun formatHighLowShort(useCelsius: Boolean): String {
        if (!hasHighLow) return ""
        return "${WeatherService.formatTempShort(todayHighF, useCelsius)} / ${WeatherService.formatTempShort(todayLowF, useCelsius)}"
    }
}

/**
 * Fetches current weather, hourly & 4-day forecast, plus local sunrise & sunset from free,
 * keyless Open-Meteo API using a user-entered ZIP code or city. Makes zero network calls when
 * no location is configured.
 */
object WeatherService {
    private const val MIN_REFRESH_INTERVAL_MS = 20 * 60 * 1000L // 20 minutes
    private val executor = Executors.newSingleThreadExecutor()

    fun refreshIfStale(context: Context, force: Boolean = false, onResult: ((WeatherInfo?, String?) -> Unit)? = null) {
        val appContext = context.applicationContext
        val query = BridgeState.getWeatherLocationQuery(appContext)
        if (query.isBlank()) {
            onResult?.invoke(null, null)
            return
        }

        val cached = BridgeState.getWeatherInfo(appContext)
        val now = System.currentTimeMillis()
        if (!force &&
            cached.isValid &&
            cached.hasSunTimes &&
            cached.hasForecast &&
            (now - cached.updatedAtMs) < MIN_REFRESH_INTERVAL_MS
        ) {
            onResult?.invoke(cached, null)
            return
        }

        executor.execute {
            try {
                var lat = BridgeState.getWeatherLat(appContext)
                var lon = BridgeState.getWeatherLon(appContext)
                var resolvedName = BridgeState.getWeatherResolvedName(appContext)

                if (force || lat == null || lon == null || resolvedName.isBlank()) {
                    val geo = geocode(query)
                    if (geo == null) {
                        val err = "Location \"$query\" not found"
                        BridgeState.logWarn("Weather: $err")
                        onResult?.invoke(null, err)
                        return@execute
                    }
                    lat = geo.lat
                    lon = geo.lon
                    resolvedName = geo.displayName
                    BridgeState.setWeatherCoords(appContext, lat, lon, resolvedName)
                }

                val fetched = fetchWeatherBundle(lat, lon)
                if (fetched == null) {
                    val err = "Weather fetch failed"
                    BridgeState.logWarn("Weather: $err")
                    onResult?.invoke(null, err)
                    return@execute
                }

                val info = WeatherInfo(
                    locationName = resolvedName,
                    tempF = fetched.tempF,
                    condition = wmoCodeToLabel(fetched.wmoCode),
                    wmoCode = fetched.wmoCode,
                    updatedAtMs = System.currentTimeMillis(),
                    sunriseMinuteOfDay = fetched.sunriseMinuteOfDay,
                    sunsetMinuteOfDay = fetched.sunsetMinuteOfDay,
                    feelsLikeF = fetched.feelsLikeF,
                    todayHighF = fetched.todayHighF,
                    todayLowF = fetched.todayLowF,
                    todayPrecipPct = fetched.todayPrecipPct,
                    hourly = fetched.hourly,
                    daily = fetched.daily,
                )
                BridgeState.setWeatherInfo(appContext, info)
                BridgeState.log(
                    "Weather updated: ${info.tempF}°F ${info.condition} (${info.locationName})" +
                        (if (info.hasHighLow) " ${info.formatHighLowShort(false)}" else "") +
                        (if (info.hasSunTimes) {
                            " sun=${formatMinuteOfDay(info.sunriseMinuteOfDay, false)}-${formatMinuteOfDay(info.sunsetMinuteOfDay, false)}"
                        } else {
                            ""
                        }),
                )
                onResult?.invoke(info, null)
            } catch (t: Throwable) {
                BridgeState.logWarn("Weather update error", t)
                onResult?.invoke(null, t.message ?: "Network error")
            }
        }
    }

    private data class GeoResult(val lat: Double, val lon: Double, val displayName: String)
    private data class WeatherBundle(
        val tempF: Int,
        val feelsLikeF: Int,
        val wmoCode: Int,
        val sunriseMinuteOfDay: Int,
        val sunsetMinuteOfDay: Int,
        val todayHighF: Int,
        val todayLowF: Int,
        val todayPrecipPct: Int,
        val hourly: List<HourlyForecastItem>,
        val daily: List<DailyForecastItem>,
    )

    private fun geocode(query: String): GeoResult? {
        val trimmed = query.trim()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=5&language=en&format=json"
        val jsonText = httpGet(url) ?: return null
        val root = JSONObject(jsonText)
        val results = root.optJSONArray("results") ?: return null
        if (results.length() == 0) return null

        val isUsZip = trimmed.matches(Regex("^\\d{5}$"))
        var chosen = results.getJSONObject(0)
        if (isUsZip) {
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                if (item.optString("country_code").equals("US", ignoreCase = true)) {
                    chosen = item
                    break
                }
            }
        }

        val name = chosen.optString("name").trim()
        val admin1 = chosen.optString("admin1").trim()
        val display = if (admin1.isNotEmpty() && !admin1.equals(name, ignoreCase = true)) {
            "$name, $admin1"
        } else {
            name.ifEmpty { trimmed }
        }
        return GeoResult(
            lat = chosen.getDouble("latitude"),
            lon = chosen.getDouble("longitude"),
            displayName = display,
        )
    }

    private fun fetchWeatherBundle(lat: Double, lon: Double): WeatherBundle? {
        val url =
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,apparent_temperature,weather_code" +
                "&hourly=temperature_2m,weather_code,precipitation_probability" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
                "&temperature_unit=fahrenheit&timezone=auto&forecast_days=4"
        val jsonText = httpGet(url) ?: return null
        val root = JSONObject(jsonText)
        val current = root.optJSONObject("current") ?: return null
        val temp = current.optDouble("temperature_2m", Double.NaN)
        if (temp.isNaN()) return null
        val feels = current.optDouble("apparent_temperature", Double.NaN)
        val code = current.optInt("weather_code", 0)
        val currentIsoTime = current.optString("time", "")

        val dailyObj = root.optJSONObject("daily")
        val sunriseIso = dailyObj?.optJSONArray("sunrise")?.optString(0).orEmpty()
        val sunsetIso = dailyObj?.optJSONArray("sunset")?.optString(0).orEmpty()

        val dailyList = mutableListOf<DailyForecastItem>()
        if (dailyObj != null) {
            val dates = dailyObj.optJSONArray("time")
            val codes = dailyObj.optJSONArray("weather_code")
            val highs = dailyObj.optJSONArray("temperature_2m_max")
            val lows = dailyObj.optJSONArray("temperature_2m_min")
            val precips = dailyObj.optJSONArray("precipitation_probability_max")
            val count = minOf(dates?.length() ?: 0, 4)
            val isoParser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val dowFormatter = SimpleDateFormat("EEE", Locale.US)
            for (i in 0 until count) {
                val iso = dates?.optString(i).orEmpty()
                val hi = highs?.optDouble(i, Double.NaN) ?: Double.NaN
                val lo = lows?.optDouble(i, Double.NaN) ?: Double.NaN
                if (hi.isNaN() || lo.isNaN()) continue
                val label = if (i == 0) {
                    "Today"
                } else {
                    try {
                        isoParser.parse(iso)?.let { dowFormatter.format(it) } ?: iso.takeLast(5)
                    } catch (_: Throwable) {
                        iso.takeLast(5)
                    }
                }
                dailyList.add(
                    DailyForecastItem(
                        isoDate = iso,
                        dayLabel = label,
                        wmoCode = codes?.optInt(i, 0) ?: 0,
                        highF = Math.round(hi).toInt(),
                        lowF = Math.round(lo).toInt(),
                        precipPct = precips?.optInt(i, 0)?.coerceIn(0, 100) ?: 0,
                    ),
                )
            }
        }

        val hourlyList = mutableListOf<HourlyForecastItem>()
        val hourlyObj = root.optJSONObject("hourly")
        if (hourlyObj != null) {
            val times = hourlyObj.optJSONArray("time")
            val temps = hourlyObj.optJSONArray("temperature_2m")
            val codes = hourlyObj.optJSONArray("weather_code")
            val precips = hourlyObj.optJSONArray("precipitation_probability")
            val total = times?.length() ?: 0
            var startIdx = 0
            if (currentIsoTime.isNotBlank()) {
                for (i in 0 until total) {
                    val t = times?.optString(i).orEmpty()
                    if (t > currentIsoTime) {
                        startIdx = i
                        break
                    }
                }
            }
            // Pick 6 clean 2-hour slots across the next ~12 hours
            var idx = startIdx
            while (idx < total && hourlyList.size < 6) {
                val tIso = times?.optString(idx).orEmpty()
                val tVal = temps?.optDouble(idx, Double.NaN) ?: Double.NaN
                val minOfDay = parseIsoLocalMinuteOfDay(tIso)
                if (!tVal.isNaN() && minOfDay >= 0) {
                    hourlyList.add(
                        HourlyForecastItem(
                            hourOfDay = minOfDay / 60,
                            tempF = Math.round(tVal).toInt(),
                            wmoCode = codes?.optInt(idx, 0) ?: 0,
                            precipPct = precips?.optInt(idx, 0)?.coerceIn(0, 100) ?: 0,
                        ),
                    )
                }
                idx += 2
            }
        }

        val todayDaily = dailyList.firstOrNull()
        return WeatherBundle(
            tempF = Math.round(temp).toInt(),
            feelsLikeF = if (feels.isNaN()) Int.MIN_VALUE else Math.round(feels).toInt(),
            wmoCode = code,
            sunriseMinuteOfDay = parseIsoLocalMinuteOfDay(sunriseIso),
            sunsetMinuteOfDay = parseIsoLocalMinuteOfDay(sunsetIso),
            todayHighF = todayDaily?.highF ?: Int.MIN_VALUE,
            todayLowF = todayDaily?.lowF ?: Int.MIN_VALUE,
            todayPrecipPct = todayDaily?.precipPct ?: -1,
            hourly = hourlyList,
            daily = dailyList,
        )
    }

    fun formatTempWithUnit(tempF: Int, useCelsius: Boolean): String {
        return if (useCelsius) {
            val c = ((tempF - 32) * 5.0 / 9.0).roundToInt()
            "${c}°C"
        } else {
            "${tempF}°F"
        }
    }

    fun formatTempShort(tempF: Int, useCelsius: Boolean): String {
        return if (useCelsius) {
            val c = ((tempF - 32) * 5.0 / 9.0).roundToInt()
            "${c}°"
        } else {
            "${tempF}°"
        }
    }

    /** Parses "2026-12-19T08:03" -> 483 minutes from midnight. */
    private fun parseIsoLocalMinuteOfDay(iso: String): Int {
        val timePart = iso.substringAfter('T', "")
        val parts = timePart.split(':')
        if (parts.size < 2) return -1
        val hour = parts[0].toIntOrNull() ?: return -1
        val min = parts[1].toIntOrNull() ?: return -1
        if (hour !in 0..23 || min !in 0..59) return -1
        return hour * 60 + min
    }

    fun formatMinuteOfDay(minuteOfDay: Int, use24h: Boolean): String {
        val clamped = ((minuteOfDay % 1440) + 1440) % 1440
        val hour24 = clamped / 60
        val min = clamped % 60
        return if (use24h) {
            String.format(Locale.US, "%02d:%02d", hour24, min)
        } else {
            val amPm = if (hour24 < 12) "AM" else "PM"
            val hour12 = when {
                hour24 == 0 -> 12
                hour24 > 12 -> hour24 - 12
                else -> hour24
            }
            String.format(Locale.US, "%d:%02d %s", hour12, min, amPm)
        }
    }

    private fun httpGet(urlStr: String): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("User-Agent", "BridgerHub-Android/1.0")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    fun wmoCodeToSymbol(code: Int, isNight: Boolean = false): String = when (code) {
        0 -> if (isNight) "🌙" else "☀"
        1, 2 -> if (isNight) "☁" else "⛅"
        3 -> "☁"
        45, 48 -> "🌫"
        51, 53, 55, 56, 57 -> "🌦"
        61, 63, 65, 66, 67, 80, 81, 82 -> "🌧"
        71, 73, 75, 77, 85, 86 -> "❄"
        95, 96, 99 -> "⛈"
        else -> "☁"
    }

    fun wmoCodeToLabel(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly Clear"
        2 -> "Partly Cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing Drizzle"
        61 -> "Light Rain"
        63 -> "Rain"
        65 -> "Heavy Rain"
        66, 67 -> "Freezing Rain"
        71 -> "Light Snow"
        73 -> "Snow"
        75 -> "Heavy Snow"
        77 -> "Snow Grains"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow Showers"
        95 -> "Thunderstorm"
        96, 99 -> "Storm & Hail"
        else -> "Cloudy"
    }
}
