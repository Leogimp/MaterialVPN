package com.materialvpn.core.data.persistence

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDataStoreTest {
    private val dataStore = FakeSnapshotDataStore()
    private val keyProvider = InMemoryKeyProvider()
    private val store =
        AppDataStore(dataStore, AesGcmSnapshotCipher(keyProvider))

    @Test
    fun emptyStoreLoadsEmpty() =
        runBlocking {
            assertEquals(SnapshotLoadResult.Empty, store.load())
        }

    @Test
    fun writeThenLoadRoundTripsSnapshot() =
        runBlocking {
            val snapshot = snapshotWithManualProfile()
            assertEquals(SnapshotWriteResult.Persisted, store.write(snapshot))
            assertEquals(SnapshotLoadResult.Data(snapshot), store.load())
        }

    @Test
    fun storedBytesStartWithEnvelopeMagicAndAreNotPlaintext() =
        runBlocking {
            val snapshot = snapshotWithManualProfile()
            store.write(snapshot)

            val stored = dataStore.storedBytes
            assertTrue(stored.size > EnvelopeCodec.HEADER_BYTES)
            assertEquals("MVPN", stored.copyOfRange(0, 4).decodeToString())
            val plaintextJson = "Manual"
            assertTrue(!stored.decodeToString().contains(plaintextJson))
        }

    @Test
    fun tamperedStoredBytesLoadAsCorruptData() =
        runBlocking {
            val written = snapshotWithManualProfile()
            store.write(written)
            val stored = dataStore.storedBytes
            stored[stored.size - 1] = (stored[stored.size - 1].toInt() xor 1).toByte()
            dataStore.storedBytes = stored

            assertEquals(
                SnapshotLoadResult.Failure(SnapshotStoreError.CORRUPT_DATA),
                store.load(),
            )
        }

    @Test
    fun missingKeyLoadsAsKeyInvalidated() =
        runBlocking {
            val written = snapshotWithManualProfile()
            store.write(written)
            keyProvider.unavailable = true

            assertEquals(
                SnapshotLoadResult.Failure(SnapshotStoreError.KEY_INVALIDATED),
                store.load(),
            )
        }

    @Test
    fun failedWriteIsReportedAndKeepsPreviousState() =
        runBlocking {
            val snapshot = snapshotWithManualProfile()
            store.write(snapshot)
            dataStore.failWrites = true

            val second = snapshotWithManualProfile(name = "Second")
            assertEquals(SnapshotWriteResult.Failure(SnapshotStoreError.IO_ERROR), store.write(second))
            assertEquals(SnapshotLoadResult.Data(snapshot), store.load())
        }

    @Test
    fun sequentialMutationLockAllowsBackToBackSections() =
        runBlocking {
            store.withMutationLock { store.load() }
            val snapshot = snapshotWithManualProfile()
            store.withMutationLock { store.write(snapshot) }
            assertEquals(SnapshotLoadResult.Data(snapshot), store.load())
        }

    private fun snapshotWithManualProfile(name: String = "Demo VLESS"): AppDataSnapshot {
        val profile =
            com.materialvpn.core.domain.model.VlessProfile(
                host = "192.0.2.10",
                port = 443,
                name = name,
            )
        val library =
            com.materialvpn.core.domain.model.ConfigLibrary(
                groups =
                    listOf(
                        com.materialvpn.core.domain.model.ConfigGroup(
                            id =
                                com.materialvpn.core.domain.model
                                    .ConfigGroupId("manual"),
                            name = "Manual",
                            type = com.materialvpn.core.domain.model.ConfigGroupType.MANUAL,
                            profiles =
                                listOf(
                                    com.materialvpn.core.domain.model.StoredProfile(
                                        id =
                                            com.materialvpn.core.domain.model
                                                .ProfileId("p-1"),
                                        groupId =
                                            com.materialvpn.core.domain.model
                                                .ConfigGroupId("manual"),
                                        profile = profile,
                                    ),
                                ),
                        ),
                    ),
                selectedGroupId =
                    com.materialvpn.core.domain.model
                        .ConfigGroupId("manual"),
                selectedProfileId =
                    com.materialvpn.core.domain.model
                        .ProfileId("p-1"),
            )
        return buildSnapshot(
            library,
            com.materialvpn.core.domain.model
                .AppSettings(),
        )
    }
}
