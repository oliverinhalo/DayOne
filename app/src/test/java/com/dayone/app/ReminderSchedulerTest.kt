package com.dayone.app

import com.dayone.app.data.db.Project
import com.dayone.app.notify.ReminderScheduler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReminderSchedulerTest : DeviceTestBase() {

    private val minute = 60_000L

    private suspend fun project(edit: (Project) -> Project = { it }): Project {
        val project = edit(repo.createProject("Me"))
        repo.updateProject(project)
        return project
    }

    @Test
    fun `each reminder gets one alarm however often it is armed`(): Unit = runBlocking {
        project { it.copy(secondReminderMinuteOfDay = 1140) }
        repeat(3) { ReminderScheduler.armAll(app) }
        assertEquals(2, alarms().size)
        assertTrue(alarms().all { it > System.currentTimeMillis() })
    }

    @Test
    fun `a snooze survives the app starting up again`(): Unit = runBlocking {
        val project = project()
        ReminderScheduler.armAll(app)
        ReminderScheduler.snooze(app, project.id, 60)
        val before = alarms()
        assertEquals(2, before.size)

        ReminderScheduler.armAll(app)

        assertEquals(before, alarms())
        assertTrue(alarms().any { it in System.currentTimeMillis() + 58 * minute..System.currentTimeMillis() + 61 * minute })
    }

    @Test
    fun `a snooze replaces the repeat that would beat it`(): Unit = runBlocking {
        val project = project { it.copy(nagUntilMinuteOfDay = 0, nagIntervalMinutes = 5, reminderEnabled = true) }
        ReminderScheduler.scheduleNag(app, project)
        ReminderScheduler.snooze(app, project.id, 60)
        assertTrue(alarms().all { it > System.currentTimeMillis() + 50 * minute })
    }

    @Test
    fun `taking the photo clears the snooze but not tomorrow's reminder`(): Unit = runBlocking {
        val project = project()
        ReminderScheduler.armAll(app)
        ReminderScheduler.snooze(app, project.id, 60)
        ReminderScheduler.markDoneToday(app, project.id)
        assertEquals(1, alarms().size)
    }

    @Test
    fun `archived and switched off projects stay quiet`(): Unit = runBlocking {
        val project = project()
        ReminderScheduler.armAll(app)
        assertEquals(1, alarms().size)
        ReminderScheduler.schedule(app, project.copy(archived = true))
        assertEquals(0, alarms().size)
        ReminderScheduler.schedule(app, project)
        ReminderScheduler.schedule(app, project.copy(reminderEnabled = false))
        assertEquals(0, alarms().size)
    }

    @Test
    fun `a day is outstanding until shot or skipped`(): Unit = runBlocking {
        val project = project()
        val today = LocalDate.now()
        assertTrue(ReminderScheduler.isOutstanding(app, project, today))
        settings.setSkipped(project.id, today.toEpochDay(), true)
        assertTrue(!ReminderScheduler.isOutstanding(app, project, today))
        settings.setSkipped(project.id, today.toEpochDay(), false)
        addPhoto(project, today)
        assertTrue(!ReminderScheduler.isOutstanding(app, project, today))
    }
}
