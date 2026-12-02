package com.materialvpn.testing

import com.materialvpn.core.domain.tunnel.ElapsedTimeClock

class FakeElapsedTimeClock(
    private var elapsed: Long = 0,
) : ElapsedTimeClock {
    override fun elapsedRealtime(): Long = elapsed

    fun advance(milliseconds: Long) {
        elapsed += milliseconds
    }

    fun set(milliseconds: Long) {
        elapsed = milliseconds
    }
}
