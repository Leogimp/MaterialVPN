package com.materialvpn.core.data.persistence

import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Thrown by a [SnapshotKeyProvider] when the key is missing or permanently
 * invalidated, which the store reports as `KEY_INVALIDATED`.
 */
class SnapshotKeyException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

/** Supplies the non-exportable AES key used by the snapshot cipher. */
fun interface SnapshotKeyProvider {
    /** Returns the key or throws [SnapshotKeyException]. */
    fun get(): SecretKey
}

sealed interface SnapshotEncryptResult {
    data class Success(
        val envelope: ByteArray,
    ) : SnapshotEncryptResult

    data class Failure(
        val error: SnapshotStoreError,
    ) : SnapshotEncryptResult
}

sealed interface SnapshotDecryptResult {
    data class Success(
        val plaintext: ByteArray,
    ) : SnapshotDecryptResult

    data class Failure(
        val error: SnapshotStoreError,
    ) : SnapshotDecryptResult
}

/**
 * Encrypts and decrypts versioned snapshot envelopes:
 *
 * ```
 * [ magic "MVPN" (4) ][ format version (1) ][ schema version (4) ]
 * [ IV (12) ][ ciphertext length (4) ][ ciphertext + GCM tag ]
 * ```
 *
 * The envelope format version and snapshot schema version are bound as GCM
 * associated data, so a ciphertext cannot be replayed under a different
 * version pair without failing authentication.
 */
interface EncryptedSnapshotCipher {
    suspend fun encrypt(
        plaintext: ByteArray,
        schemaVersion: Int,
    ): SnapshotEncryptResult

    suspend fun decrypt(envelope: ByteArray): SnapshotDecryptResult
}

/** Envelope wire format, strictly bounded before any large allocation. */
internal object EnvelopeCodec {
    const val MAGIC: String = "MVPN"
    const val FORMAT_VERSION: Int = 1
    const val IV_BYTES: Int = 12
    const val TAG_BITS: Int = 128

    val HEADER_BYTES: Int = MAGIC.length + 1 + 4 + IV_BYTES + 4

    private val magicBytes = MAGIC.encodeToByteArray()

    data class Header(
        val formatVersion: Int,
        val schemaVersion: Int,
        val iv: ByteArray,
        val ciphertext: ByteArray,
    )

    sealed interface ParseResult {
        data class Parsed(
            val header: Header,
        ) : ParseResult

        data class Failure(
            val error: SnapshotStoreError,
        ) : ParseResult
    }

    fun encode(
        schemaVersion: Int,
        iv: ByteArray,
        ciphertext: ByteArray,
    ): ByteArray {
        require(iv.size == IV_BYTES) { "GCM IV must be ${IV_BYTES}B." }
        val out = ByteArray(HEADER_BYTES + ciphertext.size)
        var offset = 0
        magicBytes.copyInto(out, offset)
        offset += magicBytes.size
        out[offset] = FORMAT_VERSION.toByte()
        offset += 1
        writeInt(out, offset, schemaVersion)
        offset += 4
        iv.copyInto(out, offset)
        offset += IV_BYTES
        writeInt(out, offset, ciphertext.size)
        offset += 4
        ciphertext.copyInto(out, offset)
        return out
    }

    fun decode(envelope: ByteArray): ParseResult {
        if (envelope.size > MAX_SNAPSHOT_BYTES) return ParseResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        if (envelope.size < HEADER_BYTES) return ParseResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        if (!startsWith(envelope, magicBytes)) {
            return ParseResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA)
        }
        val formatVersion = envelope[MAGIC.length].toInt() and 0xFF
        if (formatVersion != FORMAT_VERSION) {
            return ParseResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA)
        }
        val schemaVersion = readInt(envelope, MAGIC.length + 1)
        if (schemaVersion < 1) return ParseResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        val ivStart = MAGIC.length + 5
        val iv = envelope.copyOfRange(ivStart, ivStart + IV_BYTES)
        val ciphertextLength = readInt(envelope, ivStart + IV_BYTES)
        if (ciphertextLength <= 0 || ciphertextLength != envelope.size - HEADER_BYTES) {
            return ParseResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        }
        val ciphertext = envelope.copyOfRange(HEADER_BYTES, envelope.size)
        return ParseResult.Parsed(Header(formatVersion, schemaVersion, iv, ciphertext))
    }

    fun associatedData(
        formatVersion: Int,
        schemaVersion: Int,
    ): ByteArray {
        val aad = ByteArray(5)
        aad[0] = formatVersion.toByte()
        writeInt(aad, 1, schemaVersion)
        return aad
    }

    private fun startsWith(
        value: ByteArray,
        prefix: ByteArray,
    ): Boolean {
        if (value.size < prefix.size) return false
        for (index in prefix.indices) {
            if (value[index] != prefix[index]) return false
        }
        return true
    }

    private fun writeInt(
        target: ByteArray,
        offset: Int,
        value: Int,
    ) {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
    }

    private fun readInt(
        source: ByteArray,
        offset: Int,
    ): Int =
        ((source[offset].toInt() and 0xFF) shl 24) or
            ((source[offset + 1].toInt() and 0xFF) shl 16) or
            ((source[offset + 2].toInt() and 0xFF) shl 8) or
            (source[offset + 3].toInt() and 0xFF)
}

/**
 * AES/GCM cipher over a supplied key provider. JVM unit tests use an
 * in-memory key provider; the instrumented tests exercise the real
 * AndroidKeyStore provider.
 */
class AesGcmSnapshotCipher(
    private val keyProvider: SnapshotKeyProvider,
) : EncryptedSnapshotCipher {
    override suspend fun encrypt(
        plaintext: ByteArray,
        schemaVersion: Int,
    ): SnapshotEncryptResult {
        if (plaintext.size > MAX_SNAPSHOT_BYTES) {
            return SnapshotEncryptResult.Failure(SnapshotStoreError.IO_ERROR)
        }
        val key =
            try {
                keyProvider.get()
            } catch (_: SnapshotKeyException) {
                return SnapshotEncryptResult.Failure(SnapshotStoreError.KEY_INVALIDATED)
            }
        val aad = EnvelopeCodec.associatedData(EnvelopeCodec.FORMAT_VERSION, schemaVersion)
        val cipher =
            try {
                Cipher.getInstance(TRANSFORMATION)
            } catch (_: GeneralSecurityException) {
                return SnapshotEncryptResult.Failure(SnapshotStoreError.IO_ERROR)
            }
        val ciphertext =
            try {
                cipher
                    .apply {
                        // No GCMParameterSpec here: the cipher generates the IV itself.
                        // AndroidKeyStore keys created with
                        // setRandomizedEncryptionRequired(true) reject caller-supplied
                        // nonces with CallerNonceProhibited, so encryption must let the
                        // keystore pick a fresh random IV.
                        init(Cipher.ENCRYPT_MODE, key)
                        updateAAD(aad)
                    }.doFinal(plaintext)
            } catch (_: GeneralSecurityException) {
                return SnapshotEncryptResult.Failure(SnapshotStoreError.IO_ERROR)
            }
        // A null IV cannot be encoded into the envelope, so fail closed with a
        // typed error instead of persisting an unusable snapshot.
        val iv = cipher.iv ?: return SnapshotEncryptResult.Failure(SnapshotStoreError.IO_ERROR)
        if (iv.size != EnvelopeCodec.IV_BYTES) {
            return SnapshotEncryptResult.Failure(SnapshotStoreError.IO_ERROR)
        }
        return SnapshotEncryptResult.Success(EnvelopeCodec.encode(schemaVersion, iv, ciphertext))
    }

    override suspend fun decrypt(envelope: ByteArray): SnapshotDecryptResult {
        val header =
            when (val decoded = EnvelopeCodec.decode(envelope)) {
                is EnvelopeCodec.ParseResult.Parsed -> decoded.header
                is EnvelopeCodec.ParseResult.Failure -> return SnapshotDecryptResult.Failure(decoded.error)
            }
        if (header.schemaVersion > SNAPSHOT_SCHEMA_VERSION) {
            return SnapshotDecryptResult.Failure(SnapshotStoreError.UNSUPPORTED_SCHEMA)
        }
        val key =
            try {
                keyProvider.get()
            } catch (_: SnapshotKeyException) {
                return SnapshotDecryptResult.Failure(SnapshotStoreError.KEY_INVALIDATED)
            }
        val aad = EnvelopeCodec.associatedData(header.formatVersion, header.schemaVersion)
        return try {
            val plaintext =
                Cipher
                    .getInstance(TRANSFORMATION)
                    .apply {
                        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(EnvelopeCodec.TAG_BITS, header.iv))
                        updateAAD(aad)
                    }.doFinal(header.ciphertext)
            SnapshotDecryptResult.Success(plaintext)
        } catch (_: AEADBadTagException) {
            SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        } catch (_: GeneralSecurityException) {
            SnapshotDecryptResult.Failure(SnapshotStoreError.CORRUPT_DATA)
        }
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
