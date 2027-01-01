package com.dayone.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.dayone.app.data.DataJobs
import com.dayone.app.data.PhotoRepository
import com.dayone.app.data.SettingsRepository
import com.dayone.app.data.StreakCalculator
import com.dayone.app.data.db.Project
import com.dayone.app.notify.ReminderScheduler
import com.dayone.app.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DayOneApp : Application() {

    lateinit var repository: PhotoRepository
        private set

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var jobs: DataJobs
        private set

    lateinit var updates: Updater
        private set

    /** For work that has to finish even if the screen that started it is closed. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        repository = PhotoRepository(this)
        settingsRepository = SettingsRepository(this)
        jobs = DataJobs(this, appScope)
        updates = Updater(this, appScope)
        createNotificationChannels()

        // Off the main thread - this touches the database and the disk.
        appScope.launch {
            runCatching { ReminderScheduler.armAll(this@DayOneApp) }
            runCatching { clearStaleTempFiles() }
        }
    }

    /** Current streak for [project], honouring its weekday schedule and skipped days. */
    suspend fun streakFor(project: Project): Int {
        val days = repository.getEntries(project.id).map { it.dateEpochDay }.toSet()
        return StreakCalculator.compute(
            capturedDays = days,
            activeDaysMask = project.activeDaysMask,
            skippedDays = settingsRepository.skippedDays(project.id)
        ).current
    }

    /** Removes a project and everything remembered about it, whatever screen it was asked from. */
    fun deleteProject(project: Project) {
        appScope.launch {
            ReminderScheduler.cancelAll(this@DayOneApp, project.id)
            repository.deleteProject(project)
            settingsRepository.forgetProject(project.id)
        }
    }

    /**
     * Shots that were never saved and half-finished copies, left behind if the app was
     * killed at the wrong moment. An hour's grace keeps clear of anything in progress.
     */
    private fun clearStaleTempFiles() {
        val cutoff = System.currentTimeMillis() - 60 * 60 * 1000L
        val prefixes = listOf("raw_", "staged_", "restore_", "import_", "gallery_", "dayone-backup-")
        cacheDir.listFiles().orEmpty()
            .filter { file -> prefixes.any { file.name.startsWith(it) } && file.lastModified() < cutoff }
            .forEach { it.delete() }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_daily),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notif_channel_daily_desc)
                enableVibration(true)
                setShowBadge(true)
            }
            val updates = NotificationChannel(
                UPDATES_CHANNEL_ID,
                getString(R.string.notif_channel_updates),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = getString(R.string.notif_channel_updates_desc) }
            getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, updates))
        }
    }

    companion object {
        const val CHANNEL_ID = "daily_photo_reminder"
        const val UPDATES_CHANNEL_ID = "app_updates"
    }
}
