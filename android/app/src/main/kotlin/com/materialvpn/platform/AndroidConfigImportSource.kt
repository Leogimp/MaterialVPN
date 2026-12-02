package com.materialvpn.platform

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.materialvpn.core.domain.model.ImportTextMode
import com.materialvpn.core.domain.util.ImportInputParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Narrow seam over the system document provider so the bounded-read logic stays
 * unit-testable on the JVM. The production binding uses `ContentResolver` SAF
 * queries only; no storage permission is required for document picker URIs.
 */
interface DocumentStreams {
    /** Declared provider size in bytes, or null when unknown. */
    fun querySize(document: ImportDocument): Long?

    /** Opens the document for reading, or null when the provider refuses. */
    fun open(document: ImportDocument): InputStream?
}

/** Production [DocumentStreams] binding around `ContentResolver`. */
class ContentResolverStreams(
    private val contentResolver: android.content.ContentResolver,
) : DocumentStreams {
    override fun querySize(document: ImportDocument): Long? =
        try {
            contentResolver
                .query(
                    Uri.parse(document.uri),
                    arrayOf(OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst() && index >= 0 && !cursor.isNull(index)) {
                        cursor.getLong(index)
                    } else {
                        null
                    }
                }
        } catch (_: Exception) {
            // Unknown size falls through to the bounded streaming read.
            null
        }

    override fun open(document: ImportDocument): InputStream? = contentResolver.openInputStream(Uri.parse(document.uri))
}

/**
 * Reads the primary clipboard's plain text, or null when the platform hides it,
 * for example on Android 10+ while the app is unfocused. Implementations must
 * never log clip content.
 */
fun interface ClipboardTextReader {
    fun readPrimaryText(): String?
}

/**
 * Android [ConfigImportSource] backed by the Storage Access Framework document
 * picker and the system clipboard. Add Config UI owns the `ActivityResultLauncher`;
 * this adapter only performs the read: documents are bounded to
 * [MAX_DOCUMENT_BYTES], parsing is delegated to the domain `ImportInputParser`,
 * failures are redacted [ImportReadFailure] values, and no imported content or
 * URI is ever logged.
 */
class AndroidConfigImportSource(
    private val documents: DocumentStreams,
    private val clipboardText: ClipboardTextReader,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ConfigImportSource {
    override suspend fun importDocument(document: ImportDocument): ConfigImportResult =
        withContext(ioDispatcher) {
            try {
                val declaredSize = documents.querySize(document)
                if (declaredSize != null && declaredSize > MAX_DOCUMENT_BYTES) {
                    return@withContext ConfigImportResult.ReadFailed(ImportReadFailure.TOO_LARGE)
                }
                val stream =
                    documents.open(document)
                        ?: return@withContext ConfigImportResult.ReadFailed(ImportReadFailure.UNREADABLE)
                stream.use { input ->
                    val text = readBoundedText(input, MAX_DOCUMENT_BYTES)
                    if (text == null) {
                        ConfigImportResult.ReadFailed(ImportReadFailure.TOO_LARGE)
                    } else {
                        ConfigImportResult.Parsed(ImportInputParser.parse(text, ImportTextMode.FILE))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Redacted on purpose: the exception may carry provider details.
                ConfigImportResult.ReadFailed(ImportReadFailure.UNREADABLE)
            }
        }

    override suspend fun importClipboard(): ConfigImportResult =
        withContext(ioDispatcher) {
            try {
                val text = clipboardText.readPrimaryText()
                if (text.isNullOrBlank()) {
                    ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE)
                } else {
                    ConfigImportResult.Parsed(ImportInputParser.parse(text, ImportTextMode.CLIPBOARD))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ConfigImportResult.ReadFailed(ImportReadFailure.CLIPBOARD_UNAVAILABLE)
            }
        }

    private fun readBoundedText(
        stream: InputStream,
        maxBytes: Long,
    ): String? {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var total = 0L
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            if (total + count > maxBytes) return null
            bytes.write(buffer, 0, count)
            total += count
        }
        // A UTF-8 BOM must not break the supported-prefix check on the first line.
        return String(bytes.toByteArray(), Charsets.UTF_8).removePrefix("\uFEFF")
    }

    companion object {
        /** Import files larger than 5 MiB are rejected as TOO_LARGE before parsing. */
        const val MAX_DOCUMENT_BYTES = 5L * 1024 * 1024

        private const val COPY_BUFFER_BYTES = 64 * 1024

        /** System clipboard binding; an inaccessible or non-text clip maps to null. */
        fun systemClipboardReader(context: Context): ClipboardTextReader =
            ClipboardTextReader {
                val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
                if (clip == null || clip.itemCount <= 0) {
                    null
                } else {
                    clip.getItemAt(0).text?.toString()
                }
            }

        /** Builds the production adapter bound to the application context. */
        fun fromContext(
            context: Context,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): AndroidConfigImportSource =
            AndroidConfigImportSource(
                documents = ContentResolverStreams(context.contentResolver),
                clipboardText = systemClipboardReader(context),
                ioDispatcher = ioDispatcher,
            )
    }
}
