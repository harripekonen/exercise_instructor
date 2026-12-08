package com.exerciseinstructor.domain

import com.exerciseinstructor.data.WorkdaySettings
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

data class BusyWindow(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val title: String = "Calendar meeting"
)

data class ScheduleDecision(
    val triggerAt: ZonedDateTime,
    val deferredReason: String? = null
)

/**
 * Pure workday + meeting-aware reminder calculator.
 *
 * Computes the next valid break time inside the configured workday window,
 * automatically deferring past overlapping (or imminent) calendar meetings.
 */
class ScheduleCalculator {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun computeNextBreak(
        now: ZonedDateTime,
        settings: WorkdaySettings,
        busyWindows: List<BusyWindow> = emptyList(),
        minimumTriggerTime: ZonedDateTime? = null,
        explicitReason: String? = null
    ): ScheduleDecision? {
        if (settings.workDays.isEmpty()) return null

        var candidate = minimumTriggerTime?.takeIf { it.isAfter(now) }
            ?: now.plusMinutes(settings.intervalMinutes.toLong().coerceAtLeast(15L))
        var reason = explicitReason

        val sortedBusy = busyWindows
            .filter { it.end.isAfter(it.start) }
            .sortedBy { it.start }

        // Search up to 14 days ahead to safely skip weekends & packed meeting blocks
        for (attempt in 0 until 60) {
            val aligned = alignToWorkdayWindow(candidate, settings)
            if (aligned != candidate) {
                candidate = aligned
                // Moving to a new workday clears any same-day snooze/meeting reason
                if (aligned.toLocalDate() != now.toLocalDate()) {
                    reason = null
                }
            }

            // Check if candidate falls inside a meeting or within 3 minutes before one starts
            val blockingMeeting = sortedBusy.firstOrNull { window ->
                val bufferStart = window.start.minusMinutes(3)
                !candidate.isBefore(bufferStart) && candidate.isBefore(window.end)
            }

            if (blockingMeeting == null) {
                return ScheduleDecision(
                    triggerAt = candidate,
                    deferredReason = reason
                )
            }

            // Defer until 2 minutes after the blocking meeting finishes
            val afterMeeting = blockingMeeting.end.plusMinutes(2)
            candidate = afterMeeting
            reason = "Delayed until ${afterMeeting.format(timeFormatter)} — meeting detected"
        }

        return ScheduleDecision(triggerAt = alignToWorkdayWindow(candidate, settings), deferredReason = reason)
    }

    /**
     * Checks whether [now] currently falls inside a calendar meeting (or starts within 3 minutes).
     * Used right when an alarm fires so last-minute meetings are respected too.
     */
    fun findActiveConflict(
        now: ZonedDateTime,
        busyWindows: List<BusyWindow>
    ): BusyWindow? {
        return busyWindows
            .filter { it.end.isAfter(it.start) }
            .sortedBy { it.start }
            .firstOrNull { window ->
                val bufferStart = window.start.minusMinutes(3)
                !now.isBefore(bufferStart) && now.isBefore(window.end)
            }
    }

    private fun alignToWorkdayWindow(
        target: ZonedDateTime,
        settings: WorkdaySettings
    ): ZonedDateTime {
        val workStart = LocalTime.of(settings.startHour.coerceIn(0, 23), settings.startMinute.coerceIn(0, 59))
        val workEnd = LocalTime.of(settings.endHour.coerceIn(0, 23), settings.endMinute.coerceIn(0, 59))

        var current = target
        for (dayOffset in 0 until 14) {
            val dow = current.dayOfWeek.value
            val startOfDayWindow = current.with(workStart).withSecond(0).withNano(0)
            val endOfDayWindow = current.with(workEnd).withSecond(0).withNano(0)

            if (dow in settings.workDays && endOfDayWindow.isAfter(startOfDayWindow)) {
                return when {
                    current.isBefore(startOfDayWindow) -> {
                        // Start first break slightly into the workday (or at workStart + 15m if room)
                        val firstBreak = startOfDayWindow.plusMinutes(15)
                        if (firstBreak.isBefore(endOfDayWindow)) firstBreak else startOfDayWindow
                    }
                    !current.isAfter(endOfDayWindow) -> current
                    else -> {
                        current = current.plusDays(1).with(workStart).withSecond(0).withNano(0)
                        continue
                    }
                }
            } else {
                current = current.plusDays(1).with(workStart).withSecond(0).withNano(0)
            }
        }
        return current
    }
}
