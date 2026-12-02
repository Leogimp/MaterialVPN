package com.materialvpn.core.data.persistence

import androidx.datastore.core.DataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

/**
 * In-memory [DataStore] double. Records envelopes so tests can tamper with
 * stored bytes and observe atomic replacement behavior.
 */
class FakeSnapshotDataStore : DataStore<ByteArray> {
    private val state = MutableStateFlow(ByteArray(0))

    val writtenEnvelopes = mutableListOf<ByteArray>()

    var failWrites = false

    override val data: Flow<ByteArray> = state

    var storedBytes: ByteArray
        get() = state.value
        set(value) {
            state.value = value
        }

    /** Simulated write latency in virtual milliseconds, for concurrency tests. */
    var writeDelayMs: Long = 0

    override suspend fun updateData(transform: suspend (ByteArray) -> ByteArray): ByteArray {
        if (failWrites) throw IOException("simulated write failure")
        delay(writeDelayMs)
        val next = transform(state.value)
        state.value = next
        writtenEnvelopes.add(next)
        return next
    }
}
