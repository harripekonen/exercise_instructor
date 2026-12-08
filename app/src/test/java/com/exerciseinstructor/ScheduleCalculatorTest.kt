package com.exerciseinstructor

import com.exerciseinstructor.data.WorkdaySettings
import com.exerciseinstructor.domain.BusyWindow
import com.exerciseinstructor.domain.ScheduleCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

class ScheduleCalculatorTest {

    private val calculator = ScheduleCalculator()
    private val zone = ZoneId.of("Europe/Helsinki")
    private val settings = WorkdaySettings(
        workDays = setOf(1, 2, 3, 4, 5),
        startHour = 8,
        startMinute = 30,
        endHour = 16,
        endMinute = 30,
        intervalMinutes = 75
    )

    @Test
    fun `schedules interval inside active workday when calendar is clear`() {
        val now = ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone) // Tuesday 09:00
        val decision = calculator.computeNextBreak(now, settings)

        assertNotNull(decision)
        assertEquals(10, decision!!.triggerAt.hour)
        assertEquals(15, decision.triggerAt.minute)
        assertNull(decision.deferredReason)
    }

    @Test
    fun `defers break until two minutes after overlapping meeting ends`() {
        val now = ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone) // candidate would be 10:15
        val meeting = BusyWindow(
            start = ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, zone),
            end = ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, zone),
            title = "Sprint Sync"
        )

        val decision = calculator.computeNextBreak(now, settings, busyWindows = listOf(meeting))

        assertNotNull(decision)
        assertEquals(11, decision!!.triggerAt.hour)
        assertEquals(2, decision.triggerAt.minute)
        assertTrue(decision.deferredReason?.contains("11:02") == true)
    }

    @Test
    fun `handles back-to-back meetings by deferring past both`() {
        val now = ZonedDateTime.of(2026, 12, 8, 9, 0, 0, 0, zone)
        val m1 = BusyWindow(
            start = ZonedDateTime.of(2026, 12, 8, 10, 0, 0, 0, zone),
            end = ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, zone)
        )
        val m2 = BusyWindow(
            start = ZonedDateTime.of(2026, 12, 8, 11, 0, 0, 0, zone),
            end = ZonedDateTime.of(2026, 12, 8, 11, 30, 0, 0, zone)
        )

        val decision = calculator.computeNextBreak(now, settings, busyWindows = listOf(m1, m2))

        assertNotNull(decision)
        assertEquals(11, decision!!.triggerAt.hour)
        assertEquals(32, decision.triggerAt.minute)
    }

    @Test
    fun `rolls Friday evening schedule cleanly to Monday morning`() {
        val fridayLate = ZonedDateTime.of(2026, 12, 11, 16, 10, 0, 0, zone) // +75m passes 16:30
        val decision = calculator.computeNextBreak(fridayLate, settings)

        assertNotNull(decision)
        assertEquals(DayOfWeek.MONDAY, decision!!.triggerAt.dayOfWeek)
        assertEquals(8, decision.triggerAt.hour)
        assertEquals(45, decision.triggerAt.minute) // 08:30 + 15m warm-in
    }

    @Test
    fun `detects imminent meeting starting within 3 minutes as conflict`() {
        val now = ZonedDateTime.of(2026, 12, 8, 13, 58, 0, 0, zone)
        val meeting = BusyWindow(
            start = ZonedDateTime.of(2026, 12, 8, 14, 0, 0, 0, zone),
            end = ZonedDateTime.of(2026, 12, 8, 14, 30, 0, 0, zone)
        )

        val conflict = calculator.findActiveConflict(now, listOf(meeting))
        assertNotNull(conflict)
    }
}
