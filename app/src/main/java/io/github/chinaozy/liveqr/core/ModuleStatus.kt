package io.github.chinaozy.liveqr.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ModuleActivationState(
    val active: Boolean = false,
    val label: String = "未激活",
)

/**
 * Reports module activation status for both:
 * 1) Modern libxposed API 101 (`XposedServiceHelper.OnServiceListener` via [LiveQrApp]), and
 * 2) Legacy Xposed API 82 (self-hook on [isModuleActive] / [getHookApiLabel]).
 */
object ModuleStatus {
    @JvmStatic
    fun isModuleActive(): Boolean = false

    @JvmStatic
    fun getHookApiLabel(): String = "未激活"

    private val _activationState = MutableStateFlow(
        ModuleActivationState(
            active = isModuleActive(),
            label = getHookApiLabel(),
        )
    )
    val activationState: StateFlow<ModuleActivationState> = _activationState.asStateFlow()

    fun onLibXposedServiceBound(frameworkName: String, apiVersion: Int) {
        _activationState.value = ModuleActivationState(
            active = true,
            label = "$frameworkName (API $apiVersion)",
        )
    }

    fun onLibXposedServiceDied() {
        val legacyActive = isModuleActive()
        _activationState.value = ModuleActivationState(
            active = legacyActive,
            label = if (legacyActive) getHookApiLabel() else "未激活",
        )
    }
}
