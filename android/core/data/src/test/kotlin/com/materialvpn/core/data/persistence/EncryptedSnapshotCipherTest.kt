package com.materialvpn.core.data.persistence

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedSnapshotCipherTest {
    private val keyProvider = InMemoryKeyProvider()
    private val cipher = AesGcmSnapshotCipher(keyProvider)

    @Test
    fun roundTripReturnsPlaintext() =
        kotlinx.coroutines.runBlocking {
            val plaintext = "snapshot-bytes-with-utf8-\u00e9\u4f60".encodeToByteArray()
            val encrypted = cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION)

            assertTrue(encrypted is SnapshotEncryptResult.Success)
            val decrypted = cipher.decrypt((encrypted as SnapshotEncryptResult.Success).envelope)

            assertTrue(decrypted is SnapshotDecryptResult.Success)
            assertTrue(plaintext.contentEquals((decrypted as SnapshotDecryptResult.Success).plaintext))
        }

    @Test
    fun repeatedEncryptionUsesFreshIv() =
        kotlinx.coroutines.runBlocking {
            val plaintext = "same-plaintext".encodeToByteArray()
            val first = (cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success).envelope
            val second = (cipher.encrypt(plaintext, SNAPSHOT_SCHEMA_VERSION) as SnapshotEncryptResult.Success).envelope

            assertNotEquals(first.toList(), second.toList())
            val firstIv = firstEnvelopeIv(first)
            val secondIv = firstEnvelopeIv(second)
            assertNotEquals(firstIv.toList(), secondIv.toList())
        }

    @Test
    fun envelopeCarriesMagicFormatAndSchema() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "x".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            assertEquals("MVPN", envelope.copyOfRange(0, 4).decodeToString())
            assertEquals(1, envelope[4].toInt())
            assertEquals(SNAPSHOT_SCHEMA_VERSION, readInt(envelope, 5))
        }

    @Test
    fun tamperedCiphertextFailsAuthentication() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "secret".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            envelope[envelope.size - 1] = (envelope[envelope.size - 1].toInt() xor 1).toByte()

            val decrypted = cipher.decrypt(envelope)
            assertEquals(SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA), decrypted)
        }

    @Test
    fun tamperedIvFailsAuthentication() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "secret".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            // The IV is authenticated as part of the GCM computation; flipping any
            // byte breaks the tag check.
            envelope[10] = (envelope[10].toInt() xor 1).toByte()

            val decrypted = cipher.decrypt(envelope)
            assertEquals(SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA), decrypted)
        }

    @Test
    fun wrongMagicIsUnsupportedSchema() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "x".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            envelope[0] = 'X'.code.toByte()

            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA),
                cipher.decrypt(envelope),
            )
        }

    @Test
    fun unknownFormatVersionIsUnsupportedSchema() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "x".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            envelope[4] = 9

            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA),
                cipher.decrypt(envelope),
            )
        }

    @Test
    fun newerSchemaVersionIsUnsupportedSchema() =
        kotlinx.coroutines.runBlocking {
            val future = SNAPSHOT_SCHEMA_VERSION + 1
            val encrypted = cipher.encrypt("x".encodeToByteArray(), future) as SnapshotEncryptResult.Success
            // A future schema version cannot even be produced by the current writer,
            // so re-encode the header manually to simulate an upgraded device.
            val header = EnvelopeCodec.decode(encrypted.envelope) as EnvelopeCodec.ParseResult.Parsed
            val rewritten =
                EnvelopeCodec.encode(
                    schemaVersion = future,
                    iv = header.header.iv,
                    ciphertext = header.header.ciphertext,
                )

            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA),
                cipher.decrypt(rewritten),
            )
        }

    @Test
    fun truncatedEnvelopeIsCorrupt() =
        kotlinx.coroutines.runBlocking {
            val envelope =
                (
                    cipher.encrypt(
                        "some payload".encodeToByteArray(),
                        SNAPSHOT_SCHEMA_VERSION,
                    ) as SnapshotEncryptResult.Success
                ).envelope
            assertEquals(
                SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA),
                cipher.decrypt(envelope.copyOf(envelope.size - 2)),
            )
        }

    @Test
    fun ciphertextLengthMismatchIsCorrupt() {
        val iv = ByteArray(EnvelopeCodec.IV_BYTES)
        val fake = EnvelopeCodec.encode(SNAPSHOT_SCHEMA_VERSION, iv, byteArrayOf(1, 2, 3))
        // Claim more ciphertext bytes than the envelope contains.
        fake[EnvelopeCodec.HEADER_BYTES - 4] = 0x7F

        val result = EnvelopeCodec.decode(fake)
        assertEquals(EnvelopeCodec.ParseResult.Failure(SnapshotStoreError.CORRUPT_DATA), result)
    }

    @Test
    fun missingKeyFailsClosed() =
        kotlinx.coroutines.runBlocking {
            keyProvider.unavailable = true
            assertEquals(
                SnapshotEncryptResult.Failure(SnapshotStoreError.KEY_INVALIDATED),
                cipher.encrypt("x".encodeToByteArray(), SNAPSHOT_SCHEMA_VERSION),
            )
        }

    private fun firstEnvelopeIv(envelope: ByteArray): ByteArray = envelope.copyOfRange(9, 9 + EnvelopeCodec.IV_BYTES)

    private fun readInt(
        source: ByteArray,
        offset: Int,
    ): Int =
        ((source[offset].toInt() and 0xFF) shl 24) or
            ((source[offset + 1].toInt() and 0xFF) shl 16) or
            ((source[offset + 2].toInt() and 0xFF) shl 8) or
            (source[offset + 3].toInt() and 0xFF)
}
