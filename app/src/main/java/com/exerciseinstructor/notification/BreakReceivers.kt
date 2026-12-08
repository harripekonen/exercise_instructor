package com.exerciseinstructor.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.exerciseinstructor.ExerciseInstructorApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class BreakAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? ExerciseInstructorApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.Default).launch {
            try {
                val container = app.container
                val state = container.repository.state.value
                val settings = state.settings
                if (!settings.notificationsEnabled) return@launch

                val now = ZonedDateTime.now()

                // Real-time check right before pinging in case a last-minute meeting started
                if (settings.calendarCheckEnabled) {
                    val busy = container.calendarChecker.getBusyWindows(
                        from = now.minusMinutes(15),
                        to = now.plusHours(4),
                        selectedCalendarIds = settings.selectedCalendarIds
                    )
                    val activeMeeting = container.scheduleCalculator.findActiveConflict(now, busy)
                    if (activeMeeting != null) {
                        val afterMeeting = activeMeeting.end.plusMinutes(2)
                        val fmt = DateTimeFormatter.ofPattern("HH:mm")
                        container.scheduler.scheduleNext(
                            now = now,
                            minimumTriggerTime = afterMeeting,
                            explicitReason = "Delayed until ${afterMeeting.format(fmt)} — meeting detected"
                        )
                        return@launch
                    }
                }

                val today = LocalDate.now()
                val todayIso = today.toString()
                val soreRegions = if (state.sorenessCheckIn?.dateIso == todayIso) {
                    state.sorenessCheckIn.soreRegions
                } else {
                    emptySet()
                }
                val completedTodayIds = state.completedBreaks
                    .filter { it.dateIso == todayIso }
                    .flatMap { it.exerciseIds }
                    .toSet()

                val trainingContext = container.trainingLoadProvider.resolveContext(
                    date = today,
                    settings = settings,
                    soreRegions = soreRegions
                )
                val plannedBreak = container.breakPlanner.generateBreakPair(
                    catalog = container.repository.getAllResolvedExercises(state),
                    context = trainingContext,
                    enabledEquipment = settings.enabledEquipment,
                    completedTodayIds = completedTodayIds,
                    variationSeed = completedTodayIds.size
                )

                BreakNotificationHelper.showBreakNotification(context, plannedBreak)

                // Queue the subsequent break interval automatically
                container.scheduler.scheduleNext(now = now)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? ExerciseInstructorApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    BreakNotificationHelper.ACTION_SNOOZE_15 -> {
                        app.container.scheduler.snooze(minutes = 15L)
                    }
                    BreakNotificationHelper.ACTION_SKIP -> {
                        app.container.scheduler.skipAndScheduleNext()
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as? ExerciseInstructorApp
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.Default).launch {
            try {
                app.container.scheduler.scheduleNext()
            } finally {
                pendingResult.finish()
            }
        }
    }
}
