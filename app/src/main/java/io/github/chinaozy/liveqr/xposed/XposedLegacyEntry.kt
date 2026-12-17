package io.github.chinaozy.liveqr.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member

class XposedLegacyEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        val backend = LegacyBackend()
        VirtualCamHookMain.onPackageLoaded(
            packageName = lpparam.packageName,
            processName = lpparam.processName ?: lpparam.packageName,
            classLoader = lpparam.classLoader,
            backend = backend,
        )
    }

    private class LegacyBackend : IHookBackend {
        override val apiLabel: String = "Xposed API 82"

        override fun hookMethod(member: Member, interceptor: (HookChain) -> Any?): Boolean {
            return try {
                XposedBridge.hookMethod(member, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val chain = object : HookChain {
                            override val thisObject: Any? = param.thisObject
                            override val args: Array<Any?> = param.args ?: emptyArray()

                            override fun proceed(args: Array<Any?>): Any? {
                                return try {
                                    XposedBridge.invokeOriginalMethod(param.method, param.thisObject, args)
                                } catch (e: InvocationTargetException) {
                                    throw e.targetException ?: e
                                }
                            }
                        }
                        try {
                            param.result = interceptor(chain)
                        } catch (t: Throwable) {
                            param.throwable = t
                        }
                    }
                })
                true
            } catch (t: Throwable) {
                log("hookMethod failed for $member", t)
                false
            }
        }

        override fun log(message: String) {
            XposedBridge.log("[$TAG] $message")
        }

        override fun log(message: String, throwable: Throwable) {
            XposedBridge.log("[$TAG] $message: ${throwable.message}")
            XposedBridge.log(throwable)
        }
    }

    companion object {
        private const val TAG = "LiveQR-API82"
    }
}
