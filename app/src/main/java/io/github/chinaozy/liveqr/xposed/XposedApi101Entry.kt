package io.github.chinaozy.liveqr.xposed

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.lang.reflect.Executable
import java.lang.reflect.Member

class XposedApi101Entry : XposedModule() {

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        log(
            Log.INFO,
            TAG,
            "libxposed loaded: framework=$frameworkName version=$frameworkVersion api=$apiVersion process=${param.processName}",
        )
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        val processName = resolveRuntimeProcessName() ?: param.packageName
        val backend = Api101Backend(this)
        VirtualCamHookMain.onPackageLoaded(
            packageName = param.packageName,
            processName = processName,
            classLoader = param.classLoader,
            backend = backend,
        )
    }

    private class Api101Backend(
        private val module: XposedModule,
    ) : IHookBackend {
        override val apiLabel: String = "libxposed API 101"

        override fun hookMethod(member: Member, interceptor: (HookChain) -> Any?): Boolean {
            if (member !is Executable) {
                log("Cannot hook non-Executable member: $member")
                return false
            }
            return try {
                module.hook(member).intercept(XposedInterface.Hooker { chain ->
                    val rawArgs = chain.args.toTypedArray()
                    val bridgeChain = object : HookChain {
                        override val thisObject: Any? = chain.thisObject
                        override val args: Array<Any?> = rawArgs

                        override fun proceed(args: Array<Any?>): Any? {
                            return chain.proceed(args)
                        }
                    }
                    interceptor(bridgeChain)
                })
                true
            } catch (t: Throwable) {
                log("hookMethod failed for $member", t)
                false
            }
        }

        override fun log(message: String) {
            module.log(Log.INFO, TAG, message)
        }

        override fun log(message: String, throwable: Throwable) {
            module.log(Log.ERROR, TAG, message, throwable)
        }
    }

    private fun resolveRuntimeProcessName(): String? {
        return try {
            val activityThread = Class.forName("android.app.ActivityThread")
            activityThread.getMethod("currentProcessName").invoke(null) as? String
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val TAG = "LiveQR-API101"
    }
}
