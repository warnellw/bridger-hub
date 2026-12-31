package com.local.bridgerhub

import android.Manifest
import android.app.KeyguardManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ScreenSaverStatus(
    val pillLabel: String,
    val isReady: Boolean,
    val hintText: String,
) {
    ACTIVE("ACTIVE", true, "Auto-launches Bridger Hub while charging"),
    OFF("OFF", false, "Turn on \"Use screen saver\" in Android Settings"),
    NOT_SELECTED("NOT SET", false, "Select Bridger Hub as your Screen Saver"),
    NOT_ON_CHARGE("ON DOCK", false, "Set \"When to start\" to While charging"),
    UNKNOWN("CHECK", false, "Tap Settings to verify Screen Saver"),
}

data class BridgeStatusSnapshot(
    val callingAccountEnabled: Boolean,
    val accessibilityEnabled: Boolean,
    val overlayGranted: Boolean,
    val batteryUnrestricted: Boolean,
    val deviceUnsecured: Boolean,
    val notificationListenerEnabled: Boolean,
    val screenSaverStatus: ScreenSaverStatus,
    val googleVoiceInstalled: Boolean,
    val bluetoothPermissionGranted: Boolean,
    val bluetoothEnabled: Boolean,
    val hfpConnected: Boolean,
    val hfpDeviceName: String?,
    val wifiConnected: Boolean,
    val wifiValidated: Boolean,
    val lastCallSummary: String,
    val voicemailCount: Int,
    val voicemailBannerText: String,
    val batteryPct: Int,
    val isCharging: Boolean,
) {
    val isWifiHealthy: Boolean
        get() = wifiConnected && wifiValidated

    val isLowBatteryUnplugged: Boolean
        get() = !isCharging && batteryPct in 0..20

    val bridgeReady: Boolean
        get() = callingAccountEnabled &&
            accessibilityEnabled &&
            overlayGranted &&
            deviceUnsecured &&
            googleVoiceInstalled

    val btDisplayText: String
        get() = when {
            !bluetoothPermissionGranted -> "Permission needed"
            !bluetoothEnabled -> "Bluetooth Off"
            hfpConnected && !hfpDeviceName.isNullOrBlank() -> hfpDeviceName
            hfpConnected -> "Connected"
            else -> "Disconnected"
        }

    val wifiDisplayText: String
        get() = when {
            wifiConnected && wifiValidated -> "Online"
            wifiConnected -> "No Internet"
            else -> "Offline"
        }
}

object SystemStatusMonitor {
    private val lastCallTimeFormat12 = SimpleDateFormat("h:mm a", Locale.US)
    private val lastCallTimeFormat24 = SimpleDateFormat("HH:mm", Locale.US)

    fun capture(context: Context): BridgeStatusSnapshot {
        val appContext = context.applicationContext
        val callingEnabled = PhoneAccountRegistrar.isEnabled(appContext)
        val accessibilityEnabled = isAccessibilityServiceEnabled(appContext)
        val overlayGranted = Settings.canDrawOverlays(appContext)

        val pm = appContext.getSystemService(PowerManager::class.java)
        val batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
        val km = appContext.getSystemService(KeyguardManager::class.java)
        val deviceUnsecured = km?.isDeviceSecure != true
        val notificationListenerEnabled = isNotificationListenerEnabled(appContext)
        val screenSaverStatus = queryScreenSaverStatus(appContext)
        val googleVoiceInstalled = isGoogleVoiceInstalled(appContext)

        val btPermGranted = appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
        var btEnabled = false
        var hfpConnected = false
        var hfpDeviceName: String? = BridgeState.getLastBtDeviceName(appContext)

        if (btPermGranted) {
            try {
                val btManager = appContext.getSystemService(BluetoothManager::class.java)
                val adapter = btManager?.adapter
                btEnabled = adapter?.isEnabled == true
                if (btEnabled && adapter != null) {
                    val state = adapter.getProfileConnectionState(BluetoothProfile.HEADSET)
                    hfpConnected = state == BluetoothProfile.STATE_CONNECTED
                }
            } catch (se: SecurityException) {
                BridgeState.logWarn("Bluetooth HFP query denied", se)
            }
        }

        val (wifiConnected, wifiValidated) = queryWifiState(appContext)
        val (batteryPct, isCharging) = queryBatteryState(appContext)
        val lastCallSummary = formatLastCall(
            BridgeState.getLastCall(appContext),
            BridgeState.isHubUse24Hour(appContext),
        )
        val vm = BridgeState.getVoicemailInfo(appContext)
        val vmBanner = formatVoicemailBanner(vm)

        return BridgeStatusSnapshot(
            callingAccountEnabled = callingEnabled,
            accessibilityEnabled = accessibilityEnabled,
            overlayGranted = overlayGranted,
            batteryUnrestricted = batteryUnrestricted,
            deviceUnsecured = deviceUnsecured,
            notificationListenerEnabled = notificationListenerEnabled,
            screenSaverStatus = screenSaverStatus,
            googleVoiceInstalled = googleVoiceInstalled,
            bluetoothPermissionGranted = btPermGranted,
            bluetoothEnabled = btEnabled,
            hfpConnected = hfpConnected,
            hfpDeviceName = if (hfpConnected) hfpDeviceName else null,
            wifiConnected = wifiConnected,
            wifiValidated = wifiValidated,
            lastCallSummary = lastCallSummary,
            voicemailCount = vm.count,
            voicemailBannerText = vmBanner,
            batteryPct = batteryPct,
            isCharging = isCharging,
        )
    }

    /**
     * Queries the active BluetoothHeadset profile asynchronously to discover the connected HFP
     * device name (e.g., Panasonic Link2Cell) and invokes [onUpdated] once cached.
     */
    fun refreshConnectedHfpDeviceNameAsync(context: Context, onUpdated: () -> Unit) {
        val appContext = context.applicationContext
        if (appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) return

        try {
            adapter.getProfileProxy(
                appContext,
                object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                        if (profile == BluetoothProfile.HEADSET && proxy != null) {
                            try {
                                val devices = proxy.connectedDevices
                                val name = devices.firstOrNull()?.name
                                if (!name.isNullOrBlank()) {
                                    BridgeState.setLastBtDeviceName(appContext, name)
                                    onUpdated()
                                }
                            } catch (_: SecurityException) {
                                // Ignored; handled in capture()
                            } finally {
                                adapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                            }
                        }
                    }

                    override fun onServiceDisconnected(profile: Int) = Unit
                },
                BluetoothProfile.HEADSET,
            )
        } catch (_: Throwable) {
            // Non-fatal
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (VoiceClickAccessibilityService.isConnected) return true
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        val expectedFull = ComponentName(context, VoiceClickAccessibilityService::class.java).flattenToString()
        val expectedShort = ComponentName(context, VoiceClickAccessibilityService::class.java).flattenToShortString()
        return enabledServices.split(':').any { entry ->
            entry.equals(expectedFull, ignoreCase = true) || entry.equals(expectedShort, ignoreCase = true)
        }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        if (VoicemailNotificationListener.isConnected) return true
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        val expectedFull = ComponentName(context, VoicemailNotificationListener::class.java).flattenToString()
        val expectedShort = ComponentName(context, VoicemailNotificationListener::class.java).flattenToShortString()
        return enabledListeners.split(':').any { entry ->
            entry.equals(expectedFull, ignoreCase = true) || entry.equals(expectedShort, ignoreCase = true)
        }
    }

    fun queryScreenSaverStatus(context: Context): ScreenSaverStatus {
        return try {
            val cr = context.contentResolver
            val enabled = Settings.Secure.getInt(cr, "screensaver_enabled", 0) == 1
            if (!enabled) return ScreenSaverStatus.OFF

            val components = Settings.Secure.getString(cr, "screensaver_components").orEmpty()
            val expectedFull = ComponentName(context, BridgeDreamService::class.java).flattenToString()
            val expectedShort = ComponentName(context, BridgeDreamService::class.java).flattenToShortString()
            val isSelected = components.split(',').any { entry ->
                val trimmed = entry.trim()
                trimmed.equals(expectedFull, ignoreCase = true) ||
                    trimmed.equals(expectedShort, ignoreCase = true)
            }
            if (!isSelected) return ScreenSaverStatus.NOT_SELECTED

            val activateOnSleep = Settings.Secure.getInt(cr, "screensaver_activate_on_sleep", 0) == 1
            if (!activateOnSleep) return ScreenSaverStatus.NOT_ON_CHARGE

            ScreenSaverStatus.ACTIVE
        } catch (_: Throwable) {
            ScreenSaverStatus.UNKNOWN
        }
    }

    private fun formatVoicemailBanner(info: VoicemailInfo): String {
        if (info.count <= 0) return ""
        val prefix = if (info.count == 1) "1 NEW VOICEMAIL" else "${info.count} NEW VOICEMAILS"
        return if (info.preview.isNotBlank()) "$prefix · ${info.preview}" else prefix
    }

    private fun isGoogleVoiceInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(BridgeState.GOOGLE_VOICE_PACKAGE, 0)
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun queryBatteryState(context: Context): Pair<Int, Boolean> {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return -1 to true
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = plugged != 0 ||
                status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            pct to charging
        } catch (_: Throwable) {
            -1 to true
        }
    }

    private fun queryWifiState(context: Context): Pair<Boolean, Boolean> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false to false
        val active = cm.activeNetwork ?: return false to false
        val caps = cm.getNetworkCapabilities(active) ?: return false to false
        val hasWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return hasWifi to (hasWifi && validated)
    }

    private fun formatLastCall(info: LastCallInfo?, use24h: Boolean): String {
        if (info == null) return "No calls yet"
        val timeStr = (if (use24h) lastCallTimeFormat24 else lastCallTimeFormat12).format(Date(info.timestampMs))
        return if (!info.shortCode.isNullOrBlank()) {
            "${info.shortCode} -> ${info.number} · $timeStr"
        } else {
            "${info.number} · $timeStr"
        }
    }
}
