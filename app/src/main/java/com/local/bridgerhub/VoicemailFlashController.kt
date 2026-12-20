package com.local.bridgerhub

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlin.math.roundToInt

/**
 * Controls the Pixel's rear flash LED with hardware brightness dimming (API 33+ torch strength),
 * configurable repeat interval, and selectable pulse patterns for unread Google Voice voicemails.
 */
object VoicemailFlashController {
    private val handler = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var running = false
    private var cachedCameraId: String? = null
    private var cachedMaxStrength: Int = 1

    private val nightRecheckRunnable = object : Runnable {
        override fun run() {
            val ctx = appContext ?: return
            syncState(ctx)
        }
    }

    private val cycleRunnable = object : Runnable {
        override fun run() {
            val ctx = appContext ?: return
            if (!running || !BridgeState.isVoicemailFlashEnabled(ctx) || BridgeState.getVoicemailInfo(ctx).count <= 0) {
                stop()
                return
            }
            if (BridgeState.isCurrentlyInNightMode(ctx) && BridgeState.isHubNightPauseAlerts(ctx)) {
                syncState(ctx)
                return
            }
            val pattern = BridgeState.getVoicemailFlashPattern(ctx)
            val brightnessPct = BridgeState.getVoicemailFlashBrightnessPct(ctx)
            val intervalMs = BridgeState.getVoicemailFlashIntervalMs(ctx)

            playPatternOnce(ctx, pattern, brightnessPct) {
                if (running) {
                    handler.postDelayed(this, intervalMs)
                }
            }
        }
    }

    fun getMaxStrengthLevel(context: Context): Int {
        ensureCameraInfo(context.applicationContext)
        return cachedMaxStrength
    }

    fun resolveStrengthLevel(context: Context, brightnessPct: Int): Int {
        val max = getMaxStrengthLevel(context)
        if (max <= 1) return 1
        val clamped = brightnessPct.coerceIn(1, 100)
        return (1 + ((clamped - 1) * (max - 1) / 99.0)).roundToInt().coerceIn(1, max)
    }

    fun syncState(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        ensureCameraInfo(ctx)
        val hasPendingFlash = BridgeState.isVoicemailFlashEnabled(ctx) && BridgeState.getVoicemailInfo(ctx).count > 0
        val pausedForNight = BridgeState.isCurrentlyInNightMode(ctx) && BridgeState.isHubNightPauseAlerts(ctx)
        val shouldRun = hasPendingFlash && !pausedForNight
        if (shouldRun) {
            handler.removeCallbacks(nightRecheckRunnable)
            if (!running) {
                running = true
                handler.removeCallbacksAndMessages(null)
                handler.post(cycleRunnable)
            }
        } else {
            if (running) {
                stop()
            } else {
                handler.removeCallbacks(nightRecheckRunnable)
            }
            if (hasPendingFlash && pausedForNight) {
                handler.postDelayed(nightRecheckRunnable, NIGHT_RECHECK_INTERVAL_MS)
            }
        }
    }

    fun restartIfRunning(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (running) {
            handler.removeCallbacksAndMessages(null)
            setTorchOff(ctx)
            handler.post(cycleRunnable)
        }
    }

    fun previewCurrentSettings(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        ensureCameraInfo(ctx)
        val wasRunning = running
        handler.removeCallbacksAndMessages(null)
        setTorchOff(ctx)

        val pattern = BridgeState.getVoicemailFlashPattern(ctx)
        val brightnessPct = BridgeState.getVoicemailFlashBrightnessPct(ctx)
        val intervalMs = BridgeState.getVoicemailFlashIntervalMs(ctx)

        playPatternOnce(ctx, pattern, brightnessPct) {
            if (wasRunning && running) {
                handler.postDelayed(cycleRunnable, intervalMs)
            }
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacksAndMessages(null)
        appContext?.let { setTorchOff(it) }
    }

    private fun playPatternOnce(
        context: Context,
        pattern: VoicemailFlashPattern,
        brightnessPct: Int,
        onComplete: () -> Unit,
    ) {
        val targetLevel = resolveStrengthLevel(context, brightnessPct)
        when (pattern) {
            VoicemailFlashPattern.BLINK -> {
                setTorchLevel(context, targetLevel)
                handler.postDelayed(
                    {
                        setTorchOff(context)
                        onComplete()
                    },
                    90L,
                )
            }

            VoicemailFlashPattern.DOUBLE -> {
                setTorchLevel(context, targetLevel)
                handler.postDelayed({ setTorchOff(context) }, 80L)
                handler.postDelayed({ setTorchLevel(context, targetLevel) }, 200L)
                handler.postDelayed(
                    {
                        setTorchOff(context)
                        onComplete()
                    },
                    280L,
                )
            }

            VoicemailFlashPattern.SLOW_PULSE -> {
                playBreathingRamp(
                    context = context,
                    targetLevel = targetLevel,
                    halfDurationMs = 650L,
                    onComplete = onComplete,
                )
            }

            VoicemailFlashPattern.FAST_PULSE -> {
                playBreathingRamp(
                    context = context,
                    targetLevel = targetLevel,
                    halfDurationMs = 240L,
                    onComplete = onComplete,
                )
            }
        }
    }

    private fun playBreathingRamp(
        context: Context,
        targetLevel: Int,
        halfDurationMs: Long,
        onComplete: () -> Unit,
    ) {
        if (cachedMaxStrength <= 1 || targetLevel <= 1) {
            setTorchLevel(context, targetLevel)
            handler.postDelayed(
                {
                    setTorchOff(context)
                    onComplete()
                },
                halfDurationMs,
            )
            return
        }

        val stepsPerHalf = targetLevel.coerceAtMost(10)
        val stepDelayMs = (halfDurationMs / stepsPerHalf).coerceAtLeast(25L)
        val schedule = mutableListOf<Int>()
        for (i in 1..stepsPerHalf) {
            val lvl = (1 + ((i.toDouble() / stepsPerHalf) * (targetLevel - 1))).roundToInt().coerceIn(1, targetLevel)
            schedule.add(lvl)
        }
        for (i in (stepsPerHalf - 1) downTo 1) {
            val lvl = (1 + ((i.toDouble() / stepsPerHalf) * (targetLevel - 1))).roundToInt().coerceIn(1, targetLevel)
            schedule.add(lvl)
        }

        var offsetMs = 0L
        for (lvl in schedule) {
            val delay = offsetMs
            handler.postDelayed({ setTorchLevel(context, lvl) }, delay)
            offsetMs += stepDelayMs
        }
        handler.postDelayed(
            {
                setTorchOff(context)
                onComplete()
            },
            offsetMs,
        )
    }

    private fun setTorchLevel(context: Context, level: Int) {
        try {
            val cm = context.getSystemService(CameraManager::class.java) ?: return
            ensureCameraInfo(context)
            val cameraId = cachedCameraId ?: return
            if (cachedMaxStrength > 1) {
                cm.turnOnTorchWithStrengthLevel(cameraId, level.coerceIn(1, cachedMaxStrength))
            } else {
                cm.setTorchMode(cameraId, true)
            }
        } catch (t: Throwable) {
            BridgeState.logWarn("Unable to set torch level=$level", t)
        }
    }

    private fun setTorchOff(context: Context) {
        try {
            val cm = context.getSystemService(CameraManager::class.java) ?: return
            ensureCameraInfo(context)
            val cameraId = cachedCameraId ?: return
            cm.setTorchMode(cameraId, false)
        } catch (_: Throwable) {
            // Ignore errors turning torch off
        }
    }

    private fun ensureCameraInfo(context: Context) {
        if (cachedCameraId != null) return
        try {
            val cm = context.getSystemService(CameraManager::class.java) ?: return
            var chosenId: String? = null
            var chosenMax = 1
            for (id in cm.cameraIdList) {
                val chars = cm.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                val lensFacing = chars.get(CameraCharacteristics.LENS_FACING)
                val maxLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
                if (chosenId == null || lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                    chosenId = id
                    chosenMax = maxLevel.coerceAtLeast(1)
                    if (lensFacing == CameraCharacteristics.LENS_FACING_BACK) break
                }
            }
            cachedCameraId = chosenId
            cachedMaxStrength = chosenMax
        } catch (t: Throwable) {
            BridgeState.logWarn("Unable to inspect camera flash characteristics", t)
        }
    }

    private const val NIGHT_RECHECK_INTERVAL_MS = 60_000L
}
