package io.github.aislopworks.tvremote.core.update

import io.github.aislopworks.tvremote.core.await
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** A published version of the app that can be downloaded. */
data class AppRelease(
    val versionName: String,
    val versionCode: Int,
    val notes: String,
    val apk: Asset,
    /** Expected SHA-256 of the APK, read from the `.sha256` file published next to it. */
    val checksumAsset: Asset?,
    val htmlUrl: String,
) {
    data class Asset(val name: String, val apiUrl: String, val size: Long)
}

/** Reads the latest release of a public GitHub repository. No account or token needed. */
class GitHubReleases(
    private val http: OkHttpClient,
    private val owner: String,
    private val repo: String,
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Returns the newest release, or null when the repository has none yet. */
    suspend fun latest(): AppRelease? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$owner/$repo/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get()
            .build()
        val body = http.newCall(request).await().use { response ->
            when (response.code) {
                200 -> response.peekBody(MAX_BYTES).string()
                // No releases yet (or the repository isn't public).
                404 -> return null
                403, 429 -> throw IOException("GitHub is busy right now. Try again in a few minutes.")
                else -> throw IOException("GitHub answered HTTP ${response.code}.")
            }
        }
        return parse(body)
    }

    internal fun parse(body: String): AppRelease? {
        val dto = json.decodeFromString<ReleaseDto>(body)
        if (dto.draft) return null
        val versionName = dto.tagName.removePrefix("v")
        val versionCode = AppVersion.codeOf(versionName) ?: return null
        val apk = dto.assets.firstOrNull { it.name.endsWith(".apk") } ?: return null
        val checksum = dto.assets.firstOrNull { it.name == apk.name + ".sha256" }
        return AppRelease(
            versionName = versionName,
            versionCode = versionCode,
            notes = dto.body.orEmpty().take(2_000),
            apk = AppRelease.Asset(apk.name, apk.url, apk.size),
            checksumAsset = checksum?.let { AppRelease.Asset(it.name, it.url, it.size) },
            htmlUrl = dto.htmlUrl,
        )
    }

    @Serializable
    private data class ReleaseDto(
        @SerialName("tag_name") val tagName: String,
        @SerialName("html_url") val htmlUrl: String = "",
        val body: String? = null,
        val draft: Boolean = false,
        val assets: List<AssetDto> = emptyList(),
    )

    @Serializable
    private data class AssetDto(val name: String, val url: String, val size: Long = 0)

    private companion object {
        const val MAX_BYTES = 1024L * 1024
    }
}

/**
 * Version names look like `1.4.27`. The version code is derived from them the same way in the
 * Gradle build, so the app can tell whether a release is newer than itself.
 */
object AppVersion {
    private val PATTERN = Regex("^(\\d{1,3})\\.(\\d{1,2})\\.(\\d{1,4})$")

    fun codeOf(versionName: String): Int? {
        val match = PATTERN.matchEntire(versionName.trim()) ?: return null
        val (major, minor, patch) = match.destructured
        return major.toInt() * 1_000_000 + minor.toInt() * 10_000 + patch.toInt()
    }
}
