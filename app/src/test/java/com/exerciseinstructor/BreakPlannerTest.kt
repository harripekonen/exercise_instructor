package com.exerciseinstructor

import com.exerciseinstructor.data.BodyRegion
import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.Exercise
import com.exerciseinstructor.data.ExerciseCategory
import com.exerciseinstructor.data.ResolvedExercise
import com.exerciseinstructor.data.TrainingPhase
import com.exerciseinstructor.data.WorkdaySettings
import com.exerciseinstructor.domain.BreakPlanner
import com.exerciseinstructor.domain.ScheduleTrainingLoadProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BreakPlannerTest {

    private val planner = BreakPlanner()
    private val loadProvider = ScheduleTrainingLoadProvider()

    private fun sampleCatalog(): List<ResolvedExercise> = listOf(
        makeResolved(
            id = "foam_quad",
            equipment = Equipment.FOAM_ROLLER,
            category = ExerciseCategory.SOFT_TISSUE,
            regions = listOf(BodyRegion.QUADS_HIPS),
            phases = listOf(TrainingPhase.POST_LIFTING_RECOVERY),
            requiresFloor = true
        ),
        makeResolved(
            id = "stall_hang",
            equipment = Equipment.STALL_BARS,
            category = ExerciseCategory.DECOMPRESSION,
            regions = listOf(BodyRegion.LOWER_BACK, BodyRegion.UPPER_BACK_LATS),
            phases = listOf(TrainingPhase.POST_LIFTING_RECOVERY, TrainingPhase.PRE_LIFTING),
            requiresFloor = false
        ),
        makeResolved(
            id = "stall_hip_opener",
            equipment = Equipment.STALL_BARS,
            category = ExerciseCategory.MOBILITY,
            regions = listOf(BodyRegion.QUADS_HIPS),
            phases = listOf(TrainingPhase.POST_LIFTING_RECOVERY, TrainingPhase.PRE_LIFTING),
            requiresFloor = false
        ),
        makeResolved(
            id = "band_pull_apart",
            equipment = Equipment.RESISTANCE_BAND,
            category = ExerciseCategory.ACTIVATION,
            regions = listOf(BodyRegion.SHOULDERS_THORACIC, BodyRegion.UPPER_BACK_LATS),
            phases = listOf(TrainingPhase.ACTIVE_BALANCE, TrainingPhase.PRE_LIFTING),
            requiresFloor = false
        ),
        makeResolved(
            id = "ball_wrist",
            equipment = Equipment.MASSAGE_BALL,
            category = ExerciseCategory.SOFT_TISSUE,
            regions = listOf(BodyRegion.WRISTS_FOREARMS),
            phases = listOf(TrainingPhase.POST_LIFTING_RECOVERY, TrainingPhase.PRE_LIFTING),
            requiresFloor = false
        ),
        makeResolved(
            id = "hidden_move",
            equipment = Equipment.BODYWEIGHT,
            category = ExerciseCategory.MOBILITY,
            regions = listOf(BodyRegion.QUADS_HIPS),
            phases = TrainingPhase.entries,
            requiresFloor = false,
            isHidden = true
        )
    )

    @Test
    fun `generates paired break of two distinct non-hidden exercises`() {
        val tuesday = LocalDate.of(2026, 12, 8)
        val context = loadProvider.resolveContext(tuesday, WorkdaySettings(), emptySet())

        val planned = planner.generateBreakPair(
            catalog = sampleCatalog(),
            context = context,
            enabledEquipment = Equipment.entries.toSet(),
            completedTodayIds = emptySet()
        )

        assertEquals(2, planned.exercises.size)
        assertNotEquals(planned.exercises[0].exercise.id, planned.exercises[1].exercise.id)
        assertTrue(planned.exercises.none { it.isHidden })
    }

    @Test
    fun `soreness check-in prioritizes exercises targeting sore region`() {
        val friday = LocalDate.of(2026, 12, 11)
        val context = loadProvider.resolveContext(friday, WorkdaySettings(), setOf(BodyRegion.WRISTS_FOREARMS))

        val planned = planner.generateBreakPair(
            catalog = sampleCatalog(),
            context = context,
            enabledEquipment = Equipment.entries.toSet(),
            completedTodayIds = emptySet()
        )

        assertTrue(
            "Expected wrist release move to be selected when wrists are sore",
            planned.exercises.any { it.exercise.id == "ball_wrist" }
        )
    }

    @Test
    fun `standing-only swap returns non-floor replacement distinct from current pair`() {
        val tuesday = LocalDate.of(2026, 12, 8)
        val context = loadProvider.resolveContext(tuesday, WorkdaySettings(), setOf(BodyRegion.QUADS_HIPS))
        val catalog = sampleCatalog()

        val initial = planner.generateBreakPair(
            catalog = catalog,
            context = context,
            enabledEquipment = Equipment.entries.toSet(),
            completedTodayIds = emptySet()
        )

        val replacement = planner.findReplacement(
            currentExercises = initial.exercises,
            slotIndex = 0,
            catalog = catalog,
            context = context,
            enabledEquipment = Equipment.entries.toSet(),
            completedTodayIds = emptySet(),
            standingOnly = true
        )

        assertNotNull(replacement)
        assertFalse(replacement!!.exercise.requiresFloor)
        assertTrue(initial.exercises.none { it.exercise.id == replacement.exercise.id })
    }

    @Test
    fun `avoids exercises already completed earlier today when fresh options exist`() {
        val tuesday = LocalDate.of(2026, 12, 8)
        val context = loadProvider.resolveContext(tuesday, WorkdaySettings(), emptySet())

        val planned = planner.generateBreakPair(
            catalog = sampleCatalog(),
            context = context,
            enabledEquipment = Equipment.entries.toSet(),
            completedTodayIds = setOf("foam_quad", "stall_hang")
        )

        assertTrue(planned.exercises.none { it.exercise.id == "foam_quad" })
        assertTrue(planned.exercises.none { it.exercise.id == "stall_hang" })
    }

    private fun makeResolved(
        id: String,
        equipment: Equipment,
        category: ExerciseCategory,
        regions: List<BodyRegion>,
        phases: List<TrainingPhase>,
        requiresFloor: Boolean,
        isHidden: Boolean = false
    ): ResolvedExercise {
        return ResolvedExercise(
            exercise = Exercise(
                id = id,
                name = id,
                equipment = equipment,
                category = category,
                targetRegions = regions,
                suitablePhases = phases,
                durationSeconds = 90,
                requiresFloor = requiresFloor,
                setupNote = "Setup",
                cues = listOf("Cue 1"),
                youtubeSearchQuery = id
            ),
            isFavorite = false,
            isHidden = isHidden,
            effectiveYoutubeId = null,
            effectiveYoutubeStartSeconds = 0,
            effectiveLocalVideoPath = null
        )
    }
}
