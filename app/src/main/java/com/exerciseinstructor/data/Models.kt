package com.exerciseinstructor.data

import kotlinx.serialization.Serializable

@Serializable
enum class Equipment(val displayName: String, val shortLabel: String) {
    STALL_BARS("Stall Bars (Puolapuut)", "Puolapuut"),
    PULL_UP_BAR("Pull-Up Bar", "Pull-Up Bar"),
    FOAM_ROLLER("Foam Roller", "Foam Roller"),
    MASSAGE_BALL("Massage Balls", "Massage Balls"),
    RESISTANCE_BAND("Resistance Bands", "Bands"),
    WEIGHTS("Weights (DB/KB/Plate)", "Weights"),
    BODYWEIGHT("Bodyweight / Desk-Side", "Bodyweight")
}

@Serializable
enum class BodyRegion(val displayName: String) {
    QUADS_HIPS("Quads & Hips"),
    LOWER_BACK("Lower Back"),
    UPPER_BACK_LATS("Upper Back & Lats"),
    SHOULDERS_THORACIC("Shoulders & Thoracic"),
    WRISTS_FOREARMS("Wrists & Forearms"),
    CALVES_FEET("Calves & Feet")
}

@Serializable
enum class ExerciseCategory(val displayName: String) {
    SOFT_TISSUE("Soft Tissue"),
    DECOMPRESSION("Decompression"),
    MOBILITY("Mobility"),
    ACTIVATION("Light Activation")
}

@Serializable
enum class TrainingPhase(val title: String, val description: String) {
    PRE_LIFTING(
        "Pre-Lifting Prep",
        "Low-fatigue mobility & posture reset to stay fresh for evening OLY"
    ),
    POST_LIFTING_RECOVERY(
        "Post-Lifting Recovery",
        "Soft tissue, decompression & gentle blood flow after heavy OLY"
    ),
    ACTIVE_BALANCE(
        "Active Desk-Antidote",
        "Posture, scapular stability & balanced mobility without leg fatigue"
    ),
    WEEKEND_RECOVERY(
        "Weekend Recovery",
        "Optional recovery & decompression between lifting sessions"
    )
}

@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val equipment: Equipment,
    val category: ExerciseCategory,
    val targetRegions: List<BodyRegion>,
    val suitablePhases: List<TrainingPhase>,
    val durationSeconds: Int,
    val isUnilateral: Boolean = false,
    val requiresFloor: Boolean = false,
    val setupNote: String,
    val cues: List<String>,
    val youtubeVideoId: String? = null,
    val youtubeStartSeconds: Int = 0,
    val youtubeSearchQuery: String,
    val localVideoPath: String? = null,
    val isCustom: Boolean = false
)

@Serializable
data class LiftingSession(
    val id: String,
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val startHour: Int,
    val startMinute: Int,
    val endHour: Int,
    val endMinute: Int,
    val label: String = "Olympic Weightlifting"
) {
    fun formattedTimeRange(): String {
        return "%02d:%02d–%02d:%02d".format(startHour, startMinute, endHour, endMinute)
    }
}

@Serializable
data class WorkdaySettings(
    val workDays: Set<Int> = setOf(1, 2, 3, 4, 5),
    val startHour: Int = 8,
    val startMinute: Int = 30,
    val endHour: Int = 16,
    val endMinute: Int = 30,
    val intervalMinutes: Int = 75,
    val dailyBreakGoal: Int = 4,
    val notificationsEnabled: Boolean = true,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val calendarCheckEnabled: Boolean = false,
    val selectedCalendarIds: Set<Long> = emptySet(),
    val enabledEquipment: Set<Equipment> = Equipment.entries.toSet(),
    val liftingSchedule: List<LiftingSession> = defaultLiftingSchedule()
)

fun defaultLiftingSchedule(): List<LiftingSession> = listOf(
    LiftingSession(
        id = "oly_mon",
        dayOfWeek = 1,
        startHour = 18,
        startMinute = 0,
        endHour = 20,
        endMinute = 0,
        label = "Olympic Weightlifting"
    ),
    LiftingSession(
        id = "oly_wed",
        dayOfWeek = 3,
        startHour = 17,
        startMinute = 0,
        endHour = 19,
        endMinute = 0,
        label = "Olympic Weightlifting"
    ),
    LiftingSession(
        id = "oly_sat",
        dayOfWeek = 6,
        startHour = 9,
        startMinute = 0,
        endHour = 11,
        endMinute = 0,
        label = "Olympic Weightlifting"
    )
)

@Serializable
data class ExercisePreference(
    val isFavorite: Boolean = false,
    val isHidden: Boolean = false,
    val customYoutubeVideoId: String? = null,
    val customYoutubeStartSeconds: Int? = null,
    val localVideoPath: String? = null
)

@Serializable
data class CompletedBreak(
    val id: String,
    val dateIso: String,
    val completedAtEpochMillis: Long,
    val exerciseIds: List<String>,
    val totalSeconds: Int,
    val phase: TrainingPhase
)

@Serializable
data class DailySorenessCheckIn(
    val dateIso: String,
    val soreRegions: Set<BodyRegion>
)

@Serializable
data class UserAppState(
    val settings: WorkdaySettings = WorkdaySettings(),
    val customExercises: List<Exercise> = emptyList(),
    val preferences: Map<String, ExercisePreference> = emptyMap(),
    val completedBreaks: List<CompletedBreak> = emptyList(),
    val sorenessCheckIn: DailySorenessCheckIn? = null,
    val nextScheduledBreakEpochMillis: Long? = null,
    val deferredReason: String? = null
)

data class ResolvedExercise(
    val exercise: Exercise,
    val isFavorite: Boolean,
    val isHidden: Boolean,
    val effectiveYoutubeId: String?,
    val effectiveYoutubeStartSeconds: Int,
    val effectiveLocalVideoPath: String?
)
