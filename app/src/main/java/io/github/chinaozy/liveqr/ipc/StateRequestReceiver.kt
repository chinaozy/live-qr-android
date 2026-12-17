package io.github.chinaozy.liveqr.ipc

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.chinaozy.liveqr.service.LiveQrStateHolder

class StateRequestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == IpcContract.ACTION_REQUEST_STATE) {
            LiveQrStateHolder.ensureInitialized(context)
            LiveQrStateHolder.broadcastState(context)
        }
    }
}
