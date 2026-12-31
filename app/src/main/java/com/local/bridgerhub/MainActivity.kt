package com.local.bridgerhub

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.TimePickerDialog
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothHeadset
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    private enum class Tab { HOME, HUB, DIALER, SETUP }

    private lateinit var mainScrollView: ScrollView
    private lateinit var tabHome: View
    private lateinit var tabHub: View
    private lateinit var tabDialer: View
    private lateinit var tabSetup: View

    private lateinit var navHomePill: View
    private lateinit var navHomeIcon: ImageView
    private lateinit var navHomeLabel: TextView
    private lateinit var navHubPill: View
    private lateinit var navHubIcon: ImageView
    private lateinit var navHubLabel: TextView
    private lateinit var navDialerPill: View
    private lateinit var navDialerIcon: ImageView
    private lateinit var navDialerLabel: TextView
    private lateinit var navSetupPill: View
    private lateinit var navSetupIcon: ImageView
    private lateinit var navSetupLabel: TextView

    private lateinit var headerBridgeBadge: TextView
    private lateinit var homeSetupWarning: View
    private lateinit var dashVoicemailBanner: View
    private lateinit var dashVoicemailText: TextView
    private lateinit var dashBtStatus: TextView
    private lateinit var dashWifiStatus: TextView
    private lateinit var dashLastCall: TextView

    private lateinit var switchVoicemailFlash: Switch
    private lateinit var voicemailFlashControls: View
    private lateinit var chipPatternBlink: TextView
    private lateinit var chipPatternDouble: TextView
    private lateinit var chipPatternSlow: TextView
    private lateinit var chipPatternFast: TextView
    private lateinit var labelFlashBrightness: TextView
    private lateinit var seekFlashBrightness: SeekBar
    private lateinit var labelFlashInterval: TextView
    private lateinit var seekFlashInterval: SeekBar

    private lateinit var statusHubScreenSaver: TextView
    private lateinit var statusHubScreenSaverHint: TextView
    private lateinit var switchHubAutoBrightness: Switch
    private lateinit var hubManualBrightnessContainer: View
    private lateinit var labelHubBrightness: TextView
    private lateinit var seekHubBrightness: SeekBar
    private lateinit var chipClock12h: TextView
    private lateinit var chipClock24h: TextView
    private lateinit var chipTempF: TextView
    private lateinit var chipTempC: TextView
    private lateinit var inputWeatherLocation: EditText
    private lateinit var statusWeatherPreview: TextView

    private lateinit var switchHubNightMode: Switch
    private lateinit var hubNightControls: View
    private lateinit var chipNightSun: TextView
    private lateinit var chipNightCustom: TextView
    private lateinit var hubNightSunSummary: TextView
    private lateinit var hubNightCustomRow: View
    private lateinit var btnNightStartTime: TextView
    private lateinit var btnNightEndTime: TextView
    private lateinit var labelHubNightBrightness: TextView
    private lateinit var seekHubNightBrightness: SeekBar
    private lateinit var switchHubNightPauseAlerts: Switch
    private lateinit var switchHubNightBlackout: Switch
    private lateinit var switchHealthAlerts: Switch
    private lateinit var btnTestHealthChime: View

    private lateinit var switchHubScreenPulse: Switch
    private lateinit var hubEdgeSpeedContainer: View
    private lateinit var hubColorSwatchesRow: LinearLayout
    private lateinit var labelHubPulseSpeed: TextView
    private lateinit var seekHubPulseSpeed: SeekBar

    private lateinit var statusCallingAccount: TextView
    private lateinit var statusAccessibility: TextView
    private lateinit var statusOverlay: TextView
    private lateinit var statusBattery: TextView
    private lateinit var statusLockScreen: TextView
    private lateinit var statusNotificationAccess: TextView
    private lateinit var statusScreenSaver: TextView
    private lateinit var statusGoogleVoice: TextView

    private lateinit var inputShortCode: EditText
    private lateinit var inputShortTarget: EditText
    private lateinit var inputShortLabel: EditText
    private lateinit var shortCodesEmptyText: TextView
    private lateinit var shortCodesContainer: LinearLayout

    private lateinit var inputDelayMs: EditText
    private lateinit var inputTestNumber: EditText
    private lateinit var logScrollView: ScrollView
    private lateinit var logTextView: TextView

    private var currentTab: Tab = Tab.HOME
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var btReceiverRegistered = false
    private val stateListener: () -> Unit = {
        refreshDashboardAndWidget()
    }

    private val liveBtReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshDashboardAndWidget()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BridgeState.init(this)
        setContentView(R.layout.activity_main)

        mainScrollView = findViewById(R.id.mainScrollView)
        tabHome = findViewById(R.id.tabHome)
        tabHub = findViewById(R.id.tabHub)
        tabDialer = findViewById(R.id.tabDialer)
        tabSetup = findViewById(R.id.tabSetup)

        navHomePill = findViewById(R.id.navHomePill)
        navHomeIcon = findViewById(R.id.navHomeIcon)
        navHomeLabel = findViewById(R.id.navHomeLabel)
        navHubPill = findViewById(R.id.navHubPill)
        navHubIcon = findViewById(R.id.navHubIcon)
        navHubLabel = findViewById(R.id.navHubLabel)
        navDialerPill = findViewById(R.id.navDialerPill)
        navDialerIcon = findViewById(R.id.navDialerIcon)
        navDialerLabel = findViewById(R.id.navDialerLabel)
        navSetupPill = findViewById(R.id.navSetupPill)
        navSetupIcon = findViewById(R.id.navSetupIcon)
        navSetupLabel = findViewById(R.id.navSetupLabel)

        headerBridgeBadge = findViewById(R.id.headerBridgeBadge)
        homeSetupWarning = findViewById(R.id.homeSetupWarning)
        dashVoicemailBanner = findViewById(R.id.dashVoicemailBanner)
        dashVoicemailText = findViewById(R.id.dashVoicemailText)
        dashBtStatus = findViewById(R.id.dashBtStatus)
        dashWifiStatus = findViewById(R.id.dashWifiStatus)
        dashLastCall = findViewById(R.id.dashLastCall)

        switchVoicemailFlash = findViewById(R.id.switchVoicemailFlash)
        voicemailFlashControls = findViewById(R.id.voicemailFlashControls)
        chipPatternBlink = findViewById(R.id.chipPatternBlink)
        chipPatternDouble = findViewById(R.id.chipPatternDouble)
        chipPatternSlow = findViewById(R.id.chipPatternSlow)
        chipPatternFast = findViewById(R.id.chipPatternFast)
        labelFlashBrightness = findViewById(R.id.labelFlashBrightness)
        seekFlashBrightness = findViewById(R.id.seekFlashBrightness)
        labelFlashInterval = findViewById(R.id.labelFlashInterval)
        seekFlashInterval = findViewById(R.id.seekFlashInterval)

        statusHubScreenSaver = findViewById(R.id.statusHubScreenSaver)
        statusHubScreenSaverHint = findViewById(R.id.statusHubScreenSaverHint)
        switchHubAutoBrightness = findViewById(R.id.switchHubAutoBrightness)
        hubManualBrightnessContainer = findViewById(R.id.hubManualBrightnessContainer)
        labelHubBrightness = findViewById(R.id.labelHubBrightness)
        seekHubBrightness = findViewById(R.id.seekHubBrightness)
        chipClock12h = findViewById(R.id.chipClock12h)
        chipClock24h = findViewById(R.id.chipClock24h)
        chipTempF = findViewById(R.id.chipTempF)
        chipTempC = findViewById(R.id.chipTempC)
        inputWeatherLocation = findViewById(R.id.inputWeatherLocation)
        statusWeatherPreview = findViewById(R.id.statusWeatherPreview)

        switchHubNightMode = findViewById(R.id.switchHubNightMode)
        hubNightControls = findViewById(R.id.hubNightControls)
        chipNightSun = findViewById(R.id.chipNightSun)
        chipNightCustom = findViewById(R.id.chipNightCustom)
        hubNightSunSummary = findViewById(R.id.hubNightSunSummary)
        hubNightCustomRow = findViewById(R.id.hubNightCustomRow)
        btnNightStartTime = findViewById(R.id.btnNightStartTime)
        btnNightEndTime = findViewById(R.id.btnNightEndTime)
        labelHubNightBrightness = findViewById(R.id.labelHubNightBrightness)
        seekHubNightBrightness = findViewById(R.id.seekHubNightBrightness)
        switchHubNightPauseAlerts = findViewById(R.id.switchHubNightPauseAlerts)
        switchHubNightBlackout = findViewById(R.id.switchHubNightBlackout)
        switchHealthAlerts = findViewById(R.id.switchHealthAlerts)
        btnTestHealthChime = findViewById(R.id.btnTestHealthChime)

        switchHubScreenPulse = findViewById(R.id.switchHubScreenPulse)
        hubEdgeSpeedContainer = findViewById(R.id.hubEdgeSpeedContainer)
        hubColorSwatchesRow = findViewById(R.id.hubColorSwatchesRow)
        labelHubPulseSpeed = findViewById(R.id.labelHubPulseSpeed)
        seekHubPulseSpeed = findViewById(R.id.seekHubPulseSpeed)

        statusCallingAccount = findViewById(R.id.statusCallingAccount)
        statusAccessibility = findViewById(R.id.statusAccessibility)
        statusOverlay = findViewById(R.id.statusOverlay)
        statusBattery = findViewById(R.id.statusBattery)
        statusLockScreen = findViewById(R.id.statusLockScreen)
        statusNotificationAccess = findViewById(R.id.statusNotificationAccess)
        statusScreenSaver = findViewById(R.id.statusScreenSaver)
        statusGoogleVoice = findViewById(R.id.statusGoogleVoice)

        inputShortCode = findViewById(R.id.inputShortCode)
        inputShortTarget = findViewById(R.id.inputShortTarget)
        inputShortLabel = findViewById(R.id.inputShortLabel)
        shortCodesEmptyText = findViewById(R.id.shortCodesEmptyText)
        shortCodesContainer = findViewById(R.id.shortCodesContainer)

        inputDelayMs = findViewById(R.id.inputDelayMs)
        inputTestNumber = findViewById(R.id.inputTestNumber)
        logScrollView = findViewById(R.id.logScrollView)
        logTextView = findViewById(R.id.logTextView)

        PhoneAccountRegistrar.register(this)
        requestMissingRuntimePermissions()

        inputDelayMs.setText(BridgeState.getHandoffDelayMs(this).toString())
        inputTestNumber.setText(BridgeState.getTestNumber(this))

        logScrollView.setOnTouchListener { view, event ->
            if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                view.parent?.requestDisallowInterceptTouchEvent(true)
            }
            false
        }

        // Bottom navigation wiring
        findViewById<View>(R.id.navHome).setOnClickListener { selectTab(Tab.HOME) }
        findViewById<View>(R.id.navHub).setOnClickListener { selectTab(Tab.HUB) }
        findViewById<View>(R.id.navDialer).setOnClickListener { selectTab(Tab.DIALER) }
        findViewById<View>(R.id.navSetup).setOnClickListener { selectTab(Tab.SETUP) }

        headerBridgeBadge.setOnClickListener { selectTab(Tab.SETUP) }
        homeSetupWarning.setOnClickListener { selectTab(Tab.SETUP) }

        findViewById<View>(R.id.btnPinWidget).setOnClickListener {
            pinHomeScreenWidget()
        }

        dashVoicemailBanner.setOnClickListener {
            val gvIntent = packageManager.getLaunchIntentForPackage(BridgeState.GOOGLE_VOICE_PACKAGE)
            if (gvIntent != null) {
                startActivity(gvIntent)
            }
        }

        findViewById<View>(R.id.btnDismissVoicemail).setOnClickListener {
            val items = BridgeState.getVoicemailItems(this)
            VoicemailNotificationListener.dismissAll(items.map { it.key })
            BridgeState.setVoicemailItems(this, emptyList())
            BridgeState.setVoicemailInfo(this, count = 0, preview = "", timestampMs = 0L)
            VoicemailFlashController.syncState(this)
            refreshDashboardAndWidget()
        }

        val flashEnabled = BridgeState.isVoicemailFlashEnabled(this)
        switchVoicemailFlash.isChecked = flashEnabled
        voicemailFlashControls.visibility = if (flashEnabled) View.VISIBLE else View.GONE
        setupFlashControls()

        switchVoicemailFlash.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setVoicemailFlashEnabled(this, isChecked)
            voicemailFlashControls.visibility = if (isChecked) View.VISIBLE else View.GONE
            if (isChecked) {
                VoicemailFlashController.previewCurrentSettings(this)
            }
            VoicemailFlashController.syncState(this)
        }

        setupHubControls()

        findViewById<View>(R.id.btnCallingAccount).setOnClickListener {
            PhoneAccountRegistrar.register(this)
            openSettingsIntent(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS), "Calling Accounts")
        }

        findViewById<View>(R.id.btnAccessibility).setOnClickListener {
            openSettingsIntent(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Accessibility Settings")
        }

        findViewById<View>(R.id.btnOverlay).setOnClickListener {
            openSettingsIntent(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                "Display Over Other Apps",
            )
        }

        findViewById<View>(R.id.btnBattery).setOnClickListener {
            val direct = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName"),
            )
            if (!openSettingsIntent(direct, "Battery Optimization")) {
                openSettingsIntent(
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                    "Battery Optimization Settings",
                )
            }
        }

        findViewById<View>(R.id.btnLockScreen).setOnClickListener {
            if (!openSettingsIntent(Intent(Settings.ACTION_SECURITY_SETTINGS), "Security Settings")) {
                openSettingsIntent(Intent(Settings.ACTION_SETTINGS), "Settings")
            }
        }

        findViewById<View>(R.id.btnNotificationAccess).setOnClickListener {
            openSettingsIntent(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                "Notification Access",
            )
        }

        findViewById<View>(R.id.btnScreenSaver).setOnClickListener {
            openScreenSaverSettings()
        }

        findViewById<View>(R.id.btnAddShortCode).setOnClickListener {
            val code = inputShortCode.text.toString().trim()
            val target = inputShortTarget.text.toString().trim()
            val label = inputShortLabel.text.toString().trim()
            if (code.isEmpty() || target.isEmpty()) {
                Toast.makeText(this, "Enter both a short code and target number", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            ShortCodeStore.upsert(this, code, target, label)
            inputShortCode.setText("")
            inputShortTarget.setText("")
            inputShortLabel.setText("")
            renderShortCodes()
            Toast.makeText(this, "Saved $code -> $target", Toast.LENGTH_SHORT).show()
        }

        findViewById<View>(R.id.btnSaveDelay).setOnClickListener {
            val parsed = inputDelayMs.text.toString().trim().toLongOrNull()
            if (parsed == null) {
                Toast.makeText(this, "Enter a valid delay in ms", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            BridgeState.setHandoffDelayMs(this, parsed)
            inputDelayMs.setText(BridgeState.getHandoffDelayMs(this).toString())
            Toast.makeText(this, "Delay saved: ${BridgeState.getHandoffDelayMs(this)}ms", Toast.LENGTH_SHORT).show()
        }

        findViewById<View>(R.id.btnTestHandoff).setOnClickListener {
            val number = inputTestNumber.text.toString().trim()
            if (number.isEmpty()) {
                Toast.makeText(this, "Enter a phone number or short code", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            BridgeState.setTestNumber(this, number)
            HandoffCoordinator.initiateHandoff(this, number, source = "TestButton")
        }

        findViewById<View>(R.id.btnClearLog).setOnClickListener {
            BridgeState.clearLogs(this)
        }

        selectTab(Tab.HOME)
    }

    override fun onResume() {
        super.onResume()
        registerLiveMonitors()
        refreshDashboardAndWidget()
        SystemStatusMonitor.refreshConnectedHfpDeviceNameAsync(this) {
            runOnUiThread { refreshDashboardAndWidget() }
        }
        WeatherService.refreshIfStale(this) { _, _ ->
            runOnUiThread {
                renderWeatherPreview()
                renderNightModeUi()
            }
        }
        renderShortCodes()
        renderLogs()
        BridgeState.setLogListener { renderLogs() }
        BridgeState.addStateListener(stateListener)
    }

    override fun onPause() {
        BridgeState.setLogListener(null)
        BridgeState.removeStateListener(stateListener)
        unregisterLiveMonitors()
        super.onPause()
    }

    private fun selectTab(tab: Tab) {
        currentTab = tab
        tabHome.visibility = if (tab == Tab.HOME) View.VISIBLE else View.GONE
        tabHub.visibility = if (tab == Tab.HUB) View.VISIBLE else View.GONE
        tabDialer.visibility = if (tab == Tab.DIALER) View.VISIBLE else View.GONE
        tabSetup.visibility = if (tab == Tab.SETUP) View.VISIBLE else View.GONE

        styleNavItem(navHomePill, navHomeIcon, navHomeLabel, tab == Tab.HOME)
        styleNavItem(navHubPill, navHubIcon, navHubLabel, tab == Tab.HUB)
        styleNavItem(navDialerPill, navDialerIcon, navDialerLabel, tab == Tab.DIALER)
        styleNavItem(navSetupPill, navSetupIcon, navSetupLabel, tab == Tab.SETUP)

        mainScrollView.scrollTo(0, 0)
        if (tab == Tab.SETUP) {
            renderLogs()
        }
    }

    private fun styleNavItem(pill: View, icon: ImageView, label: TextView, active: Boolean) {
        if (active) {
            pill.setBackgroundResource(R.drawable.bg_nav_pill_active)
            icon.setColorFilter(getColor(R.color.on_primary_container))
            label.setTextColor(getColor(R.color.primary))
            label.setTypeface(null, Typeface.BOLD)
        } else {
            pill.background = null
            icon.setColorFilter(getColor(R.color.text_secondary))
            label.setTextColor(getColor(R.color.text_secondary))
            label.setTypeface(null, Typeface.NORMAL)
        }
    }

    private fun requestMissingRuntimePermissions() {
        val missing = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQ_RUNTIME_PERMISSIONS)
        }
    }

    private fun registerLiveMonitors() {
        val cm = getSystemService(ConnectivityManager::class.java)
        if (cm != null && networkCallback == null) {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    runOnUiThread { refreshDashboardAndWidget() }
                }

                override fun onLost(network: Network) {
                    runOnUiThread { refreshDashboardAndWidget() }
                }
            }
            try {
                cm.registerDefaultNetworkCallback(cb)
                networkCallback = cb
            } catch (_: Throwable) {
                // Non-fatal
            }
        }

        if (!btReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            registerReceiver(liveBtReceiver, filter, RECEIVER_NOT_EXPORTED)
            btReceiverRegistered = true
        }
    }

    private fun unregisterLiveMonitors() {
        val cm = getSystemService(ConnectivityManager::class.java)
        networkCallback?.let { cb ->
            try {
                cm?.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
                // Ignored
            }
            networkCallback = null
        }
        if (btReceiverRegistered) {
            try {
                unregisterReceiver(liveBtReceiver)
            } catch (_: Throwable) {
                // Ignored
            }
            btReceiverRegistered = false
        }
    }

    private fun refreshDashboardAndWidget() {
        val snapshot = SystemStatusMonitor.capture(this)
        HealthAlertMonitor.evaluate(this, snapshot)

        setPill(
            headerBridgeBadge,
            label = if (snapshot.bridgeReady) "READY" else "SETUP NEEDED",
            ok = snapshot.bridgeReady,
        )
        homeSetupWarning.visibility = if (snapshot.bridgeReady) View.GONE else View.VISIBLE

        if (snapshot.voicemailCount > 0) {
            dashVoicemailBanner.visibility = View.VISIBLE
            dashVoicemailText.text = snapshot.voicemailBannerText
        } else {
            dashVoicemailBanner.visibility = View.GONE
        }

        dashBtStatus.text = snapshot.btDisplayText
        dashBtStatus.setTextColor(
            when {
                snapshot.hfpConnected -> getColor(R.color.status_ok_text)
                !snapshot.bluetoothPermissionGranted -> getColor(R.color.status_warn_text)
                else -> getColor(R.color.text_secondary)
            },
        )

        dashWifiStatus.text = snapshot.wifiDisplayText
        dashWifiStatus.setTextColor(
            if (snapshot.wifiConnected && snapshot.wifiValidated) {
                getColor(R.color.status_ok_text)
            } else {
                getColor(R.color.status_warn_text)
            },
        )

        dashLastCall.text = snapshot.lastCallSummary

        setPill(statusCallingAccount, if (snapshot.callingAccountEnabled) "OK" else "NEEDED", snapshot.callingAccountEnabled)
        setPill(statusAccessibility, if (snapshot.accessibilityEnabled) "OK" else "NEEDED", snapshot.accessibilityEnabled)
        setPill(statusOverlay, if (snapshot.overlayGranted) "OK" else "NEEDED", snapshot.overlayGranted)
        setPill(statusBattery, if (snapshot.batteryUnrestricted) "OK" else "NEEDED", snapshot.batteryUnrestricted)
        setPill(statusLockScreen, if (snapshot.deviceUnsecured) "OK" else "PIN SET", snapshot.deviceUnsecured)
        if (snapshot.notificationListenerEnabled) {
            setPill(statusNotificationAccess, "OK", true)
        } else {
            statusNotificationAccess.text = "OPTIONAL"
            statusNotificationAccess.setBackgroundResource(R.drawable.bg_pill_neutral)
            statusNotificationAccess.setTextColor(getColor(R.color.status_neutral_text))
        }
        val ss = snapshot.screenSaverStatus
        setPill(statusScreenSaver, ss.pillLabel, ss.isReady)
        setPill(statusHubScreenSaver, ss.pillLabel, ss.isReady)
        statusHubScreenSaverHint.text = ss.hintText
        setPill(statusGoogleVoice, if (snapshot.googleVoiceInstalled) "INSTALLED" else "MISSING", snapshot.googleVoiceInstalled)

        renderWeatherPreview()
        renderNightModeUi()
        BridgeStatusWidgetProvider.refreshAll(this)
    }

    private fun setPill(view: TextView, label: String, ok: Boolean) {
        view.text = label
        view.setBackgroundResource(if (ok) R.drawable.bg_pill_ok else R.drawable.bg_pill_warn)
        view.setTextColor(getColor(if (ok) R.color.status_ok_text else R.color.status_warn_text))
    }

    private fun renderShortCodes() {
        val entries = ShortCodeStore.getAll(this)
        shortCodesContainer.removeAllViews()
        shortCodesEmptyText.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE

        val inflater = LayoutInflater.from(this)
        for (entry in entries) {
            val row = inflater.inflate(R.layout.item_short_code, shortCodesContainer, false)
            row.findViewById<TextView>(R.id.shortCodeBadge).text = entry.code
            row.findViewById<TextView>(R.id.shortCodeTarget).text = entry.targetNumber
            val labelView = row.findViewById<TextView>(R.id.shortCodeLabel)
            if (entry.label.isNotEmpty()) {
                labelView.text = entry.label
                labelView.visibility = View.VISIBLE
            } else {
                labelView.visibility = View.GONE
            }
            row.findViewById<View>(R.id.btnDeleteShortCode).setOnClickListener {
                ShortCodeStore.remove(this, entry.code)
                renderShortCodes()
            }
            shortCodesContainer.addView(row)
        }
    }

    private fun pinHomeScreenWidget() {
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val provider = ComponentName(this, BridgeStatusWidgetProvider::class.java)
        if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported) {
            appWidgetManager.requestPinAppWidget(provider, null, null)
        } else {
            Toast.makeText(
                this,
                "Long-press the home screen > Widgets > Bridger Hub to add the widget",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun setupFlashControls() {
        val savedBrightness = BridgeState.getVoicemailFlashBrightnessPct(this)
        seekFlashBrightness.progress = (savedBrightness - 1).coerceIn(0, 99)
        updateBrightnessLabel(savedBrightness)

        val savedIntervalMs = BridgeState.getVoicemailFlashIntervalMs(this)
        seekFlashInterval.progress = ((savedIntervalMs - 1_000L) / 500L).toInt().coerceIn(0, 28)
        updateIntervalLabel(savedIntervalMs)

        renderPatternChips(BridgeState.getVoicemailFlashPattern(this))

        val selectPattern: (VoicemailFlashPattern) -> Unit = { pattern ->
            BridgeState.setVoicemailFlashPattern(this, pattern)
            renderPatternChips(pattern)
            VoicemailFlashController.previewCurrentSettings(this)
        }

        chipPatternBlink.setOnClickListener { selectPattern(VoicemailFlashPattern.BLINK) }
        chipPatternDouble.setOnClickListener { selectPattern(VoicemailFlashPattern.DOUBLE) }
        chipPatternSlow.setOnClickListener { selectPattern(VoicemailFlashPattern.SLOW_PULSE) }
        chipPatternFast.setOnClickListener { selectPattern(VoicemailFlashPattern.FAST_PULSE) }

        findViewById<View>(R.id.btnPreviewFlash).setOnClickListener {
            VoicemailFlashController.previewCurrentSettings(this)
        }

        seekFlashBrightness.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = (progress + 1).coerceIn(1, 100)
                    updateBrightnessLabel(pct)
                    if (fromUser) {
                        BridgeState.setVoicemailFlashBrightnessPct(this@MainActivity, pct)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    VoicemailFlashController.previewCurrentSettings(this@MainActivity)
                }
            },
        )

        seekFlashInterval.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val intervalMs = (1_000L + progress * 500L).coerceIn(1_000L, 15_000L)
                    updateIntervalLabel(intervalMs)
                    if (fromUser) {
                        BridgeState.setVoicemailFlashIntervalMs(this@MainActivity, intervalMs)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    VoicemailFlashController.restartIfRunning(this@MainActivity)
                }
            },
        )
    }

    private fun updateBrightnessLabel(pct: Int) {
        val max = VoicemailFlashController.getMaxStrengthLevel(this)
        val level = VoicemailFlashController.resolveStrengthLevel(this, pct)
        labelFlashBrightness.text = if (max > 1) {
            "Brightness: $pct% (level $level/$max)"
        } else {
            "Brightness: $pct%"
        }
    }

    private fun updateIntervalLabel(intervalMs: Long) {
        val seconds = intervalMs / 1000.0
        labelFlashInterval.text = String.format(Locale.US, "Repeat every: %.1fs", seconds)
    }

    private fun renderPatternChips(selected: VoicemailFlashPattern) {
        val chips = listOf(
            chipPatternBlink to VoicemailFlashPattern.BLINK,
            chipPatternDouble to VoicemailFlashPattern.DOUBLE,
            chipPatternSlow to VoicemailFlashPattern.SLOW_PULSE,
            chipPatternFast to VoicemailFlashPattern.FAST_PULSE,
        )
        for ((chip, pattern) in chips) {
            val active = pattern == selected
            chip.setBackgroundResource(if (active) R.drawable.bg_button_primary else R.drawable.bg_pill_neutral)
            chip.setTextColor(getColor(if (active) R.color.on_primary else R.color.status_neutral_text))
        }
    }

    private fun setupHubControls() {
        findViewById<View>(R.id.btnLaunchHub).setOnClickListener {
            startActivity(Intent(this, HubDisplayActivity::class.java))
        }

        findViewById<View>(R.id.btnDreamSettings).setOnClickListener {
            openScreenSaverSettings()
        }

        val edgePulseEnabled = BridgeState.isHubScreenPulseEnabled(this)
        switchHubScreenPulse.isChecked = edgePulseEnabled
        hubEdgeSpeedContainer.visibility = if (edgePulseEnabled) View.VISIBLE else View.GONE
        switchHubScreenPulse.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHubScreenPulseEnabled(this, isChecked)
            hubEdgeSpeedContainer.visibility = if (isChecked) View.VISIBLE else View.GONE
        }

        renderHubColorSwatches()

        val savedPulseMs = BridgeState.getHubPulseDurationMs(this)
        seekHubPulseSpeed.progress = ((savedPulseMs - 400L) / 100L).toInt().coerceIn(0, 36)
        updateHubPulseSpeedLabel(savedPulseMs)
        seekHubPulseSpeed.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val ms = (400L + progress * 100L).coerceIn(400L, 4_000L)
                    updateHubPulseSpeedLabel(ms)
                    if (fromUser) {
                        BridgeState.setHubPulseDurationMs(this@MainActivity, ms)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            },
        )

        val autoBrightness = BridgeState.isHubAutoBrightness(this)
        switchHubAutoBrightness.isChecked = autoBrightness
        hubManualBrightnessContainer.visibility = if (autoBrightness) View.GONE else View.VISIBLE
        switchHubAutoBrightness.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHubAutoBrightness(this, isChecked)
            hubManualBrightnessContainer.visibility = if (isChecked) View.GONE else View.VISIBLE
        }

        val savedHubBrightness = BridgeState.getHubBrightnessPct(this)
        seekHubBrightness.progress = (savedHubBrightness - 5).coerceIn(0, 95)
        labelHubBrightness.text = "Manual brightness: $savedHubBrightness%"
        seekHubBrightness.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = (progress + 5).coerceIn(5, 100)
                    labelHubBrightness.text = "Manual brightness: $pct%"
                    if (fromUser) {
                        BridgeState.setHubBrightnessPct(this@MainActivity, pct)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            },
        )

        renderFormatChips()
        chipClock12h.setOnClickListener {
            BridgeState.setHubUse24Hour(this, false)
            renderFormatChips()
            renderNightModeUi()
        }
        chipClock24h.setOnClickListener {
            BridgeState.setHubUse24Hour(this, true)
            renderFormatChips()
            renderNightModeUi()
        }
        chipTempF.setOnClickListener {
            BridgeState.setHubUseCelsius(this, false)
            renderFormatChips()
            renderWeatherPreview()
        }
        chipTempC.setOnClickListener {
            BridgeState.setHubUseCelsius(this, true)
            renderFormatChips()
            renderWeatherPreview()
        }

        setupNightModeControls()

        inputWeatherLocation.setText(BridgeState.getWeatherLocationQuery(this))
        renderWeatherPreview()

        findViewById<View>(R.id.btnSaveWeather).setOnClickListener {
            val query = inputWeatherLocation.text.toString().trim()
            BridgeState.setWeatherLocationQuery(this, query)
            if (query.isEmpty()) {
                renderWeatherPreview()
                renderNightModeUi()
                Toast.makeText(this, "Weather disabled", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            statusWeatherPreview.text = "Looking up \"$query\"..."
            WeatherService.refreshIfStale(this, force = true) { info, err ->
                runOnUiThread {
                    if (info != null) {
                        renderWeatherPreview()
                        renderNightModeUi()
                        val temp = info.formatTemp(BridgeState.isHubUseCelsius(this))
                        Toast.makeText(this, "$temp ${info.condition} (${info.locationName})", Toast.LENGTH_SHORT).show()
                    } else {
                        statusWeatherPreview.text = "Weather error: ${err ?: "Unavailable"}"
                    }
                }
            }
        }
    }

    private fun renderFormatChips() {
        val use24h = BridgeState.isHubUse24Hour(this)
        styleToggleChip(chipClock12h, !use24h)
        styleToggleChip(chipClock24h, use24h)

        val useC = BridgeState.isHubUseCelsius(this)
        styleToggleChip(chipTempF, !useC)
        styleToggleChip(chipTempC, useC)
    }

    private fun styleToggleChip(chip: TextView, active: Boolean) {
        chip.setBackgroundResource(if (active) R.drawable.bg_button_primary else R.drawable.bg_pill_neutral)
        chip.setTextColor(getColor(if (active) R.color.on_primary else R.color.status_neutral_text))
    }

    private fun setupNightModeControls() {
        val nightEnabled = BridgeState.isHubNightModeEnabled(this)
        switchHubNightMode.isChecked = nightEnabled
        hubNightControls.visibility = if (nightEnabled) View.VISIBLE else View.GONE

        switchHubNightMode.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHubNightModeEnabled(this, isChecked)
            hubNightControls.visibility = if (isChecked) View.VISIBLE else View.GONE
            VoicemailFlashController.syncState(this)
            renderNightModeUi()
        }

        chipNightSun.setOnClickListener {
            BridgeState.setHubNightScheduleMode(this, HubNightScheduleMode.SUNSET_SUNRISE)
            VoicemailFlashController.syncState(this)
            renderNightModeUi()
        }

        chipNightCustom.setOnClickListener {
            BridgeState.setHubNightScheduleMode(this, HubNightScheduleMode.CUSTOM)
            VoicemailFlashController.syncState(this)
            renderNightModeUi()
        }

        btnNightStartTime.setOnClickListener {
            val currentMin = BridgeState.getHubNightStartMinute(this)
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    BridgeState.setHubNightStartMinute(this, hour * 60 + minute)
                    VoicemailFlashController.syncState(this)
                    renderNightModeUi()
                },
                currentMin / 60,
                currentMin % 60,
                BridgeState.isHubUse24Hour(this),
            ).show()
        }

        btnNightEndTime.setOnClickListener {
            val currentMin = BridgeState.getHubNightEndMinute(this)
            TimePickerDialog(
                this,
                { _, hour, minute ->
                    BridgeState.setHubNightEndMinute(this, hour * 60 + minute)
                    VoicemailFlashController.syncState(this)
                    renderNightModeUi()
                },
                currentMin / 60,
                currentMin % 60,
                BridgeState.isHubUse24Hour(this),
            ).show()
        }

        val savedNightPct = BridgeState.getHubNightBrightnessPct(this)
        seekHubNightBrightness.progress = (savedNightPct - 1).coerceIn(0, 49)
        labelHubNightBrightness.text = "Night brightness: $savedNightPct%"
        seekHubNightBrightness.setOnSeekBarChangeListener(
            object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = (progress + 1).coerceIn(1, 50)
                    labelHubNightBrightness.text = "Night brightness: $pct%"
                    if (fromUser) {
                        BridgeState.setHubNightBrightnessPct(this@MainActivity, pct)
                    }
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            },
        )

        switchHubNightPauseAlerts.isChecked = BridgeState.isHubNightPauseAlerts(this)
        switchHubNightPauseAlerts.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHubNightPauseAlerts(this, isChecked)
            VoicemailFlashController.syncState(this)
        }

        switchHubNightBlackout.isChecked = BridgeState.isHubNightBlackout(this)
        switchHubNightBlackout.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHubNightBlackout(this, isChecked)
        }

        val healthAlertsEnabled = BridgeState.isHealthAlertsEnabled(this)
        switchHealthAlerts.isChecked = healthAlertsEnabled
        btnTestHealthChime.visibility = if (healthAlertsEnabled) View.VISIBLE else View.GONE
        switchHealthAlerts.setOnCheckedChangeListener { _, isChecked ->
            BridgeState.setHealthAlertsEnabled(this, isChecked)
            btnTestHealthChime.visibility = if (isChecked) View.VISIBLE else View.GONE
            HealthAlertMonitor.evaluate(this)
        }
        btnTestHealthChime.setOnClickListener {
            HealthAlertMonitor.playTestChime()
        }

        renderNightModeUi()
    }

    private fun renderNightModeUi() {
        val mode = BridgeState.getHubNightScheduleMode(this)
        val use24h = BridgeState.isHubUse24Hour(this)
        val isSunMode = mode == HubNightScheduleMode.SUNSET_SUNRISE

        styleToggleChip(chipNightSun, isSunMode)
        styleToggleChip(chipNightCustom, !isSunMode)

        hubNightSunSummary.visibility = if (isSunMode) View.VISIBLE else View.GONE
        hubNightCustomRow.visibility = if (isSunMode) View.GONE else View.VISIBLE

        val startStr = WeatherService.formatMinuteOfDay(BridgeState.getHubNightStartMinute(this), use24h)
        val endStr = WeatherService.formatMinuteOfDay(BridgeState.getHubNightEndMinute(this), use24h)
        btnNightStartTime.text = "Start: $startStr"
        btnNightEndTime.text = "End: $endStr"

        if (isSunMode) {
            val w = BridgeState.getWeatherInfo(this)
            val activeTag = if (BridgeState.isCurrentlyInNightMode(this)) " · Active now" else ""
            if (w.hasSunTimes) {
                val sunsetStr = WeatherService.formatMinuteOfDay(w.sunsetMinuteOfDay, use24h)
                val sunriseStr = WeatherService.formatMinuteOfDay(w.sunriseMinuteOfDay, use24h)
                val loc = w.locationName.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                hubNightSunSummary.text = "Sunset $sunsetStr → Sunrise $sunriseStr$loc$activeTag"
            } else {
                hubNightSunSummary.text = "Set Weather ZIP above for local sun times (fallback: $startStr – $endStr)$activeTag"
            }
        }
    }

    private fun renderHubColorSwatches() {
        val selected = BridgeState.getHubAccentColor(this)
        val density = resources.displayMetrics.density
        hubColorSwatchesRow.removeAllViews()

        for (accent in HubAccentColor.entries) {
            val isSelected = accent == selected
            val chip = TextView(this).apply {
                text = accent.label
                textSize = 11f
                gravity = Gravity.CENTER
                setPadding(0, (7 * density).toInt(), 0, (7 * density).toInt())
                setTextColor(
                    if (isSelected && (accent == HubAccentColor.WHITE || accent == HubAccentColor.AMBER)) {
                        Color.parseColor("#0F172A")
                    } else {
                        Color.WHITE
                    },
                )
                typeface = Typeface.DEFAULT_BOLD
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(if (isSelected) accent.strokeColor else accent.fillColor)
                    setStroke(
                        ((if (isSelected) 2.5f else 1.5f) * density).toInt().coerceAtLeast(2),
                        if (isSelected) Color.WHITE else accent.strokeColor,
                    )
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = (4 * density).toInt()
                }
                setOnClickListener {
                    BridgeState.setHubAccentColor(this@MainActivity, accent)
                    renderHubColorSwatches()
                }
            }
            hubColorSwatchesRow.addView(chip)
        }
    }

    private fun updateHubPulseSpeedLabel(durationMs: Long) {
        val speedDesc = when {
            durationMs <= 700L -> "Fast"
            durationMs >= 2_200L -> "Slow"
            else -> "Medium"
        }
        labelHubPulseSpeed.text = String.format(
            Locale.US,
            "Pulse speed: %.1fs (%s)",
            durationMs / 1000.0,
            speedDesc,
        )
    }

    private fun renderWeatherPreview() {
        val query = BridgeState.getWeatherLocationQuery(this)
        if (query.isBlank()) {
            statusWeatherPreview.text = "Weather off (enter ZIP or city to enable)"
            return
        }
        val info = BridgeState.getWeatherInfo(this)
        if (info.isValid) {
            val useC = BridgeState.isHubUseCelsius(this)
            val symbol = WeatherService.wmoCodeToSymbol(info.wmoCode)
            val temp = info.formatTemp(useC)
            val hiLo = if (info.hasHighLow) " · ${info.formatHighLowShort(useC)}" else ""
            statusWeatherPreview.text = "$symbol $temp · ${info.condition}$hiLo (${info.locationName})"
        } else {
            statusWeatherPreview.text = "Location: $query (tap Save to refresh)"
        }
    }

    private fun openScreenSaverSettings() {
        if (!openSettingsIntent(Intent(Settings.ACTION_DREAM_SETTINGS), "Screen Saver Settings")) {
            openSettingsIntent(Intent(Settings.ACTION_DISPLAY_SETTINGS), "Display Settings")
        }
    }

    private fun openSettingsIntent(intent: Intent, label: String): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            true
        } catch (t: Throwable) {
            BridgeState.logWarn("Could not open $label", t)
            Toast.makeText(this, "Cannot open $label", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun renderLogs() {
        logTextView.text = BridgeState.getLogsText()
        logScrollView.post {
            val scrollY = (logTextView.bottom - logScrollView.height + logScrollView.paddingBottom).coerceAtLeast(0)
            logScrollView.scrollTo(0, scrollY)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RUNTIME_PERMISSIONS) {
            refreshDashboardAndWidget()
            SystemStatusMonitor.refreshConnectedHfpDeviceNameAsync(this) {
                runOnUiThread { refreshDashboardAndWidget() }
            }
        }
    }

    companion object {
        private const val REQ_RUNTIME_PERMISSIONS = 1001
    }
}
