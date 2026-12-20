package com.local.bridgerhub

import android.content.Context
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.Window
import android.widget.FrameLayout

/**
 * Responsive container that automatically switches between [R.layout.view_hub_portrait] and
 * [R.layout.view_hub_landscape] based on actual measured pixel dimensions (width > height).
 * Works reliably in both Activity and Android DreamService windows across live rotations.
 */
class HubDisplayHost(
    private val context: Context,
    private val window: Window?,
    private val onExitRequested: () -> Unit,
) {
    val container: FrameLayout = FrameLayout(context).apply {
        setBackgroundColor(Color.BLACK)
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }

    private var currentLandscape: Boolean? = null
    private var controller: HubDisplayController? = null
    private var active = false

    private val layoutListener = View.OnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
        val width = right - left
        val height = bottom - top
        if (width > 0 && height > 0) {
            val isLandscape = width > height
            if (currentLandscape != isLandscape) {
                container.post { mountForOrientation(isLandscape) }
            }
        }
    }

    init {
        container.addOnLayoutChangeListener(layoutListener)
        val dm = context.resources.displayMetrics
        mountForOrientation(dm.widthPixels > dm.heightPixels)
    }

    fun start() {
        active = true
        controller?.start()
    }

    fun stop() {
        active = false
        controller?.stop()
    }

    fun destroy() {
        active = false
        container.removeOnLayoutChangeListener(layoutListener)
        controller?.stop()
        controller = null
    }

    private fun mountForOrientation(isLandscape: Boolean) {
        if (currentLandscape == isLandscape && controller != null) return
        currentLandscape = isLandscape

        controller?.stop()
        controller = null
        container.removeAllViews()

        val layoutRes = if (isLandscape) R.layout.view_hub_landscape else R.layout.view_hub_portrait
        val child = LayoutInflater.from(context).inflate(layoutRes, container, false)
        container.addView(child)

        val newController = HubDisplayController(
            context = context,
            rootView = child,
            window = window,
            onExitRequested = onExitRequested,
        )
        controller = newController
        if (active) {
            newController.start()
        }
    }
}
