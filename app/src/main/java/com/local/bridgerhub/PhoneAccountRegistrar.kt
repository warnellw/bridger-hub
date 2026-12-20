package com.local.bridgerhub

import android.content.ComponentName
import android.content.Context
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager

object PhoneAccountRegistrar {
    private const val ACCOUNT_ID = "bridger_hub_account"

    fun getHandle(context: Context): PhoneAccountHandle {
        val component = ComponentName(context.applicationContext, BridgeConnectionService::class.java)
        return PhoneAccountHandle(component, ACCOUNT_ID)
    }

    fun register(context: Context): Boolean {
        val appContext = context.applicationContext
        val telecomManager = appContext.getSystemService(TelecomManager::class.java)
        if (telecomManager == null) {
            BridgeState.logError("TelecomManager unavailable")
            return false
        }

        val handle = getHandle(appContext)
        val account = PhoneAccount.builder(handle, appContext.getString(R.string.phone_account_label))
            .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
            .setSupportedUriSchemes(listOf(PhoneAccount.SCHEME_TEL))
            .setShortDescription("Bridges Bluetooth HFP dials to Google Voice")
            .build()

        return try {
            telecomManager.registerPhoneAccount(account)
            val enabled = isEnabled(appContext)
            BridgeState.log("PhoneAccount registered (CAPABILITY_CALL_PROVIDER, enabled=$enabled)")
            true
        } catch (t: Throwable) {
            BridgeState.logError("Failed to register PhoneAccount", t)
            false
        }
    }

    fun isEnabled(context: Context): Boolean {
        val appContext = context.applicationContext
        val telecomManager = appContext.getSystemService(TelecomManager::class.java) ?: return false
        return try {
            telecomManager.getPhoneAccount(getHandle(appContext))?.isEnabled == true
        } catch (se: SecurityException) {
            BridgeState.logWarn("Unable to query PhoneAccount enabled status", se)
            false
        }
    }
}
