package com.dayone.app

import android.net.Uri
import com.dayone.app.data.BackupManager
import com.dayone.app.data.GhostMode
import com.dayone.app.data.db.Project
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupTest : DeviceTestBase() {

    private val day: LocalDate = LocalDate.of(2024, 6, 1)

    private suspend fun backup(): Uri {
        val zip = File(app.cacheDir, "backup.zip")
        zip.outputStream().use { BackupManager.export(repo, settings, it) }
        return Uri.fromFile(zip)
    }

    private suspend fun restore(from: Uri) = BackupManager.restore(app, repo, settings, from)

    private suspend fun wipe() {
        repo.getAllProjects().forEach { repo.deleteProject(it); settings.forgetProject(it.id) }
    }

    private suspend fun detailedProject(): Project {
        val project = repo.createProject("Me", birthDateMillis = 641_520_000_000L, reminderMinuteOfDay = 615)
        repo.updateProject(
            project.copy(
                startDateMillis = 1_700_000_000_000L, createdAtMillis = 1_600_000_000_000L,
                activeDaysMask = 0b0010101, nagEnabled = false, nagIntervalMinutes = 30, nagUntilMinuteOfDay = 1200,
                secondReminderMinuteOfDay = 1140, archived = true, autoCropFace = false, headFraction = 0.55f,
                colorArgb = 0xFF4FC3F7.toInt(), reminderEnabled = false
            )
        )
        return checkNotNull(repo.getProject(project.id))
    }

    @Test
    fun `everything about a project comes back`(): Unit = runBlocking {
        val original = detailedProject()
        val first = addPhoto(original, day, note = "First day", favorite = true)
        addPhoto(original, day.plusDays(2))
        val bytes = File(first.filePath).readBytes()
        settings.setSkipped(original.id, day.plusDays(1).toEpochDay(), true)
        settings.setPinnedReferenceDay(original.id, day.toEpochDay())
        settings.setSavesExactFrame(original.id, true)
        val file = backup()
        wipe()

        val result = restore(file)

        assertNull(result.error)
        assertEquals(1, result.projectsCreated)
        assertEquals(2, result.photosAdded)
        val back = repo.getAllProjects().single()
        assertEquals(original.copy(id = back.id, sortIndex = back.sortIndex), back)
        val entries = repo.getEntries(back.id)
        assertEquals(listOf(day.toEpochDay(), day.plusDays(2).toEpochDay()), entries.map { it.dateEpochDay })
        assertEquals("First day", entries[0].note)
        assertTrue(entries[0].favorite)
        assertFalse(entries[1].favorite)
        assertEquals(first.capturedAtMillis, entries[0].capturedAtMillis)
        assertArrayEquals(bytes, File(entries[0].filePath).readBytes())
        assertEquals(setOf(day.plusDays(1).toEpochDay()), settings.skippedDays(back.id))
        assertEquals(day.toEpochDay(), settings.pinnedReferenceDay(back.id))
        assertTrue(settings.savesExactFrame(back.id))
    }

    @Test
    fun `restoring twice adds nothing the second time`(): Unit = runBlocking {
        addPhoto(repo.createProject("Me"), day)
        val file = backup()

        val result = restore(file)

        assertEquals(0, result.projectsCreated)
        assertEquals(0, result.photosAdded)
        assertEquals(1, result.photosSkipped)
        assertEquals(1, repo.getAllEntries().size)
    }

    @Test
    fun `two projects with the same name stay separate`(): Unit = runBlocking {
        val a = repo.createProject("Me")
        val b = repo.createProject("Me")
        addPhoto(a, day, note = "a")
        addPhoto(b, day, note = "b")
        val file = backup()
        wipe()

        restore(file)

        val projects = repo.getAllProjects()
        assertEquals(2, projects.size)
        assertEquals(listOf("a", "b"), projects.map { repo.getEntries(it.id).single().note }.sortedBy { it })
    }

    @Test
    fun `a restore never replaces a photo that is already there`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        addPhoto(project, day, note = "old")
        val file = backup()
        val entry = repo.getEntries(project.id).single()
        repo.setNote(entry, "new")
        addPhoto(project, day.plusDays(1))

        restore(file)

        assertEquals(listOf("new", null), repo.getEntries(project.id).map { it.note })
    }

    @Test
    fun `app settings return on a fresh install but don't overwrite one in use`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        settings.update { it.copy(ghostMode = GhostMode.OFF, ghostAlpha = 0.3f, countdownSeconds = 5, videoFps = 60) }
        val file = backup()

        settings.update { it.copy(ghostMode = GhostMode.GHOST, countdownSeconds = 0) }
        restore(file)
        assertEquals("still has a project, so its settings are its own", 0, settings.current.countdownSeconds)

        repo.deleteProject(project)
        restore(file)
        assertEquals(GhostMode.OFF, settings.current.ghostMode)
        assertEquals(0.3f, settings.current.ghostAlpha)
        assertEquals(5, settings.current.countdownSeconds)
        assertEquals(60, settings.current.videoFps)
    }

    /** What 2.3 wrote: format 2, with no settings, schedules cut short, and no skipped days. */
    @Test
    fun `a backup made by an older version still restores`(): Unit = runBlocking {
        val zip = File(app.cacheDir, "old.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("photos/Me/19875_2024-06-01.jpg"))
            out.write(jpeg().readBytes())
            out.closeEntry()
            out.putNextEntry(ZipEntry("manifest.json"))
            out.write(
                """{"formatVersion":2,"projects":[{"name":"Me","folderName":"Me","reminderMinuteOfDay":500,
                    "activeDaysMask":31,"entries":[{"dateEpochDay":19875,
                    "zipPath":"photos/Me/19875_2024-06-01.jpg","note":"hello","favorite":true}]}]}""".toByteArray()
            )
            out.closeEntry()
        }

        val result = restore(Uri.fromFile(zip))

        assertNull(result.error)
        val project = repo.getAllProjects().single()
        assertEquals(500, project.reminderMinuteOfDay)
        assertEquals(31, project.activeDaysMask)
        assertEquals("hello", repo.getEntries(project.id).single().note)
        assertFalse("must keep the crop its photos were made with", settings.savesExactFrame(project.id))
    }

    @Test
    fun `a photo that has gone missing is counted and the rest still backed up`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        addPhoto(project, day)
        File(addPhoto(project, day.plusDays(1)).filePath).delete()
        val result = File(app.cacheDir, "b.zip").outputStream().use { BackupManager.export(repo, settings, it) }
        assertEquals(BackupManager.BackupResult(projects = 1, photos = 1, missing = 1), result)
    }

    @Test
    fun `a file that isn't a backup says so and changes nothing`(): Unit = runBlocking {
        val result = restore(Uri.fromFile(jpeg("holiday.zip")))
        assertNotNull(result.error)
        assertTrue(repo.getAllProjects().isEmpty())
    }

    @Test
    fun `importing uses the date in each name and reports what it left out`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        addPhoto(project, day)
        val broken = File(app.cacheDir, "IMG_20240603_120000.jpg").apply { writeText("not a picture") }
        val result = BackupManager.importImages(
            app, repo, project,
            listOf(
                jpeg("IMG_20240601_090000.jpg"), jpeg("IMG_20240602_090000.jpg"), jpeg("beach.jpg"), broken
            ).map { Uri.fromFile(it) }
        )
        assertEquals(BackupManager.ImportResult(added = 1, dayTaken = 1, undated = 1, unreadable = 1), result)
        assertEquals(2, repo.getEntries(project.id).size)
    }
}
