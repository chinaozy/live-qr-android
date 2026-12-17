package io.github.chinaozy.liveqr.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import io.github.chinaozy.liveqr.core.NoQrMode
import io.github.chinaozy.liveqr.ipc.IpcContract
import java.util.concurrent.CopyOnWriteArraySet

object HookStateClient {
    @Volatile
    var currentState: IpcContract.VirtualCamState = IpcContract.VirtualCamState(enabled = false)
        private set

    @Volatile
    private var initialized = false

    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun shouldReplaceFrame(): Boolean {
        val state = currentState
        if (!state.enabled) return false
        if (state.hasQr) return true
        return state.noQrMode != NoQrMode.PASSTHROUGH.wireValue
    }

    fun init(context: Context, backend: IHookBackend) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            initialized = true
        }
        val appContext = context.applicationContext ?: context

        // Initial pull via ContentProvider
        val providerOk = pullFromProvider(appContext, backend)

        // Observe ContentProvider changes
        try {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    pullFromProvider(appContext, backend)
                }
            }
            appContext.contentResolver.registerContentObserver(
                IpcContract.STATE_URI,
                true,
                observer,
            )
        } catch (t: Throwable) {
            backend.log("ContentObserver register failed: ${t.message}")
        }

        // BroadcastReceiver fallback & instant push channel
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action != IpcContract.ACTION_STATE_UPDATE) return
                    val bundle = intent.getBundleExtra(IpcContract.EXTRA_STATE_BUNDLE)
                    if (bundle != null) {
                        updateState(IpcContract.VirtualCamState.fromBundle(bundle))
                    }
                }
            }
            val filter = IntentFilter(IpcContract.ACTION_STATE_UPDATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(receiver, filter)
            }
        } catch (t: Throwable) {
            backend.log("BroadcastReceiver register failed: ${t.message}")
        }

        if (!providerOk) {
            requestStateBroadcast(appContext)
        }
    }

    fun pullFromProvider(context: Context, backend: IHookBackend? = null): Boolean {
        return try {
            val bundle = context.contentResolver.call(
                IpcContract.STATE_URI,
                IpcContract.METHOD_GET_STATE,
                null,
                null,
            )
            if (bundle != null) {
                updateState(IpcContract.VirtualCamState.fromBundle(bundle))
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            backend?.log("ContentProvider call unavailable (will use broadcast fallback): ${t.message}")
            false
        }
    }

    private fun requestStateBroadcast(context: Context) {
        try {
            val intent = Intent(IpcContract.ACTION_REQUEST_STATE).apply {
                setPackage("io.github.chinaozy.liveqr")
            }
            context.sendBroadcast(intent)
        } catch (_: Throwable) {
        }
    }

    private fun updateState(newState: IpcContract.VirtualCamState) {
        if (newState == currentState) return
        currentState = newState
        for (listener in listeners) {
            try {
                listener()
            } catch (_: Throwable) {
            }
        }
    }
}
