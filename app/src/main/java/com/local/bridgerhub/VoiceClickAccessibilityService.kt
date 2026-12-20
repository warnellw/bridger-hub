package com.local.bridgerhub

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class VoiceClickAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastLoggedSignature: String? = null
    private var lastLoggedAtMs: Long = 0L
    private var lastDrawerDismissedHandoffMs: Long = 0L

    private val retryScanRunnable = object : Runnable {
        override fun run() {
            if (BridgeState.getReadyPendingHandoff() == null) return
            val clicked = scanAndClickIfReady("retry_poll")
            if (!clicked && BridgeState.getReadyPendingHandoff() != null) {
                mainHandler.postDelayed(this, SCAN_RETRY_INTERVAL_MS)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        BridgeState.init(applicationContext)
        instance = this
        isConnected = true
        BridgeState.log("AccessibilityService connected (scoped to ${BridgeState.GOOGLE_VOICE_PACKAGE})")
        BridgeStatusWidgetProvider.refreshAll(applicationContext)
    }

    override fun onInterrupt() {
        BridgeState.logWarn("AccessibilityService interrupted")
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(retryScanRunnable)
        isConnected = false
        if (instance === this) {
            instance = null
        }
        BridgeState.log("AccessibilityService destroyed")
        BridgeStatusWidgetProvider.refreshAll(applicationContext)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        if (pkg != BridgeState.GOOGLE_VOICE_PACKAGE) return
        if (BridgeState.getReadyPendingHandoff() == null) return

        val eventName = AccessibilityEvent.eventTypeToString(event.eventType)
        val clicked = scanAndClickIfReady(eventName)
        if (!clicked && BridgeState.getReadyPendingHandoff() != null) {
            scheduleRetryScan()
        }
    }

    private fun scheduleRetryScan() {
        mainHandler.removeCallbacks(retryScanRunnable)
        mainHandler.postDelayed(retryScanRunnable, SCAN_RETRY_INTERVAL_MS)
    }

    private fun scanAndClickIfReady(trigger: String): Boolean {
        val pending = BridgeState.getReadyPendingHandoff() ?: return false

        val root = findGoogleVoiceRoot()
        if (root == null) {
            if (trigger != "retry_poll") {
                BridgeState.log("A11y [$trigger] waiting for Google Voice window...")
            }
            return false
        }

        // Require the Google Voice dialpad number field to be present AND populated with our target
        // digits before clicking. This guarantees we never click a Recent Calls quick-call icon
        // while Google Voice is still transitioning from its home screen to the dialpad.
        val dialedFieldText = findDialedNumberText(root) ?: findMatchingEditText(root, pending.number)
        if (dialedFieldText == null) {
            if (trigger != "retry_poll") {
                BridgeState.log("A11y [$trigger] waiting for Google Voice dialpad to open...")
            }
            return false
        }
        if (!digitsMatch(dialedFieldText, pending.number)) {
            BridgeState.log(
                "A11y [$trigger] waiting for dialed_number=\"$dialedFieldText\" to match \"${pending.number}\"",
            )
            return false
        }

        val candidates = mutableListOf<ScoredCandidate>()
        val clickableSummaries = mutableListOf<String>()
        collectNodes(root, candidates, clickableSummaries)

        logClickableSnapshot(trigger, pending.number, dialedFieldText, clickableSummaries)

        val best = candidates.maxByOrNull { it.score }
        if (best == null) {
            if (isNavigationDrawerOpen(root) && lastDrawerDismissedHandoffMs != pending.createdAtElapsedMs) {
                lastDrawerDismissedHandoffMs = pending.createdAtElapsedMs
                BridgeState.log("A11y [$trigger] Google Voice nav drawer is open over dialpad; dismissing with BACK")
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            return false
        }
        val clickableTarget = findClickableAncestorOrSelf(best.node)
        if (clickableTarget == null) {
            BridgeState.logWarn("Matched call node (${best.summary}) has no clickable ancestor")
            return false
        }

        // Consume handoff BEFORE clicking to prevent double-taps from rapid window content updates.
        val consumed = BridgeState.consumePendingHandoff() ?: return false
        mainHandler.removeCallbacks(retryScanRunnable)
        val clicked = clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        BridgeState.log(
            "A11y ACTION_CLICK result=$clicked for \"${consumed.number}\" (dialedField=\"$dialedFieldText\") -> score=${best.score} ${best.summary}",
        )
        return clicked
    }

    private fun findGoogleVoiceRoot(): AccessibilityNodeInfo? {
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() == BridgeState.GOOGLE_VOICE_PACKAGE) {
            return active
        }
        val windowList = windows ?: return null
        for (window in windowList) {
            val root = window.root ?: continue
            if (root.packageName?.toString() == BridgeState.GOOGLE_VOICE_PACKAGE) {
                return root
            }
        }
        return null
    }

    private fun findDialedNumberText(root: AccessibilityNodeInfo): String? {
        val matches = root.findAccessibilityNodeInfosByViewId(DIALED_NUMBER_VIEW_ID)
        val node = matches?.firstOrNull { it.isVisibleToUser } ?: return null
        return node.text?.toString()?.trim()
    }

    private fun isNavigationDrawerOpen(root: AccessibilityNodeInfo): Boolean {
        val settingsItem = root.findAccessibilityNodeInfosByViewId(
            "com.google.android.apps.googlevoice:id/voice_drawer_item_menu_settings",
        )
        if (!settingsItem.isNullOrEmpty() && settingsItem.any { it.isVisibleToUser }) {
            return true
        }
        val upgradeItem = root.findAccessibilityNodeInfosByViewId(
            "com.google.android.apps.googlevoice:id/upgrade_drawer_button",
        )
        return !upgradeItem.isNullOrEmpty() && upgradeItem.any { it.isVisibleToUser }
    }

    private fun findMatchingEditText(node: AccessibilityNodeInfo, expectedNumber: String): String? {
        if (!node.isVisibleToUser) return null
        val className = node.className?.toString().orEmpty()
        val idLower = node.viewIdResourceName.orEmpty().substringAfterLast('/').lowercase()
        if (className.endsWith("EditText") && idLower != "toolbar" && !idLower.contains("search")) {
            val text = node.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty() && digitsMatch(text, expectedNumber)) {
                return text
            }
        }
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            val found = findMatchingEditText(child, expectedNumber)
            if (found != null) return found
        }
        return null
    }

    private fun digitsMatch(displayed: String, expected: String): Boolean {
        val displayedDigits = displayed.filter { it.isDigit() }
        val expectedDigits = expected.filter { it.isDigit() }
        if (expectedDigits.isEmpty()) return displayed.isNotBlank()
        if (displayedDigits.isEmpty()) return false
        return displayedDigits == expectedDigits ||
            displayedDigits.endsWith(expectedDigits) ||
            expectedDigits.endsWith(displayedDigits)
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo,
        candidates: MutableList<ScoredCandidate>,
        clickableSummaries: MutableList<String>,
    ) {
        if (!node.isVisibleToUser) return

        val viewId = node.viewIdResourceName.orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val text = node.text?.toString()?.trim().orEmpty()
        val className = node.className?.toString()?.substringAfterLast('.').orEmpty()

        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val onScreen = bounds.right > 0 && bounds.bottom > 0 && bounds.width() > 0 && bounds.height() > 0

        if (node.isClickable && onScreen) {
            val combinedChildText = if (desc.isEmpty() && text.isEmpty()) gatherDescendantText(node) else ""
            val summary = buildString {
                append(className)
                if (viewId.isNotEmpty()) append(" id=").append(viewId.substringAfterLast('/'))
                if (desc.isNotEmpty()) append(" desc=\"").append(desc).append('"')
                if (text.isNotEmpty()) append(" text=\"").append(text).append('"')
                if (combinedChildText.isNotEmpty()) append(" childText=\"").append(combinedChildText).append('"')
                append(" enabled=").append(node.isEnabled)
                append(" selected=").append(node.isSelected)
                append(" bounds=").append(bounds.toShortString())
            }
            clickableSummaries.add(summary)

            val score = scoreCallButton(
                node = node,
                viewId = viewId,
                desc = desc,
                text = text.ifEmpty { combinedChildText },
            )
            if (score > 0) {
                candidates.add(ScoredCandidate(node, score, summary))
            }
        } else if (onScreen) {
            val score = scoreCallButton(node = node, viewId = viewId, desc = desc, text = text)
            if (score > 0 && findClickableAncestorOrSelf(node) != null) {
                val summary = "$className id=${viewId.substringAfterLast('/')} desc=\"$desc\" text=\"$text\" bounds=${bounds.toShortString()}"
                candidates.add(ScoredCandidate(node, score - 5, summary))
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            collectNodes(child, candidates, clickableSummaries)
        }
    }

    private fun gatherDescendantText(node: AccessibilityNodeInfo): String {
        val parts = mutableListOf<String>()
        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = node.getChild(i) ?: continue
            val t = child.contentDescription?.toString()?.trim().orEmpty()
                .ifEmpty { child.text?.toString()?.trim().orEmpty() }
            if (t.isNotEmpty()) {
                parts.add(t)
            }
        }
        return parts.joinToString(" ")
    }

    private fun scoreCallButton(
        node: AccessibilityNodeInfo,
        viewId: String,
        desc: String,
        text: String,
    ): Int {
        if (!node.isEnabled) return 0
        if (node.isSelected) return 0

        val idLower = viewId.substringAfterLast('/').lowercase()
        val descLower = desc.lowercase()
        val textLower = text.lowercase()

        // Explicitly reject Recent Calls quick-call buttons, home-screen "Place a call" FAB,
        // navigation tabs, avatars, and keypad utility buttons.
        if (idLower.contains("quick_call") ||
            idLower.contains("call_avatar") ||
            idLower.contains("tab") ||
            idLower.contains("navigation") ||
            idLower.contains("bottom_bar") ||
            idLower == "fab"
        ) {
            return 0
        }

        val excludedTerms = listOf(
            "calls",
            "place a call",
            "call history",
            "call log",
            "call settings",
            "voicemail",
            "messages",
            "contacts",
            "keypad",
            "dialpad",
            "backspace",
            "delete",
            "clear",
            "back",
            "navigate up",
            "close",
            "cancel",
        )
        if (descLower in excludedTerms || textLower in excludedTerms) return 0

        var score = 0

        // Verified live Google Voice dialpad Call button: id="call_button", content-desc="Place call".
        if (idLower == "call_button") {
            score += 200
        } else if (idLower == "dialpad_call_button" ||
            idLower == "dial_button" ||
            idLower == "place_call_button" ||
            idLower == "make_call_button" ||
            idLower == "call_fab" ||
            idLower == "fab_call"
        ) {
            score += 100
        }

        if (descLower == "place call" || descLower == "call" || descLower == "dial") {
            score += 100
        }

        if (textLower == "place call" || textLower == "call" || textLower == "dial") {
            score += 60
        }

        return score
    }

    private fun findClickableAncestorOrSelf(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable && current.isEnabled) {
                return current
            }
            current = current.parent
            depth++
        }
        return null
    }

    private fun logClickableSnapshot(
        trigger: String,
        number: String,
        dialedField: String,
        summaries: List<String>,
    ) {
        val signature = summaries.joinToString("|")
        val now = SystemClock.elapsedRealtime()
        if (signature == lastLoggedSignature && (now - lastLoggedAtMs) < 500L) {
            return
        }
        lastLoggedSignature = signature
        lastLoggedAtMs = now

        BridgeState.log(
            "A11y [$trigger] pending=\"$number\" dialedField=\"$dialedField\" clickableNodes=${summaries.size}",
        )
        for (summary in summaries) {
            BridgeState.log("  node: $summary")
        }
    }

    private data class ScoredCandidate(
        val node: AccessibilityNodeInfo,
        val score: Int,
        val summary: String,
    )

    companion object {
        private const val DIALED_NUMBER_VIEW_ID = "com.google.android.apps.googlevoice:id/dialed_number"
        private const val SCAN_RETRY_INTERVAL_MS = 150L

        @Volatile
        var isConnected: Boolean = false

        @Volatile
        private var instance: VoiceClickAccessibilityService? = null

        fun requestScan(reason: String) {
            val svc = instance ?: return
            svc.mainHandler.post {
                if (!svc.scanAndClickIfReady(reason) && BridgeState.getReadyPendingHandoff() != null) {
                    svc.scheduleRetryScan()
                }
            }
        }
    }
}
