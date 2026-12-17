package io.github.chinaozy.liveqr.xposed

import java.lang.reflect.Member

interface HookChain {
    val thisObject: Any?
    val args: Array<Any?>
    fun proceed(args: Array<Any?> = this.args): Any?
}

interface IHookBackend {
    val apiLabel: String
    fun hookMethod(member: Member, interceptor: (HookChain) -> Any?): Boolean
    fun log(message: String)
    fun log(message: String, throwable: Throwable)
}
