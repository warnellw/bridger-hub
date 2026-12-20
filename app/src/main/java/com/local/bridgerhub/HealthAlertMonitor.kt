package com.local.bridgerhub

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

data class HealthBanner(
    val message: String,
    val isUrgent: Boolean,
    val isSilenced: Boolean,
)

/**
 * Monitors 24/7 appliance health (Bluetooth HFP link, Wi-Fi connectivity, and charger/battery)
 * and emits a gentle chime (respecting Night Mode) if a critical outage persists for >= 2 minutes.
 */
object HealthAlertMonitor {
    private const val DISCONNECT_GRACE_MS = 2 * 60 * 1000L // 2 minutes
    private const val CHIME_REPEAT_MS = 30 * 60 * 1000L // 30 minutes
    private const val NIGHT_RECHECK_MS = 5 * 60 * 1000L

    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null

    private var currentUrgentKey: String? = null
    private var unhealthySinceElapsedMs: Long = 0L
    private var lastChimeElapsedMs: Long = 0L
    private var silencedForKey: String? = null

    private val recheckRunnable = Runnable {
        val ctx = appContext ?: return@Runnable
        evaluate(ctx)
    }

    fun evaluate(context: Context, providedSnapshot: BridgeStatusSnapshot? = null): HealthBanner? {
        val ctx = context.applicationContext
        appContext = ctx
        val snapshot = providedSnapshot ?: SystemStatusMonitor.capture(ctx)

        val btDown = snapshot.bluetoothPermissionGranted &&
            !snapshot.hfpConnected &&
            BridgeState.getLastBtDeviceName(ctx) != null
        val wifiDown = !snapshot.isWifiHealthy
        val lowBattery = snapshot.isLowBatteryUnplugged

        val urgentParts = mutableListOf<String>()
        val keyParts = mutableListOf<String>()
        if (lowBattery) {
            urgentParts.add("Low battery (${snapshot.batteryPct}%) · Plug in charger")
            keyParts.add("lowbat")
        }
        if (btDown && wifiDown) {
            urgentParts.add("Bluetooth & Wi-Fi disconnected")
            keyParts.add("bt+wifi")
        } else {
            if (btDown) {
                val btName = BridgeState.getLastBtDeviceName(ctx) ?: "Handset"
                urgentParts.add("$btName Bluetooth disconnected")
                keyParts.add("bt")
            }
            if (wifiDown) {
                urgentParts.add("Wi-Fi offline · Calls unavailable")
                keyParts.add("wifi")
            }
        }

        val urgentKey = keyParts.joinToString("|").takeIf { it.isNotEmpty() }
        val now = SystemClock.elapsedRealtime()

        if (urgentKey == null) {
            currentUrgentKey = null
            unhealthySinceElapsedMs = 0L
            lastChimeElapsedMs = 0L
            silencedForKey = null
            handler.removeCallbacks(recheckRunnable)
        } else {
            if (unhealthySinceElapsedMs == 0L) {
                unhealthySinceElapsedMs = now
            }
            if (currentUrgentKey != urgentKey) {
                currentUrgentKey = urgentKey
                if (silencedForKey != null && silencedForKey != urgentKey) {
                    silencedForKey = null
                }
            }
            val elapsedDownMs = now - unhealthySinceElapsedMs
            val alertsEnabled = BridgeState.isHealthAlertsEnabled(ctx)
            val silenced = silencedForKey == urgentKey

            if (alertsEnabled && !silenced) {
                if (elapsedDownMs < DISCONNECT_GRACE_MS) {
                    handler.removeCallbacks(recheckRunnable)
                    handler.postDelayed(recheckRunnable, (DISCONNECT_GRACE_MS - elapsedDownMs) + 1_000L)
                } else if (BridgeState.isCurrentlyInNightMode(ctx)) {
                    handler.removeCallbacks(recheckRunnable)
                    handler.postDelayed(recheckRunnable, NIGHT_RECHECK_MS)
                } else if (lastChimeElapsedMs == 0L || (now - lastChimeElapsedMs) >= CHIME_REPEAT_MS) {
                    lastChimeElapsedMs = now
                    val summary = urgentParts.joinToString(" · ")
                    BridgeState.logWarn("Health alert (>2m): $summary")
                    playChime()
                    handler.removeCallbacks(recheckRunnable)
                    handler.postDelayed(recheckRunnable, CHIME_REPEAT_MS)
                }
            } else {
                handler.removeCallbacks(recheckRunnable)
            }
        }

        if (urgentParts.isNotEmpty()) {
            return HealthBanner(
                message = urgentParts.joinToString(" · "),
                isUrgent = true,
                isSilenced = silencedForKey == urgentKey,
            )
        }

        if (!snapshot.isCharging && snapshot.batteryPct >= 0) {
            return HealthBanner(
                message = "Power unplugged · ${snapshot.batteryPct}% battery",
                isUrgent = false,
                isSilenced = false,
            )
        }

        return null
    }

    fun silenceCurrentAlert() {
        val key = currentUrgentKey ?: return
        silencedForKey = key
        handler.removeCallbacks(recheckRunnable)
        BridgeState.log("Health alert silenced for current outage ($key)")
    }

    fun playTestChime() {
        playChime()
    }

    private fun playChime() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 280)
            handler.postDelayed(
                {
                    try {
                        tg.release()
                    } catch (_: Throwable) {
                        // Ignored
                    }
                },
                420L,
            )
        } catch (t: Throwable) {
            BridgeState.logWarn("Unable to play health alert chime", t)
        }
    }
}
