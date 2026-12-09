package com.example.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val publishedAt: String,
    val releasePageUrl: String,
    val apkAssetName: String?,
    val apkSizeBytes: Long?,
    val hasUpdate: Boolean
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class Ready(val release: ReleaseInfo) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

object AppVersionComparator {
    private val numberRegex = Regex("\\d+")

    fun parseParts(version: String): List<Int> =
        numberRegex.findAll(version).mapNotNull { it.value.toIntOrNull() }.toList()

    /**
     * Returns true if [remoteTag] represents a newer version than [currentVersion].
     * Supports both `v1.0.5` and `v1.0-build-5` formats.
     */
    fun isRemoteNewer(currentVersion: String, remoteTag: String): Boolean {
        val current = parseParts(currentVersion)
        val remote = parseParts(remoteTag)
        if (remote.isEmpty()) return false
        val maxLen = maxOf(current.size, remote.size)
        for (i in 0 until maxLen) {
            val c = current.getOrElse(i) { 0 }
            val r = remote.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    /**
     * Validates that an external release URL points strictly to HTTPS GitHub for this repo.
     */
    fun isAllowedReleaseUrl(url: String, owner: String, repo: String): Boolean {
        val uri = try {
            URI(url)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host?.lowercase() ?: return false
        if (uri.scheme?.lowercase() != "https") return false
        if (host != "github.com") return false
        val expectedPrefix = "/${owner.lowercase()}/${repo.lowercase()}/releases"
        return uri.path?.lowercase()?.startsWith(expectedPrefix) == true
    }
}

class AppUpdateChecker(
    private val owner: String = DEFAULT_OWNER,
    private val repo: String = DEFAULT_REPO
) {
    companion object {
        const val DEFAULT_OWNER = "liueggy"
        const val DEFAULT_REPO = "Android_Control_App"
    }

    val fallbackReleasesUrl: String
        get() = "https://github.com/$owner/$repo/releases"

    suspend fun checkLatestRelease(currentVersionName: String): Result<ReleaseInfo> =
        withContext(Dispatchers.IO) {
            val apiUrl = "https://api.github.com/repos/$owner/$repo/releases/latest"
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "ChassisControl-Android")
                }

                val status = connection.responseCode
                if (status == HttpURLConnection.HTTP_NOT_FOUND) {
                    return@withContext Result.failure(IllegalStateException("仓库暂无已发布的 Release 版本"))
                }
                if (status !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("检查更新失败（HTTP $status）"))
                }

                val bodyText = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(bodyText)

                val tagName = json.optString("tag_name").trim()
                val title = json.optString("name").trim().ifEmpty { tagName }
                val notes = json.optString("body").trim()
                val publishedAt = json.optString("published_at").trim().take(10)
                val htmlUrl = json.optString("html_url").trim()
                    .takeIf { AppVersionComparator.isAllowedReleaseUrl(it, owner, repo) }
                    ?: fallbackReleasesUrl

                var apkName: String? = null
                var apkSize: Long? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkSize = asset.optLong("size", -1L).takeIf { it > 0L }
                            break
                        }
                    }
                }

                val hasUpdate = AppVersionComparator.isRemoteNewer(currentVersionName, tagName)
                Result.success(
                    ReleaseInfo(
                        tagName = tagName.ifEmpty { "未知版本" },
                        title = title.ifEmpty { "最新版本" },
                        notes = notes.ifEmpty { "暂无更新日志" },
                        publishedAt = publishedAt,
                        releasePageUrl = htmlUrl,
                        apkAssetName = apkName,
                        apkSizeBytes = apkSize,
                        hasUpdate = hasUpdate
                    )
                )
            } catch (_: Exception) {
                Result.failure(IllegalStateException("无法连接 GitHub，请检查网络后重试"))
            } finally {
                connection?.disconnect()
            }
        }
}
