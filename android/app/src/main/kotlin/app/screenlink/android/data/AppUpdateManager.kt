package app.screenlink.android.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

data class AvailableAppUpdate(
    val version: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val releaseUrl: String
)

enum class UpdateInstallResult {
    LAUNCHED,
    NEEDS_UNKNOWN_SOURCES_PERMISSION,
    INCOMPATIBLE_PACKAGE,
    VERSION_NOT_NEWER,
    INVALID_APK,
    FAILED
}

sealed class UpdateCheckResult {
    data class Available(val update: AvailableAppUpdate) : UpdateCheckResult()
    data class UpToDate(val latestVersion: String) : UpdateCheckResult()
    data class Unavailable(val reason: String, val httpCode: Int? = null) : UpdateCheckResult()
    data class InvalidRelease(val reason: String) : UpdateCheckResult()
}

class AppUpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun checkForUpdate(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(RELEASES_LATEST_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string()
                val result = parseReleaseResponse(resp.code, raw, currentVersion)
                if (result is UpdateCheckResult.Unavailable) {
                    Log.w(TAG, "Update check unavailable HTTP ${resp.code}")
                } else if (result is UpdateCheckResult.InvalidRelease) {
                    Log.w(TAG, "Update check invalid release: ${result.reason}")
                }
                result
            }
        }.getOrElse { err ->
            Log.w(TAG, "Update check error: ${err.message}")
            UpdateCheckResult.Unavailable("Sem conexão ou servidor indisponível.")
        }
    }

    suspend fun downloadApk(url: String, onProgress: (Float) -> Unit): File? = withContext(Dispatchers.IO) {
        if (!url.startsWith("https://", ignoreCase = true)) return@withContext null
        runCatching {
            val updatesDir = File(appContext.cacheDir, UPDATES_DIR_NAME).apply {
                if (!exists()) mkdirs()
            }
            updatesDir.listFiles()?.forEach { existing ->
                if (existing.isFile) runCatching { existing.delete() }
            }
            val target = File(updatesDir, APK_FILE_NAME)
            val temp = File(updatesDir, "$APK_FILE_NAME.tmp")

            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", USER_AGENT)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "APK download failed HTTP ${resp.code}")
                    return@use null
                }
                val body = resp.body ?: return@use null
                val totalBytes = body.contentLength()
                var downloaded = 0L
                var lastEmitted = -1f
                body.byteStream().use { input ->
                    FileOutputStream(temp).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val progress = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                if (progress - lastEmitted >= 0.01f || progress >= 1f) {
                                    lastEmitted = progress
                                    onProgress(progress)
                                }
                            }
                        }
                        output.flush()
                    }
                }
                if (!temp.isFile || temp.length() <= 0L) {
                    runCatching { temp.delete() }
                    return@use null
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    runCatching { temp.delete() }
                }
                onProgress(1f)
                target
            }
        }.getOrElse { err ->
            Log.w(TAG, "APK download error: ${err.message}")
            null
        }
    }

    fun launchInstaller(context: Context, apkFile: File): UpdateInstallResult {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return UpdateInstallResult.INVALID_APK
        }
        return runCatching {
            val pm = context.packageManager
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
            val currentInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val archiveVersionCode = archiveInfo?.let { PackageInfoCompat.getLongVersionCode(it) }
            val currentVersionCode = PackageInfoCompat.getLongVersionCode(currentInfo)
            val compatibilityIssue = evaluateApkCompatibility(
                archivePackageName = archiveInfo?.packageName,
                currentPackageName = context.packageName,
                archiveVersionCode = archiveVersionCode,
                currentVersionCode = currentVersionCode
            )
            if (compatibilityIssue != null) {
                Log.w(TAG, "APK compatibility rejected: $compatibilityIssue")
                return@runCatching compatibilityIssue
            }
            if (!pm.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(permIntent)
                return@runCatching UpdateInstallResult.NEEDS_UNKNOWN_SOURCES_PERMISSION
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            UpdateInstallResult.LAUNCHED
        }.getOrElse { err ->
            Log.w(TAG, "Launch installer failed: ${err.message}")
            UpdateInstallResult.FAILED
        }
    }

    companion object {
        private const val TAG = "ScreenLinkUpdater"
        private const val RELEASES_LATEST_URL = "https://api.github.com/repos/mqteuss/screenlink/releases/latest"
        private const val USER_AGENT = "ScreenLink-Android"
        private const val APK_ASSET_NAME = "ScreenLink-Android.apk"
        private const val UPDATES_DIR_NAME = "updates"
        private const val APK_FILE_NAME = "ScreenLink-Update.apk"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private val releaseJson = Json { ignoreUnknownKeys = true; isLenient = true }

        fun parseReleaseResponse(
            httpCode: Int,
            rawBody: String?,
            currentVersion: String
        ): UpdateCheckResult {
            if (httpCode !in 200..299) {
                return UpdateCheckResult.Unavailable(
                    reason = "Servidor de atualizações indisponível (HTTP $httpCode).",
                    httpCode = httpCode
                )
            }
            val body = rawBody?.trim().orEmpty()
            if (body.isEmpty()) {
                return UpdateCheckResult.InvalidRelease("Resposta vazia do servidor de atualizações.")
            }
            val obj = runCatching { releaseJson.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return UpdateCheckResult.InvalidRelease("Resposta inválida do servidor de atualizações.")
            val tagName = obj.str("tag_name")?.trim().orEmpty()
            if (tagName.isBlank()) {
                return UpdateCheckResult.InvalidRelease("Versão ausente na publicação.")
            }
            if (parseVersionParts(tagName) == null || parseVersionParts(currentVersion) == null) {
                return UpdateCheckResult.InvalidRelease("Formato de versão inválido na publicação.")
            }
            val cleanVersion = normalizeVersionTag(tagName).ifBlank { tagName.removePrefix("v").removePrefix("V") }
            if (!isNewerVersion(tagName, currentVersion)) {
                return UpdateCheckResult.UpToDate(cleanVersion)
            }
            val releaseUrl = obj.str("html_url").orEmpty()
            val assets = obj["assets"]?.let { runCatching { it.jsonArray }.getOrNull() }
                ?: return UpdateCheckResult.InvalidRelease("Publicação sem anexos de instalação.")
            val apkAsset = assets.mapNotNull { elem ->
                runCatching { elem.jsonObject }.getOrNull()
            }.firstOrNull { asset ->
                asset.str("name").equals(APK_ASSET_NAME, ignoreCase = true)
            } ?: return UpdateCheckResult.InvalidRelease("Publicação sem o instalador $APK_ASSET_NAME.")

            val downloadUrl = apkAsset.str("browser_download_url")?.takeIf {
                it.startsWith("https://", ignoreCase = true)
            } ?: return UpdateCheckResult.InvalidRelease("Link de download inválido ou não HTTPS.")
            val sizeBytes = apkAsset.long("size") ?: 0L

            return UpdateCheckResult.Available(
                AvailableAppUpdate(
                    version = cleanVersion,
                    downloadUrl = downloadUrl,
                    sizeBytes = sizeBytes,
                    releaseUrl = releaseUrl
                )
            )
        }

        /**
         * Returns null when the APK metadata is compatible with the installed app,
         * or a specific [UpdateInstallResult] error when installation should be blocked.
         */
        fun evaluateApkCompatibility(
            archivePackageName: String?,
            currentPackageName: String,
            archiveVersionCode: Long?,
            currentVersionCode: Long
        ): UpdateInstallResult? {
            if (archivePackageName.isNullOrBlank() || archiveVersionCode == null) {
                return UpdateInstallResult.INVALID_APK
            }
            if (archivePackageName != currentPackageName) {
                return UpdateInstallResult.INCOMPATIBLE_PACKAGE
            }
            if (archiveVersionCode <= currentVersionCode) {
                return UpdateInstallResult.VERSION_NOT_NEWER
            }
            return null
        }

        private fun JsonObject.str(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.long(key: String): Long? =
            (this[key] as? JsonPrimitive)?.longOrNull

        internal fun normalizeVersionTag(raw: String): String {
            return raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .trim()
        }

        fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
            val remoteParts = parseVersionParts(remoteTag) ?: return false
            val currentParts = parseVersionParts(currentVersion) ?: return false
            val maxLen = max(remoteParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val r = remoteParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun parseVersionParts(raw: String): List<Int>? {
            val cleaned = normalizeVersionTag(raw)
            if (cleaned.isBlank()) return null
            val segments = cleaned.split('.')
            if (segments.isEmpty()) return null
            val parsed = segments.map { seg -> seg.toIntOrNull() ?: return null }
            return if (parsed.any { it < 0 }) null else parsed
        }
    }
}
