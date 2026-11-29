package com.materialvpn.core.data.persistence

import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Pure-JVM AES key provider so cipher and store logic run without Android. */
class InMemoryKeyProvider : SnapshotKeyProvider {
    val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    var unavailable = false

    override fun get(): SecretKey {
        if (unavailable) throw SnapshotKeyException("Test key unavailable.")
        return key
    }
}

/** Test helpers shared by persistence and repository unit tests. */
object SnapshotTestFixtures {
    val VLESS_LINK =
        "vless://11111111-2222-3333-4444-555555555555@192.0.2.10:443" +
            "?security=reality&sni=example.invalid&fp=chrome&pbk=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA%3D" +
            "&sid=0123456789abcdef&type=tcp#Demo%20VLESS"

    const val SS_LINK = "ss://2022-blake3-aes-256-gcm:fake-password-not-real@198.51.100.20:8388#Demo%20SS"

    fun base64(lines: List<String>): String =
        Base64.getEncoder().encodeToString(lines.joinToString("\n").encodeToByteArray())
}
