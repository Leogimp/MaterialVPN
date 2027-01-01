package com.materialvpn.core.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Outcome of an update check, consumed by the Settings screen. */
sealed interface UpdateCheckResult {
    /** A check is running. */
    data object Checking : UpdateCheckResult

    /** The running build is the newest stable release. */
    data class UpToDate(
        val currentVersion: String,
    ) : UpdateCheckResult

    /** A newer stable release exists on GitHub. */
    data class Available(
        val latestVersion: String,
        val releaseUrl: String,
    ) : UpdateCheckResult

    /** GitHub could not be reached or answered unexpectedly. */
    data object Unreachable : UpdateCheckResult
}

/**
 * Latest stable release lookup on GitHub, mirroring the Windows client's
 * UpdateService (windows/src/UI/UpdateService.cs). It only compares the
 * running version against the newest release tag and reports the result —
 * nothing is ever installed; the Settings screen links to the releases page.
 *
 * Release tags are prefixed like "android-v0.2.23", so the numeric version is
 * pulled out of the tag with a regex, exactly like on Windows.
 */
class GitHubUpdateChecker(
    private val client: OkHttpClient = defaultClient(),
) {
    suspend fun check(currentVersion: String): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            try {
                val request =
                    Request
                        .Builder()
                        .url(LATEST_RELEASE_URL)
                        .header("User-Agent", "MaterialVPN/$currentVersion (Android)")
                        .get()
                        .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext UpdateCheckResult.Unreachable
                    val body = response.body?.string().orEmpty()
                    if (body.isBlank()) return@withContext UpdateCheckResult.Unreachable
                    val release = json.decodeFromString<GitHubReleaseDto>(body)
                    val tag = release.tagName?.trim().orEmpty()
                    val latest = parseVersion(tag) ?: return@withContext UpdateCheckResult.Unreachable
                    val display = latest.joinToString(".")
                    val url =
                        release.htmlUrl
                            ?.takeIf { it.isNotBlank() }
                            ?: RELEASES_URL
                    if (isNewerVersion(latest, parseVersion(currentVersion))) {
                        UpdateCheckResult.Available(latestVersion = display, releaseUrl = url)
                    } else {
                        UpdateCheckResult.UpToDate(currentVersion)
                    }
                }
            } catch (exception: Exception) {
                // Cancellation must never masquerade as a network failure.
                if (exception is CancellationException) throw exception
                UpdateCheckResult.Unreachable
            }
        }

    companion object {
        /** Human-facing releases page, opened in the browser from Settings. */
        const val RELEASES_URL: String = "https://github.com/Leogimp/MaterialVPN/releases/latest"

        private const val LATEST_RELEASE_URL: String =
            "https://api.github.com/repos/Leogimp/MaterialVPN/releases/latest"

        private val json = Json { ignoreUnknownKeys = true }

        /** Matches "1.2.3"-style runs (2+ dotted numbers) inside tags like "android-v0.2.23". */
        private val versionPattern = Regex("""\d+(?:\.\d+){1,3}""")

        /**
         * "v1.2.3" / "android-v0.2.23" / "1.2.3-beta" → [1, 2, 3]. The numeric
         * version may be embedded in a prefixed tag; null when the tag carries
         * no version at all.
         */
        fun parseVersion(version: String?): List<Int>? {
            if (version.isNullOrBlank()) return null
            val match = versionPattern.findAll(version.trim()).lastOrNull() ?: return null
            return match
                .value
                .split('.')
                .take(3)
                .map { part -> part.toIntOrNull() ?: return null }
        }

        /** True when [latest] is a strictly newer X.Y.Z than [current]. */
        fun isNewerVersion(
            latest: List<Int>,
            current: List<Int>?,
        ): Boolean {
            if (current == null) return false
            for (index in 0 until 3) {
                val l = latest.getOrElse(index) { 0 }
                val c = current.getOrElse(index) { 0 }
                if (l != c) return l > c
            }
            return false
        }

        private fun defaultClient(): OkHttpClient =
            OkHttpClient
                .Builder()
                .callTimeout(10, TimeUnit.SECONDS)
                .connectTimeout(10, TimeUnit.SECONDS)
                .build()
    }
}

@Serializable
private data class GitHubReleaseDto(
    @kotlinx.serialization.SerialName("tag_name") val tagName: String? = null,
    @kotlinx.serialization.SerialName("html_url") val htmlUrl: String? = null,
)
