package com.local.bridgerhub

import android.service.dreams.DreamService

/**
 * Android built-in Screen Saver (DreamService) that automatically displays the AMOLED Nest Hub
 * clock, weather, missed calls, and voicemail indicator while the Pixel 6a is plugged in.
 */
class BridgeDreamService : DreamService() {
    private var host: HubDisplayHost? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true

        val h = HubDisplayHost(
            context = this,
            window = window,
            onExitRequested = { finish() },
        )
        host = h
        setContentView(h.container)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        host?.start()
    }

    override fun onDreamingStopped() {
        host?.stop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        host?.destroy()
        host = null
        super.onDetachedFromWindow()
    }
}
