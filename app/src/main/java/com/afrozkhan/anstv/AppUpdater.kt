package com.afrozkhan.anstv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String
)

object VersionCompare {
    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val r = parseParts(remoteTag)
        val c = parseParts(currentVersion)
        val maxLen = maxOf(r.size, c.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    private fun parseParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')
        if (cleaned.isBlank()) return listOf(0)
        return cleaned.split('.').map { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }
}

/**
 * Receives PackageInstaller commit results and launches Android TV's native
 * "Update ANS?" confirmation prompt with zero FileProvider / AndroidX dependencies.
 */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmIntent = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(context, "ANS updated successfully!", Toast.LENGTH_SHORT).show()
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                Toast.makeText(context, "Update cancelled", Toast.LENGTH_SHORT).show()
            }
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    ?: "Install failed (code $status)"
                Toast.makeText(context, "Update failed: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/**
 * Zero-dependency GitHub Releases updater for peacespreader96-bit/ANS-TV.
 * Checks /releases/latest, downloads the signed release APK, and installs via PackageInstaller.
 */
class AppUpdater(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun currentVersionName(): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.0.0"
        }.getOrDefault("2.0.0")
    }

    fun checkForUpdate(
        silent: Boolean,
        onResult: (ReleaseInfo?, String?) -> Unit
    ) {
        executor.execute {
            val current = currentVersionName()
            val result = runCatching { fetchLatestRelease() }
            mainHandler.post {
                result.fold(
                    onSuccess = { release ->
                        if (release == null) {
                            if (!silent) onResult(null, "No GitHub releases published yet.")
                        } else if (VersionCompare.isNewer(release.tagName, current)) {
                            onResult(release, null)
                        } else {
                            if (!silent) onResult(null, "You are on the latest version (v$current).")
                        }
                    },
                    onFailure = { err ->
                        if (!silent) {
                            onResult(null, "Update check failed: ${err.message ?: "No internet"}")
                        }
                    }
                )
            }
        }
    }

    fun downloadAndInstall(
        release: ReleaseInfo,
        onStatus: (String) -> Unit
    ) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            onStatus("Allow \"Install unknown apps\" for ANS, then tap Update again.")
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(permIntent) }
            return
        }

        onStatus("Downloading ${release.tagName}...")
        executor.execute {
            val outFile = File(context.cacheDir, "ans_tv_update.apk")
            val dlResult = runCatching {
                downloadFile(release.apkUrl, outFile)
                installApkViaSession(outFile)
            }
            mainHandler.post {
                dlResult.onSuccess {
                    onStatus("Opening installer for ${release.tagName}...")
                }.onFailure { err ->
                    onStatus("Download failed: ${err.message ?: "Network error"}")
                }
            }
        }
    }

    private fun fetchLatestRelease(): ReleaseInfo? {
        val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 10000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "ANS-TV-Updater")
        }
        return try {
            val code = conn.responseCode
            if (code == 404) return null
            if (code !in 200..299) error("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim()
            if (tag.isBlank()) return null
            val title = json.optString("name", tag).ifBlank { tag }
            val notes = json.optString("body", "").trim().take(240)
            val assets = json.optJSONArray("assets") ?: return null
            var apkUrl = ""
            var apkName = ""
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkName = name
                    apkUrl = a.optString("browser_download_url", "")
                    break
                }
            }
            if (apkUrl.isBlank()) return null
            ReleaseInfo(tag, title, notes, apkUrl, apkName)
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, target: File) {
        var currentUrl = urlStr
        var redirects = 0
        while (redirects < 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "ANS-TV-Updater")
            }
            try {
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                    currentUrl = loc
                    redirects++
                    continue
                }
                if (code !in 200..299) error("HTTP $code")
                conn.inputStream.use { input ->
                    FileOutputStream(target).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                        }
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }

    private fun installApkViaSession(apkFile: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            FileInputStream(apkFile).use { input ->
                session.openWrite("ans_tv_update", 0, apkFile.length()).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                    }
                    session.fsync(output)
                }
            }
            val callbackIntent = Intent(context, UpdateInstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
            session.commit(pendingIntent.intentSender)
        } finally {
            session.close()
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    companion object {
        private const val LATEST_RELEASE_API =
            "https://api.github.com/repos/peacespreader96-bit/ANS-TV/releases/latest"
    }
}
