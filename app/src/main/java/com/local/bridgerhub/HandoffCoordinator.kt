package com.local.bridgerhub

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings

object HandoffCoordinator {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingLaunchRunnable: Runnable? = null

    fun initiateHandoff(context: Context, rawNumber: String, source: String) {
        val appContext = context.applicationContext
        BridgeState.init(appContext)

        val cleanedInput = rawNumber.trim()
        if (cleanedInput.isEmpty()) {
            BridgeState.logWarn("[$source] Ignoring empty phone number")
            return
        }

        val resolved = ShortCodeStore.resolve(appContext, cleanedInput)
        val number = resolved.finalNumber
        if (resolved.matchedEntry != null) {
            val labelSuffix = resolved.matchedEntry.label.takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
            BridgeState.log(
                "[$source] Short code \"${resolved.matchedEntry.code}\" -> \"$number\"$labelSuffix",
            )
        }

        BridgeState.recordLastCall(
            context = appContext,
            number = number,
            shortCode = resolved.matchedEntry?.code,
            source = source,
        )
        BridgeStatusWidgetProvider.refreshAll(appContext)

        BridgeState.setPendingHandoff(number)
        val delayMs = BridgeState.getHandoffDelayMs(appContext)
        val targetLaunchElapsedMs = SystemClock.elapsedRealtime() + delayMs
        BridgeState.log("[$source] Scheduling Google Voice handoff for \"$number\" in ${delayMs}ms")

        acquireWakeLockIfNeeded(appContext)
        pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingLaunchRunnable = null

        val pm = appContext.getSystemService(PowerManager::class.java)
        val km = appContext.getSystemService(KeyguardManager::class.java)
        val isInteractive = pm?.isInteractive ?: true
        val isKeyguardLocked = km?.isKeyguardLocked == true
        val canOverlay = Settings.canDrawOverlays(appContext)

        // When screen is off or Swipe keyguard is up, launch WakeTrampolineActivity immediately so
        // screen wake & keyguard dismissal run IN PARALLEL with the HFP teardown delay.
        if (!isInteractive || isKeyguardLocked) {
            BridgeState.log(
                "Starting parallel wake/unlock (screenOn=$isInteractive, keyguardLocked=$isKeyguardLocked, overlay=$canOverlay)",
            )
            val trampolineIntent = WakeTrampolineActivity.createIntent(appContext, number, targetLaunchElapsedMs)
            try {
                appContext.startActivity(trampolineIntent)
                return
            } catch (t: Throwable) {
                BridgeState.logWarn("Parallel WakeTrampolineActivity launch failed; using delayed fallback", t)
            }
        }

        val launchRunnable = Runnable {
            pendingLaunchRunnable = null
            dispatchToGoogleVoice(appContext, number)
        }
        pendingLaunchRunnable = launchRunnable
        mainHandler.postDelayed(launchRunnable, delayMs)
    }

    fun buildGoogleVoiceDialIntent(number: String): Intent {
        return Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")).apply {
            setPackage(BridgeState.GOOGLE_VOICE_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun launchGoogleVoiceDialer(context: Context, number: String): Boolean {
        val dialIntent = buildGoogleVoiceDialIntent(number)
        return try {
            context.startActivity(dialIntent)
            BridgeState.markLaunchDispatched(number)
            BridgeState.log("Launched Google Voice ACTION_DIAL for \"$number\"")
            VoiceClickAccessibilityService.requestScan("handoff_launched")
            true
        } catch (t: Throwable) {
            BridgeState.logError("Failed to launch Google Voice ACTION_DIAL for \"$number\"", t)
            false
        }
    }

    private fun dispatchToGoogleVoice(appContext: Context, number: String) {
        val pm = appContext.getSystemService(PowerManager::class.java)
        val km = appContext.getSystemService(KeyguardManager::class.java)
        val isInteractive = pm?.isInteractive ?: true
        val isKeyguardLocked = km?.isKeyguardLocked == true
        val canOverlay = Settings.canDrawOverlays(appContext)
        BridgeState.log(
            "Dispatching handoff (screenOn=$isInteractive, keyguardLocked=$isKeyguardLocked, overlay=$canOverlay)",
        )

        if (!isInteractive || isKeyguardLocked) {
            val trampolineIntent = WakeTrampolineActivity.createIntent(appContext, number, 0L)
            try {
                appContext.startActivity(trampolineIntent)
                BridgeState.log("Started WakeTrampolineActivity to wake/unlock and dial \"$number\"")
                return
            } catch (t: Throwable) {
                BridgeState.logWarn("WakeTrampolineActivity launch failed, falling back to direct dial", t)
            }
        }

        launchGoogleVoiceDialer(appContext, number)
    }

    @Suppress("DEPRECATION")
    private fun acquireWakeLockIfNeeded(appContext: Context) {
        val pm = appContext.getSystemService(PowerManager::class.java) ?: return
        try {
            val flags = if (!pm.isInteractive) {
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
            } else {
                PowerManager.PARTIAL_WAKE_LOCK
            }
            val wl = pm.newWakeLock(flags, "BridgerHub:HandoffWake")
            wl.setReferenceCounted(false)
            wl.acquire(5_000L)
            BridgeState.log("Acquired wake lock (screenWasOn=${pm.isInteractive})")
        } catch (t: Throwable) {
            BridgeState.logWarn("Could not acquire wake lock", t)
        }
    }
}
