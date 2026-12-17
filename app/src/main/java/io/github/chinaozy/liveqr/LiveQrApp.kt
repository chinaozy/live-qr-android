package io.github.chinaozy.liveqr

import android.app.Application
import android.util.Log
import io.github.chinaozy.liveqr.core.ModuleStatus
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper

class LiveQrApp : Application(), XposedServiceHelper.OnServiceListener {
    override fun onCreate() {
        super.onCreate()
        try {
            XposedServiceHelper.registerListener(this)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register XposedServiceHelper listener: ${t.message}")
        }
    }

    override fun onServiceBind(service: XposedService) {
        Log.i(TAG, "XposedService bound: ${service.frameworkName} ${service.frameworkVersion} (API ${service.apiVersion})")
        ModuleStatus.onLibXposedServiceBound(service.frameworkName, service.apiVersion)
    }

    override fun onServiceDied(service: XposedService) {
        Log.w(TAG, "XposedService died: ${service.frameworkName}")
        ModuleStatus.onLibXposedServiceDied()
    }

    companion object {
        private const val TAG = "LiveQrApp"
    }
}
