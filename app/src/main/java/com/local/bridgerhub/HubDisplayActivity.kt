package com.local.bridgerhub

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager

class HubDisplayActivity : Activity() {
    private var host: HubDisplayHost? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val h = HubDisplayHost(
            context = this,
            window = window,
            onExitRequested = { finish() },
        )
        host = h
        setContentView(h.container)
    }

    override fun onResume() {
        super.onResume()
        host?.start()
    }

    override fun onPause() {
        host?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        host?.destroy()
        host = null
        super.onDestroy()
    }
}
