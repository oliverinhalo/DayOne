package com.dayone.app.data

import android.content.Context
import android.net.Uri
import com.dayone.app.data.db.AppDatabase
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import com.dayone.app.data.db.Weekdays
import com.dayone.app.camera.PhotoDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.util.Locale

/**
 * Single source of truth for all project + photo data. Everything here is local-only:
 * Room database for metadata, plain files under app-specific external storage for images.
 * Nothing in this class ever touches the network.
 */
class PhotoRepository(private val appContext: Context) {

    private val db = AppDatabase.getInstance(appContext)
    private val projectDao = db.projectDao()
    private val entryDao = db.photoEntryDao()

    // Root: /Android/data/com.dayone.app/files/DayOne  (app-specific, no storage permission needed)
    val rootDir: File = File(appContext.getExternalFilesDir(null), "DayOne").apply { mkdirs() }

    fun observeProjects(): Flow<List<Project>> = projectDao.observeAll()

    fun observeProject(id: Long): Flow<Project?> = projectDao.observeById(id)

    fun observeEntries(projectId: Long): Flow<List<PhotoEntry>> = entryDao.observeForProject(projectId)

    /** Every entry across every project - lets the project list stay live without polling. */
    fun observeAllEntries(): Flow<List<PhotoEntry>> = entryDao.observeAll()

    suspend fun getAllProjects(): List<Project> = projectDao.getAll()

    /**
     * A folder name no other project is using. "exports" is where finished videos go, so a
     * project called that would have them mixed in with its photos - and lose them with it.
     */
    private suspend fun unusedFolderName(wanted: String): String {
        val base = wanted.trim().replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Project" }
        val taken = projectDao.getAll().map { it.folderName.lowercase() }.toSet() + EXPORTS_FOLDER
        var candidate = base
        var suffix = 1
        while (candidate.lowercase() in taken || folderDir(candidate).exists()) {
            candidate = "${base}_$suffix"
            suffix++
        }
        return candidate
    }

    suspend fun createProject(
        name: String,
        birthDateMillis: Long? = null,
        reminderMinuteOfDay: Int = 480,
        colorArgb: Int = 0xFF00E5A0.toInt(),
        activeDaysMask: Int = Weekdays.ALL,
        nagEnabled: Boolean = true,
        nagIntervalMinutes: Int = 45,
        nagUntilMinuteOfDay: Int = 1320,
        reminderEnabled: Boolean = true
    ): Project {
        val candidate = unusedFolderName(name)
        folderDir(candidate).mkdirs()

        val project = Project(
            name = name,
            folderName = candidate,
            startDateMillis = System.currentTimeMillis(),
            birthDateMillis = birthDateMillis,
            reminderMinuteOfDay = reminderMinuteOfDay,
            reminderEnabled = reminderEnabled,
            colorArgb = colorArgb,
            activeDaysMask = activeDaysMask,
            nagEnabled = nagEnabled,
            nagIntervalMinutes = nagIntervalMinutes,
            nagUntilMinuteOfDay = nagUntilMinuteOfDay,
            sortIndex = projectDao.getAll().size
        )
        val id = projectDao.insert(project)
        return project.copy(id = id)
    }

    /** Re-creates a project out of a backup, keeping every setting it was saved with. */
    suspend fun createRestoredProject(saved: Project): Project {
        val folder = unusedFolderName(saved.folderName)
        folderDir(folder).mkdirs()
        val project = saved.copy(id = 0, folderName = folder, sortIndex = projectDao.getAll().size)
        return project.copy(id = projectDao.insert(project))
    }

    suspend fun updateProject(project: Project) = projectDao.update(project)

    /**
     * The row goes first: if this is interrupted the worst case is a stray folder, rather
     * than a project on screen whose photos have been deleted from under it.
     */
    suspend fun deleteProject(project: Project) {
        projectDao.delete(project)
        withContext(Dispatchers.IO) { folderDir(project.folderName).deleteRecursively() }
    }

    suspend fun getProject(id: Long): Project? = projectDao.getById(id)

    suspend fun getReminderEnabledProjects(): List<Project> = projectDao.getAllReminderEnabled()

    fun folderDir(folderName: String): File = File(rootDir, folderName)

    /** Where a given day's photo file should live for a project, before it exists. */
    fun fileForDay(project: Project, date: LocalDate): File {
        // Locale.US, because some languages would otherwise write the digits in their own script.
        val name = "%05d_%s.jpg".format(Locale.US, date.toEpochDay(), date)
        return File(folderDir(project.folderName), name)
    }

    suspend fun getEntryForDate(projectId: Long, date: LocalDate): PhotoEntry? =
        entryDao.getForDay(projectId, date.toEpochDay())

    suspend fun getEntries(projectId: Long): List<PhotoEntry> = entryDao.getForProject(projectId)

    suspend fun getAllEntries(): List<PhotoEntry> = entryDao.getAll()

    suspend fun saveEntry(
        project: Project,
        date: LocalDate,
        file: File,
        face: android.graphics.RectF?,
        note: String? = null,
        favorite: Boolean? = null,
        capturedAtMillis: Long = System.currentTimeMillis()
    ): PhotoEntry {
        // Replacing a day keeps that day's existing note/favourite rather than wiping them.
        val existing = entryDao.getForDay(project.id, date.toEpochDay())
        val entry = PhotoEntry(
            id = existing?.id ?: 0,
            projectId = project.id,
            dateEpochDay = date.toEpochDay(),
            filePath = file.absolutePath,
            faceLeft = face?.left,
            faceTop = face?.top,
            faceRight = face?.right,
            faceBottom = face?.bottom,
            capturedAtMillis = capturedAtMillis,
            note = note ?: existing?.note,
            favorite = favorite ?: existing?.favorite ?: false
        )
        val id = entryDao.insert(entry)
        return entry.copy(id = if (entry.id == 0L) id else entry.id)
    }

    suspend fun updateEntry(entry: PhotoEntry) = entryDao.update(entry)

    suspend fun setNote(entry: PhotoEntry, note: String?) =
        entryDao.update(entry.copy(note = note?.takeIf { it.isNotBlank() }))

    suspend fun setFavorite(entry: PhotoEntry, favorite: Boolean) =
        entryDao.update(entry.copy(favorite = favorite))

    suspend fun deleteEntry(entry: PhotoEntry) {
        entryDao.delete(entry)
        withContext(Dispatchers.IO) { File(entry.filePath).delete() }
    }

    /**
     * Writes a day's photo so that it either fully replaces what was there or changes
     * nothing. Writing straight over the old file would leave a half-written photo behind
     * if the storage filled up or the app was killed partway.
     */
    fun writePhoto(destination: File, write: (OutputStream) -> Unit) {
        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, destination.name + PARTIAL_SUFFIX)
        try {
            partial.outputStream().use(write)
            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
            }
        } finally {
            partial.delete()
        }
    }

    /**
     * Copies a picked image into the project folder, or returns null - leaving any photo
     * already there untouched - if it can't be read or isn't a picture this phone can open.
     */
    fun copyFileToProject(project: Project, sourceUri: Uri, context: Context, date: LocalDate): File? {
        val destination = fileForDay(project, date)
        val incoming = File.createTempFile("import_", ".jpg", appContext.cacheDir)
        return try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                incoming.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (!PhotoDecoder.isReadable(incoming)) return null
            writePhoto(destination) { out -> incoming.inputStream().use { it.copyTo(out) } }
            destination
        } catch (e: Exception) {
            null
        } finally {
            incoming.delete()
        }
    }

    suspend fun countForProject(projectId: Long): Int = entryDao.countForProject(projectId)

    /** Total bytes used by a project's photos - shown in project settings. */
    fun folderSizeBytes(project: Project): Long =
        folderDir(project.folderName).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    companion object {
        /** Finished videos, next to the project folders. */
        const val EXPORTS_FOLDER = "exports"
        private const val PARTIAL_SUFFIX = ".partial"
    }
}
