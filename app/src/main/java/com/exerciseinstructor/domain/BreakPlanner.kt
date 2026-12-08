package com.exerciseinstructor.domain

import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.ExerciseCategory
import com.exerciseinstructor.data.ResolvedExercise
import com.exerciseinstructor.data.TrainingPhase
import kotlin.math.abs

data class PlannedBreak(
    val exercises: List<ResolvedExercise>,
    val phase: TrainingPhase,
    val rationale: String,
    val totalSeconds: Int
)

class BreakPlanner {

    fun generateBreakPair(
        catalog: List<ResolvedExercise>,
        context: DailyTrainingContext,
        enabledEquipment: Set<Equipment>,
        completedTodayIds: Set<String>,
        standingOnly: Boolean = false,
        variationSeed: Int = 0
    ): PlannedBreak {
        val eligible = filterEligible(catalog, enabledEquipment, standingOnly)
        if (eligible.isEmpty()) {
            return PlannedBreak(
                exercises = emptyList(),
                phase = context.phase,
                rationale = "Enable at least one equipment category in Settings.",
                totalSeconds = 0
            )
        }

        val scored = eligible.map { item ->
            item to scoreExercise(item, context, completedTodayIds, variationSeed)
        }.sortedByDescending { it.second }

        val first = selectFirstExercise(scored, context)
        val remaining = scored.filter { it.first.exercise.id != first.exercise.id }

        val second = if (remaining.isNotEmpty()) {
            selectComplementarySecond(first, remaining, context)
        } else {
            null
        }

        val pair = listOfNotNull(first, second)
        return PlannedBreak(
            exercises = pair,
            phase = context.phase,
            rationale = buildRationale(pair, context),
            totalSeconds = pair.sumOf { it.exercise.durationSeconds }
        )
    }

    fun findReplacement(
        currentExercises: List<ResolvedExercise>,
        slotIndex: Int,
        catalog: List<ResolvedExercise>,
        context: DailyTrainingContext,
        enabledEquipment: Set<Equipment>,
        completedTodayIds: Set<String>,
        standingOnly: Boolean = false,
        excludedIds: Set<String> = emptySet()
    ): ResolvedExercise? {
        val currentIds = currentExercises.map { it.exercise.id }.toSet() + excludedIds
        val eligible = filterEligible(catalog, enabledEquipment, standingOnly)
            .filter { it.exercise.id !in currentIds }

        if (eligible.isEmpty()) return null

        val partner = currentExercises.getOrNull(if (slotIndex == 0) 1 else 0)
        val scored = eligible.map { candidate ->
            var score = scoreExercise(candidate, context, completedTodayIds, variationSeed = excludedIds.size + 1)
            if (partner != null) {
                score += complementarityBonus(partner, candidate, context)
            }
            candidate to score
        }.sortedByDescending { it.second }

        return scored.firstOrNull()?.first
    }

    private fun filterEligible(
        catalog: List<ResolvedExercise>,
        enabledEquipment: Set<Equipment>,
        standingOnly: Boolean
    ): List<ResolvedExercise> {
        val visible = catalog.filterNot { it.isHidden }
        val equipmentMatched = visible.filter { it.exercise.equipment in enabledEquipment }
        val base = equipmentMatched.ifEmpty {
            visible.filter { it.exercise.equipment == Equipment.BODYWEIGHT }
        }.ifEmpty { visible }

        return if (standingOnly) {
            base.filterNot { it.exercise.requiresFloor }.ifEmpty { base }
        } else {
            base
        }
    }

    internal fun scoreExercise(
        item: ResolvedExercise,
        context: DailyTrainingContext,
        completedTodayIds: Set<String>,
        variationSeed: Int
    ): Double {
        val ex = item.exercise
        var score = 10.0

        // 1. Phase alignment
        if (context.phase in ex.suitablePhases) {
            score += 12.0
        } else {
            score -= 6.0
        }

        // 2. Category weighting by lifting phase & CNS fatigue
        when (context.phase) {
            TrainingPhase.POST_LIFTING_RECOVERY, TrainingPhase.WEEKEND_RECOVERY -> {
                when (ex.category) {
                    ExerciseCategory.SOFT_TISSUE -> score += 10.0
                    ExerciseCategory.DECOMPRESSION -> score += 9.0
                    ExerciseCategory.MOBILITY -> score += 5.0
                    ExerciseCategory.ACTIVATION -> score -= 12.0
                }
            }

            TrainingPhase.PRE_LIFTING -> {
                when (ex.category) {
                    ExerciseCategory.MOBILITY -> score += 10.0
                    ExerciseCategory.DECOMPRESSION -> score += 7.0
                    ExerciseCategory.SOFT_TISSUE -> score += 5.0
                    ExerciseCategory.ACTIVATION -> score += 2.0
                }
            }

            TrainingPhase.ACTIVE_BALANCE -> {
                when (ex.category) {
                    ExerciseCategory.MOBILITY -> score += 8.0
                    ExerciseCategory.ACTIVATION -> score += 7.0
                    ExerciseCategory.DECOMPRESSION -> score += 6.0
                    ExerciseCategory.SOFT_TISSUE -> score += 3.0
                }
            }
        }

        // 3. Soreness & region load weights (strongest personalizer)
        val regionWeights = ex.targetRegions.map { context.regionLoadWeights[it] ?: 0.2f }
        if (regionWeights.isNotEmpty()) {
            val maxRegionWeight = regionWeights.max()
            val avgRegionWeight = regionWeights.average().toFloat()
            score += (maxRegionWeight * 18.0) + (avgRegionWeight * 6.0)
        }

        val hitsSoreRegion = ex.targetRegions.any { it in context.activeSoreRegions }
        if (hitsSoreRegion) {
            score += 14.0
            // When explicitly sore, favor gentle release & decompression over activation
            if (ex.category == ExerciseCategory.SOFT_TISSUE || ex.category == ExerciseCategory.DECOMPRESSION) {
                score += 6.0
            } else if (ex.category == ExerciseCategory.ACTIVATION) {
                score -= 10.0
            }
        }

        // 4. Freshness across the workday (avoid repeating exercises done today)
        if (ex.id in completedTodayIds) {
            score -= 24.0
        }

        // 5. User favorites
        if (item.isFavorite) {
            score += 7.0
        }

        // 6. Small deterministic tie-breaker for variety across breaks & days
        val hash = abs((ex.id.hashCode() * 31 + context.date.dayOfYear + variationSeed * 17) % 100)
        score += (hash / 100.0) * 2.5

        return score
    }

    private fun selectFirstExercise(
        scored: List<Pair<ResolvedExercise, Double>>,
        context: DailyTrainingContext
    ): ResolvedExercise {
        val prefersReleaseFirst = context.phase == TrainingPhase.POST_LIFTING_RECOVERY ||
            context.activeSoreRegions.isNotEmpty()

        if (prefersReleaseFirst) {
            val topRelease = scored.take(8).firstOrNull { (item, _) ->
                item.exercise.category == ExerciseCategory.SOFT_TISSUE ||
                    item.exercise.category == ExerciseCategory.DECOMPRESSION
            }
            if (topRelease != null) return topRelease.first
        }

        return scored.first().first
    }

    private fun selectComplementarySecond(
        first: ResolvedExercise,
        remaining: List<Pair<ResolvedExercise, Double>>,
        context: DailyTrainingContext
    ): ResolvedExercise {
        return remaining.maxBy { (candidate, baseScore) ->
            baseScore + complementarityBonus(first, candidate, context)
        }.first
    }

    private fun complementarityBonus(
        first: ResolvedExercise,
        second: ResolvedExercise,
        context: DailyTrainingContext
    ): Double {
        var bonus = 0.0
        val cat1 = first.exercise.category
        val cat2 = second.exercise.category

        // Pair complementary modalities (e.g., Soft Tissue -> Mobility, Decompression -> Mobility)
        bonus += when {
            cat1 == ExerciseCategory.SOFT_TISSUE && cat2 == ExerciseCategory.MOBILITY -> 10.0
            cat1 == ExerciseCategory.DECOMPRESSION && cat2 == ExerciseCategory.MOBILITY -> 9.0
            cat1 == ExerciseCategory.SOFT_TISSUE && cat2 == ExerciseCategory.DECOMPRESSION -> 7.0
            cat1 == ExerciseCategory.MOBILITY && cat2 == ExerciseCategory.DECOMPRESSION -> 8.0
            cat1 == ExerciseCategory.MOBILITY && cat2 == ExerciseCategory.ACTIVATION &&
                !context.cnsFatigueHigh && context.activeSoreRegions.isEmpty() -> 9.0
            cat1 != cat2 -> 5.0
            else -> -3.0
        }

        // Equipment variety keeps breaks engaging
        if (first.exercise.equipment != second.exercise.equipment) {
            bonus += 3.0
        }

        // If user marked multiple sore areas, cover a second sore area; otherwise complement the same area
        if (context.activeSoreRegions.size >= 2) {
            val coveredByFirst = first.exercise.targetRegions.toSet()
            val uncoveredSore = context.activeSoreRegions - coveredByFirst
            if (second.exercise.targetRegions.any { it in uncoveredSore }) {
                bonus += 10.0
            }
        } else if (context.activeSoreRegions.size == 1) {
            val target = context.activeSoreRegions.first()
            if (target in second.exercise.targetRegions) {
                bonus += 5.0
            }
        }

        return bonus
    }

    private fun buildRationale(
        pair: List<ResolvedExercise>,
        context: DailyTrainingContext
    ): String {
        if (context.activeSoreRegions.isNotEmpty()) {
            val areas = context.activeSoreRegions.joinToString(" & ") { it.displayName }
            return "Targeting your sore $areas with gentle release & mobility."
        }
        return when (context.phase) {
            TrainingPhase.PRE_LIFTING ->
                "Low-fatigue mobility to stay loose and fresh before evening lifting."
            TrainingPhase.POST_LIFTING_RECOVERY ->
                "Decompression and tissue work to clear soreness after heavy OLY."
            TrainingPhase.ACTIVE_BALANCE ->
                "Desk posture reset with balanced mobility and light activation."
            TrainingPhase.WEEKEND_RECOVERY ->
                "Easy recovery pair to restore joints between lifting sessions."
        }
    }
}
