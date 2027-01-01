package com.dayone.app.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.dayone.app.DayOneApp
import com.dayone.app.data.StreakCalculator
import com.dayone.app.data.db.Project
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Per-project reminder alarms.
 *
 * Each project has its own time of day, its own set of weekdays, and its own repeat
 * ("nag") behaviour. Alarms are one-shot and re-armed as they fire, which is what lets
 * a Mon/Wed/Sat schedule skip straight over Tuesday instead of firing and doing nothing.
 */
object ReminderScheduler {

    const val EXTRA_PROJECT_ID = "project_id"
    const val EXTRA_KIND = "kind"

    /** The day a snooze was pressed, so one that runs past midnight doesn't ask about tomorrow. */
    const val EXTRA_FOR_DAY = "for_day"

    const val KIND_DAILY = 0
    const val KIND_NAG = 1
    const val KIND_SECOND = 2
    const val KIND_SNOOZE = 3

    // ---------------------------------------------------------------- scheduling

    /**
     * Arms the daily reminders of every project. Safe to run at any time: setting an alarm
     * that is already set just replaces it.
     *
     * It must never cancel a pending repeat or snooze. This runs whenever the process
     * starts, and a process is exactly what a tap on "Snooze" or a firing alarm starts - an
     * earlier version cleared everything first, and so cancelled the snooze it was woken to
     * set, and ended the day's repeats each time the app was opened.
     */
    suspend fun armAll(context: Context) {
        context.repository.getAllProjects().forEach { schedule(context, it) }
    }

    /**
     * After a reboot, a clock change or an app update, when Android has dropped the alarms:
     * also picks today's repeats back up where a photo is still outstanding.
     */
    suspend fun rescheduleAll(context: Context) {
        context.repository.getAllProjects().forEach { project ->
            schedule(context, project)
            resumeToday(context, project)
        }
    }

    fun schedule(context: Context, project: Project) {
        if (!project.reminderEnabled || project.archived) {
            cancelAll(context, project.id)
            return
        }
        scheduleNextOccurrence(context, project, project.reminderMinuteOfDay, KIND_DAILY)
        val second = project.secondReminderMinuteOfDay
        if (second != null) scheduleNextOccurrence(context, project, second, KIND_SECOND)
        else cancel(context, project.id, KIND_SECOND)
        if (!project.nagEnabled) cancel(context, project.id, KIND_NAG)
    }

    /**
     * Today needs its photo after all - the skip was undone, or today's photo deleted. If
     * the day's reminder has already been and gone, this is what starts asking again.
     */
    suspend fun resumeToday(context: Context, project: Project) {
        if (!project.reminderEnabled || project.archived) return
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val passed = now.hour * 60 + now.minute >= project.reminderMinuteOfDay
        if (!passed || !isOutstanding(context, project, today)) return
        scheduleNag(context, project)
    }

    /** Scheduled for [day], not skipped, and no photo yet. */
    suspend fun isOutstanding(context: Context, project: Project, day: LocalDate): Boolean {
        val app = context.applicationContext as DayOneApp
        return StreakCalculator.isActive(day, project.activeDaysMask) &&
            !app.settingsRepository.isSkipped(project.id, day.toEpochDay()) &&
            app.repository.getEntryForDate(project.id, day) == null
    }

    private fun scheduleNextOccurrence(context: Context, project: Project, minuteOfDay: Int, kind: Int) {
        val next = ReminderTimes.nextOccurrence(LocalDateTime.now(), minuteOfDay, project.activeDaysMask)
        if (next == null) cancel(context, project.id, kind)
        else setAlarm(context, next.toMillis(), pendingIntent(context, project.id, kind))
    }

    /** Arms the next repeat while today's photo is still outstanding. */
    fun scheduleNag(context: Context, project: Project) {
        if (!project.nagEnabled) return
        val next = ReminderTimes.nextNag(
            LocalDateTime.now(), project.nagIntervalMinutes, project.nagUntilMinuteOfDay
        ) ?: return   // done pestering for today
        setAlarm(context, next.toMillis(), pendingIntent(context, project.id, KIND_NAG))
    }

    fun snooze(context: Context, projectId: Long, minutes: Int) {
        // The repeat that is already ticking would otherwise go off before the snooze ends.
        cancel(context, projectId, KIND_NAG)
        val triggerMillis = System.currentTimeMillis() + minutes * 60_000L
        setAlarm(context, triggerMillis, pendingIntent(context, projectId, KIND_SNOOZE, LocalDate.now()))
    }

    /** Photo captured (or day skipped): stop repeating today and line up the next day. */
    suspend fun markDoneToday(context: Context, projectId: Long) {
        cancel(context, projectId, KIND_NAG)
        cancel(context, projectId, KIND_SNOOZE)
        ReminderNotifier.cancel(context, projectId)
        context.repository.getProject(projectId)?.let { schedule(context, it) }
    }

    fun cancelAll(context: Context, projectId: Long) {
        listOf(KIND_DAILY, KIND_NAG, KIND_SECOND, KIND_SNOOZE).forEach { cancel(context, projectId, it) }
        ReminderNotifier.cancel(context, projectId)
    }

    private fun cancel(context: Context, projectId: Long, kind: Int) {
        alarmManager(context).cancel(pendingIntent(context, projectId, kind))
    }

    // ---------------------------------------------------------------- plumbing

    private fun setAlarm(context: Context, triggerMillis: Long, pendingIntent: PendingIntent) {
        val am = alarmManager(context)
        val canBeExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
        if (canBeExact) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        } else {
            // Without the exact-alarm permission this still fires, just with some slack.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent)
        }
    }

    private fun alarmManager(context: Context) =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun LocalDateTime.toMillis(): Long =
        atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val Context.repository get() = (applicationContext as DayOneApp).repository

    private fun pendingIntent(
        context: Context,
        projectId: Long,
        kind: Int,
        forDay: LocalDate? = null
    ): PendingIntent {
        val intent = Intent(context, ReminderAlarmReceiver::class.java).apply {
            // A distinct action per project+kind keeps PendingIntents from colliding,
            // since extras alone are not part of PendingIntent identity.
            action = "com.dayone.app.REMINDER_${projectId}_$kind"
            putExtra(EXTRA_PROJECT_ID, projectId)
            putExtra(EXTRA_KIND, kind)
            forDay?.let { putExtra(EXTRA_FOR_DAY, it.toEpochDay()) }
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(projectId, kind),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun requestCode(projectId: Long, kind: Int): Int = (projectId.toInt() * 10) + kind
}
