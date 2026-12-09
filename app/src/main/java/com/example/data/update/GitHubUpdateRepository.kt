package com.example.data.update

import com.example.BuildConfig
import com.example.data.preferences.UserPreferencesRepository
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class GitHubReleaseAssetDto(
    @Json(name = "name") val name: String = "",
    @Json(name = "browser_download_url") val browserDownloadUrl: String = "",
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String = "",
    @Json(name = "name") val name: String? = null,
    @Json(name = "body") val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "assets") val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

interface GitHubReleasesApi {
    @Headers(
        "Accept: application/vnd.github+json",
        "X-GitHub-Api-Version: 2022-11-28",
        "User-Agent: Split-Sounds-Android",
    )
    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun getLatestRelease(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
    ): Response<GitHubReleaseDto>
}

sealed class UpdateCheckState {
    data object Idle : UpdateCheckState()
    data object Checking : UpdateCheckState()
    data class UpToDate(
        val currentVersion: String,
        val latestTag: String,
        val releaseUrl: String,
    ) : UpdateCheckState()

    data class UpdateAvailable(
        val currentVersion: String,
        val latestTag: String,
        val releaseName: String,
        val releaseNotes: String,
        val htmlUrl: String,
        val apkDownloadUrl: String?,
    ) : UpdateCheckState() {
        val preferredUpdateUrl: String
            get() = apkDownloadUrl?.takeIf { it.isNotBlank() } ?: htmlUrl
    }

    data class NoReleasesYet(
        val repoSlug: String,
        val releasesPageUrl: String,
    ) : UpdateCheckState()

    data class Error(val message: String) : UpdateCheckState()
}

class GitHubUpdateRepository {

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val api: GitHubReleasesApi = Retrofit.Builder()
        .baseUrl("https://api.github.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GitHubReleasesApi::class.java)

    suspend fun checkLatestRelease(
        repoSlug: String,
        currentVersion: String = BuildConfig.VERSION_NAME,
    ): UpdateCheckState {
        val normalized = UserPreferencesRepository.normalizeRepoSlug(repoSlug)
        val parts = normalized.split("/").filter { it.isNotBlank() }
        if (parts.size != 2) {
            return UpdateCheckState.Error("Enter a valid GitHub repository like sgtsteiny/Split-Sounds.")
        }
        val owner = parts[0]
        val repo = parts[1]
        val repoUrl = "https://github.com/$owner/$repo"

        return try {
            val response = api.getLatestRelease(owner, repo)
            if (response.isSuccessful) {
                val release = response.body()
                    ?: return UpdateCheckState.Error("Received an empty release response from GitHub.")
                val latestTag = release.tagName.ifBlank { "v$currentVersion" }
                val apkAsset = release.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true) && it.browserDownloadUrl.isNotBlank()
                }
                val htmlUrl = release.htmlUrl.ifBlank { "$repoUrl/releases" }

                if (isRemoteNewer(currentVersion = currentVersion, remoteTag = latestTag)) {
                    UpdateCheckState.UpdateAvailable(
                        currentVersion = currentVersion,
                        latestTag = latestTag,
                        releaseName = release.name?.takeIf { it.isNotBlank() } ?: "Split Sounds $latestTag",
                        releaseNotes = release.body?.trim()?.takeIf { it.isNotBlank() }
                            ?: "A new release is available on GitHub.",
                        htmlUrl = htmlUrl,
                        apkDownloadUrl = apkAsset?.browserDownloadUrl,
                    )
                } else {
                    UpdateCheckState.UpToDate(
                        currentVersion = currentVersion,
                        latestTag = latestTag,
                        releaseUrl = htmlUrl,
                    )
                }
            } else if (response.code() == 404) {
                UpdateCheckState.NoReleasesYet(
                    repoSlug = "$owner/$repo",
                    releasesPageUrl = "$repoUrl/releases",
                )
            } else if (response.code() == 403) {
                UpdateCheckState.Error("GitHub API rate limit reached. Try again in a few minutes.")
            } else {
                UpdateCheckState.Error("GitHub returned HTTP ${response.code()} while checking updates.")
            }
        } catch (e: Exception) {
            UpdateCheckState.Error("Could not reach GitHub: ${e.localizedMessage ?: "check internet connection"}")
        }
    }

    companion object {
        fun buildRepoUrl(repoSlug: String): String {
            val normalized = UserPreferencesRepository.normalizeRepoSlug(repoSlug)
                .ifBlank { "sgtsteiny/Split-Sounds" }
            return "https://github.com/$normalized"
        }

        fun isRemoteNewer(currentVersion: String, remoteTag: String): Boolean {
            val currentNums = parseSemVer(currentVersion)
            val remoteNums = parseSemVer(remoteTag)
            val maxLen = maxOf(currentNums.size, remoteNums.size)
            for (i in 0 until maxLen) {
                val c = currentNums.getOrElse(i) { 0 }
                val r = remoteNums.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }

        private fun parseSemVer(raw: String): List<Int> {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .substringBefore("+")
            return cleaned.split(".")
                .mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
                .ifEmpty { listOf(0) }
        }
    }
}
