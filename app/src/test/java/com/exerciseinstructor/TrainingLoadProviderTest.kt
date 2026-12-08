package com.exerciseinstructor

import com.exerciseinstructor.data.BodyRegion
import com.exerciseinstructor.data.LiftingSession
import com.exerciseinstructor.data.TrainingPhase
import com.exerciseinstructor.data.WorkdaySettings
import com.exerciseinstructor.domain.ScheduleTrainingLoadProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TrainingLoadProviderTest {

    private val provider = ScheduleTrainingLoadProvider()
    private val defaultSettings = WorkdaySettings()

    @Test
    fun `monday and wednesday resolve to pre-lifting prep`() {
        val monday = LocalDate.of(2026, 12, 7) // Monday
        val wednesday = LocalDate.of(2026, 12, 9) // Wednesday

        val monCtx = provider.resolveContext(monday, defaultSettings, emptySet())
        val wedCtx = provider.resolveContext(wednesday, defaultSettings, emptySet())

        assertEquals(TrainingPhase.PRE_LIFTING, monCtx.phase)
        assertEquals(TrainingPhase.PRE_LIFTING, wedCtx.phase)
        assertFalse(monCtx.cnsFatigueHigh)
    }

    @Test
    fun `tuesday and thursday resolve to post-lifting recovery with high CNS flag`() {
        val tuesday = LocalDate.of(2026, 12, 8) // Tuesday (after Mon OLY)
        val thursday = LocalDate.of(2026, 12, 10) // Thursday (after Wed OLY)

        val tueCtx = provider.resolveContext(tuesday, defaultSettings, emptySet())
        val thuCtx = provider.resolveContext(thursday, defaultSettings, emptySet())

        assertEquals(TrainingPhase.POST_LIFTING_RECOVERY, tueCtx.phase)
        assertEquals(TrainingPhase.POST_LIFTING_RECOVERY, thuCtx.phase)
        assertTrue(tueCtx.cnsFatigueHigh)
        assertTrue(thuCtx.cnsFatigueHigh)
    }

    @Test
    fun `friday resolves to active balance noting saturday morning lifting`() {
        val friday = LocalDate.of(2026, 12, 11) // Friday
        val friCtx = provider.resolveContext(friday, defaultSettings, emptySet())

        assertEquals(TrainingPhase.ACTIVE_BALANCE, friCtx.phase)
        assertTrue(friCtx.subtitle.contains("Saturday", ignoreCase = true))
    }

    @Test
    fun `saturday and sunday resolve to weekend recovery`() {
        val saturday = LocalDate.of(2026, 12, 12)
        val sunday = LocalDate.of(2026, 12, 13)

        assertEquals(TrainingPhase.WEEKEND_RECOVERY, provider.resolveContext(saturday, defaultSettings, emptySet()).phase)
        assertEquals(TrainingPhase.WEEKEND_RECOVERY, provider.resolveContext(sunday, defaultSettings, emptySet()).phase)
    }

    @Test
    fun `daily soreness check-in boosts tapped regions to maximum weight`() {
        val friday = LocalDate.of(2026, 12, 11)
        val sore = setOf(BodyRegion.WRISTS_FOREARMS, BodyRegion.QUADS_HIPS)

        val ctx = provider.resolveContext(friday, defaultSettings, sore)

        assertEquals(1.0f, ctx.regionLoadWeights[BodyRegion.WRISTS_FOREARMS])
        assertEquals(1.0f, ctx.regionLoadWeights[BodyRegion.QUADS_HIPS])
        assertEquals(sore, ctx.activeSoreRegions)
    }

    @Test
    fun `editing lifting schedule shifts recovery day automatically`() {
        val customSettings = defaultSettings.copy(
            liftingSchedule = listOf(
                LiftingSession("custom_tue", dayOfWeek = 2, startHour = 18, startMinute = 0, endHour = 20, endMinute = 0)
            )
        )
        val wednesday = LocalDate.of(2026, 12, 9)
        val ctx = provider.resolveContext(wednesday, customSettings, emptySet())

        assertEquals(TrainingPhase.POST_LIFTING_RECOVERY, ctx.phase)
    }
}
