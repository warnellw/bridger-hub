package com.local.bridgerhub

import android.app.Notification
import android.app.Person
import android.net.Uri
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class VoicemailNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        BridgeState.init(applicationContext)
        instance = this
        isConnected = true
        BridgeState.log("NotificationListener connected (watching Google Voice voicemails & missed calls)")
        syncGoogleVoiceAlerts("connected")
    }

    override fun onListenerDisconnected() {
        isConnected = false
        if (instance === this) {
            instance = null
        }
        BridgeState.log("NotificationListener disconnected")
        BridgeStatusWidgetProvider.refreshAll(applicationContext)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn?.packageName != BridgeState.GOOGLE_VOICE_PACKAGE) return
        BridgeState.init(applicationContext)
        syncGoogleVoiceAlerts("posted")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn?.packageName != BridgeState.GOOGLE_VOICE_PACKAGE) return
        BridgeState.init(applicationContext)
        syncGoogleVoiceAlerts("removed")
    }

    private fun syncGoogleVoiceAlerts(reason: String) {
        val active = try {
            activeNotifications ?: emptyArray()
        } catch (t: Throwable) {
            BridgeState.logWarn("Unable to read active notifications", t)
            return
        }

        val gvActive = active.filter { it.packageName == BridgeState.GOOGLE_VOICE_PACKAGE }

        // 1. Sync Voicemails (Google Voice channel "1VM" / "*VM" or text mentioning voicemail)
        val rawVoicemails = gvActive.filter { isVoicemailNotification(it) }
        val nonSummaryVm = rawVoicemails.filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
        val effectiveVm = (if (nonSummaryVm.isNotEmpty()) nonSummaryVm else rawVoicemails)
            .sortedByDescending { it.postTime }

        val vmItems = effectiveVm.map { toAlertItem(it) }
        BridgeState.setVoicemailItems(applicationContext, vmItems)

        val vmCount = vmItems.size
        val latestVm = vmItems.firstOrNull()
        val vmPreview = latestVm?.let { buildCompactPreview(it) }.orEmpty()
        val vmTs = latestVm?.timestampMs ?: 0L

        val prevVm = BridgeState.getVoicemailInfo(applicationContext)
        BridgeState.setVoicemailInfo(
            context = applicationContext,
            count = vmCount,
            preview = vmPreview,
            timestampMs = vmTs,
        )
        if (prevVm.count != vmCount || prevVm.preview != vmPreview) {
            BridgeState.log(
                "Voicemail status ($reason): count=$vmCount${if (vmPreview.isNotEmpty()) " preview=\"$vmPreview\"" else ""}",
            )
        }

        // 2. Sync Missed Calls (Google Voice channel "1MISSED_CALL" / "*MISSED_CALL" or text mentioning missed call)
        val rawMissed = gvActive.filter { isMissedCallNotification(it) }
        val nonSummaryMissed = rawMissed.filter { (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0 }
        val effectiveMissed = (if (nonSummaryMissed.isNotEmpty()) nonSummaryMissed else rawMissed)
            .sortedByDescending { it.postTime }

        val missedItems = effectiveMissed.map { toAlertItem(it) }
        BridgeState.setMissedCallItems(applicationContext, missedItems)

        val missedCount = missedItems.size
        val latestMissed = missedItems.firstOrNull()
        val missedPreview = latestMissed?.let { buildCompactPreview(it) }.orEmpty()
        val missedTs = latestMissed?.timestampMs ?: 0L

        val prevMissed = BridgeState.getMissedCallInfo(applicationContext)
        BridgeState.setMissedCallInfo(
            context = applicationContext,
            count = missedCount,
            preview = missedPreview,
            timestampMs = missedTs,
        )
        if (prevMissed.count != missedCount || prevMissed.preview != missedPreview) {
            BridgeState.log(
                "Missed call status ($reason): count=$missedCount${if (missedPreview.isNotEmpty()) " preview=\"$missedPreview\"" else ""}",
            )
        }

        VoicemailFlashController.syncState(applicationContext)
        BridgeStatusWidgetProvider.refreshAll(applicationContext)
    }

    private fun toAlertItem(sbn: StatusBarNotification): AlertItem {
        val extras = sbn.notification?.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifEmpty { text }
        val phone = extractPhoneNumber(sbn, "$title $body")
        return AlertItem(
            key = sbn.key.orEmpty(),
            title = title.ifEmpty { "Google Voice" },
            body = body,
            phoneNumber = phone,
            timestampMs = sbn.postTime,
        )
    }

    private fun buildCompactPreview(item: AlertItem): String {
        val cleanTitle = item.title
            .replace(Regex("^(New )?voicemail( from)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^Missed call( from)?\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
        return cleanTitle.ifEmpty { item.title }.take(60)
    }

    private fun extractPhoneNumber(sbn: StatusBarNotification, fallbackText: String): String? {
        val extras = sbn.notification?.extras
        if (extras != null) {
            val people = extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java)
            if (!people.isNullOrEmpty()) {
                for (person in people) {
                    val uriStr = person.uri ?: continue
                    if (uriStr.startsWith("tel:", ignoreCase = true)) {
                        val number = Uri.parse(uriStr).schemeSpecificPart?.trim().orEmpty()
                        if (number.any { it.isDigit() }) return number
                    }
                }
            }
        }
        val match = PHONE_REGEX.find(fallbackText)?.value?.trim().orEmpty()
        val digits = match.filter { it.isDigit() }
        return if (digits.length >= 7) match else null
    }

    private fun isVoicemailNotification(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        val channelId = n.channelId.orEmpty()
        if (channelId.endsWith("VM", ignoreCase = true) ||
            channelId.contains("voicemail", ignoreCase = true)
        ) {
            return true
        }
        val extras = n.extras ?: return false
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val combined = "$title $text $subText".lowercase()
        return combined.contains("voicemail")
    }

    private fun isMissedCallNotification(sbn: StatusBarNotification): Boolean {
        val n = sbn.notification ?: return false
        val channelId = n.channelId.orEmpty()
        if (channelId.endsWith("MISSED_CALL", ignoreCase = true) ||
            channelId.contains("missed_call", ignoreCase = true)
        ) {
            return true
        }
        val extras = n.extras ?: return false
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val combined = "$title $text $subText".lowercase()
        return combined.contains("missed call")
    }

    companion object {
        private val PHONE_REGEX = Regex("""(\+?1[\s.-]?)?(\(?\d{3}\)?[\s.-]?\d{3}[\s.-]?\d{4})""")

        @Volatile
        var isConnected: Boolean = false

        @Volatile
        private var instance: VoicemailNotificationListener? = null

        fun dismissNotification(key: String): Boolean {
            if (key.isBlank()) return false
            val svc = instance ?: return false
            return try {
                svc.cancelNotification(key)
                true
            } catch (t: Throwable) {
                BridgeState.logWarn("Failed to dismiss notification $key", t)
                false
            }
        }

        fun dismissAll(keys: List<String>) {
            val svc = instance ?: return
            for (key in keys) {
                if (key.isBlank()) continue
                try {
                    svc.cancelNotification(key)
                } catch (_: Throwable) {
                    // Continue dismissing remaining keys
                }
            }
        }
    }
}
