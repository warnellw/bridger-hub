package com.local.bridgerhub

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ImageSpan
import android.telephony.PhoneNumberUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln

/**
 * Shared AMOLED Nest Hub display controller used by both [HubDisplayActivity] and
 * [BridgeDreamService] (Android's built-in charging Screen Saver).
 */
class HubDisplayController(
    private val context: Context,
    rootView: View,
    private val window: Window?,
    private val onExitRequested: () -> Unit,
) {
    private enum class DetailMode { NONE, VOICEMAILS, MISSED_CALLS, WEATHER }

    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat12 = SimpleDateFormat("h:mm", Locale.US)
    private val timeFormat24 = SimpleDateFormat("HH:mm", Locale.US)
    private val amPmFormat = SimpleDateFormat("a", Locale.US)
    private val dateFormat = SimpleDateFormat("EEE, MMM d", Locale.US)
    private val itemTimeFormat12 = SimpleDateFormat("h:mm a", Locale.US)
    private val itemTimeFormat24 = SimpleDateFormat("HH:mm", Locale.US)

    private val hubRoot: View = rootView.findViewById(R.id.hubRoot)
    private val hubPulseBorder: View = rootView.findViewById(R.id.hubPulseBorder)
    private val hubContentContainer: LinearLayout = rootView.findViewById(R.id.hubContentContainer)
    private val hubClockGroup: LinearLayout = rootView.findViewById(R.id.hubClockGroup)
    private val hubTilesGroup: View = rootView.findViewById(R.id.hubTilesGroup)
    private val hubBridgeStatus: TextView = rootView.findViewById(R.id.hubBridgeStatus)
    private val hubHealthBanner: TextView = rootView.findViewById(R.id.hubHealthBanner)
    private val hubClockTime: TextView = rootView.findViewById(R.id.hubClockTime)
    private val hubClockAmPm: TextView = rootView.findViewById(R.id.hubClockAmPm)
    private val hubDateText: TextView = rootView.findViewById(R.id.hubDateText)
    private val hubWeatherContainer: LinearLayout = rootView.findViewById(R.id.hubWeatherContainer)
    private val hubWeatherText: TextView = rootView.findViewById(R.id.hubWeatherText)
    private val hubWeatherHiLo: TextView = rootView.findViewById(R.id.hubWeatherHiLo)
    private val hubMissedTile: View = rootView.findViewById(R.id.hubMissedTile)
    private val hubMissedCount: TextView = rootView.findViewById(R.id.hubMissedCount)
    private val hubMissedLabel: TextView = rootView.findViewById(R.id.hubMissedLabel)
    private val hubMissedPreview: TextView = rootView.findViewById(R.id.hubMissedPreview)
    private val hubVoicemailTile: View = rootView.findViewById(R.id.hubVoicemailTile)
    private val hubVoicemailCount: TextView = rootView.findViewById(R.id.hubVoicemailCount)
    private val hubVoicemailLabel: TextView = rootView.findViewById(R.id.hubVoicemailLabel)
    private val hubVoicemailPreview: TextView = rootView.findViewById(R.id.hubVoicemailPreview)

    private val hubDetailOverlay: View = rootView.findViewById(R.id.hubDetailOverlay)
    private val hubDetailCard: View = rootView.findViewById(R.id.hubDetailCard)
    private val hubDetailTitle: TextView = rootView.findViewById(R.id.hubDetailTitle)
    private val hubDetailList: LinearLayout = rootView.findViewById(R.id.hubDetailList)
    private val hubDetailEmpty: TextView = rootView.findViewById(R.id.hubDetailEmpty)
    private val btnHubDetailDismissAll: View = rootView.findViewById(R.id.btnHubDetailDismissAll)
    private val btnHubDetailOpenVoice: TextView = rootView.findViewById(R.id.btnHubDetailOpenVoice)
    private val btnHubDetailClose: View = rootView.findViewById(R.id.btnHubDetailClose)

    private var borderAnimator: ObjectAnimator? = null
    private var tileAnimator: ObjectAnimator? = null
    private var activePulseDurationMs: Long = -1L
    private var lastTapElapsedMs: Long = 0L
    private var burnInStep = 0
    private var layoutFlipped = false
    private var isFlipping = false
    private var nightPeekUntilElapsedMs: Long = 0L
    private var latestAmbientLux: Float? = null
    private var lastAppliedBrightness: Float = -1f
    private var lastLuxApplyElapsedMs: Long = 0L
    private var lightSensorRegistered = false
    private var started = false
    private var detailMode: DetailMode = DetailMode.NONE
    private var liveReceiverRegistered = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val lightSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val lux = event?.values?.firstOrNull() ?: return
            latestAmbientLux = lux
            if (!started) return
            if (BridgeState.isCurrentlyInNightMode(context) || !BridgeState.isHubAutoBrightness(context)) return
            val target = computeOledCappedBrightness(lux)
            val now = SystemClock.elapsedRealtime()
            if (lastAppliedBrightness < 0f ||
                (abs(target - lastAppliedBrightness) >= 0.03f && (now - lastLuxApplyElapsedMs) >= 1_500L)
            ) {
                lastLuxApplyElapsedMs = now
                applyImmersiveAndBrightness()
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val endNightPeekRunnable = Runnable {
        if (started) renderAll()
    }

    private val liveHealthReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            handler.post { renderBridgeAndAlerts() }
        }
    }

    private val stateListener: () -> Unit = {
        handler.post { renderAll() }
    }

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            renderClockAndDate()
            applyImmersiveAndBrightness()
            renderBridgeAndAlerts()
            applyBlackoutState()
            VoicemailFlashController.syncState(context)
            val nowMs = System.currentTimeMillis()
            val delayToNextMinute = 60_000L - (nowMs % 60_000L) + 50L
            handler.postDelayed(this, delayToNextMinute)
        }
    }

    private val burnInShiftRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            applyBurnInShift()
            handler.postDelayed(this, BURN_IN_SHIFT_INTERVAL_MS)
        }
    }

    private val layoutFlipRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            layoutFlipped = !layoutFlipped
            applyLayoutFlip(animated = !isBlackedOut())
            handler.postDelayed(this, LAYOUT_FLIP_INTERVAL_MS)
        }
    }

    private val weatherRefreshRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            WeatherService.refreshIfStale(context) { _, _ ->
                handler.post { renderWeather() }
            }
            handler.postDelayed(this, WEATHER_POLL_INTERVAL_MS)
        }
    }

    fun start() {
        if (started) return
        started = true
        BridgeState.init(context)

        applyImmersiveAndBrightness()

        hubRoot.setOnClickListener {
            if (detailMode != DetailMode.NONE) {
                closeDetailOverlay()
                return@setOnClickListener
            }
            if (isBlackedOut()) {
                triggerNightPeek()
                return@setOnClickListener
            }
            val now = SystemClock.elapsedRealtime()
            if (now - lastTapElapsedMs <= 450L) {
                onExitRequested()
            } else {
                lastTapElapsedMs = now
                if (BridgeState.isCurrentlyInNightMode(context) && BridgeState.isHubNightBlackout(context)) {
                    triggerNightPeek()
                }
            }
        }

        hubVoicemailTile.setOnClickListener {
            openDetailOverlay(DetailMode.VOICEMAILS)
        }

        hubMissedTile.setOnClickListener {
            openDetailOverlay(DetailMode.MISSED_CALLS)
        }

        hubWeatherContainer.setOnClickListener {
            openDetailOverlay(DetailMode.WEATHER)
        }

        hubHealthBanner.setOnClickListener {
            HealthAlertMonitor.silenceCurrentAlert()
            renderBridgeAndAlerts()
        }

        btnHubDetailClose.setOnClickListener { closeDetailOverlay() }
        hubDetailOverlay.setOnClickListener { closeDetailOverlay() }
        hubDetailCard.setOnClickListener { /* absorb clicks inside card */ }

        btnHubDetailOpenVoice.setOnClickListener {
            if (detailMode == DetailMode.WEATHER) {
                btnHubDetailOpenVoice.text = "Refreshing..."
                WeatherService.refreshIfStale(context, force = true) { _, _ ->
                    handler.post {
                        renderWeather()
                        if (detailMode == DetailMode.WEATHER) {
                            renderDetailOverlay()
                        }
                    }
                }
            } else {
                openGoogleVoiceApp()
            }
        }

        btnHubDetailDismissAll.setOnClickListener {
            when (detailMode) {
                DetailMode.VOICEMAILS -> {
                    val items = BridgeState.getVoicemailItems(context)
                    VoicemailNotificationListener.dismissAll(items.map { it.key })
                    BridgeState.setVoicemailItems(context, emptyList())
                    BridgeState.setVoicemailInfo(context, 0, "", 0L)
                    VoicemailFlashController.syncState(context)
                    BridgeStatusWidgetProvider.refreshAll(context)
                    closeDetailOverlay()
                }
                DetailMode.MISSED_CALLS -> {
                    val items = BridgeState.getMissedCallItems(context)
                    VoicemailNotificationListener.dismissAll(items.map { it.key })
                    BridgeState.setMissedCallItems(context, emptyList())
                    BridgeState.setMissedCallInfo(context, 0, "", 0L)
                    BridgeStatusWidgetProvider.refreshAll(context)
                    closeDetailOverlay()
                }
                DetailMode.WEATHER, DetailMode.NONE -> Unit
            }
        }

        // Alternate initial side across 15-minute buckets so even frequent restarts balance wear
        layoutFlipped = ((System.currentTimeMillis() / LAYOUT_FLIP_INTERVAL_MS) % 2L) == 1L
        applyLayoutFlip(animated = false)

        registerLiveHealthMonitors()
        registerLightSensor()
        BridgeState.addStateListener(stateListener)
        renderAll()

        handler.post(clockTickRunnable)
        handler.postDelayed(burnInShiftRunnable, BURN_IN_SHIFT_INTERVAL_MS)
        handler.postDelayed(layoutFlipRunnable, LAYOUT_FLIP_INTERVAL_MS)
        handler.post(weatherRefreshRunnable)
    }

    fun stop() {
        started = false
        unregisterLightSensor()
        unregisterLiveHealthMonitors()
        BridgeState.removeStateListener(stateListener)
        handler.removeCallbacksAndMessages(null)
        stopVoicemailPulse()
    }

    private fun registerLightSensor() {
        if (lightSensorRegistered) return
        try {
            val sm = context.getSystemService(SensorManager::class.java) ?: return
            val light = sm.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return
            sm.registerListener(lightSensorListener, light, SensorManager.SENSOR_DELAY_NORMAL)
            lightSensorRegistered = true
        } catch (_: Throwable) {
            // Non-fatal; falls back to BRIGHTNESS_OVERRIDE_NONE
        }
    }

    private fun unregisterLightSensor() {
        if (!lightSensorRegistered) return
        try {
            context.getSystemService(SensorManager::class.java)?.unregisterListener(lightSensorListener)
        } catch (_: Throwable) {
            // Ignored
        }
        lightSensorRegistered = false
    }

    private fun computeOledCappedBrightness(lux: Float): Float {
        val norm = (ln(lux.coerceAtLeast(0f) + 1.0) / ln(1501.0)).toFloat().coerceIn(0f, 1f)
        return (OLED_AUTO_MIN_BRIGHTNESS + norm * (OLED_AUTO_MAX_BRIGHTNESS - OLED_AUTO_MIN_BRIGHTNESS))
            .coerceIn(OLED_AUTO_MIN_BRIGHTNESS, OLED_AUTO_MAX_BRIGHTNESS)
    }

    private fun isBlackedOut(): Boolean {
        return BridgeState.isCurrentlyInNightMode(context) &&
            BridgeState.isHubNightBlackout(context) &&
            detailMode == DetailMode.NONE &&
            SystemClock.elapsedRealtime() >= nightPeekUntilElapsedMs
    }

    private fun triggerNightPeek() {
        nightPeekUntilElapsedMs = SystemClock.elapsedRealtime() + NIGHT_PEEK_DURATION_MS
        handler.removeCallbacks(endNightPeekRunnable)
        handler.postDelayed(endNightPeekRunnable, NIGHT_PEEK_DURATION_MS + 50L)
        renderAll()
    }

    private fun applyBlackoutState() {
        if (isBlackedOut()) {
            stopVoicemailPulse()
            hubContentContainer.animate().cancel()
            hubContentContainer.alpha = 0f
            hubContentContainer.visibility = View.INVISIBLE
            return
        }

        val targetAlpha = if (BridgeState.isCurrentlyInNightMode(context)) 0.72f else 1.0f
        if (hubContentContainer.visibility != View.VISIBLE) {
            hubContentContainer.alpha = 0f
            hubContentContainer.visibility = View.VISIBLE
            hubContentContainer.animate()
                .alpha(targetAlpha)
                .setDuration(300L)
                .start()
        } else if (!isFlipping) {
            hubContentContainer.alpha = targetAlpha
        }
    }

    private fun registerLiveHealthMonitors() {
        if (!liveReceiverRegistered) {
            try {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_POWER_CONNECTED)
                    addAction(Intent.ACTION_POWER_DISCONNECTED)
                    addAction(Intent.ACTION_BATTERY_CHANGED)
                    addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                    addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                }
                context.registerReceiver(liveHealthReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                liveReceiverRegistered = true
            } catch (_: Throwable) {
                // Non-fatal
            }
        }
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm != null && networkCallback == null) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.post { renderBridgeAndAlerts() }
                }

                override fun onLost(network: Network) {
                    handler.post { renderBridgeAndAlerts() }
                }
            }
            try {
                cm.registerDefaultNetworkCallback(cb)
                networkCallback = cb
            } catch (_: Throwable) {
                // Non-fatal
            }
        }
    }

    private fun unregisterLiveHealthMonitors() {
        if (liveReceiverRegistered) {
            try {
                context.unregisterReceiver(liveHealthReceiver)
            } catch (_: Throwable) {
                // Ignored
            }
            liveReceiverRegistered = false
        }
        networkCallback?.let { cb ->
            try {
                context.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
                // Ignored
            }
            networkCallback = null
        }
    }

    private fun openGoogleVoiceApp() {
        val intent = context.packageManager
            .getLaunchIntentForPackage(BridgeState.GOOGLE_VOICE_PACKAGE)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        if (intent != null) {
            try {
                context.startActivity(intent)
                onExitRequested()
            } catch (t: Throwable) {
                BridgeState.logWarn("Unable to open Google Voice from Hub Display", t)
            }
        }
    }

    private fun openDetailOverlay(mode: DetailMode) {
        detailMode = mode
        hubDetailOverlay.visibility = View.VISIBLE
        renderDetailOverlay()
    }

    private fun closeDetailOverlay() {
        detailMode = DetailMode.NONE
        hubDetailOverlay.visibility = View.GONE
        if (BridgeState.isCurrentlyInNightMode(context) && BridgeState.isHubNightBlackout(context)) {
            triggerNightPeek()
        }
    }

    private fun renderDetailOverlay() {
        if (detailMode == DetailMode.NONE) return
        if (detailMode == DetailMode.WEATHER) {
            renderWeatherDetailOverlay()
            return
        }

        val accent = BridgeState.getHubAccentColor(context)
        val density = context.resources.displayMetrics.density
        btnHubDetailOpenVoice.text = "Open Voice"
        btnHubDetailOpenVoice.visibility = View.VISIBLE

        val items: List<AlertItem>
        val accentStroke: Int
        when (detailMode) {
            DetailMode.VOICEMAILS -> {
                items = BridgeState.getVoicemailItems(context)
                hubDetailTitle.text = "VOICEMAILS (${items.size})"
                hubDetailTitle.setTextColor(accent.countColor)
                accentStroke = accent.strokeColor
            }
            DetailMode.MISSED_CALLS -> {
                items = BridgeState.getMissedCallItems(context)
                hubDetailTitle.text = "MISSED CALLS (${items.size})"
                hubDetailTitle.setTextColor(Color.parseColor("#FCA5A5"))
                accentStroke = Color.parseColor("#F87171")
            }
            DetailMode.WEATHER, DetailMode.NONE -> return
        }

        hubDetailCard.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 22f * density
            setColor(Color.parseColor("#0D131A"))
            setStroke((2f * density).toInt().coerceAtLeast(2), accentStroke)
        }

        btnHubDetailDismissAll.visibility = if (items.isNotEmpty()) View.VISIBLE else View.GONE
        hubDetailEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        hubDetailList.removeAllViews()

        val inflater = LayoutInflater.from(context)
        val itemFmt = if (BridgeState.isHubUse24Hour(context)) itemTimeFormat24 else itemTimeFormat12
        for (item in items) {
            val row = inflater.inflate(R.layout.item_hub_alert, hubDetailList, false)
            row.findViewById<TextView>(R.id.alertItemTitle).text = item.title
            row.findViewById<TextView>(R.id.alertItemTime).text =
                if (item.timestampMs > 0L) itemFmt.format(Date(item.timestampMs)) else ""

            val phoneView = row.findViewById<TextView>(R.id.alertItemPhone)
            val rawPhone = item.phoneNumber?.trim().orEmpty()
            if (rawPhone.isNotEmpty()) {
                val formatted = PhoneNumberUtils.formatNumber(rawPhone, "US")?.takeIf { it.isNotBlank() } ?: rawPhone
                val titleDigits = item.title.filter { it.isDigit() }
                val phoneDigits = rawPhone.filter { it.isDigit() }
                val alreadyInTitle = phoneDigits.length >= 7 && titleDigits.endsWith(phoneDigits.takeLast(7))
                if (!alreadyInTitle) {
                    phoneView.text = formatted
                    phoneView.visibility = View.VISIBLE
                } else {
                    phoneView.visibility = View.GONE
                }
            } else {
                phoneView.visibility = View.GONE
            }

            val bodyView = row.findViewById<TextView>(R.id.alertItemBody)
            if (item.body.isNotBlank()) {
                bodyView.text = item.body
                bodyView.visibility = View.VISIBLE
            } else {
                bodyView.visibility = View.GONE
            }

            val callBtn = row.findViewById<View>(R.id.btnAlertCallBack)
            if (!item.phoneNumber.isNullOrBlank()) {
                callBtn.visibility = View.VISIBLE
                callBtn.setOnClickListener {
                    HandoffCoordinator.initiateHandoff(context, item.phoneNumber, source = "HubCallback")
                    onExitRequested()
                }
            } else {
                callBtn.visibility = View.GONE
            }

            row.findViewById<View>(R.id.btnAlertDismiss).setOnClickListener {
                VoicemailNotificationListener.dismissNotification(item.key)
                if (detailMode == DetailMode.VOICEMAILS) {
                    val remaining = BridgeState.getVoicemailItems(context).filterNot { it.key == item.key }
                    BridgeState.setVoicemailItems(context, remaining)
                    BridgeState.setVoicemailInfo(
                        context,
                        remaining.size,
                        remaining.firstOrNull()?.title.orEmpty(),
                        remaining.firstOrNull()?.timestampMs ?: 0L,
                    )
                    VoicemailFlashController.syncState(context)
                } else if (detailMode == DetailMode.MISSED_CALLS) {
                    val remaining = BridgeState.getMissedCallItems(context).filterNot { it.key == item.key }
                    BridgeState.setMissedCallItems(context, remaining)
                    BridgeState.setMissedCallInfo(
                        context,
                        remaining.size,
                        remaining.firstOrNull()?.title.orEmpty(),
                        remaining.firstOrNull()?.timestampMs ?: 0L,
                    )
                }
                BridgeStatusWidgetProvider.refreshAll(context)
                renderAll()
            }

            hubDetailList.addView(row)
        }
    }

    private fun renderWeatherDetailOverlay() {
        val info = BridgeState.getWeatherInfo(context)
        val useC = BridgeState.isHubUseCelsius(context)
        val use24h = BridgeState.isHubUse24Hour(context)
        val density = context.resources.displayMetrics.density

        val locSuffix = info.locationName.takeIf { it.isNotBlank() }?.let { " · ${it.uppercase(Locale.US)}" }.orEmpty()
        hubDetailTitle.text = "WEATHER$locSuffix"
        hubDetailTitle.setTextColor(Color.parseColor("#7DD3FC"))

        hubDetailCard.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 22f * density
            setColor(Color.parseColor("#0D131A"))
            setStroke((2f * density).toInt().coerceAtLeast(2), Color.parseColor("#38BDF8"))
        }

        btnHubDetailDismissAll.visibility = View.GONE
        btnHubDetailOpenVoice.text = "Refresh"
        btnHubDetailOpenVoice.visibility = View.VISIBLE
        hubDetailList.removeAllViews()

        if (!info.isValid) {
            hubDetailEmpty.text = "No weather data cached yet."
            hubDetailEmpty.visibility = View.VISIBLE
            return
        }
        hubDetailEmpty.visibility = View.GONE

        val view = LayoutInflater.from(context).inflate(R.layout.view_hub_forecast, hubDetailList, false)
        val symbol = WeatherService.wmoCodeToSymbol(info.wmoCode)
        view.findViewById<TextView>(R.id.forecastHeroTemp).text = "$symbol ${info.formatTemp(useC)}"
        view.findViewById<TextView>(R.id.forecastHeroCondition).text = info.condition

        val detailParts = mutableListOf<String>()
        if (info.feelsLikeF != Int.MIN_VALUE) {
            detailParts.add("Feels ${WeatherService.formatTempShort(info.feelsLikeF, useC)}")
        }
        if (info.hasHighLow) {
            detailParts.add(info.formatHighLowShort(useC))
        }
        if (info.todayPrecipPct >= 10) {
            detailParts.add("💧 ${info.todayPrecipPct}%")
        }
        view.findViewById<TextView>(R.id.forecastHeroDetails).text = detailParts.joinToString(" · ")

        val sunView = view.findViewById<TextView>(R.id.forecastSunTimes)
        if (info.hasSunTimes) {
            val sr = WeatherService.formatMinuteOfDay(info.sunriseMinuteOfDay, use24h)
            val ss = WeatherService.formatMinuteOfDay(info.sunsetMinuteOfDay, use24h)
            sunView.text = buildSunTimesLine(prefix = null, sunriseText = sr, sunsetText = ss, iconSizePx = (16 * density).toInt())
            sunView.visibility = View.VISIBLE
        } else {
            sunView.visibility = View.GONE
        }

        // Hourly strip
        val hourlyHeader = view.findViewById<View>(R.id.forecastHourlyHeader)
        val hourlyRow = view.findViewById<LinearLayout>(R.id.forecastHourlyRow)
        if (info.hourly.isEmpty()) {
            hourlyHeader.visibility = View.GONE
            hourlyRow.visibility = View.GONE
        } else {
            hourlyHeader.visibility = View.VISIBLE
            hourlyRow.visibility = View.VISIBLE
            for ((index, slot) in info.hourly.withIndex()) {
                val cell = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(
                        (4 * density).toInt(),
                        (10 * density).toInt(),
                        (4 * density).toInt(),
                        (10 * density).toInt(),
                    )
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 14f * density
                        setColor(Color.parseColor("#131D27"))
                        setStroke(1, Color.parseColor("#1E2D3A"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (index < info.hourly.lastIndex) {
                            marginEnd = (6 * density).toInt()
                        }
                    }
                }
                cell.addView(
                    TextView(context).apply {
                        text = slot.formatHour(use24h)
                        setTextColor(Color.parseColor("#94A3B8"))
                        textSize = 11f
                        gravity = Gravity.CENTER
                    },
                )
                val slotNight = if (info.hasSunTimes) {
                    val slotMin = slot.hourOfDay * 60
                    slotMin < info.sunriseMinuteOfDay || slotMin >= info.sunsetMinuteOfDay
                } else {
                    slot.hourOfDay < 6 || slot.hourOfDay >= 20
                }
                cell.addView(
                    TextView(context).apply {
                        text = WeatherService.wmoCodeToSymbol(slot.wmoCode, isNight = slotNight)
                        textSize = 20f
                        gravity = Gravity.CENTER
                        setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
                    },
                )
                cell.addView(
                    TextView(context).apply {
                        text = WeatherService.formatTempShort(slot.tempF, useC)
                        setTextColor(Color.parseColor("#F8FAFC"))
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                    },
                )
                if (slot.precipPct >= 10) {
                    cell.addView(
                        TextView(context).apply {
                            text = "${slot.precipPct}%"
                            setTextColor(Color.parseColor("#38BDF8"))
                            textSize = 11f
                            gravity = Gravity.CENTER
                        },
                    )
                }
                hourlyRow.addView(cell)
            }
        }

        // 4-day outlook list
        val dailyHeader = view.findViewById<View>(R.id.forecastDailyHeader)
        val dailyList = view.findViewById<LinearLayout>(R.id.forecastDailyList)
        if (info.daily.isEmpty()) {
            dailyHeader.visibility = View.GONE
            dailyList.visibility = View.GONE
        } else {
            dailyHeader.visibility = View.VISIBLE
            dailyList.visibility = View.VISIBLE
            for ((index, day) in info.daily.withIndex()) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
                }
                row.addView(
                    TextView(context).apply {
                        text = day.dayLabel
                        setTextColor(Color.parseColor("#F8FAFC"))
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                        layoutParams = LinearLayout.LayoutParams((62 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
                    },
                )
                row.addView(
                    TextView(context).apply {
                        text = "${WeatherService.wmoCodeToSymbol(day.wmoCode)}  ${WeatherService.wmoCodeToLabel(day.wmoCode)}"
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textSize = 14f
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    },
                )
                if (day.precipPct >= 10) {
                    row.addView(
                        TextView(context).apply {
                            text = "💧${day.precipPct}%"
                            setTextColor(Color.parseColor("#38BDF8"))
                            textSize = 12f
                            setPadding(0, 0, (10 * density).toInt(), 0)
                        },
                    )
                }
                row.addView(
                    TextView(context).apply {
                        text = "${WeatherService.formatTempShort(day.highF, useC)} / ${WeatherService.formatTempShort(day.lowF, useC)}"
                        setTextColor(Color.parseColor("#F8FAFC"))
                        textSize = 15f
                        typeface = Typeface.DEFAULT_BOLD
                    },
                )
                dailyList.addView(row)
                if (index < info.daily.lastIndex) {
                    dailyList.addView(
                        View(context).apply {
                            setBackgroundColor(Color.parseColor("#1E293B"))
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                        },
                    )
                }
            }
        }

        hubDetailList.addView(view)
    }

    private fun applyImmersiveAndBrightness() {
        val w = window ?: return
        val lp = w.attributes
        val targetBrightness = when {
            isBlackedOut() -> 0.01f
            BridgeState.isCurrentlyInNightMode(context) ->
                (BridgeState.getHubNightBrightnessPct(context) / 100f).coerceIn(0.01f, 0.5f)
            BridgeState.isHubAutoBrightness(context) -> {
                val lux = latestAmbientLux
                when {
                    lux != null -> computeOledCappedBrightness(lux)
                    lightSensorRegistered -> 0.35f
                    else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }
            else ->
                (BridgeState.getHubBrightnessPct(context) / 100f).coerceIn(0.05f, 1.0f)
        }
        lp.screenBrightness = targetBrightness
        lastAppliedBrightness = targetBrightness
        w.attributes = lp

        w.insetsController?.let { controller ->
            controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            controller.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun renderAll() {
        if (!started) return
        applyImmersiveAndBrightness()
        renderClockAndDate()
        renderWeather()
        renderBridgeAndAlerts()
        applyBlackoutState()
        if (detailMode != DetailMode.NONE) {
            renderDetailOverlay()
        }
    }

    private fun renderClockAndDate() {
        val now = Date()
        val use24h = BridgeState.isHubUse24Hour(context)
        hubClockTime.text = (if (use24h) timeFormat24 else timeFormat12).format(now)
        if (use24h) {
            hubClockAmPm.visibility = View.GONE
        } else {
            hubClockAmPm.text = amPmFormat.format(now)
            hubClockAmPm.visibility = View.VISIBLE
        }
        hubDateText.text = dateFormat.format(now)
    }

    private fun renderWeather() {
        val query = BridgeState.getWeatherLocationQuery(context)
        val info = BridgeState.getWeatherInfo(context)
        if (query.isBlank() || !info.isValid) {
            hubWeatherContainer.visibility = View.GONE
            return
        }
        val useC = BridgeState.isHubUseCelsius(context)
        val use24h = BridgeState.isHubUse24Hour(context)
        val symbol = WeatherService.wmoCodeToSymbol(info.wmoCode)
        val tempText = info.formatTemp(useC)
        hubWeatherText.text = "$symbol $tempText · ${info.condition}"

        val prefixParts = mutableListOf<String>()
        if (info.hasHighLow) {
            prefixParts.add(info.formatHighLowShort(useC))
        }
        if (info.todayPrecipPct >= 20) {
            prefixParts.add("💧${info.todayPrecipPct}%")
        }
        val prefix = prefixParts.joinToString("  ·  ").takeIf { it.isNotEmpty() }

        if (info.hasSunTimes) {
            val sr = WeatherService.formatMinuteOfDay(info.sunriseMinuteOfDay, use24h)
            val ss = WeatherService.formatMinuteOfDay(info.sunsetMinuteOfDay, use24h)
            val iconSize = (hubWeatherHiLo.textSize * 1.15f).toInt().coerceAtLeast(24)
            hubWeatherHiLo.text = buildSunTimesLine(prefix = prefix, sunriseText = sr, sunsetText = ss, iconSizePx = iconSize)
            hubWeatherHiLo.visibility = View.VISIBLE
        } else if (prefix != null) {
            hubWeatherHiLo.text = prefix
            hubWeatherHiLo.visibility = View.VISIBLE
        } else {
            hubWeatherHiLo.visibility = View.GONE
        }
        hubWeatherContainer.visibility = View.VISIBLE
    }

    private fun buildSunTimesLine(
        prefix: String?,
        sunriseText: String,
        sunsetText: String,
        iconSizePx: Int,
    ): CharSequence {
        val sb = SpannableStringBuilder()
        if (!prefix.isNullOrEmpty()) {
            sb.append(prefix)
            sb.append("   ·   ")
        }
        appendVectorIcon(sb, R.drawable.ic_sunrise, iconSizePx)
        sb.append(" ")
        sb.append(sunriseText)
        sb.append("    ")
        appendVectorIcon(sb, R.drawable.ic_sunset, iconSizePx)
        sb.append(" ")
        sb.append(sunsetText)
        return sb
    }

    private fun appendVectorIcon(sb: SpannableStringBuilder, drawableRes: Int, sizePx: Int) {
        val d = context.getDrawable(drawableRes)?.mutate() ?: return
        d.setBounds(0, 0, sizePx, sizePx)
        val start = sb.length
        sb.append(" ")
        sb.setSpan(ImageSpan(d, ImageSpan.ALIGN_CENTER), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun renderBridgeAndAlerts() {
        val snapshot = SystemStatusMonitor.capture(context)
        val healthBanner = HealthAlertMonitor.evaluate(context, snapshot)
        val vm = BridgeState.getVoicemailInfo(context)
        val missed = BridgeState.getMissedCallInfo(context)
        val accent = BridgeState.getHubAccentColor(context)
        val inNightMode = BridgeState.isCurrentlyInNightMode(context)
        val density = context.resources.displayMetrics.density

        val btPart = if (snapshot.hfpConnected) snapshot.btDisplayText else "BT Disconnected"
        val wifiPart = "Wi-Fi ${snapshot.wifiDisplayText}"
        val nightSuffix = if (inNightMode) " · Night" else ""
        hubBridgeStatus.text = "$btPart · $wifiPart$nightSuffix"
        hubBridgeStatus.setTextColor(
            if (snapshot.hfpConnected && snapshot.isWifiHealthy) Color.parseColor("#6B7F91")
            else Color.parseColor("#F87171"),
        )

        if (healthBanner != null) {
            val prefix = if (healthBanner.isUrgent) "⚠ " else "⚡ "
            val silenceHint = if (healthBanner.isUrgent && BridgeState.isHealthAlertsEnabled(context) && !healthBanner.isSilenced) {
                " · Tap to silence"
            } else {
                ""
            }
            hubHealthBanner.text = "$prefix${healthBanner.message}$silenceHint"
            hubHealthBanner.setTextColor(
                if (healthBanner.isUrgent) Color.parseColor("#FECACA") else Color.parseColor("#FDE68A"),
            )
            hubHealthBanner.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(if (healthBanner.isUrgent) Color.parseColor("#450A0A") else Color.parseColor("#3B1F04"))
                setStroke(
                    (1.5f * density).toInt().coerceAtLeast(2),
                    if (healthBanner.isUrgent) Color.parseColor("#F87171") else Color.parseColor("#F59E0B"),
                )
            }
            hubHealthBanner.visibility = View.VISIBLE
        } else {
            hubHealthBanner.visibility = View.GONE
        }

        // Missed calls tile
        hubMissedCount.text = missed.count.toString()
        hubMissedLabel.text = if (missed.count == 1) "MISSED CALL" else "MISSED CALLS"
        if (missed.count > 0) {
            hubMissedTile.setBackgroundResource(R.drawable.bg_hub_tile_missed)
            hubMissedCount.setTextColor(Color.parseColor("#FCA5A5"))
            hubMissedLabel.setTextColor(Color.parseColor("#FECACA"))
            if (missed.preview.isNotBlank()) {
                hubMissedPreview.text = missed.preview
                hubMissedPreview.visibility = View.VISIBLE
            } else {
                hubMissedPreview.visibility = View.GONE
            }
        } else {
            hubMissedTile.setBackgroundResource(R.drawable.bg_hub_tile_idle)
            hubMissedCount.setTextColor(Color.parseColor("#64748B"))
            hubMissedLabel.setTextColor(Color.parseColor("#64748B"))
            hubMissedPreview.visibility = View.GONE
        }

        // Voicemails tile (themed dynamically with HubAccentColor!)
        hubVoicemailCount.text = vm.count.toString()
        hubVoicemailLabel.text = if (vm.count == 1) "NEW VOICEMAIL" else "VOICEMAILS"
        if (vm.count > 0) {
            hubVoicemailTile.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 22f * density
                setColor(accent.fillColor)
                setStroke((2.5f * density).toInt().coerceAtLeast(3), accent.strokeColor)
            }
            hubVoicemailCount.setTextColor(accent.countColor)
            hubVoicemailLabel.setTextColor(accent.labelColor)
            if (vm.preview.isNotBlank()) {
                hubVoicemailPreview.text = vm.preview
                hubVoicemailPreview.setTextColor(accent.labelColor)
                hubVoicemailPreview.visibility = View.VISIBLE
            } else {
                hubVoicemailPreview.visibility = View.GONE
            }
        } else {
            hubVoicemailTile.setBackgroundResource(R.drawable.bg_hub_tile_idle)
            hubVoicemailCount.setTextColor(Color.parseColor("#64748B"))
            hubVoicemailLabel.setTextColor(Color.parseColor("#64748B"))
            hubVoicemailPreview.visibility = View.GONE
        }

        // Dynamic accent color on pulsing screen border
        hubPulseBorder.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 28f * density
            setColor(Color.TRANSPARENT)
            setStroke((7f * density).toInt().coerceAtLeast(8), accent.strokeColor)
        }

        val nightPause = inNightMode && BridgeState.isHubNightPauseAlerts(context)
        val shouldPulse = vm.count > 0 && BridgeState.isHubScreenPulseEnabled(context) && !nightPause && !isBlackedOut()
        if (shouldPulse) {
            startVoicemailPulse(BridgeState.getHubPulseDurationMs(context))
        } else {
            stopVoicemailPulse()
        }
    }

    private fun startVoicemailPulse(durationMs: Long) {
        hubPulseBorder.visibility = View.VISIBLE
        if (activePulseDurationMs != durationMs) {
            borderAnimator?.cancel()
            borderAnimator = null
            tileAnimator?.cancel()
            tileAnimator = null
            activePulseDurationMs = durationMs
        }
        if (borderAnimator == null) {
            borderAnimator = ObjectAnimator.ofFloat(hubPulseBorder, View.ALPHA, 0.12f, 1.0f).apply {
                duration = durationMs
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }
        if (tileAnimator == null) {
            tileAnimator = ObjectAnimator.ofFloat(hubVoicemailTile, View.ALPHA, 0.55f, 1.0f).apply {
                duration = durationMs
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }
    }

    private fun stopVoicemailPulse() {
        borderAnimator?.cancel()
        borderAnimator = null
        tileAnimator?.cancel()
        tileAnimator = null
        activePulseDurationMs = -1L
        hubPulseBorder.visibility = View.GONE
        hubPulseBorder.alpha = 1f
        hubVoicemailTile.alpha = 1f
    }

    private fun applyBurnInShift() {
        val offsets = arrayOf(
            0f to 0f,
            16f to 10f,
            24f to -8f,
            10f to -20f,
            -12f to -18f,
            -24f to -6f,
            -20f to 14f,
            -8f to 20f,
            14f to 18f,
            22f to 4f,
            -16f to 6f,
            6f to -12f,
        )
        val (dx, dy) = offsets[burnInStep % offsets.size]
        burnInStep++
        hubContentContainer.animate()
            .translationX(dx)
            .translationY(dy)
            .setDuration(900L)
            .start()
        hubPulseBorder.animate()
            .translationX(dx * 0.25f)
            .translationY(dy * 0.25f)
            .setDuration(900L)
            .start()
    }

    private fun applyLayoutFlip(animated: Boolean) {
        val performSwap = {
            val idxClock = hubContentContainer.indexOfChild(hubClockGroup)
            val idxTiles = hubContentContainer.indexOfChild(hubTilesGroup)
            if (idxClock >= 0 && idxTiles >= 0) {
                val wantClockFirst = !layoutFlipped
                val needSwap = (wantClockFirst && idxClock > idxTiles) || (!wantClockFirst && idxClock < idxTiles)
                if (needSwap) {
                    val firstIdx = minOf(idxClock, idxTiles)
                    val secondIdx = maxOf(idxClock, idxTiles)
                    val firstView = hubContentContainer.getChildAt(firstIdx)
                    val secondView = hubContentContainer.getChildAt(secondIdx)
                    hubContentContainer.removeViewAt(secondIdx)
                    hubContentContainer.removeViewAt(firstIdx)
                    hubContentContainer.addView(secondView, firstIdx)
                    hubContentContainer.addView(firstView, secondIdx)
                }
                if (hubContentContainer.orientation == LinearLayout.HORIZONTAL) {
                    val gapPx = (20f * context.resources.displayMetrics.density).toInt()
                    val lp = hubClockGroup.layoutParams as? LinearLayout.LayoutParams
                    if (lp != null) {
                        lp.marginStart = if (layoutFlipped) gapPx else 0
                        lp.marginEnd = if (layoutFlipped) 0 else gapPx
                        hubClockGroup.layoutParams = lp
                    }
                    val hGravity = if (layoutFlipped) Gravity.END else Gravity.START
                    hubClockGroup.gravity = Gravity.CENTER_VERTICAL or hGravity
                    hubWeatherContainer.gravity = hGravity
                }
            }
        }

        if (!animated) {
            performSwap()
            return
        }

        val targetAlpha = if (BridgeState.isCurrentlyInNightMode(context)) 0.72f else 1.0f
        isFlipping = true
        hubContentContainer.animate()
            .alpha(0f)
            .setDuration(260L)
            .withEndAction {
                if (!started) return@withEndAction
                performSwap()
                if (isBlackedOut()) {
                    isFlipping = false
                    return@withEndAction
                }
                hubContentContainer.animate()
                    .alpha(targetAlpha)
                    .setDuration(320L)
                    .withEndAction { isFlipping = false }
                    .start()
            }
            .start()
    }

    companion object {
        private const val BURN_IN_SHIFT_INTERVAL_MS = 60_000L
        private const val LAYOUT_FLIP_INTERVAL_MS = 15 * 60 * 1000L
        private const val NIGHT_PEEK_DURATION_MS = 20_000L
        private const val WEATHER_POLL_INTERVAL_MS = 30 * 60 * 1000L
        private const val OLED_AUTO_MIN_BRIGHTNESS = 0.08f
        private const val OLED_AUTO_MAX_BRIGHTNESS = 0.60f
    }
}
