package com.local.bridgerhub

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

class SystemStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        BridgeState.init(context)

        when (action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                BridgeState.log("Device booted: re-registering PhoneAccount and refreshing widget")
                PhoneAccountRegistrar.register(context)
                VoicemailFlashController.syncState(context)
                HealthAlertMonitor.evaluate(context)
                BridgeStatusWidgetProvider.refreshAll(context)
            }

            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                val deviceName = if (
                    context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                ) {
                    try {
                        device?.name
                    } catch (_: SecurityException) {
                        null
                    }
                } else {
                    null
                }
                if (!deviceName.isNullOrBlank()) {
                    BridgeState.setLastBtDeviceName(context, deviceName)
                }
                val stateLabel = when (state) {
                    BluetoothProfile.STATE_CONNECTED -> "CONNECTED"
                    BluetoothProfile.STATE_CONNECTING -> "CONNECTING"
                    BluetoothProfile.STATE_DISCONNECTING -> "DISCONNECTING"
                    else -> "DISCONNECTED"
                }
                BridgeState.log("Bluetooth HFP $stateLabel${deviceName?.let { " ($it)" }.orEmpty()}")
                HealthAlertMonitor.evaluate(context)
                BridgeState.notifyStatusChanged()
                BridgeStatusWidgetProvider.refreshAll(context)
            }

            BluetoothAdapter.ACTION_STATE_CHANGED -> {
                HealthAlertMonitor.evaluate(context)
                BridgeState.notifyStatusChanged()
                BridgeStatusWidgetProvider.refreshAll(context)
            }
        }
    }
}
