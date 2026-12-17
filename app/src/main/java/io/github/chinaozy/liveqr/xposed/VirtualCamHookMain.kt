package io.github.chinaozy.liveqr.xposed

import android.app.Application
import android.app.Instrumentation
import io.github.chinaozy.liveqr.core.ModuleStatus
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

object VirtualCamHookMain {
    private const val SELF_PACKAGE = "io.github.chinaozy.liveqr"

    private val initializedKeys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun onPackageLoaded(
        packageName: String,
        processName: String,
        classLoader: ClassLoader,
        backend: IHookBackend,
    ) {
        val dedupKey = "$packageName|$processName"
        if (!initializedKeys.add(dedupKey)) {
            return
        }

        if (packageName == SELF_PACKAGE) {
            hookSelfStatus(classLoader, backend)
            return
        }

        backend.log("Initializing virtual camera hooks for $dedupKey via ${backend.apiLabel}")
        hookApplicationInit(classLoader, backend)
        Camera1HookHandler.init(classLoader, backend)
        Camera2HookHandler.init(classLoader, backend)
    }

    private fun hookSelfStatus(classLoader: ClassLoader, backend: IHookBackend) {
        try {
            val statusClass = Class.forName(ModuleStatus::class.java.name, false, classLoader)
            val isActiveMethod = statusClass.getDeclaredMethod("isModuleActive")
            backend.hookMethod(isActiveMethod) { true }
            val labelMethod = statusClass.getDeclaredMethod("getHookApiLabel")
            backend.hookMethod(labelMethod) { backend.apiLabel }
            backend.log("Self-hooked ModuleStatus -> ${backend.apiLabel}")
        } catch (t: Throwable) {
            backend.log("Self-hook failed", t)
        }
    }

    private fun hookApplicationInit(classLoader: ClassLoader, backend: IHookBackend) {
        try {
            val callAppOnCreate = Instrumentation::class.java.getDeclaredMethod(
                "callApplicationOnCreate",
                Application::class.java,
            )
            backend.hookMethod(callAppOnCreate) { chain ->
                val result = chain.proceed(chain.args)
                val app = chain.args.firstOrNull() as? Application
                if (app != null) {
                    HookStateClient.init(app, backend)
                }
                result
            }
        } catch (t: Throwable) {
            backend.log("Hook Instrumentation.callApplicationOnCreate failed", t)
        }

        try {
            val onCreate = Application::class.java.getDeclaredMethod("onCreate")
            backend.hookMethod(onCreate) { chain ->
                val app = chain.thisObject as? Application
                if (app != null) {
                    HookStateClient.init(app, backend)
                }
                chain.proceed(chain.args)
            }
        } catch (t: Throwable) {
            backend.log("Hook Application.onCreate failed", t)
        }
    }
}
