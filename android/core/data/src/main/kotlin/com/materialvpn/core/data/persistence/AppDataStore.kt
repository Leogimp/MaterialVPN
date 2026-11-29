package com.materialvpn.core.data.persistence

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface SnapshotLoadResult {
    /** No existing snapshot: repositories publish defaults in `Ready`. */
    data object Empty : SnapshotLoadResult

    data class Data(
        val snapshot: AppDataSnapshot,
    ) : SnapshotLoadResult

    data class Failure(
        val error: SnapshotStoreError,
    ) : SnapshotLoadResult
}

sealed interface SnapshotWriteResult {
    data object Persisted : SnapshotWriteResult

    data class Failure(
        val error: SnapshotStoreError,
    ) : SnapshotWriteResult
}

/**
 * One encrypted snapshot store. Reads decrypt and validate the envelope;
 * writes encrypt a fresh snapshot and hand the envelope to DataStore for
 * atomic file replacement.
 *
 * Every read-modify-write across both repositories must run inside
 * [withMutationLock] so concurrent updates cannot lose data. Network and
 * socket work must never happen while that lock is held.
 */
class AppDataStore(
    private val dataStore: DataStore<ByteArray>,
    private val cipher: EncryptedSnapshotCipher,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutationMutex = Mutex()

    /** Serializes repository read-modify-write cycles. */
    suspend fun <T> withMutationLock(block: suspend () -> T): T = mutationMutex.withLock { block() }

    suspend fun load(): SnapshotLoadResult =
        withContext(ioDispatcher) {
            val envelope =
                try {
                    dataStore.data.first()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    return@withContext SnapshotLoadResult.Failure(SnapshotStoreError.IO_ERROR)
                } catch (_: CorruptionException) {
                    return@withContext SnapshotLoadResult.Failure(SnapshotStoreError.CORRUPT_DATA)
                }
            if (envelope.isEmpty()) return@withContext SnapshotLoadResult.Empty

            val plaintext =
                when (val decrypted = cipher.decrypt(envelope)) {
                    is SnapshotDecryptResult.Success -> decrypted.plaintext
                    is SnapshotDecryptResult.Failure -> return@withContext SnapshotLoadResult.Failure(decrypted.error)
                }

            val snapshot =
                try {
                    decodeSnapshot(plaintext)
                } catch (_: SnapshotSchemaException) {
                    return@withContext SnapshotLoadResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA)
                } catch (_: Exception) {
                    return@withContext SnapshotLoadResult.Failure(SnapshotStoreError.CORRUPT_DATA)
                }
            SnapshotLoadResult.Data(snapshot)
        }

    suspend fun write(snapshot: AppDataSnapshot): SnapshotWriteResult =
        withContext(ioDispatcher) {
            val plaintext =
                try {
                    encodeSnapshot(snapshot)
                } catch (_: Exception) {
                    return@withContext SnapshotWriteResult.Failure(SnapshotStoreError.IO_ERROR)
                }
            val envelope =
                when (val encrypted = cipher.encrypt(plaintext, snapshot.schemaVersion)) {
                    is SnapshotEncryptResult.Success -> encrypted.envelope
                    is SnapshotEncryptResult.Failure -> return@withContext SnapshotWriteResult.Failure(encrypted.error)
                }
            try {
                dataStore.updateData { envelope }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                return@withContext SnapshotWriteResult.Failure(SnapshotStoreError.IO_ERROR)
            }
            SnapshotWriteResult.Persisted
        }

    private fun encodeSnapshot(snapshot: AppDataSnapshot): ByteArray =
        snapshotJson.encodeToString(AppDataSnapshot.serializer(), snapshot).encodeToByteArray()

    private fun decodeSnapshot(plaintext: ByteArray): AppDataSnapshot {
        val snapshot =
            snapshotJson.decodeFromString(
                AppDataSnapshot.serializer(),
                plaintext.decodeToString(),
            )
        if (snapshot.schemaVersion > SNAPSHOT_SCHEMA_VERSION) {
            throw SnapshotSchemaException("Snapshot schema ${snapshot.schemaVersion} is newer than supported.")
        }
        if (snapshot.schemaVersion != SNAPSHOT_SCHEMA_VERSION) {
            // No explicit migration is registered for older versions yet.
            throw SnapshotSchemaException("Snapshot schema ${snapshot.schemaVersion} has no migration.")
        }
        return snapshot
    }

    private class SnapshotSchemaException(
        message: String,
    ) : Exception(message)
}
