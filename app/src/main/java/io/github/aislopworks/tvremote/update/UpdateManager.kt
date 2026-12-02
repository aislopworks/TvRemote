package io.github.aislopworks.tvremote.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.pm.PackageInfoCompat
import io.github.aislopworks.tvremote.BuildConfig
import io.github.aislopworks.tvremote.core.await
import io.github.aislopworks.tvremote.core.update.AppRelease
import io.github.aislopworks.tvremote.core.update.GitHubReleases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Checking(val userInitiated: Boolean) : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float?) : UpdateState

    /** Android needs the user to allow this app to install updates first. */
    data class NeedsPermission(val release: AppRelease) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Checks GitHub Releases for a newer version, downloads it, verifies it and hands it to
 * Android's installer, which always asks the user to confirm.
 *
 * Lives for the whole process so a download keeps going if the screen rotates, and so the
 * installer's result can find it. It only ever holds the Application context.
 */
class UpdateManager(context: Context, private val scope: CoroutineScope) {

    private val appContext = context.applicationContext

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false) // never downgrade from HTTPS
        .build()

    private val releases = GitHubReleases(http, BuildConfig.UPDATE_OWNER, BuildConfig.UPDATE_REPO)
    private val updateDir = File(appContext.cacheDir, "updates")
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null
    private var startupCheckDone = false

    val enabled: Boolean get() = BuildConfig.UPDATES_ENABLED

    /** Runs once per app launch. Stays quiet unless an update is found. */
    fun checkOnStartup() {
        if (!enabled || startupCheckDone) return
        startupCheckDone = true
        scope.launch(Dispatchers.IO) { runCatching { updateDir.listFiles()?.forEach { it.delete() } } }
        check(userInitiated = false)
    }

    /** The "Check for updates" button. */
    fun check(userInitiated: Boolean = true) {
        if (!enabled) {
            if (userInitiated) _state.value = UpdateState.Failed("Updates are turned off in test builds.")
            return
        }
        if (job?.isActive == true) return
        _state.value = UpdateState.Checking(userInitiated)
        job = scope.launch {
            _state.value = try {
                val latest = releases.latest()
                if (latest != null && latest.versionCode > BuildConfig.VERSION_CODE) {
                    UpdateState.Available(latest)
                } else if (userInitiated) {
                    UpdateState.UpToDate
                } else {
                    UpdateState.Idle
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "Update check failed", e)
                if (userInitiated) UpdateState.Failed("Couldn't check for updates. Check your internet connection.") else UpdateState.Idle
            }
        }
    }

    fun download(release: AppRelease) {
        if (job?.isActive == true) return
        if (!appContext.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(release)
            return
        }
        _state.value = UpdateState.Downloading(release, null)
        job = scope.launch {
            try {
                val apk = downloadAndVerify(release)
                _state.value = UpdateState.Installing
                install(apk)
            } catch (e: CancellationException) {
                _state.value = UpdateState.Idle
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update failed", e)
                _state.value = UpdateState.Failed(e.message ?: "The update couldn't be downloaded.")
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = UpdateState.Idle
    }

    fun dismiss() {
        if (job?.isActive != true) _state.value = UpdateState.Idle
    }

    /** Called by [InstallResultReceiver]. */
    internal fun onInstallResult(status: Int, message: String?) {
        _state.value = when (status) {
            PackageInstaller.STATUS_SUCCESS -> UpdateState.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> UpdateState.Idle // the user tapped Cancel
            PackageInstaller.STATUS_FAILURE_CONFLICT,
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE,
            -> UpdateState.Failed("This update was signed differently from the installed app, so Android refused it. Uninstall the app once and install the new version from GitHub.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> UpdateState.Failed("Not enough storage space to install the update.")
            else -> UpdateState.Failed("The update couldn't be installed${message?.let { ": $it" } ?: "."}")
        }
        runCatching { updateDir.listFiles()?.forEach { it.delete() } }
    }

    private suspend fun downloadAndVerify(release: AppRelease): File = withContext(Dispatchers.IO) {
        val checksumAsset = release.checksumAsset ?: throw IOException("This release has no checksum file, so it can't be verified.")
        val expected = assetRequest(checksumAsset.apiUrl).let { request ->
            http.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw IOException("Couldn't download the checksum (HTTP ${response.code}).")
                response.peekBody(4_096).string().trim().substringBefore(' ').lowercase()
            }
        }
        if (!expected.matches(Regex("^[0-9a-f]{64}$"))) throw IOException("The release checksum file is malformed.")

        updateDir.mkdirs()
        val partial = File(updateDir, "update.apk.part")
        val target = File(updateDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")

        http.newCall(assetRequest(release.apk.apiUrl)).await().use { response ->
            if (!response.isSuccessful) throw IOException("Couldn't download the update (HTTP ${response.code}).")
            val body = response.body ?: throw IOException("The download was empty.")
            val total = body.contentLength().takeIf { it > 0 } ?: release.apk.size.takeIf { it > 0 }
            if (total != null && total > MAX_APK_BYTES) throw IOException("The update file is unexpectedly large.")
            var read = 0L
            var lastReported = -1
            body.byteStream().use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        read += n
                        if (read > MAX_APK_BYTES) throw IOException("The update file is unexpectedly large.")
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        if (total != null) {
                            val percent = (read * 100 / total).toInt()
                            if (percent != lastReported) {
                                lastReported = percent
                                _state.update { (it as? UpdateState.Downloading)?.copy(progress = percent / 100f) ?: it }
                            }
                        }
                    }
                }
            }
        }

        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) {
            partial.delete()
            throw IOException("The download was damaged (checksum mismatch). Please try again.")
        }
        if (!partial.renameTo(target)) throw IOException("Couldn't save the update.")
        verifyApk(target, release)
        target
    }

    /** Refuses anything that isn't a newer build of this same app, signed with the same key. */
    private fun verifyApk(apk: File, release: AppRelease) {
        val pm = appContext.packageManager
        val archive = packageInfo(pm, apk.path, archive = true) ?: throw IOException("The update file isn't a valid app.")
        if (archive.packageName != appContext.packageName) throw IOException("The update is for a different app.")
        if (PackageInfoCompat.getLongVersionCode(archive) <= BuildConfig.VERSION_CODE) {
            throw IOException("The downloaded version (${release.versionName}) isn't newer than this one.")
        }
        val installed = packageInfo(pm, appContext.packageName, archive = false) ?: throw IOException("Couldn't read this app's signature.")
        if (signatures(installed) != signatures(archive) || signatures(archive).isEmpty()) {
            throw IOException("The update isn't signed with this app's key, so it was rejected for your safety.")
        }
    }

    @Suppress("DEPRECATION")
    private fun packageInfo(pm: PackageManager, pathOrName: String, archive: Boolean): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        return runCatching {
            when {
                archive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                    pm.getPackageArchiveInfo(pathOrName, PackageManager.PackageInfoFlags.of(flags.toLong()))
                archive -> pm.getPackageArchiveInfo(pathOrName, flags)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                    pm.getPackageInfo(pathOrName, PackageManager.PackageInfoFlags.of(flags.toLong()))
                else -> pm.getPackageInfo(pathOrName, flags)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun signatures(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            info.signatures
        }
        val sha = MessageDigest.getInstance("SHA-256")
        return sigs.orEmpty().map { sig -> sha.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    private suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = appContext.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appContext.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(appContext, InstallResultReceiver::class.java).setPackage(appContext.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pending = PendingIntent.getBroadcast(appContext, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(sessionId) }
            throw IOException("Couldn't start the installer.", e)
        }
    }

    private fun assetRequest(apiUrl: String) = Request.Builder()
        .url(apiUrl)
        .header("Accept", "application/octet-stream")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .get()
        .build()

    private companion object {
        const val TAG = "UpdateManager"
        const val MAX_APK_BYTES = 150L * 1024 * 1024
    }
}
