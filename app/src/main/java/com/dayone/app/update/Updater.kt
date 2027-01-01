package com.dayone.app.update

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.dayone.app.BuildConfig
import com.dayone.app.DayOneApp
import com.dayone.app.data.JobState
import com.dayone.app.ui.screens.Legal
import com.dayone.app.video.ExportManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Keeps the app up to date with its GitHub releases.
 *
 * A new version is looked for when the app is opened, at most twice a day, and downloaded
 * straight away on Wi-Fi. Android has to be told once that DayOne may install apps. From
 * then on, on Android 12 and later, updates go in by themselves overnight while the screen
 * is off, so the app never closes under someone using it; before that, Android asks each time.
 */
class Updater(
    private val app: DayOneApp,
    private val scope: CoroutineScope,
    private val releases: GitHubReleases = GitHubReleases()
) {

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        /** Found, but not fetched because this is mobile data. */
        data class Available(val release: Release) : State
        data class Downloading(val version: String, val progress: Float) : State
        data class Ready(val version: String) : State
        /** [confirm] is Android's own prompt, once it has one to show. */
        data class Installing(val version: String, val confirm: Intent? = null) : State
        data class Failed(val message: String) : State
    }

    private val prefs = app.getSharedPreferences("dayone_updates", Context.MODE_PRIVATE)
    private val folder = File(app.cacheDir, "updates")
    private val working = Mutex()

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Set while the camera is open, where an update would throw away an unsaved photo. */
    @Volatile var cameraOpen = false

    /** Google Play updates its own copies, and doesn't allow them to update themselves. */
    val supported: Boolean by lazy { BuildConfig.SELF_UPDATE && installedBy() != PLAY_STORE }

    private val settings get() = app.settingsRepository.current

    /** The app has come to the front, or the policy has just been accepted. */
    fun onResume() {
        // The network is off limits until the policy that describes this has been accepted.
        if (!supported || settings.acceptedTermsVersion < Legal.TERMS_VERSION) return
        scope.launch {
            if (_state.value == State.Idle) readDownloaded()
            // Back from the system switch that allows installs - which restarts the app on
            // some versions of Android, hence remembering it on disk.
            if (prefs.getBoolean(K_RESUME_INSTALL, false)) {
                prefs.edit().remove(K_RESUME_INSTALL).apply()
                if (_state.value is State.Ready && mayInstall()) return@launch install()
            }
            if (!settings.autoUpdate) return@launch
            val sinceLast = System.currentTimeMillis() - prefs.getLong(K_LAST_CHECK, 0L)
            if (sinceLast !in 0 until CHECK_INTERVAL_MILLIS) check(asked = false)
        }
    }

    fun checkNow() {
        if (supported) scope.launch { check(asked = true) }
    }

    fun download(release: Release) {
        scope.launch { exclusively { fetch(release, asked = true) } }
    }

    /** Installs what has been downloaded, sending the user through Android's permission first if needed. */
    fun installNow() {
        val now = _state.value
        if (now is State.Installing && now.confirm != null) return askAndroid(now.version, now.confirm)
        if (now !is State.Ready) return
        busyWith()?.let {
            _state.value = State.Failed("$it Try again once that's done")
            return
        }
        if (mayInstall()) {
            scope.launch { install() }
            return
        }
        prefs.edit().putBoolean(K_RESUME_INSTALL, true).apply()
        runCatching {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            prefs.edit().remove(K_RESUME_INSTALL).apply()
            _state.value = State.Failed("Android's \"install unknown apps\" setting couldn't be opened")
        }
    }

    /** Shows Android's install prompt. Kept, so that leaving it unanswered isn't the end of it. */
    fun askAndroid(version: String?, confirm: Intent) {
        _state.value = State.Installing(version ?: (_state.value as? State.Installing)?.version.orEmpty(), confirm)
        runCatching { app.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { installFinished("Android couldn't show its install prompt") }
    }

    // ------------------------------------------------------------------ finding and fetching

    private suspend fun exclusively(block: suspend () -> Unit) {
        if (!working.tryLock()) return
        try { block() } finally { working.unlock() }
    }

    private suspend fun check(asked: Boolean) = exclusively {
        val before = _state.value
        if (before is State.Installing) return@exclusively
        _state.value = State.Checking
        try {
            val release = releases.latest()
            prefs.edit().putLong(K_LAST_CHECK, System.currentTimeMillis()).apply()
            when {
                release == null || !isNewer(release.version, BuildConfig.VERSION_NAME) -> {
                    folder.deleteRecursively()
                    _state.value = State.UpToDate
                }
                // Already turned down once; asking GitHub for 50 MB a day won't change it.
                !asked && prefs.getString(K_REJECTED, null) == release.apkUrl + release.sha256 ->
                    _state.value = State.Idle
                // Already here, whether or not the last attempt to install it worked.
                downloadedVersion() == release.version -> ready(release.version)
                onMobileData() -> _state.value = State.Available(release)
                else -> fetch(release, asked)
            }
        } catch (t: Throwable) {
            // Being offline is normal. Only worth a word when someone is waiting for an answer.
            _state.value = when {
                before is State.Ready -> before
                asked -> State.Failed("Couldn't reach GitHub - check your connection")
                else -> State.Idle
            }
        }
    }

    private fun fetch(release: Release, asked: Boolean) {
        _state.value = State.Downloading(release.version, 0f)
        val apk = File(folder, "DayOne-${release.version}.apk")
        try {
            folder.deleteRecursively()
            releases.download(release, apk) { _state.value = State.Downloading(release.version, it) }
        } catch (t: Throwable) {
            _state.value = if (asked) State.Failed("The update couldn't be downloaded: ${t.message}") else State.Idle
            return
        }
        val problem = problemWith(apk)
        if (problem == null) {
            ready(release.version)
        } else {
            apk.delete()
            prefs.edit().putString(K_REJECTED, release.apkUrl + release.sha256).apply()
            _state.value = if (asked) State.Failed(problem) else State.Idle
        }
    }

    /** An update downloaded last time the app ran, if it is still there and still newer. */
    private fun readDownloaded() {
        val version = downloadedVersion()
        if (version != null) ready(version) else folder.deleteRecursively()
    }

    private fun downloadedVersion(): String? =
        downloaded()?.takeIf { problemWith(it) == null }?.let { packageInfoOf(it)?.versionName }

    private fun ready(version: String) {
        _state.value = State.Ready(version)
        scheduleOvernight()
    }

    private fun downloaded(): File? = folder.listFiles()?.firstOrNull { it.name.endsWith(".apk") }

    /** Why [apk] can't replace this app, or null if it can. Android checks the signature again itself. */
    internal fun problemWith(apk: File): String? {
        val theirs = packageInfoOf(apk) ?: return "The update isn't a working app file"
        val ours = app.packageManager.getPackageInfo(app.packageName, SIGNATURE_FLAGS)
        return when {
            theirs.packageName != app.packageName -> "The update is for a different app"
            theirs.code() <= ours.code() -> "The update isn't newer than this version"
            theirs.signers()?.let { it != ours.signers() } == true -> "The update wasn't signed by DayOne"
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun packageInfoOf(apk: File): PackageInfo? =
        app.packageManager.getPackageArchiveInfo(apk.path, SIGNATURE_FLAGS)

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    /** Null when Android doesn't say, which some versions don't for a file that isn't installed. */
    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<String>? {
        val modern = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) signingInfo?.apkContentsSigners else null
        return (modern ?: signatures)?.map { it.toCharsString() }?.toSet()?.takeIf { it.isNotEmpty() }
    }

    private fun onMobileData(): Boolean =
        app.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    // ------------------------------------------------------------------ installing

    private fun mayInstall(): Boolean = app.packageManager.canRequestPackageInstalls()

    /** What an update would interrupt, in words, or null if nothing. */
    private fun busyWith(): String? = when {
        ExportManager.isRunning -> "A video is being made."
        app.jobs.isRunning -> "Photos are being copied."
        cameraOpen -> "The camera is open."
        else -> null
    }

    private suspend fun install() = exclusively {
        val ready = _state.value as? State.Ready ?: return@exclusively
        val apk = downloaded()
        val problem = if (apk == null) "The download has gone - check for updates again" else problemWith(apk)
        if (apk == null || problem != null) {
            folder.deleteRecursively()
            _state.value = State.Failed(problem.orEmpty())
            return@exclusively
        }
        _state.value = State.Installing(ready.version)
        // Read by the new version the first time it runs, to say that it has arrived.
        prefs.edit().putBoolean(K_ANNOUNCE, true).apply()
        val installer = app.packageManager.packageInstaller
        // Ones from before that were never answered each hold a full copy of the APK.
        installer.mySessions.forEach { old -> runCatching { installer.abandonSession(old.sessionId) } }
        try {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(app.packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("DayOne.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                session.commit(resultIntent(id).intentSender)
            }
        } catch (t: Throwable) {
            installFinished("The update couldn't be installed: ${t.message}")
        }
    }

    /** Back to offering it, with [problem] in place of the offer if there was one. */
    fun installFinished(problem: String?) {
        prefs.edit().remove(K_ANNOUNCE).apply()
        // Android reports back on the main thread, and checking 50 MB there would freeze the app.
        scope.launch {
            if (problem == null) _state.value = State.Idle
            readDownloaded()
            if (problem != null) _state.value = State.Failed(problem)
        }
    }

    // Mutable because Android writes the outcome into it. It names this app's own receiver.
    private fun resultIntent(sessionId: Int): PendingIntent = PendingIntent.getBroadcast(
        app, sessionId,
        Intent(app, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_RESULT),
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    )

    // ------------------------------------------------------------------ overnight

    /** From Android 12 an app may replace itself unasked, once it has been allowed to install at all. */
    private fun canInstallUnasked(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && settings.autoUpdate && mayInstall() &&
            prefs.getString(K_MUST_ASK, null) != downloaded()?.name

    private fun scheduleOvernight() {
        if (!canInstallUnasked()) return
        val now = LocalDateTime.now()
        val tonight = now.toLocalDate().atTime(OVERNIGHT)
        val at = if (tonight.isAfter(now)) tonight else tonight.plusDays(1)
        app.getSystemService(AlarmManager::class.java).set(
            AlarmManager.RTC_WAKEUP,
            at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            PendingIntent.getBroadcast(
                app, 0,
                Intent(app, UpdateReceiver::class.java).setAction(UpdateReceiver.ACTION_OVERNIGHT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        )
    }

    /** Installs only if nobody could notice; otherwise tries again the next night. */
    suspend fun installOvernight() {
        if (_state.value == State.Idle) readDownloaded() else scheduleOvernight()
        val inUse = app.getSystemService(PowerManager::class.java).isInteractive ||
            ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        if (canInstallUnasked() && !inUse && busyWith() == null) install()
    }

    /** This phone wanted someone to agree to it after all, so leave this version for the banner. */
    fun declinedUnasked() {
        scope.launch {
            prefs.edit().putString(K_MUST_ASK, downloaded()?.name).apply()
            installFinished(null)
        }
    }

    /** True once, in the first run after an update this class installed. */
    fun consumeJustUpdated(): Boolean {
        val updated = prefs.getBoolean(K_ANNOUNCE, false)
        if (updated) {
            prefs.edit().remove(K_ANNOUNCE).apply()
            folder.deleteRecursively()
        }
        return updated
    }

    @Suppress("DEPRECATION")
    private fun installedBy(): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName
        } else {
            app.packageManager.getInstallerPackageName(app.packageName)
        }
    }.getOrNull()

    companion object {
        private const val PLAY_STORE = "com.android.vending"
        private const val CHECK_INTERVAL_MILLIS = 12 * 60 * 60 * 1000L
        private val OVERNIGHT: LocalTime = LocalTime.of(3, 30)

        @Suppress("DEPRECATION")
        private val SIGNATURE_FLAGS = PackageManager.GET_SIGNATURES or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0

        private const val K_LAST_CHECK = "last_check_millis"
        private const val K_REJECTED = "rejected_apk"
        private const val K_MUST_ASK = "must_ask_for"
        private const val K_RESUME_INSTALL = "resume_install"
        private const val K_ANNOUNCE = "announce_update"
    }
}
