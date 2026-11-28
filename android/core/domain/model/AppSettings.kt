package com.materialvpn.core.domain.model

enum class TunStack {
    SYSTEM,
    GVISOR,
    MIXED,
}

data class AppSettings(
    val mtu: Int = 1400,
    val tunStack: TunStack = TunStack.SYSTEM,
)

object SettingsValidator {
    const val MIN_MTU = 128
    const val MAX_MTU = 10_000
    const val DEFAULT_MTU = 1400

    fun validate(settings: AppSettings): Boolean = settings.mtu in MIN_MTU..MAX_MTU
}
