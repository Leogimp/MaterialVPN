package com.materialvpn.core.data.persistence

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Provides the non-exportable AndroidKeyStore AES key for the snapshot.
 * The key is generated on first use and never leaves the keystore.
 */
class AndroidKeyStoreKeyProvider(
    private val alias: String = KEY_ALIAS,
) : SnapshotKeyProvider {
    @Synchronized
    override fun get(): SecretKey {
        val keyStore =
            try {
                KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
            } catch (failure: Exception) {
                throw SnapshotKeyException("AndroidKeyStore is unavailable.", failure)
            }
        try {
            (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        } catch (invalidated: UnrecoverableKeyException) {
            throw SnapshotKeyException("Snapshot key is missing or invalidated.", invalidated)
        } catch (failure: Exception) {
            throw SnapshotKeyException("Snapshot key is unreadable.", failure)
        }
        return try {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
            generator.init(
                KeyGenParameterSpec
                    .Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_SIZE_BITS)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            generator.generateKey()
        } catch (failure: Exception) {
            throw SnapshotKeyException("Snapshot key could not be created.", failure)
        }
    }

    companion object {
        const val KEY_ALIAS = "materialvpn.snapshot.v1"
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_SIZE_BITS = 256
    }
}
