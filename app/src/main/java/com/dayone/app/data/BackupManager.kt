package com.dayone.app.data

import android.content.Context
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.dayone.app.data.db.PhotoEntry
import com.dayone.app.data.db.Project
import com.dayone.app.data.db.Weekdays
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Whole-app backup and restore as a single .zip, plus bulk import of loose photos.
 *
 * Photos and the database live in app-private storage, which Android deletes when the
 * app is uninstalled - and an APK signed with a different key can only be installed by
 * uninstalling first. A backup file that lives in Documents/DayOne (shared storage,
 * outside the app sandbox) is what makes a project survive that.
 */
object BackupManager {

    private const val MANIFEST = "manifest.json"
    private const val PHOTO_DIR = "photos"
    private const val FORMAT_VERSION = 3

    /** @property missing photos that are listed in the app but whose file couldn't be opened */
    data class BackupResult(val projects: Int, val photos: Int, val missing: Int)
    data class RestoreResult(
        val projectsCreated: Int,
        val projectsMerged: Int,
        val photosAdded: Int,
        val photosSkipped: Int,
        val error: String? = null
    )

    data class ImportResult(
        val added: Int,
        /** Left alone because that day already has a photo. */
        val dayTaken: Int = 0,
        /** No date in the name or the photo itself, so there is no day to put it on. */
        val undated: Int = 0,
        val unreadable: Int = 0
    )

    // ---------------------------------------------------------------- export

    /** Streams the whole app into [output] as a zip. Photo files are read one at a time. */
    suspend fun export(
        repo: PhotoRepository,
        settings: SettingsRepository,
        output: OutputStream,
        onProgress: (Float) -> Unit = {}
    ): BackupResult {
        val projects = repo.getAllProjects()
        val allEntries = repo.getAllEntries()
        val entriesByProject = allEntries.groupBy { it.projectId }

        val root = JSONObject()
        root.put("formatVersion", FORMAT_VERSION)
        root.put("exportedAtMillis", System.currentTimeMillis())
        root.put("settings", settings.exportJson())

        val projectsJson = JSONArray()
        var photoCount = 0
        var missing = 0
        var processed = 0
        val total = allEntries.size.coerceAtLeast(1)

        ZipOutputStream(output.buffered()).use { zip ->
            // JPEGs don't shrink; trying to squeeze them only makes the backup slow.
            zip.setLevel(Deflater.BEST_SPEED)

            projects.forEach { project ->
                val entries = entriesByProject[project.id].orEmpty()
                val pj = projectToJson(project)
                val entriesJson = JSONArray()

                entries.forEach { entry ->
                    val source = File(entry.filePath)
                    val zipPath = "$PHOTO_DIR/${project.folderName}/${source.name}"
                    // One photo that won't open shouldn't cost the backup of all the others.
                    val photo = runCatching { source.inputStream() }.getOrNull()
                    if (photo != null) {
                        zip.putNextEntry(ZipEntry(zipPath))
                        photo.use { it.copyTo(zip) }
                        zip.closeEntry()
                        entriesJson.put(entryToJson(entry, zipPath))
                        photoCount++
                    } else {
                        missing++
                    }
                    processed++
                    onProgress(processed.toFloat() / total)
                }
                pj.put("entries", entriesJson)
                pj.put("skippedDays", JSONArray(settings.skippedDays(project.id).sorted()))
                settings.pinnedReferenceDay(project.id)?.let { pj.put("pinnedReferenceDay", it) }
                pj.put("savesExactFrame", settings.savesExactFrame(project.id))
                projectsJson.put(pj)
            }
            root.put("projects", projectsJson)

            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(root.toString(2).toByteArray())
            zip.closeEntry()
        }

        return BackupResult(projects.size, photoCount, missing)
    }

    // ---------------------------------------------------------------- import

    /**
     * Restores a backup zip. Projects are matched by folder name so restoring twice
     * merges instead of duplicating, and days that already have a photo are left alone
     * unless [overwriteExisting] is set.
     *
     * App-wide settings are only taken from the backup when there is nothing here yet: on a
     * fresh install they are what you want back, on a phone in use they would overwrite
     * choices made since.
     */
    suspend fun restore(
        context: Context,
        repo: PhotoRepository,
        settings: SettingsRepository,
        zipUri: Uri,
        overwriteExisting: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): RestoreResult {
        // Stage the zip locally first: a ZipInputStream over a content:// stream can only
        // be read once, and we need two passes (manifest, then photos).
        val staged = File(context.cacheDir, "restore_${System.currentTimeMillis()}.zip")
        var created = 0
        var merged = 0
        var added = 0
        var skipped = 0
        try {
            context.contentResolver.openInputStream(zipUri)?.use { input ->
                staged.outputStream().use { out -> input.copyTo(out) }
            } ?: return RestoreResult(0, 0, 0, 0, "Could not open that file")

            val manifest = readManifest(staged)
                ?: return RestoreResult(0, 0, 0, 0, "That file isn't a DayOne backup")

            val existing = repo.getAllProjects()
            if (existing.isEmpty()) manifest.optJSONObject("settings")?.let { settings.importJson(it) }

            val projectsJson = manifest.optJSONArray("projects") ?: JSONArray()
            val saved = (0 until projectsJson.length()).map { projectsJson.getJSONObject(it) }

            // Folder names are unique, project names are not. Matching on the folder first,
            // and letting each project be claimed only once, keeps two projects that share
            // a name from being poured into one.
            val targets = HashMap<String, Project>()
            val unclaimed = existing.toMutableList()
            saved.forEach { pj ->
                val folder = pj.optString("folderName")
                unclaimed.firstOrNull { it.folderName == folder }?.let {
                    targets[folder] = it
                    unclaimed.remove(it)
                    merged++
                }
            }
            saved.forEach { pj ->
                val folder = pj.optString("folderName")
                if (folder in targets) return@forEach
                val name = pj.optString("name", folder)
                val sameName = unclaimed.firstOrNull { it.name == name }
                if (sameName != null) {
                    unclaimed.remove(sameName)
                    merged++
                }
                val project = sameName ?: repo.createRestoredProject(projectFromJson(pj)).also { new ->
                    created++
                    pj.optLongOrNull("pinnedReferenceDay")?.let { settings.setPinnedReferenceDay(new.id, it) }
                    if (pj.optBoolean("savesExactFrame", false)) settings.setSavesExactFrame(new.id, true)
                }
                targets[folder] = project
            }

            // Second pass: stream photos out of the zip into the right project folders.
            val wanted = HashMap<String, Pair<Project, JSONObject>>()
            saved.forEach { pj ->
                val project = targets[pj.optString("folderName")] ?: return@forEach
                val skippedDays = pj.optJSONArray("skippedDays")
                if (skippedDays != null) {
                    settings.setSkipped(project.id, (0 until skippedDays.length()).map { skippedDays.getLong(it) }, true)
                }
                val entries = pj.optJSONArray("entries") ?: return@forEach
                for (e in 0 until entries.length()) {
                    val ej = entries.getJSONObject(e)
                    wanted[ej.optString("zipPath")] = project to ej
                }
            }

            val totalWanted = wanted.size.coerceAtLeast(1)
            var processed = 0

            ZipInputStream(staged.inputStream().buffered()).use { zin ->
                var zipEntry: ZipEntry? = zin.nextEntry
                while (zipEntry != null) {
                    val target = wanted[zipEntry.name]
                    if (target != null && !zipEntry.isDirectory) {
                        val (project, ej) = target
                        val epochDay = ej.optLongOrNull("dateEpochDay")
                        if (epochDay != null) {
                            val date = LocalDate.ofEpochDay(epochDay)
                            val already = repo.getEntryForDate(project.id, date)
                            if (already != null && !overwriteExisting) {
                                skipped++
                            } else {
                                val dest = repo.fileForDay(project, date)
                                repo.writePhoto(dest) { out -> zin.copyTo(out) }
                                repo.saveEntry(
                                    project = project,
                                    date = date,
                                    file = dest,
                                    face = null,
                                    note = ej.optStringOrNull("note"),
                                    favorite = ej.optBoolean("favorite", false),
                                    capturedAtMillis = ej.optLongOrNull("capturedAtMillis")
                                        ?: System.currentTimeMillis()
                                )
                                added++
                            }
                        }
                        processed++
                        onProgress(processed.toFloat() / totalWanted)
                    }
                    zin.closeEntry()
                    zipEntry = zin.nextEntry
                }
            }

            return RestoreResult(created, merged, added, skipped)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            val reason = t.message ?: t::class.java.simpleName
            return RestoreResult(
                created, merged, added, skipped,
                error = if (added > 0) "Stopped after $added photo(s): $reason" else "Restore failed: $reason"
            )
        } finally {
            staged.delete()
        }
    }

    /**
     * Bulk-imports loose image files into a project, working out each photo's date from
     * the DayOne filename pattern, then any yyyy-MM-dd in the name, then EXIF capture
     * time. This is how photos from an older install (or another phone) come back.
     */
    suspend fun importImages(
        context: Context,
        repo: PhotoRepository,
        project: Project,
        uris: List<Uri>,
        overwriteExisting: Boolean = false,
        // Imports used to skip the gallery entirely, so photos brought in from elsewhere
        // were invisible outside the app even with "save a copy to Gallery" turned on.
        copyToGallery: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): ImportResult {
        var result = ImportResult(added = 0)
        uris.forEachIndexed { index, uri ->
            val date = dateForImage(context, uri)
            result = when {
                date == null -> result.copy(undated = result.undated + 1)
                !overwriteExisting && repo.getEntryForDate(project.id, date) != null ->
                    result.copy(dayTaken = result.dayTaken + 1)
                importForDay(context, repo, project, uri, date, copyToGallery) ->
                    result.copy(added = result.added + 1)
                else -> result.copy(unreadable = result.unreadable + 1)
            }
            onProgress((index + 1).toFloat() / uris.size.coerceAtLeast(1))
        }
        return result
    }

    /** Puts one picked image on one specific day, whatever date the image itself claims. */
    suspend fun importForDay(
        context: Context,
        repo: PhotoRepository,
        project: Project,
        uri: Uri,
        date: LocalDate,
        copyToGallery: Boolean
    ): Boolean {
        val file = repo.copyFileToProject(project, uri, context, date) ?: return false
        val entry = repo.saveEntry(project, date, file, null)
        if (copyToGallery) runCatching { GalleryMigrator.copyToGallery(context, project, entry) }
        return true
    }

    /** Best-effort date for an imported image. */
    fun dateForImage(context: Context, uri: Uri): LocalDate? =
        displayName(context, uri)?.let { PhotoDates.fromFileName(it) }
            ?: runCatching {
                context.contentResolver.openInputStream(uri)?.use { PhotoDates.fromExif(ExifInterface(it)) }
            }.getOrNull()?.takeUnless { it.isAfter(LocalDate.now()) }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        } ?: uri.lastPathSegment
    }.getOrNull() ?: uri.lastPathSegment

    private fun readManifest(zipFile: File): JSONObject? {
        ZipInputStream(zipFile.inputStream().buffered()).use { zin ->
            var entry: ZipEntry? = zin.nextEntry
            while (entry != null) {
                if (entry.name == MANIFEST) {
                    val text = zin.readBytes().toString(Charsets.UTF_8)
                    return runCatching { JSONObject(text) }.getOrNull()
                }
                zin.closeEntry()
                entry = zin.nextEntry
            }
        }
        return null
    }

    private fun projectToJson(p: Project) = JSONObject().apply {
        put("name", p.name)
        put("folderName", p.folderName)
        put("startDateMillis", p.startDateMillis)
        p.birthDateMillis?.let { put("birthDateMillis", it) }
        put("reminderMinuteOfDay", p.reminderMinuteOfDay)
        put("reminderEnabled", p.reminderEnabled)
        put("colorArgb", p.colorArgb)
        put("createdAtMillis", p.createdAtMillis)
        put("activeDaysMask", p.activeDaysMask)
        put("nagEnabled", p.nagEnabled)
        put("nagIntervalMinutes", p.nagIntervalMinutes)
        put("nagUntilMinuteOfDay", p.nagUntilMinuteOfDay)
        p.secondReminderMinuteOfDay?.let { put("secondReminderMinuteOfDay", it) }
        put("archived", p.archived)
        put("autoCropFace", p.autoCropFace)
        put("headFraction", p.headFraction.toDouble())
    }

    /** Anything missing - older backups lack some of these - falls back to the normal default. */
    private fun projectFromJson(pj: JSONObject): Project {
        val folder = pj.optString("folderName")
        val defaults = Project(name = "", folderName = "", startDateMillis = System.currentTimeMillis())
        return Project(
            name = pj.optString("name", folder).ifBlank { "Restored" },
            folderName = folder,
            startDateMillis = pj.optLongOrNull("startDateMillis") ?: defaults.startDateMillis,
            birthDateMillis = pj.optLongOrNull("birthDateMillis"),
            reminderMinuteOfDay = pj.minuteOfDay("reminderMinuteOfDay") ?: defaults.reminderMinuteOfDay,
            reminderEnabled = pj.optBoolean("reminderEnabled", defaults.reminderEnabled),
            colorArgb = pj.optInt("colorArgb", defaults.colorArgb),
            createdAtMillis = pj.optLongOrNull("createdAtMillis") ?: defaults.createdAtMillis,
            activeDaysMask = pj.optInt("activeDaysMask", Weekdays.ALL).and(Weekdays.ALL)
                .takeIf { it != 0 } ?: Weekdays.ALL,
            nagEnabled = pj.optBoolean("nagEnabled", defaults.nagEnabled),
            nagIntervalMinutes = pj.optInt("nagIntervalMinutes", defaults.nagIntervalMinutes),
            nagUntilMinuteOfDay = pj.minuteOfDay("nagUntilMinuteOfDay") ?: defaults.nagUntilMinuteOfDay,
            secondReminderMinuteOfDay = pj.minuteOfDay("secondReminderMinuteOfDay"),
            archived = pj.optBoolean("archived", defaults.archived),
            autoCropFace = pj.optBoolean("autoCropFace", defaults.autoCropFace),
            headFraction = pj.optDouble("headFraction", defaults.headFraction.toDouble())
                .toFloat().coerceIn(0.15f, 0.9f)
        )
    }

    private fun JSONObject.minuteOfDay(key: String): Int? =
        if (has(key) && !isNull(key)) optInt(key, -1).takeIf { it in 0 until 24 * 60 } else null

    private fun entryToJson(e: PhotoEntry, zipPath: String) = JSONObject().apply {
        put("dateEpochDay", e.dateEpochDay)
        put("zipPath", zipPath)
        put("capturedAtMillis", e.capturedAtMillis)
        e.note?.let { put("note", it) }
        put("favorite", e.favorite)
    }

    private fun JSONObject.optLongOrNull(key: String): Long? =
        if (has(key) && !isNull(key)) optLong(key) else null

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotBlank() } else null
}
