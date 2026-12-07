package com.rcx.tv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object AppUpdateManager {
    private const val TAG = "AppUpdateManager"
    private const val REPO = "rohan3004/RCX-TV"
    private const val GITHUB_LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val GITHUB_RELEASES_URL = "https://api.github.com/repos/$REPO/releases"

    /** A release asset as the GitHub API lists it. [digest] is the API's `sha256:<hex>` field when present. */
    data class Asset(val name: String, val url: String, val size: Long, val digest: String? = null)

    // ── Integrity helpers (pure; unit-tested) ──

    /** Hosts a release APK / checksum may be fetched from, after redirects. Always https. */
    fun isTrustedDownloadUrl(url: String): Boolean {
        val uri = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com")
    }

    /** The release APK: `RCX-TV-*.apk` (also the old `JTV-*.apk` naming), else the first `.apk`. */
    fun pickApk(assets: List<Asset>): Asset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        return apks.firstOrNull { it.name.startsWith("RCX-TV", ignoreCase = true) || it.name.startsWith("JTV", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    /** The `<apk name>.sha256` asset published next to [apk], if any. */
    fun pickChecksumAsset(assets: List<Asset>, apk: Asset): Asset? =
        assets.firstOrNull { it.name.equals(apk.name + ".sha256", ignoreCase = true) }

    /**
     * A SHA-256 (64 hex chars, lower-cased) from `sha256sum` output ("<hex>  <file>"), a bare hash, or the
     * GitHub API `digest` value ("sha256:<hex>"). With several lines the one naming [fileName] wins.
     * Null when nothing valid is found.
     */
    fun parseSha256(text: String?, fileName: String? = null): String? {
        if (text.isNullOrBlank()) return null
        val hex = Regex("^[0-9a-fA-F]{64}$")
        val lines = text.lineSequence().map { it.trim().removePrefix("sha256:").trim() }.filter { it.isNotEmpty() }.toList()
        fun hashOf(line: String): String? = line.split(Regex("\\s+")).firstOrNull()?.takeIf { hex.matches(it) }?.lowercase()
        if (fileName != null) {
            lines.firstOrNull { l -> l.split(Regex("\\s+")).drop(1).any { it.trimStart('*').substringAfterLast('/') == fileName } }
                ?.let { hashOf(it) }?.let { return it }
        }
        return lines.firstNotNullOfOrNull { hashOf(it) }
    }

    fun sha256Hex(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** True when [file]'s SHA-256 equals [expectedHex] (case-insensitive, constant-time). False for a missing/invalid expectation. */
    fun verifySha256(file: File, expectedHex: String?): Boolean {
        val exp = expectedHex?.trim()?.lowercase()?.takeIf { it.length == 64 } ?: return false
        if (!file.isFile) return false
        return java.security.MessageDigest.isEqual(sha256Hex(file).toByteArray(), exp.toByteArray())
    }

    /** SHA-256 of the APK by download URL, from the last [checkForUpdate]; downloads without one are refused. */
    private val expectedDigests = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** The file and digest that passed verification in [downloadApk]; [installApk] re-checks the file against it. */
    @Volatile private var verified: Pair<String, String>? = null

    data class UpdateInfo(
        val versionName: String,
        val tagName: String,
        val changelog: String,
        val downloadUrl: String,
        val apkSize: Long,
        val isUpdateAvailable: Boolean,
        /** SHA-256 of the APK from the release metadata; null when the release has none (then it is not installed). */
        val sha256: String? = null,
    )

    fun getCurrentVersionName(context: Context): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    }

    /**
     * Parses semantic version string (e.g., "1.5.3" or "v1.5.3") into a comparable integer list.
     */
    private fun parseVersion(v: String): List<Int> {
        val core = v.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        return core.split(".").mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
    }

    /** "2.0-beta.3" -> 3, "2.0-beta" -> 1, "2.0" (stable) -> null. */
    private fun preReleaseNumber(v: String): Int? {
        val pre = v.trim().substringAfter('-', "")
        if (pre.isEmpty()) return null
        return pre.takeLastWhile { it.isDigit() }.toIntOrNull() ?: 1
    }

    fun isPreRelease(version: String) = preReleaseNumber(version) != null

    fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseVersion(remoteVersion)
        val currentParts = parseVersion(currentVersion)
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        // Same numbers: a stable release beats any beta of it; a later beta beats an earlier one.
        val rp = preReleaseNumber(remoteVersion)
        val cp = preReleaseNumber(currentVersion)
        return when {
            cp == null -> false
            rp == null -> true
            else -> rp > cp
        }
    }

    suspend fun checkForUpdate(context: Context): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            // Stable installs only ever see /releases/latest (GitHub excludes pre-releases there), so
            // they never move to a beta. Beta installs look at the newest releases, beta or stable.
            val onBeta = isPreRelease(getCurrentVersionName(context))
            val url = URL(if (onBeta) "$GITHUB_RELEASES_URL?per_page=10" else GITHUB_LATEST_RELEASE_URL)
            if (!isTrustedDownloadUrl(url.toString())) return@withContext Result.failure(IllegalStateException("Untrusted update URL"))
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 15000
            connection.setRequestProperty("User-Agent", "RCX-TV/${getCurrentVersionName(context)}")
            connection.setRequestProperty("Accept", "application/vnd.github.v3+json")

            if (connection.responseCode in 200..299) {
                val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                val json = if (!onBeta) JSONObject(responseText) else {
                    val list = org.json.JSONArray(responseText)
                    (0 until list.length()).map { list.getJSONObject(it) }
                        .filter { !it.optBoolean("draft", false) }
                        .maxWithOrNull { x, y ->
                            val a = x.optString("tag_name").removePrefix("v"); val b = y.optString("tag_name").removePrefix("v")
                            when { isNewerVersion(a, b) -> 1; isNewerVersion(b, a) -> -1; else -> 0 }
                        } ?: return@withContext Result.success(null)
                }
                val tagName = json.optString("tag_name", "")
                val remoteVersionName = tagName.removePrefix("v").removePrefix("V")
                val changelog = json.optString("body", "") // blank: the UI shows its own (translated) default

                val assetList = json.optJSONArray("assets")?.let { arr ->
                    (0 until arr.length()).map { arr.getJSONObject(it) }.map {
                        Asset(it.optString("name", ""), it.optString("browser_download_url", ""), it.optLong("size", 0L),
                            it.optString("digest", "").takeIf { d -> d.isNotBlank() })
                    }
                }.orEmpty()
                val apk = pickApk(assetList)
                if (apk == null || !isTrustedDownloadUrl(apk.url)) {
                    Log.w(TAG, "No usable APK asset found in release $tagName")
                    return@withContext Result.success(null)
                }
                val apkDownloadUrl = apk.url
                val apkSize = apk.size
                // Checksum from the release metadata: the CI-published "<apk>.sha256" asset, else GitHub's own digest field.
                val sha256 = pickChecksumAsset(assetList, apk)?.takeIf { isTrustedDownloadUrl(it.url) }
                    ?.let { fetchText(it.url, getCurrentVersionName(context))?.let { t -> parseSha256(t, apk.name) } }
                    ?: parseSha256(apk.digest)
                if (sha256 != null) expectedDigests[apkDownloadUrl] = sha256 else expectedDigests.remove(apkDownloadUrl)

                val currentVersion = getCurrentVersionName(context)
                val isAvailable = isNewerVersion(remoteVersionName, currentVersion)

                val updateInfo = UpdateInfo(
                    versionName = remoteVersionName,
                    tagName = tagName,
                    changelog = changelog,
                    downloadUrl = apkDownloadUrl,
                    apkSize = apkSize,
                    isUpdateAvailable = isAvailable,
                    sha256 = sha256,
                )
                return@withContext Result.success(updateInfo)
            } else {
                Log.e(TAG, "Failed to check update: HTTP ${connection.responseCode}")
                return@withContext Result.failure(Exception("HTTP ${connection.responseCode} while checking for update"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error checking update", e)
            Result.failure(e)
        } finally {
            connection?.disconnect()
        }
    }

    /** Small https-only text download (the .sha256 asset); null on any failure. Follows GitHub's https redirects. */
    private fun fetchText(startUrl: String, versionName: String): String? = runCatching {
        var current = startUrl
        repeat(6) {
            if (!isTrustedDownloadUrl(current)) return null
            val c = URL(current).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 10000; c.readTimeout = 15000
                c.setRequestProperty("User-Agent", "RCX-TV/$versionName")
                val st = c.responseCode
                if (st in 300..399) { current = c.getHeaderField("Location") ?: return null }
                else if (st in 200..299) return c.inputStream.use { ins -> String(ins.readNBytesCompat(4096), Charsets.UTF_8) }
                else return null
            } finally { c.disconnect() }
        }
        null
    }.getOrNull()

    private fun InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (out.size() < max) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    suspend fun downloadApk(
        context: Context,
        downloadUrl: String,
        onProgress: (bytesDownloaded: Long, totalBytes: Long, progress: Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        // Private cache (file_paths.xml cache-path): on Android 9 and older, any app with storage
        // permission could swap an APK in external app storage before the installer reads it.
        val expected = expectedDigests[downloadUrl]
        if (expected == null || !isTrustedDownloadUrl(downloadUrl)) {
            // No checksum in the release metadata, or not an https GitHub URL: never fetch an APK we cannot verify.
            return@withContext Result.failure(SecurityException("Update has no verifiable checksum"))
        }
        verified = null
        val targetFile = File(context.cacheDir, "RCX-TV_update.apk")
        if (targetFile.exists()) targetFile.delete()
        // Older versions saved it in external app storage; don't leave that copy behind.
        context.getExternalFilesDir(null)?.let { File(it, "RCX-TV_update.apk").delete() }

        var connection: HttpURLConnection? = null
        var inputStream: InputStream? = null
        var outputStream: FileOutputStream? = null

        try {
            var redirectCount = 0
            var currentUrl = downloadUrl
            var conn: HttpURLConnection

            while (true) {
                val url = URL(currentUrl)
                conn = url.openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.setRequestProperty("User-Agent", "RCX-TV/${getCurrentVersionName(context)}")

                val status = conn.responseCode
                if (status in 300..399) {
                    val newUrl = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (newUrl == null || redirectCount++ > 8) {
                        return@withContext Result.failure(Exception("Too many redirects downloading APK"))
                    }
                    // Only https hops on GitHub's hosts: a redirect to http:// or elsewhere is refused.
                    if (!isTrustedDownloadUrl(newUrl)) return@withContext Result.failure(SecurityException("Untrusted redirect"))
                    currentUrl = newUrl
                } else if (status in 200..299) {
                    connection = conn
                    break
                } else {
                    return@withContext Result.failure(Exception("Failed to download APK: HTTP $status"))
                }
            }

            val totalBytes = connection.contentLengthLong
            inputStream = connection.inputStream
            outputStream = FileOutputStream(targetFile)

            val buffer = ByteArray(32 * 1024)
            var bytesDownloaded = 0L
            var read: Int

            while (inputStream.read(buffer).also { read = it } != -1) {
                outputStream.write(buffer, 0, read)
                bytesDownloaded += read
                val progress = if (totalBytes > 0) bytesDownloaded.toFloat() / totalBytes.toFloat() else 0f
                onProgress(bytesDownloaded, totalBytes, progress)
            }
            outputStream.flush()
            // A connection closed early still ends the read loop normally: never hand a cut-off APK to the installer.
            if (totalBytes > 0 && bytesDownloaded != totalBytes) {
                targetFile.delete()
                return@withContext Result.failure(Exception("Download incomplete ($bytesDownloaded of $totalBytes bytes). Try again."))
            }
            // Verify before anything can launch the installer.
            if (!verifySha256(targetFile, expected)) {
                targetFile.delete()
                return@withContext Result.failure(SecurityException("Checksum mismatch: the downloaded update was discarded."))
            }
            verified = targetFile.absolutePath to expected
            Result.success(targetFile)
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading APK: ${e.javaClass.simpleName}")
            if (targetFile.exists()) targetFile.delete()
            Result.failure(e)
        } finally {
            runCatching { outputStream?.close() }
            runCatching { inputStream?.close() }
            connection?.disconnect()
        }
    }

    fun installApk(context: Context, apkFile: File): Result<Unit> {
        return try {
            if (!apkFile.exists()) return Result.failure(Exception("APK file does not exist"))
            // Re-check right before launching: the file must be the one that passed verification, unchanged.
            val ok = verified?.let { (path, digest) -> path == apkFile.absolutePath && verifySha256(apkFile, digest) } == true
            if (!ok) {
                apkFile.delete()
                return Result.failure(SecurityException("Update file is not verified; not installing."))
            }
            if (!signedLikeInstalled(context, apkFile)) {
                apkFile.delete()
                return Result.failure(SecurityException("Update is signed with a different key; not installing."))
            }

            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )

            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            context.startActivity(intent)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Error launching package installer", e)
            Result.failure(e)
        }
    }

    /** The APK's signing certificate must match the installed app's (Android enforces it too; this stops a misleading prompt). */
    @Suppress("DEPRECATION")
    private fun signedLikeInstalled(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        fun digests(sigs: Array<android.content.pm.Signature>?): Set<String> = sigs.orEmpty().map {
            java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }.toSet()
        val installed: Set<String>
        val candidate: Set<String>
        if (Build.VERSION.SDK_INT >= 28) {
            val flag = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            val cur = pm.getPackageInfo(context.packageName, flag).signingInfo ?: return false
            val new = pm.getPackageArchiveInfo(apk.absolutePath, flag)?.signingInfo ?: return false
            installed = digests(if (cur.hasPastSigningCertificates()) cur.signingCertificateHistory else cur.apkContentsSigners)
            candidate = digests(new.apkContentsSigners)
        } else {
            val flag = android.content.pm.PackageManager.GET_SIGNATURES
            installed = digests(pm.getPackageInfo(context.packageName, flag).signatures)
            candidate = digests(pm.getPackageArchiveInfo(apk.absolutePath, flag)?.signatures)
        }
        candidate.isNotEmpty() && installed.any { it in candidate }
    }.getOrDefault(false)
}
