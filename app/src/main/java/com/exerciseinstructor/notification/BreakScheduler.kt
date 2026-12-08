package com.exerciseinstructor.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.exerciseinstructor.calendar.CalendarMeetingChecker
import com.exerciseinstructor.data.ExerciseRepository
import com.exerciseinstructor.domain.ScheduleCalculator
import com.exerciseinstructor.domain.ScheduleDecision
import java.time.ZonedDateTime

class BreakScheduler(
    private val context: Context,
    private val repository: ExerciseRepository,
    private val calendarChecker: CalendarMeetingChecker,
    private val calculator: ScheduleCalculator = ScheduleCalculator()
) {
    private val alarmManager: AlarmManager
        get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    suspend fun scheduleNext(
        now: ZonedDateTime = ZonedDateTime.now(),
        minimumTriggerTime: ZonedDateTime? = null,
        explicitReason: String? = null
    ): ScheduleDecision? {
        val settings = repository.state.value.settings
        if (!settings.notificationsEnabled || settings.workDays.isEmpty()) {
            cancelAlarmOnly()
            repository.updateNextScheduledBreak(null, null)
            return null
        }

        val busyWindows = if (settings.calendarCheckEnabled) {
            calendarChecker.getBusyWindows(
                from = now.minusMinutes(15),
                to = now.plusDays(3),
                selectedCalendarIds = settings.selectedCalendarIds
            )
        } else {
            emptyList()
        }

        val decision = calculator.computeNextBreak(
            now = now,
            settings = settings,
            busyWindows = busyWindows,
            minimumTriggerTime = minimumTriggerTime,
            explicitReason = explicitReason
        )

        if (decision == null) {
            cancelAlarmOnly()
            repository.updateNextScheduledBreak(null, null)
            return null
        }

        val triggerMillis = decision.triggerAt.toInstant().toEpochMilli()
        setAlarm(triggerMillis)
        repository.updateNextScheduledBreak(triggerMillis, decision.deferredReason)
        return decision
    }

    suspend fun snooze(minutes: Long = 15L, now: ZonedDateTime = ZonedDateTime.now()): ScheduleDecision? {
        BreakNotificationHelper.dismiss(context)
        return scheduleNext(
            now = now,
            minimumTriggerTime = now.plusMinutes(minutes),
            explicitReason = "Snoozed $minutes min"
        )
    }

    suspend fun skipAndScheduleNext(now: ZonedDateTime = ZonedDateTime.now()): ScheduleDecision? {
        BreakNotificationHelper.dismiss(context)
        return scheduleNext(now = now)
    }

    suspend fun cancelAll() {
        cancelAlarmOnly()
        BreakNotificationHelper.dismiss(context)
        repository.updateNextScheduledBreak(null, null)
    }

    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun setAlarm(triggerMillis: Long) {
        val pendingIntent = alarmPendingIntent()
        alarmManager.cancel(pendingIntent)
        if (canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerMillis,
                pendingIntent
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerMillis,
                pendingIntent
            )
        }
    }

    private fun cancelAlarmOnly() {
        alarmManager.cancel(alarmPendingIntent())
    }

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(context, BreakAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        private const val ALARM_REQUEST_CODE = 4201
    }
}
