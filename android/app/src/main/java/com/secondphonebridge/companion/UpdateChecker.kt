package com.secondphonebridge.companion

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Checks the public release channel and installs a newer companion build. */
internal object UpdateChecker {
    private val executor = Executors.newSingleThreadExecutor()
    private val checking = AtomicBoolean(false)
    private const val APK_NAME = "second-phone-bridge-android.apk"
    private const val PREFERENCES = "bridge.updates"
    private const val LAST_SEEN_ASSET = "lastSeenAssetUpdatedAt"
    const val ACTION_INSTALL_STATUS = "com.secondphonebridge.companion.UPDATE_INSTALL_STATUS"

    data class Candidate(val assetUrl: String, val assetUpdatedAt: String, val releaseName: String)

    sealed class Result {
        object UpToDate : Result()
        data class UpdateAvailable(val candidate: Candidate) : Result()
        data class Downloaded(val file: File, val versionName: String, val versionCode: Int) : Result()
        data class Failed(val detail: String) : Result()
    }

    fun check(context: Context, onResult: (Result) -> Unit) {
        if (!checking.compareAndSet(false, true)) return
        executor.execute {
            val result = try {
                val latest = fetchLatest(context)
                if (latest == null) {
                    Result.Failed("No update manifest was returned")
                } else if (latest.assetUpdatedAt == preferences(context).getString(LAST_SEEN_ASSET, null)) {
                    Result.UpToDate
                } else {
                    Result.UpdateAvailable(latest)
                }
            } catch (error: Exception) {
                Result.Failed(error.localizedMessage ?: "Could not check for updates")
            }
            checking.set(false)
            onResult(result)
        }
    }

    fun requestInstallPermission(context: Context): Boolean {
        // The self-install session needs this grant on every Android version the app supports
        // (minSdk 29), not only 12+; without it the session commit throws a SecurityException.
        return context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { context.startActivity(intent) } catch (_: Exception) { }
    }

    fun downloadAndInstall(context: Context, candidate: Candidate, onProgress: (Int) -> Unit = {}, onResult: (Result) -> Unit) {
        executor.execute {
            val result = try {
                val apk = download(context, candidate, onProgress)
                val info = packageInfo(context, apk)
                if (info == null) {
                    Result.Failed("The downloaded update is not a valid Android package")
                } else if (info.versionCode <= currentVersionCode(context)) {
                    Result.UpToDate
                } else {
                    install(context, apk)
                    Result.Downloaded(apk, info.versionName ?: "", info.versionCode)
                }
            } catch (error: Exception) {
                Result.Failed(error.localizedMessage ?: "Could not download the update")
            }
            onResult(result)
        }
    }

    fun rememberSeen(context: Context, candidate: Candidate) {
        preferences(context).edit().putString(LAST_SEEN_ASSET, candidate.assetUpdatedAt).apply()
    }

    fun forget(context: Context) {
        preferences(context).edit().remove(LAST_SEEN_ASSET).apply()
    }

    private fun fetchLatest(context: Context): Candidate? {
        val connection = openConnection(BuildConfig.UPDATE_RELEASE_URL)
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        val body = if (connection.responseCode in 200..299) {
            connection.inputStream.bufferedReader().use { it.readText() }
        } else {
            throw IllegalStateException("Update service returned HTTP ${connection.responseCode}")
        }
        connection.disconnect()
        val release = JSONObject(body)
        val assets = release.optJSONArray("assets") ?: return null
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            return Candidate(
                asset.optString("browser_download_url"),
                asset.optString("updated_at"),
                release.optString("name").ifBlank { "Android companion" }
            )
        }
        return null
    }

    private fun download(context: Context, candidate: Candidate, onProgress: (Int) -> Unit): File {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, APK_NAME)
        target.delete()
        val connection = openConnection(candidate.assetUrl)
        connection.connectTimeout = 8000
        connection.readTimeout = 20_000
        val body = connection.inputStream
        val total = connection.contentLengthLong.takeIf { it > 0 } ?: -1
        FileOutputStream(target).use { output ->
            val buffer = ByteArray(64 * 1024)
            var downloaded = 0L
            while (true) {
                val count = body.read(buffer)
                if (count <= 0) break
                output.write(buffer, 0, count)
                downloaded += count
                if (total > 0) onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
            }
            output.fd.sync()
        }
        body.close()
        connection.disconnect()
        return target
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        try { params.setAppPackageName(context.packageName) } catch (_: Exception) { }

        val sessionId = installer.createSession(params)
        val session = installer.openSession(sessionId)
        try {
            apk.inputStream().use { input ->
                session.openWrite("second-phone-bridge", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            val flags = if (Build.VERSION.SDK_INT >= 31) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                @Suppress("DEPRECATION")
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val statusIntent = Intent(context, UpdateInstallReceiver::class.java).setAction(UpdateChecker.ACTION_INSTALL_STATUS)
            val sender = PendingIntent.getBroadcast(context, 0, statusIntent, flags)
            session.commit(sender.intentSender)
        } finally {
            session.close()
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        return connection
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private fun currentVersionCode(context: Context): Int = try {
        packageInfo(context).versionCode
    } catch (_: Exception) {
        0
    }

    private fun packageInfo(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0)

    private fun packageInfo(context: Context, apk: File): PackageInfo? {
        return try {
            context.packageManager.getPackageArchiveInfo(apk.absolutePath, 0)
        } catch (_: Exception) {
            null
        }
    }
}

internal class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != UpdateChecker.ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                try { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
            }
            Toast.makeText(context, "Second Phone Bridge update is ready to install", Toast.LENGTH_SHORT).show()
            return
        }
        if (status != PackageInstaller.STATUS_FAILURE) return
        val detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
        val reason = when {
            detail.contains("INSTALL_FAILED_UPDATE_INCOMPATIBLE", true) || detail.contains("incompatible", true) || detail.contains("conflict", true) ->
                "the installed build was signed with a different key; uninstall it once, then install this update"
            detail.contains("INSTALL_FAILED_VERSION_DOWNGRADE", true) || detail.contains("downgrade", true) ->
                "the downloaded build is not newer than the installed one"
            detail.isNotBlank() -> detail
            else -> "the system installer rejected the update"
        }
        Toast.makeText(context, "Update failed: $reason", Toast.LENGTH_LONG).show()
    }
}
