package com.dayone.app.data

import android.net.Uri
import com.dayone.app.DayOneApp
import com.dayone.app.data.db.Project
import com.dayone.app.notify.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** Where a long-running copy has got to. [Done] stays until the next run so it can be read later. */
sealed interface JobState {
    data object Idle : JobState
    data class Running(val progress: Float) : JobState
    data class Done(val summary: String, val failed: Boolean = false) : JobState
}

/**
 * Backups, restores, imports and gallery copies.
 *
 * These belong to the app, not to a screen. They used to run inside the view model of the
 * screen that started them, so pressing Back during a restore cancelled it halfway and left
 * some of the photos behind without a word. Screens now just watch the state kept here.
 */
class DataJobs(private val app: DayOneApp, private val scope: CoroutineScope) {

    private val repo get() = app.repository
    private val settings get() = app.settingsRepository

    private val _backup = MutableStateFlow<JobState>(JobState.Idle)
    val backup: StateFlow<JobState> = _backup.asStateFlow()

    private val _restore = MutableStateFlow<JobState>(JobState.Idle)
    val restore: StateFlow<JobState> = _restore.asStateFlow()

    /** Copying every project to the gallery. */
    private val _galleryAll = MutableStateFlow<JobState>(JobState.Idle)
    val galleryAll: StateFlow<JobState> = _galleryAll.asStateFlow()

    /** Copying a single project to the gallery, by project id. */
    private val _gallery = MutableStateFlow<Map<Long, JobState>>(emptyMap())
    val gallery: StateFlow<Map<Long, JobState>> = _gallery.asStateFlow()

    /** Importing photos, by project id. */
    private val _imports = MutableStateFlow<Map<Long, JobState>>(emptyMap())
    val imports: StateFlow<Map<Long, JobState>> = _imports.asStateFlow()

    val isRunning: Boolean
        get() = (listOf(_backup.value, _restore.value, _galleryAll.value) + _gallery.value.values + _imports.value.values)
            .any { it is JobState.Running }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    /** One-off results for whichever screen is open to show. */
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private fun run(
        read: () -> JobState?,
        write: (JobState) -> Unit,
        failure: String,
        work: suspend (progress: (Float) -> Unit) -> JobState.Done
    ) {
        if (read() is JobState.Running) return
        write(JobState.Running(0f))
        scope.launch {
            val done = try {
                work { write(JobState.Running(it.coerceIn(0f, 1f))) }
            } catch (t: Throwable) {
                JobState.Done("$failure: ${t.message ?: t::class.java.simpleName}", failed = true)
            }
            write(done)
            _messages.tryEmit(done.summary)
        }
    }

    fun startBackup() = run({ _backup.value }, { _backup.value = it }, "Backup failed") { progress ->
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        var result: BackupManager.BackupResult? = null
        val saved = MediaStoreSaver.writeDocument(app, "dayone-backup-$stamp.zip", "application/zip") { out ->
            result = BackupManager.export(repo, settings, out, progress)
        }
        settings.update { it.copy(lastBackupMillis = System.currentTimeMillis()) }
        val backup = checkNotNull(result)
        JobState.Done(
            "Backed up ${photos(backup.photos)} to ${saved.displayPath}" +
                if (backup.missing > 0) " - ${backup.missing} could not be read" else "",
            failed = backup.missing > 0
        )
    }

    fun startRestore(uri: Uri) = run({ _restore.value }, { _restore.value = it }, "Restore failed") { progress ->
        val result = BackupManager.restore(app, repo, settings, uri, onProgress = progress)
        // Restored projects bring reminder times with them, which need arming.
        ReminderScheduler.armAll(app)
        if (result.error != null) return@run JobState.Done(result.error, failed = true)
        JobState.Done(buildString {
            append("Restored ${photos(result.photosAdded)}")
            if (result.projectsCreated > 0) append(", ${result.projectsCreated} new project(s)")
            if (result.photosSkipped > 0) append(" - ${result.photosSkipped} day(s) already had one")
        })
    }

    fun copyAllToGallery() = run(
        { _galleryAll.value }, { _galleryAll.value = it }, "Copy to gallery failed"
    ) { progress ->
        val projects = repo.getAllProjects()
        val results = projects.mapIndexed { index, project ->
            GalleryMigrator.migrate(app, project, repo.getEntries(project.id)) { inner ->
                progress((index + inner) / projects.size)
            }
        }
        gallerySummary(
            copied = results.sumOf { it.copied },
            alreadyThere = results.sumOf { it.alreadyThere },
            failed = results.sumOf { it.failed },
            folder = "Pictures/DayOne"
        )
    }

    fun copyToGallery(project: Project) = run(
        { _gallery.value[project.id] },
        { state -> _gallery.update { it + (project.id to state) } },
        "Copy to gallery failed"
    ) { progress ->
        val result = GalleryMigrator.migrate(app, project, repo.getEntries(project.id), progress)
        gallerySummary(result.copied, result.alreadyThere, result.failed, result.folder)
    }

    fun import(project: Project, uris: List<Uri>) = run(
        { _imports.value[project.id] },
        { state -> _imports.update { it + (project.id to state) } },
        "Import failed"
    ) { progress ->
        val result = BackupManager.importImages(
            context = app,
            repo = repo,
            project = project,
            uris = uris,
            copyToGallery = settings.current.saveCopyToGallery,
            onProgress = progress
        )
        afterAdding(project)
        JobState.Done(buildString {
            append(if (result.added == 0) "Nothing imported" else "Imported ${photos(result.added)}")
            val left = buildList {
                if (result.dayTaken > 0) add("${result.dayTaken} already had a photo that day")
                if (result.undated > 0) add("${result.undated} had no date - tap a day in the calendar to add those")
                if (result.unreadable > 0) add("${result.unreadable} couldn't be opened")
            }
            if (left.isNotEmpty()) append(" - ").append(left.joinToString(", "))
        }, failed = result.added == 0)
    }

    /** Fills one day in by hand, from the calendar. */
    fun importForDay(project: Project, uri: Uri, date: LocalDate) = run(
        { _imports.value[project.id] },
        { state -> _imports.update { it + (project.id to state) } },
        "Could not add that photo"
    ) {
        val added = BackupManager.importForDay(
            app, repo, project, uri, date, settings.current.saveCopyToGallery
        )
        if (added) {
            settings.setSkipped(project.id, date.toEpochDay(), false)
            afterAdding(project)
            JobState.Done("Photo added")
        } else {
            JobState.Done("That picture couldn't be opened", failed = true)
        }
    }

    /** Today may just have been filled in, in which case the reminder has nothing left to ask for. */
    private suspend fun afterAdding(project: Project) {
        if (repo.getEntryForDate(project.id, LocalDate.now()) != null) {
            ReminderScheduler.markDoneToday(app, project.id)
        }
    }

    private fun gallerySummary(copied: Int, alreadyThere: Int, failed: Int, folder: String) = JobState.Done(
        buildString {
            append(if (copied == 0) "Nothing new to copy" else "Copied ${photos(copied)} to $folder")
            if (alreadyThere > 0) append(" - $alreadyThere already there")
            if (failed > 0) append(" - $failed could not be copied")
        },
        failed = failed > 0
    )

    private fun photos(count: Int) = if (count == 1) "1 photo" else "$count photos"
}
