package com.soundflow.remote.network

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
data class AndroidUpdateManifest(
    val versionCode: Int,
    val versionName: String,
    val notes: String = "",
    val url: String,
    val sha256: String? = null,
)

@Serializable
data class GitHubReleaseAsset(
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String,
    val digest: String? = null,
)

@Serializable
data class GitHubReleaseResponse(
    @SerialName("tag_name")
    val tagName: String,
    val body: String = "",
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

sealed class UpdateSource {
    data class GitHubReleases(val apiUrl: String) : UpdateSource()
    data class CustomManifest(val url: String) : UpdateSource()
}

internal data class ParsedGitHubRelease(
    val versionName: String,
    val notes: String,
    val apkAsset: GitHubReleaseAsset,
    val sha256: String?,
    val allAssets: List<GitHubReleaseAsset>,
)

data class UpdateCheckState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val upToDate: Boolean = false,
    val available: AndroidUpdateManifest? = null,
    val error: String? = null,
)

object AppUpdater {
    const val DEFAULT_GITHUB_REPO = "oooohber/soundflow"
    private const val LEGACY_PLACEHOLDER_REPO = "SEU_USUARIO/SEU_REPO"
    private const val USER_AGENT = "SoundFlow-Updater"
    private const val GITHUB_ACCEPT = "application/vnd.github+json"
    private const val PREFS_NAME = "soundflow_remote"
    private const val KEY_UPDATE_URL = "update_server_url"
    private const val UPDATE_APK_RELATIVE_PATH = "updates/soundflow-update.apk"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun loadUpdateUrl(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_UPDATE_URL, null)?.trim()
        return if (saved.isNullOrEmpty() || saved.equals(LEGACY_PLACEHOLDER_REPO, ignoreCase = true)) {
            DEFAULT_GITHUB_REPO
        } else {
            saved
        }
    }

    fun saveUpdateUrl(context: Context, url: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_UPDATE_URL, url.trim()).apply()
    }

    fun getAppVersionInfo(context: Context): Pair<Int, String> {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
        val versionName = info.versionName ?: "0.0.0"
        return versionCode to versionName
    }

    private fun parseSemver(v: String): Triple<Int, Int, Int> {
        val clean = v.trim()
            .trimStart('v', 'V')
            .substringBefore('-')
            .substringBefore('+')
        val parts = clean.split('.')
        val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return Triple(major, minor, patch)
    }

    internal fun isNewerVersion(current: String, latest: String): Boolean {
        val cur = parseSemver(current)
        val lat = parseSemver(latest)
        if (lat.first != cur.first) return lat.first > cur.first
        if (lat.second != cur.second) return lat.second > cur.second
        return lat.third > cur.third
    }

    private fun isValidGitHubSegment(segment: String): Boolean {
        if (segment.isEmpty() || segment == "." || segment == "..") return false
        return segment.all {
            it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '_' || it == '.' || it == '-'
        }
    }

    private fun isGitHubHost(host: String): Boolean {
        return host == "github.com" || host == "www.github.com" || host == "api.github.com"
    }

    internal fun isHttpsUrl(rawUrl: String): Boolean {
        if (rawUrl.any { it.code < 0x20 || it.code == 0x7F }) return false
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        if (uri.rawUserInfo != null || uri.userInfo != null) return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        val host = uri.host?.trim()?.lowercase(Locale.US)?.trimStart('[')?.trimEnd(']') ?: return false
        return scheme == "https" && host.isNotBlank()
    }

    internal fun isAllowedUpdateUrl(rawUrl: String): Boolean {
        if (rawUrl.any { it.code < 0x20 || it.code == 0x7F }) return false
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return false
        }
        if (uri.rawUserInfo != null || uri.userInfo != null) return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        val host = uri.host?.trim()?.lowercase(Locale.US)?.trimStart('[')?.trimEnd(']') ?: return false
        if (host.isBlank()) return false
        return when (scheme) {
            "https" -> true
            "http" -> isPrivateOrLoopbackHost(host)
            else -> false
        }
    }

    internal fun resolveUpdateSource(raw: String): UpdateSource? {
        if (raw.any { it.code < 0x20 || it.code == 0x7F }) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.equals(LEGACY_PLACEHOLDER_REPO, ignoreCase = true)) {
            return UpdateSource.GitHubReleases(
                "https://api.github.com/repos/$DEFAULT_GITHUB_REPO/releases/latest",
            )
        }
        if (trimmed.any { it.isWhitespace() }) return null

        if (!trimmed.contains("://")) {
            if (trimmed.contains('?') || trimmed.contains('#')) return null
            val parts = trimmed.split('/')
            if (parts.size != 2) return null
            val (owner, repo) = parts
            if (!isValidGitHubSegment(owner) || !isValidGitHubSegment(repo)) return null
            return UpdateSource.GitHubReleases(
                "https://api.github.com/repos/$owner/$repo/releases/latest",
            )
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (uri.rawUserInfo != null || uri.userInfo != null) return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        val host = uri.host?.trim()?.lowercase(Locale.US)?.trimStart('[')?.trimEnd(']') ?: return null
        if (host.isBlank()) return null

        if (scheme == "http" && isGitHubHost(host)) return null

        if (scheme == "https" && (host == "github.com" || host == "www.github.com")) {
            if (uri.port != -1 && uri.port != 443) return null
            val rawPath = (uri.rawPath ?: "").trimEnd('/')
            val normalizedPath = rawPath
                .removeSuffix("/releases/latest")
                .removeSuffix("/releases")
                .trimStart('/')
            val parts = if (normalizedPath.isEmpty()) emptyList() else normalizedPath.split('/')
            if (parts.any { it == "." || it == ".." }) return null
            if (parts.size == 2 && uri.rawQuery.isNullOrEmpty() && uri.rawFragment.isNullOrEmpty()) {
                val owner = parts[0]
                val repo = parts[1].removeSuffix(".git")
                if (!isValidGitHubSegment(owner) || !isValidGitHubSegment(repo)) return null
                return UpdateSource.GitHubReleases(
                    "https://api.github.com/repos/$owner/$repo/releases/latest",
                )
            }
            if (parts.size < 3) return null
        }

        if (scheme == "https" && host == "api.github.com") {
            if (uri.port != -1 && uri.port != 443) return null
            val parts = (uri.rawPath ?: "").trim('/').split('/')
            if (parts.any { it == "." || it == ".." }) return null
            if (parts.size == 5 &&
                parts[0] == "repos" &&
                parts[3] == "releases" &&
                parts[4] == "latest"
            ) {
                val owner = parts[1]
                val repo = parts[2]
                if (!isValidGitHubSegment(owner) || !isValidGitHubSegment(repo)) return null
                return UpdateSource.GitHubReleases(
                    "https://api.github.com/repos/$owner/$repo/releases/latest",
                )
            }
        }

        return if (isAllowedUpdateUrl(trimmed)) UpdateSource.CustomManifest(trimmed) else null
    }

    private fun isPrivateOrLoopbackHost(host: String): Boolean {
        if (host == "localhost" || (host.endsWith(".local") && host != ".local") || host == "::1") {
            return true
        }
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { part ->
            if (part.isEmpty() || part.any { it !in '0'..'9' }) return false
            val value = part.toIntOrNull() ?: return false
            if (value !in 0..255) return false
            value
        }
        val a = octets[0]
        val b = octets[1]
        return a == 127 ||
            a == 10 ||
            (a == 192 && b == 168) ||
            (a == 172 && b in 16..31)
    }

    internal fun isValidSha256Hex(raw: String?): Boolean {
        val trimmed = raw?.trim() ?: return false
        return trimmed.length == 64 && trimmed.all {
            it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
        }
    }

    internal fun extractSha256FromDigest(digest: String?): String? {
        val trimmed = digest?.trim() ?: return null
        val candidate = if (trimmed.startsWith("sha256:", ignoreCase = true)) {
            trimmed.substring(7).trim()
        } else {
            trimmed
        }
        return if (isValidSha256Hex(candidate)) candidate.lowercase(Locale.US) else null
    }

    internal fun extractSha256FromSums(sumsText: String, assetName: String): String? {
        val target = assetName.trim().removePrefix("./").lowercase(Locale.US)
        val lines = sumsText
            .removePrefix("\uFEFF")
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('#') }
            .toList()

        for (line in lines) {
            val wsIdx = line.indexOfFirst { it.isWhitespace() }
            if (wsIdx > 0) {
                val hashPart = line.substring(0, wsIdx)
                val filePart = line.substring(wsIdx)
                    .trim()
                    .removePrefix("*")
                    .removePrefix("./")
                    .lowercase(Locale.US)
                if (isValidSha256Hex(hashPart) && filePart == target) {
                    return hashPart.lowercase(Locale.US)
                }
            }
        }

        if (lines.size == 1 && isValidSha256Hex(lines[0])) {
            return lines[0].lowercase(Locale.US)
        }
        return null
    }

    internal fun selectApkAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        val preferred = assets.firstOrNull {
            val lower = it.name.lowercase(Locale.US)
            lower.startsWith("soundflow-") && lower.endsWith("-release.apk")
        }
        if (preferred != null) return preferred
        return assets.firstOrNull { it.name.lowercase(Locale.US).endsWith(".apk") }
    }

    private fun findChecksumAsset(
        assets: List<GitHubReleaseAsset>,
        targetAssetName: String,
    ): GitHubReleaseAsset? {
        val exact = "${targetAssetName.lowercase(Locale.US)}.sha256"
        return assets.firstOrNull { it.name.lowercase(Locale.US) == exact }
            ?: assets.firstOrNull { it.name.lowercase(Locale.US) == "sha256sums.txt" }
            ?: assets.firstOrNull { it.name.lowercase(Locale.US) == "checksums.txt" }
    }

    internal fun parseManifest(rawJson: String): AndroidUpdateManifest {
        return json.decodeFromString(rawJson)
    }

    internal fun parseGitHubRelease(rawJson: String): ParsedGitHubRelease {
        val release: GitHubReleaseResponse = json.decodeFromString(rawJson)
        val versionName = release.tagName.trim().trimStart('v', 'V')
        require(versionName.isNotBlank()) { "Release GitHub sem tag_name válido." }
        val apkAsset = selectApkAsset(release.assets)
            ?: error("Nenhum arquivo .apk encontrado na release.")
        require(isHttpsUrl(apkAsset.browserDownloadUrl)) {
            "URL do APK no GitHub bloqueada: use https://."
        }
        return ParsedGitHubRelease(
            versionName = versionName,
            notes = release.body,
            apkAsset = apkAsset,
            sha256 = extractSha256FromDigest(apkAsset.digest),
            allAssets = release.assets,
        )
    }

    private fun fetchText(url: String, acceptHeader: String? = null): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
        if (acceptHeader != null) {
            builder.header("Accept", acceptHeader)
        }
        httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                error("Servidor respondeu HTTP ${response.code}")
            }
            return response.body?.string()?.takeIf { it.isNotBlank() }
                ?: error("Resposta vazia do servidor")
        }
    }

    suspend fun checkForUpdate(
        manifestUrl: String,
        currentVersionCode: Int,
        currentVersionName: String = "0.0.0",
    ): Result<AndroidUpdateManifest?> = withContext(Dispatchers.IO) {
        runCatching {
            val source = resolveUpdateSource(manifestUrl)
                ?: error(
                    "Fonte inválida. Use usuario/repo (GitHub), URL https:// ou http:// em localhost/LAN privada.",
                )

            when (source) {
                is UpdateSource.GitHubReleases -> {
                    val bodyText = fetchText(source.apiUrl, acceptHeader = GITHUB_ACCEPT)
                    val parsed = parseGitHubRelease(bodyText)
                    if (!isNewerVersion(currentVersionName, parsed.versionName)) {
                        return@runCatching null
                    }
                    val resolvedSha256 = parsed.sha256 ?: run {
                        val checksumAsset = findChecksumAsset(parsed.allAssets, parsed.apkAsset.name)
                        if (checksumAsset == null) {
                            null
                        } else {
                            require(isHttpsUrl(checksumAsset.browserDownloadUrl)) {
                                "URL de checksums no GitHub bloqueada: use https://."
                            }
                            val sumsText = fetchText(checksumAsset.browserDownloadUrl.trim())
                            extractSha256FromSums(sumsText, parsed.apkAsset.name)
                        }
                    }
                    AndroidUpdateManifest(
                        versionCode = 0,
                        versionName = parsed.versionName,
                        notes = parsed.notes,
                        url = parsed.apkAsset.browserDownloadUrl.trim(),
                        sha256 = resolvedSha256,
                    )
                }

                is UpdateSource.CustomManifest -> {
                    val bodyText = fetchText(source.url)
                    val manifest = parseManifest(bodyText)
                    if (manifest.versionCode > currentVersionCode) manifest else null
                }
            }
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        manifest: AndroidUpdateManifest,
        onProgress: (Float) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val apkUrl = manifest.url.trim()
            require(isAllowedUpdateUrl(apkUrl)) {
                "URL do APK inválida. Use https:// (ou http:// apenas em localhost/LAN privada)."
            }

            val expectedHex = manifest.sha256?.trim().orEmpty()
            require(isValidSha256Hex(expectedHex)) {
                "Atualização bloqueada: manifesto sem hash SHA-256 válido."
            }

            val targetFile = File(context.cacheDir, UPDATE_APK_RELATIVE_PATH)
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) {
                targetFile.delete()
            }

            try {
                val request = Request.Builder()
                    .url(apkUrl)
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()

                val digest = MessageDigest.getInstance("SHA-256")

                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Falha ao baixar APK (HTTP ${response.code})")
                    }
                    val body = response.body ?: error("Resposta do APK vazia")
                    val totalBytes = body.contentLength()
                    var downloadedBytes = 0L

                    var lastReported = -1f
                    withContext(Dispatchers.Main) { onProgress(0f) }
                    lastReported = 0f
                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloadedBytes += read
                                if (totalBytes > 0L) {
                                    val progress = (downloadedBytes.toFloat() / totalBytes.toFloat())
                                        .coerceIn(0f, 1f)
                                    if (progress - lastReported >= 0.01f || progress >= 1f) {
                                        lastReported = progress
                                        withContext(Dispatchers.Main) { onProgress(progress) }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                    withContext(Dispatchers.Main) { onProgress(1f) }
                }

                val actualHex = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
                if (!actualHex.equals(expectedHex, ignoreCase = true)) {
                    targetFile.delete()
                    error("Verificação SHA-256 falhou. Arquivo descartado.")
                }

                val apkUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile,
                )

                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                withContext(Dispatchers.Main) {
                    context.startActivity(installIntent)
                }
            } catch (t: Throwable) {
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                throw t
            }
        }
    }
}
