package com.exerciseinstructor.domain

import com.exerciseinstructor.data.BodyRegion
import com.exerciseinstructor.data.LiftingSession
import com.exerciseinstructor.data.TrainingPhase
import com.exerciseinstructor.data.WorkdaySettings
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/**
 * Structured training/recovery context consumed by the break pairing engine.
 *
 * Iteration 1 populates this from [ScheduleTrainingLoadProvider] (editable lifting schedule +
 * daily soreness check-in). Iteration 2 can supply a Google Sheets-backed provider parsing
 * Finnish OLY logs (e.g. "Harjoitus 19", % peak intensity, lift-to-region stress) without
 * changing the pairing engine or UI.
 */
data class DailyTrainingContext(
    val date: LocalDate,
    val phase: TrainingPhase,
    val headline: String,
    val subtitle: String,
    val cnsFatigueHigh: Boolean,
    val regionLoadWeights: Map<BodyRegion, Float>,
    val activeSoreRegions: Set<BodyRegion>,
    val sourceLabel: String = "Schedule & Check-In"
)

interface TrainingLoadProvider {
    fun resolveContext(
        date: LocalDate,
        settings: WorkdaySettings,
        soreRegions: Set<BodyRegion>
    ): DailyTrainingContext
}

class ScheduleTrainingLoadProvider : TrainingLoadProvider {

    override fun resolveContext(
        date: LocalDate,
        settings: WorkdaySettings,
        soreRegions: Set<BodyRegion>
    ): DailyTrainingContext {
        val todayDow = date.dayOfWeek.value
        val yesterdayDow = date.minusDays(1).dayOfWeek.value
        val tomorrowDow = date.plusDays(1).dayOfWeek.value

        val todaySession = settings.liftingSchedule.firstOrNull { it.dayOfWeek == todayDow }
        val yesterdaySession = settings.liftingSchedule.firstOrNull { it.dayOfWeek == yesterdayDow }
        val tomorrowSession = settings.liftingSchedule.firstOrNull { it.dayOfWeek == tomorrowDow }
        val isWorkday = todayDow in settings.workDays

        val baseWeights = mutableMapOf<BodyRegion, Float>().apply {
            BodyRegion.entries.forEach { put(it, 0.25f) }
        }

        val phase: TrainingPhase
        val headline: String
        val subtitle: String
        var cnsFatigueHigh = false

        when {
            !isWorkday -> {
                phase = TrainingPhase.WEEKEND_RECOVERY
                headline = TrainingPhase.WEEKEND_RECOVERY.title
                subtitle = when {
                    todaySession != null ->
                        "${dayName(todayDow)} ${todaySession.label} (${todaySession.formattedTimeRange()}) — post-session recovery ready"
                    yesterdaySession != null ->
                        "Recovering from ${dayName(yesterdayDow)} ${yesterdaySession.label}"
                    else ->
                        "Optional mobility & decompression anytime"
                }
                cnsFatigueHigh = todaySession != null || yesterdaySession != null
                boostRegions(baseWeights, listOf(BodyRegion.QUADS_HIPS, BodyRegion.LOWER_BACK, BodyRegion.SHOULDERS_THORACIC), 0.55f)
            }

            todaySession != null -> {
                phase = TrainingPhase.PRE_LIFTING
                headline = TrainingPhase.PRE_LIFTING.title
                subtitle = "${todaySession.label} tonight (${todaySession.formattedTimeRange()}) — keeping legs & CNS fresh"
                boostRegions(
                    baseWeights,
                    listOf(BodyRegion.SHOULDERS_THORACIC, BodyRegion.QUADS_HIPS, BodyRegion.WRISTS_FOREARMS, BodyRegion.CALVES_FEET),
                    0.50f
                )
            }

            yesterdaySession != null -> {
                phase = TrainingPhase.POST_LIFTING_RECOVERY
                headline = TrainingPhase.POST_LIFTING_RECOVERY.title
                subtitle = "Recovering from ${dayName(yesterdayDow)} ${yesterdaySession.label} (${yesterdaySession.formattedTimeRange()})"
                cnsFatigueHigh = true
                boostRegions(
                    baseWeights,
                    listOf(BodyRegion.QUADS_HIPS, BodyRegion.LOWER_BACK, BodyRegion.UPPER_BACK_LATS, BodyRegion.SHOULDERS_THORACIC),
                    0.65f
                )
            }

            else -> {
                phase = TrainingPhase.ACTIVE_BALANCE
                headline = TrainingPhase.ACTIVE_BALANCE.title
                subtitle = if (tomorrowSession != null && tomorrowSession.startHour <= 12) {
                    "Desk antidote & upper posture — keeping legs fresh for ${dayName(tomorrowDow)} ${tomorrowSession.formattedTimeRange()}"
                } else {
                    TrainingPhase.ACTIVE_BALANCE.description
                }
                boostRegions(
                    baseWeights,
                    listOf(BodyRegion.SHOULDERS_THORACIC, BodyRegion.UPPER_BACK_LATS, BodyRegion.QUADS_HIPS),
                    0.45f
                )
            }
        }

        // User's 3-second daily soreness check-in takes top priority
        soreRegions.forEach { region ->
            baseWeights[region] = 1.0f
        }

        return DailyTrainingContext(
            date = date,
            phase = phase,
            headline = headline,
            subtitle = subtitle,
            cnsFatigueHigh = cnsFatigueHigh,
            regionLoadWeights = baseWeights,
            activeSoreRegions = soreRegions
        )
    }

    private fun boostRegions(
        weights: MutableMap<BodyRegion, Float>,
        regions: List<BodyRegion>,
        value: Float
    ) {
        regions.forEach { region ->
            weights[region] = maxOf(weights[region] ?: 0f, value)
        }
    }

    private fun dayName(dayOfWeek: Int): String {
        return DayOfWeek.of(dayOfWeek).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
    }
}

fun formatLiftingDayShort(session: LiftingSession): String {
    val day = DayOfWeek.of(session.dayOfWeek).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
    return "$day ${session.formattedTimeRange()}"
}
