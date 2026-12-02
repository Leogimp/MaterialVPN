package com.materialvpn.core.data.persistence

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import kotlinx.serialization.json.Json
import java.io.InputStream

/**
 * Pass-through serializer: DataStore stores the raw encrypted envelope bytes.
 * All encryption, schema, and integrity handling happens in the cipher and the
 * snapshot store, which own the structured failure mapping. Reads are bounded
 * before allocation so an oversized or hostile file cannot exhaust memory.
 */
object EncryptedAppDataSerializer : Serializer<ByteArray> {
    private val empty = ByteArray(0)

    override val defaultValue: ByteArray = empty

    override suspend fun readFrom(input: InputStream): ByteArray {
        var size = 0
        val chunks = ArrayList<ByteArray>()
        val buffer = ByteArray(READ_CHUNK_BYTES)
        while (true) {
            val read = input.read(buffer, 0, buffer.size)
            if (read <= 0) break
            size += read
            if (size > MAX_SNAPSHOT_BYTES) {
                throw CorruptionException("Snapshot exceeds the $MAX_SNAPSHOT_BYTES byte bound.")
            }
            chunks.add(buffer.copyOf(read))
        }
        if (chunks.size == 1) return chunks[0]
        val all = ByteArray(size)
        var offset = 0
        for (chunk in chunks) {
            chunk.copyInto(all, offset)
            offset += chunk.size
        }
        return all
    }

    override suspend fun writeTo(
        value: ByteArray,
        output: java.io.OutputStream,
    ) {
        output.write(value)
        output.flush()
    }

    private const val READ_CHUNK_BYTES = 64 * 1024
}

/** JSON configuration for the snapshot DTOs. */
internal val snapshotJson: Json =
    Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        classDiscriminator = "kind"
    }
