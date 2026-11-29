package com.materialvpn.core.tunnel.demo

import com.materialvpn.core.domain.tunnel.ElapsedTimeClock

/**
 * Deterministic monotonic clock for demo tests. Steps are explicit, so virtual
 * coroutine time and session timestamps stay in sync and repeatable.
 */
class FakeClock(
    startAtMillis: Long = 0,
) : ElapsedTimeClock {
    var nowMillis: Long = startAtMillis
        private set

    override fun elapsedRealtime(): Long = nowMillis

    fun advance(millis: Long) {
        nowMillis += millis
    }
}
