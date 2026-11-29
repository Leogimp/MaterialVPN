@file:Suppress("ktlint:standard:max-line-length")

package com.materialvpn.core.data.persistence

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.materialvpn.core.data.di.DataModule
import com.materialvpn.core.domain.model.AppSettings
import com.materialvpn.core.domain.model.ConfigGroup
import com.materialvpn.core.domain.model.ConfigGroupId
import com.materialvpn.core.domain.model.ConfigGroupType
import com.materialvpn.core.domain.model.ConfigLibrary
import com.materialvpn.core.domain.model.ProfileId
import com.materialvpn.core.domain.model.StoredProfile
import com.materialvpn.core.domain.model.TunStack
import com.materialvpn.core.domain.model.VlessProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class EncryptedSnapshotStoreInstrumentedTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private val keyProvider = AndroidKeyStoreKeyProvider(alias = "materialvpn.snapshot.test.v1")
    private val cipher = AesGcmSnapshotCipher(keyProvider)

    private fun uniqueStore(fileName: String): AppDataStore =
        DataModule.snapshotStore(
            context = context,
            applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            fileName = fileName,
        )

    private fun secretSnapshot(): AppDataSnapshot {
        val profile =
            VlessProfile(
                uuid = UUID.fromString("11111111-2222-3333-4444-555555555555"),
                host = "192.0.2.10",
                port = 443,
                security = com.materialvpn.core.domain.model.VlessSecurity.TLS,
                sni = "example.invalid",
                ssMethod = "2022-blake3-aes-256-gcm",
                ssPassword = "fake-password-not-real",
                name = "Secret Demo",
            )
        val library =
            ConfigLibrary(
                groups =
                    listOf(
                        ConfigGroup(
                            id = ConfigGroupId("manual"),
                            name = "Manual",
                            type = ConfigGroupType.MANUAL,
                            profiles =
                                listOf(
                                    StoredProfile(
                                        id = ProfileId("p-1"),
                                        groupId = ConfigGroupId("manual"),
                                        profile = profile,
                                    ),
                                ),
                        ),
                        ConfigGroup(
                            id = ConfigGroupId("sub-1"),
                            name = "Sub 1",
                            type = ConfigGroupType.SUBSCRIPTION,
                            url = "https://subs.example.invalid/token?u=demo",
                        ),
                    ),
                selectedGroupId = ConfigGroupId("manual"),
                selectedProfileId = ProfileId("p-1"),
            )
        return buildSnapshot(library, AppSettings(mtu = 1420, tunStack = TunStack.GVISOR))
    }

    @Test
    fun androidKeyStoreRoundTrip() =
        runBlocking {
            val plaintext = "snapshot-round-trip".encodeToByteArray()

            val encrypted = cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION)
            assertTrue(encrypted is SnapshotEncryptResult.Success)

            val decrypted = cipher.decrypt((encrypted as SnapshotEncryptResult.Success).envelope)
            assertTrue(decrypted is SnapshotDecryptResult.Success)
            assertTrue(plaintext.contentEquals((decrypted as SnapshotDecryptResult.Success).plaintext))
        }

    @Test
    fun repeatedWritesUseFreshIv() =
        runBlocking {
            val plaintext = "identical".encodeToByteArray()
            val first = (cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success).envelope
            val second = (cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success).envelope

            assertNotEquals(first.toList(), second.toList())
            assertFalse(
                first
                    .slice(
                        9 until 9 + EnvelopeCodec.IV_BYTES,
                    ).equals(second.slice(9 until 9 + EnvelopeCodec.IV_BYTES)),
            )
        }

    @Test
    fun freshCipherInstanceStillUsesKeystoreGeneratedIv() =
        runBlocking {
            val plaintext = "per-call-iv".encodeToByteArray()
            val first = cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success
            // A brand-new cipher instance must also let the keystore generate the
            // IV (no caller nonce and no per-instance IV reuse).
            val second =
                AesGcmSnapshotCipher(keyProvider)
                    .encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success

            assertNotEquals(
                first.envelope.slice(9 until 9 + EnvelopeCodec.IV_BYTES).toList(),
                second.envelope.slice(9 until 9 + EnvelopeCodec.IV_BYTES).toList(),
            )
            val decrypted = cipher.decrypt(second.envelope)
            assertTrue(decrypted is SnapshotDecryptResult.Success)
            assertTrue(plaintext.contentEquals((decrypted as SnapshotDecryptResult.Success).plaintext))
        }

    @Test
    fun tamperingFailsAuthentication() =
        runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "payload".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            envelope[envelope.size - 1] = (envelope[envelope.size - 1].toInt() xor 1).toByte()

            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA),
                cipher.decrypt(envelope),
            )
        }

    @Test
    fun missingKeyFailsClosedWithKeyInvalidated() =
        runBlocking {
            // A well-formed envelope is required so decoding passes the header
            // checks and actually reaches the key provider, which must fail closed.
            val sealed =
                cipher.encrypt("x".encodeToByteArray(), SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success
            val throwingProvider = SnapshotKeyProvider { throw SnapshotKeyException("no key") }
            val failingCipher = AesGcmSnapshotCipher(throwingProvider)

            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.KEY_INVALIDATED),
                failingCipher.decrypt(sealed.envelope),
            )
            assertEquals(
                SnapshotEncryptResult.Failure(SnapshotStoreError.KEY_INVALIDATED),
                failingCipher.encrypt("x".encodeToByteArray(), SNAPSHOT_SCHEMA_VERSION),
            )
        }

    @Test
    fun unsupportedEnvelopeVersionsAreRejected() =
        runBlocking {
            val encrypted =
                cipher.encrypt("x".encodeToByteArray(), SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success

            val badMagic = encrypted.envelope.copyOf()
            badMagic[0] = 'X'.code.toByte()
            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA),
                cipher.decrypt(badMagic),
            )

            val badFormat = encrypted.envelope.copyOf()
            badFormat[4] = 7
            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA),
                cipher.decrypt(badFormat),
            )
        }

    @Test
    fun dataStoreWriteAndLoadRoundTrip() =
        runBlocking {
            val store = uniqueStore("datastore/it_roundtrip")
            val snapshot = secretSnapshot()

            assertEquals(SnapshotWriteResult.Persisted, store.write(snapshot))
            assertEquals(SnapshotLoadResult.Data(snapshot), store.load())
        }

    /** A store on the default snapshot file whose scope is cancelled by the caller. */
    private fun defaultFileStore(): Pair<AppDataStore, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        return DataModule.snapshotStore(
            context = context,
            applicationScope = scope,
            fileName = DataModule.SNAPSHOT_FILE_NAME,
        ) to scope
    }

    @Test
    fun ciphertextLacksPlaintextSecrets() =
        runBlocking {
            val snapshotFile = File(context.filesDir, DataModule.SNAPSHOT_FILE_NAME)
            snapshotFile.delete()
            val (store, scope) = defaultFileStore()
            try {
                store.write(secretSnapshot())
            } finally {
                scope.cancel()
            }
            // Every file under the app-private datastore directory must be opaque.
            val datastoreDir = File(context.filesDir, "datastore")
            val secrets =
                listOf(
                    "11111111-2222-3333-4444-555555555555", // VLESS UUID (credential)
                    "192.0.2.10", // host
                    "fake-password-not-real", // Shadowsocks password
                    "subs.example.invalid/token", // subscription URL incl. token path
                    "vless://",
                    "ss://",
                    "Secret Demo",
                    "Manual",
                )
            datastoreDir.listFiles().orEmpty().forEach { file ->
                val bytes = file.readBytes()
                val text = bytes.toString(Charsets.ISO_8859_1)
                secrets.forEach { secret -> assertFalse("Leaked: $secret in ${file.name}", text.contains(secret)) }
            }

            assertTrue(snapshotFile.exists())
            assertTrue(snapshotFile.length() > EnvelopeCodec.HEADER_BYTES)
            assertTrue(snapshotFile.readBytes().copyOfRange(0, 4).decodeToString() == "MVPN")
        }

    @Test
    fun persistedCiphertextRecoversWithoutInMemoryState() =
        runBlocking {
            val snapshotFile = File(context.filesDir, DataModule.SNAPSHOT_FILE_NAME)
            snapshotFile.delete()
            val (store, scope) = defaultFileStore()
            val snapshot = secretSnapshot()
            try {
                store.write(snapshot)
            } finally {
                scope.cancel()
            }

            // Simulates process recreation: no cached snapshot, only the file and
            // the KeyStore key. Decrypt straight from disk. The store encrypts
            // with the production key alias, so decrypt with the same alias.
            val envelope = snapshotFile.readBytes()
            val storeCipher = AesGcmSnapshotCipher(AndroidKeyStoreKeyProvider())
            val decrypted = storeCipher.decrypt(envelope)
            assertTrue("decrypt result=$decrypted", decrypted is SnapshotDecryptResult.Success)

            val json = Json { encodeDefaults = true }
            val decoded =
                json.decodeFromString(
                    AppDataSnapshot.serializer(),
                    (decrypted as SnapshotDecryptResult.Success).plaintext.decodeToString(),
                )
            val recoveredLibrary = decoded.toLibrary()
            assertEquals(
                "192.0.2.10",
                recoveredLibrary.groups
                    .first()
                    .profiles
                    .single()
                    .profile.host,
            )
            assertEquals("https://subs.example.invalid/token?u=demo", recoveredLibrary.groups[1].url)
            assertEquals(1420, decoded.toSettings().mtu)
        }
}
