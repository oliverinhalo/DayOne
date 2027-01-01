package com.dayone.app

import android.net.Uri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDate

class RepositoryTest : DeviceTestBase() {

    private val day: LocalDate = LocalDate.of(2024, 6, 1)

    @Test
    fun `retaking a day replaces the photo and keeps its note and star`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        addPhoto(project, day, note = "keep me", favorite = true)
        val file = repo.fileForDay(project, day)
        repo.saveEntry(project, day, file, face = null)

        val entry = repo.getEntries(project.id).single()
        assertEquals("keep me", entry.note)
        assertTrue(entry.favorite)
    }

    @Test
    fun `a write that fails halfway leaves the old photo alone`() {
        val target = File(repo.rootDir, "Me/photo.jpg")
        repo.writePhoto(target) { it.write("good".toByteArray()) }
        assertThrows(IOException::class.java) {
            repo.writePhoto(target) { it.write("ha".toByteArray()); throw IOException("disk full") }
        }
        assertEquals("good", target.readText())
        assertEquals(listOf("photo.jpg"), target.parentFile!!.list()!!.toList())
    }

    @Test
    fun `something that isn't a picture is refused`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        val text = File(app.cacheDir, "notes.jpg").apply { writeText("hello") }
        assertNull(repo.copyFileToProject(project, Uri.fromFile(text), app, day))
        assertFalse(repo.fileForDay(project, day).exists())
    }

    @Test
    fun `folders are unique and never the one videos go in`(): Unit = runBlocking {
        val names = listOf("Me", "me", "Me", "exports", "Exports", "a/b", "a b")
        val folders = names.map { repo.createProject(it).folderName.lowercase() }
        assertEquals(folders.size, folders.toSet().size)
        assertFalse("exports" in folders)
    }

    @Test
    fun `deleting a project takes its photos and nobody else's`(): Unit = runBlocking {
        val gone = repo.createProject("Gone")
        val kept = repo.createProject("Kept")
        addPhoto(gone, day)
        val survivor = addPhoto(kept, day)
        repo.deleteProject(gone)
        assertFalse(repo.folderDir(gone.folderName).exists())
        assertEquals(survivor.id, repo.getAllEntries().single().id)
        assertTrue(File(survivor.filePath).exists())
    }

    @Test
    fun `skips are kept for years and per project`() {
        val days = (0L until 1000L).toList()
        settings.setSkipped(1, days, true)
        settings.setSkipped(11, 5, true)
        assertEquals(days.toSet(), settings.skippedDays(1))
        settings.setSkipped(1, 5, false)
        assertFalse(settings.isSkipped(1, 5))
        assertTrue(settings.isSkipped(11, 5))
        settings.forgetProject(1)
        assertTrue(settings.skippedDays(1).isEmpty())
        assertEquals(setOf(5L), settings.skippedDays(11))
    }

    @Test
    fun `existing projects keep their crop until asked`(): Unit = runBlocking {
        val project = repo.createProject("Me")
        assertNotEquals(0L, project.id)
        assertFalse(settings.savesExactFrame(project.id))
    }
}
