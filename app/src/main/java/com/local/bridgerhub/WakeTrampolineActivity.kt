package com.local.bridgerhub

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicBoolean

class WakeTrampolineActivity : Activity() {
    private val launched = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var delayedLaunchRunnable: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTurnScreenOn(true)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val number = intent?.getStringExtra(EXTRA_NUMBER)?.trim().orEmpty()
        val targetLaunchElapsedMs = intent?.getLongExtra(EXTRA_TARGET_LAUNCH_ELAPSED_MS, 0L) ?: 0L
        val km = getSystemService(KeyguardManager::class.java)
        val keyguardLocked = km?.isKeyguardLocked == true
        val keyguardSecure = km?.isKeyguardSecure == true
        BridgeState.log(
            "WakeTrampolineActivity onCreate (number=\"$number\", keyguardLocked=$keyguardLocked, secure=$keyguardSecure)",
        )

        if (number.isEmpty()) {
            finish()
            return
        }

        if (keyguardLocked && !keyguardSecure) {
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        BridgeState.log("Keyguard dismissed cleanly")
                        scheduleLaunch(number, targetLaunchElapsedMs)
                    }

                    override fun onDismissError() {
                        BridgeState.logWarn("Keyguard dismiss error; launching Google Voice anyway")
                        scheduleLaunch(number, targetLaunchElapsedMs)
                    }

                    override fun onDismissCancelled() {
                        BridgeState.logWarn("Keyguard dismiss cancelled; launching Google Voice anyway")
                        scheduleLaunch(number, targetLaunchElapsedMs)
                    }
                },
            )
        } else {
            scheduleLaunch(number, targetLaunchElapsedMs)
        }
    }

    override fun onDestroy() {
        delayedLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
        delayedLaunchRunnable = null
        super.onDestroy()
    }

    private fun scheduleLaunch(number: String, targetLaunchElapsedMs: Long) {
        val remainingMs = (targetLaunchElapsedMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        if (remainingMs == 0L) {
            launchAndFinish(number)
            return
        }
        val r = Runnable { launchAndFinish(number) }
        delayedLaunchRunnable = r
        mainHandler.postDelayed(r, remainingMs)
    }

    private fun launchAndFinish(number: String) {
        if (!launched.compareAndSet(false, true)) return
        HandoffCoordinator.launchGoogleVoiceDialer(this, number)
        finish()
    }

    companion object {
        private const val EXTRA_NUMBER = "extra_number"
        private const val EXTRA_TARGET_LAUNCH_ELAPSED_MS = "extra_target_launch_elapsed_ms"

        fun createIntent(context: Context, number: String, targetLaunchElapsedMs: Long): Intent {
            return Intent(context, WakeTrampolineActivity::class.java).apply {
                putExtra(EXTRA_NUMBER, number)
                putExtra(EXTRA_TARGET_LAUNCH_ELAPSED_MS, targetLaunchElapsedMs)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
                )
            }
        }
    }
}
