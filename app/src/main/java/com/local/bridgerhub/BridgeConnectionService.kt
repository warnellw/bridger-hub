package com.local.bridgerhub

import android.os.Handler
import android.os.Looper
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccountHandle
import java.util.concurrent.atomic.AtomicBoolean

class BridgeConnectionService : ConnectionService() {
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreateOutgoingConnection(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ): Connection {
        BridgeState.init(applicationContext)
        val address = request?.address
        val number = address?.schemeSpecificPart?.trim().orEmpty()
        BridgeState.log(
            "Telecom onCreateOutgoingConnection: address=$address extracted=\"$number\" account=${connectionManagerPhoneAccount?.id}",
        )

        if (number.isEmpty()) {
            BridgeState.logWarn("Telecom outgoing request had empty number; failing dummy connection")
            return Connection.createFailedConnection(
                DisconnectCause(DisconnectCause.ERROR, "Empty phone number"),
            )
        }

        HandoffCoordinator.initiateHandoff(applicationContext, number, source = "Telecom")

        val dummyConnection = BridgeDummyConnection(number)
        // Post disconnect + destroy on the next looper tick so ConnectionService finishes
        // attaching its Telecom adapter before we release the call and Bluetooth SCO channel.
        mainHandler.post {
            dummyConnection.disconnectAndDestroy("handoff_complete")
        }
        return dummyConnection
    }

    override fun onCreateOutgoingConnectionFailed(
        connectionManagerPhoneAccount: PhoneAccountHandle?,
        request: ConnectionRequest?,
    ) {
        BridgeState.logWarn(
            "Telecom onCreateOutgoingConnectionFailed: address=${request?.address} account=${connectionManagerPhoneAccount?.id}",
        )
        super.onCreateOutgoingConnectionFailed(connectionManagerPhoneAccount, request)
    }

    private class BridgeDummyConnection(private val number: String) : Connection() {
        private val tornDown = AtomicBoolean(false)

        init {
            setInitializing()
        }

        fun disconnectAndDestroy(reason: String) {
            if (!tornDown.compareAndSet(false, true)) return
            BridgeState.log("Telecom disconnecting & destroying dummy connection for \"$number\" ($reason)")
            setDisconnected(DisconnectCause(DisconnectCause.CANCELED))
            destroy()
        }

        override fun onAbort() {
            disconnectAndDestroy("onAbort")
        }

        override fun onDisconnect() {
            disconnectAndDestroy("onDisconnect")
        }
    }
}
