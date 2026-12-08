package com.exerciseinstructor.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.exerciseinstructor.AppContainer
import com.exerciseinstructor.calendar.DeviceCalendarInfo
import com.exerciseinstructor.data.BodyRegion
import com.exerciseinstructor.data.Equipment
import com.exerciseinstructor.data.Exercise
import com.exerciseinstructor.data.ExerciseCategory
import com.exerciseinstructor.data.LiftingSession
import com.exerciseinstructor.data.ResolvedExercise
import com.exerciseinstructor.data.TrainingPhase
import com.exerciseinstructor.data.UserAppState
import com.exerciseinstructor.data.WorkdaySettings
import com.exerciseinstructor.data.YouTubeUrlParser
import com.exerciseinstructor.domain.DailyTrainingContext
import com.exerciseinstructor.domain.PlannedBreak
import com.exerciseinstructor.notification.BreakNotificationHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

data class DayConsistency(
    val date: LocalDate,
    val shortLabel: String,
    val breaksCompleted: Int,
    val isToday: Boolean,
    val isLiftingDay: Boolean
)

data class ActiveBreakSession(
    val exercises: List<ResolvedExercise>,
    val phase: TrainingPhase,
    val currentIndex: Int = 0,
    val remainingSeconds: Int = 90,
    val isRunning: Boolean = true,
    val switchedSidesNotified: Boolean = false,
    val isCompleted: Boolean = false,
    val swappedOutIds: Set<String> = emptySet()
) {
    val currentExercise: ResolvedExercise? get() = exercises.getOrNull(currentIndex)
}

data class AppUiState(
    val userState: UserAppState = UserAppState(),
    val catalog: List<ResolvedExercise> = emptyList(),
    val trainingContext: DailyTrainingContext? = null,
    val upcomingBreak: PlannedBreak? = null,
    val todayBreaksCompleted: Int = 0,
    val weeklyConsistency: List<DayConsistency> = emptyList(),
    val activeBreak: ActiveBreakSession? = null,
    val deviceCalendars: List<DeviceCalendarInfo> = emptyList(),
    val hasCalendarPermission: Boolean = false,
    val nextBreakFormatted: String? = null,
    val statusMessage: String? = null
)

class MainViewModel(
    private val appContext: Context,
    private val container: AppContainer
) : ViewModel() {

    private val variationSeed = MutableStateFlow(0)
    private val activeBreakState = MutableStateFlow<ActiveBreakSession?>(null)
    private val calendarsState = MutableStateFlow<List<DeviceCalendarInfo>>(emptyList())
    private val statusMessageState = MutableStateFlow<String?>(null)

    private val timeFormatter = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH)
    private val todayTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    val uiState: StateFlow<AppUiState> = combine(
        container.repository.state,
        variationSeed,
        activeBreakState,
        calendarsState,
        statusMessageState
    ) { userState, seed, activeBreak, calendars, statusMsg ->
        val today = LocalDate.now()
        val todayIso = today.toString()
        val soreRegions = if (userState.sorenessCheckIn?.dateIso == todayIso) {
            userState.sorenessCheckIn.soreRegions
        } else {
            emptySet()
        }

        val catalog = container.repository.getAllResolvedExercises(userState)
        val trainingContext = container.trainingLoadProvider.resolveContext(
            date = today,
            settings = userState.settings,
            soreRegions = soreRegions
        )

        val todayBreaks = userState.completedBreaks.filter { it.dateIso == todayIso }
        val completedTodayIds = todayBreaks.flatMap { it.exerciseIds }.toSet()

        val upcomingBreak = container.breakPlanner.generateBreakPair(
            catalog = catalog,
            context = trainingContext,
            enabledEquipment = userState.settings.enabledEquipment,
            completedTodayIds = completedTodayIds,
            variationSeed = seed
        )

        val weekly = buildWeeklyConsistency(today, userState)

        // Refresh resolved exercise references inside an active break (e.g. if user just attached a video or favorited)
        val refreshedActive = activeBreak?.let { session ->
            val updatedList = session.exercises.map { existing ->
                catalog.firstOrNull { it.exercise.id == existing.exercise.id } ?: existing
            }
            session.copy(exercises = updatedList)
        }

        val nextFormatted = userState.nextScheduledBreakEpochMillis?.let { millis ->
            val zdt = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
            if (zdt.toLocalDate() == today) {
                "Today at ${zdt.format(todayTimeFormatter)}"
            } else {
                zdt.format(timeFormatter)
            }
        }

        AppUiState(
            userState = userState,
            catalog = catalog,
            trainingContext = trainingContext,
            upcomingBreak = upcomingBreak,
            todayBreaksCompleted = todayBreaks.size,
            weeklyConsistency = weekly,
            activeBreak = refreshedActive,
            deviceCalendars = calendars,
            hasCalendarPermission = container.calendarChecker.hasCalendarPermission(),
            nextBreakFormatted = nextFormatted,
            statusMessage = statusMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppUiState()
    )

    init {
        refreshCalendars()
        ensureScheduledIfEnabled()
    }

    fun clearStatusMessage() {
        statusMessageState.value = null
    }

    fun refreshCalendars() {
        calendarsState.value = container.calendarChecker.listDeviceCalendars()
    }

    private fun ensureScheduledIfEnabled() {
        viewModelScope.launch {
            val state = container.repository.state.value
            val nextMillis = state.nextScheduledBreakEpochMillis
            val nowMillis = System.currentTimeMillis()
            if (state.settings.notificationsEnabled && (nextMillis == null || nextMillis < nowMillis)) {
                container.scheduler.scheduleNext()
            }
        }
    }

    fun toggleSoreRegion(region: BodyRegion) {
        viewModelScope.launch {
            container.repository.toggleSoreRegion(region)
        }
    }

    fun shuffleUpcomingBreak() {
        variationSeed.value += 1
    }

    fun startUpcomingBreak() {
        val currentUi = uiState.value
        val planned = currentUi.upcomingBreak ?: return
        if (planned.exercises.isEmpty()) return

        BreakNotificationHelper.dismiss(appContext)
        val first = planned.exercises.first()
        activeBreakState.value = ActiveBreakSession(
            exercises = planned.exercises,
            phase = planned.phase,
            currentIndex = 0,
            remainingSeconds = first.exercise.durationSeconds,
            isRunning = true,
            switchedSidesNotified = false,
            isCompleted = false
        )
        val settings = currentUi.userState.settings
        container.audioCues.playStart(settings.soundEnabled, settings.vibrationEnabled)
    }

    fun startSingleExerciseBreak(exerciseId: String) {
        val resolved = container.repository.getResolvedExerciseById(exerciseId) ?: return
        val phase = uiState.value.trainingContext?.phase ?: TrainingPhase.ACTIVE_BALANCE
        activeBreakState.value = ActiveBreakSession(
            exercises = listOf(resolved),
            phase = phase,
            currentIndex = 0,
            remainingSeconds = resolved.exercise.durationSeconds,
            isRunning = true,
            switchedSidesNotified = false,
            isCompleted = false
        )
        val settings = uiState.value.userState.settings
        container.audioCues.playStart(settings.soundEnabled, settings.vibrationEnabled)
    }

    fun tickBreakTimer() {
        val session = activeBreakState.value ?: return
        if (!session.isRunning || session.isCompleted) return
        val current = session.currentExercise ?: return
        val settings = uiState.value.userState.settings

        val nextRemaining = session.remainingSeconds - 1
        val halfwayPoint = current.exercise.durationSeconds / 2

        if (current.exercise.isUnilateral && !session.switchedSidesNotified && nextRemaining == halfwayPoint && nextRemaining > 0) {
            container.audioCues.playSwitchSides(settings.soundEnabled, settings.vibrationEnabled)
            activeBreakState.value = session.copy(
                remainingSeconds = nextRemaining,
                switchedSidesNotified = true
            )
            return
        }

        if (nextRemaining in 1..3) {
            container.audioCues.playCountdownTick(settings.soundEnabled, settings.vibrationEnabled)
        }

        if (nextRemaining <= 0) {
            advanceBreakExercise(playCue = true)
        } else {
            activeBreakState.value = session.copy(remainingSeconds = nextRemaining)
        }
    }

    fun toggleBreakPause() {
        val session = activeBreakState.value ?: return
        activeBreakState.value = session.copy(isRunning = !session.isRunning)
    }

    fun advanceBreakExercise(playCue: Boolean = false) {
        val session = activeBreakState.value ?: return
        val settings = uiState.value.userState.settings
        if (playCue) {
            container.audioCues.playExerciseComplete(settings.soundEnabled, settings.vibrationEnabled)
        }

        val nextIndex = session.currentIndex + 1
        if (nextIndex < session.exercises.size) {
            val nextEx = session.exercises[nextIndex]
            activeBreakState.value = session.copy(
                currentIndex = nextIndex,
                remainingSeconds = nextEx.exercise.durationSeconds,
                isRunning = true,
                switchedSidesNotified = false
            )
        } else {
            activeBreakState.value = session.copy(
                remainingSeconds = 0,
                isRunning = false,
                isCompleted = true
            )
            val totalSeconds = session.exercises.sumOf { it.exercise.durationSeconds }
            val exerciseIds = session.exercises.map { it.exercise.id }
            viewModelScope.launch {
                container.repository.recordCompletedBreak(
                    exerciseIds = exerciseIds,
                    totalSeconds = totalSeconds,
                    phase = session.phase
                )
                container.scheduler.scheduleNext()
                variationSeed.value += 1
            }
        }
    }

    fun swapCurrentExercise(standingOnly: Boolean = false) {
        val session = activeBreakState.value ?: return
        val ui = uiState.value
        val context = ui.trainingContext ?: return
        val todayIso = LocalDate.now().toString()
        val completedTodayIds = ui.userState.completedBreaks
            .filter { it.dateIso == todayIso }
            .flatMap { it.exerciseIds }
            .toSet()

        val currentEx = session.currentExercise ?: return
        val replacement = container.breakPlanner.findReplacement(
            currentExercises = session.exercises,
            slotIndex = session.currentIndex,
            catalog = ui.catalog,
            context = context,
            enabledEquipment = ui.userState.settings.enabledEquipment,
            completedTodayIds = completedTodayIds,
            standingOnly = standingOnly,
            excludedIds = session.swappedOutIds
        )

        if (replacement == null) {
            statusMessageState.value = "No other matching exercises available for this filter."
            return
        }

        val updatedList = session.exercises.toMutableList().apply {
            set(session.currentIndex, replacement)
        }
        activeBreakState.value = session.copy(
            exercises = updatedList,
            remainingSeconds = replacement.exercise.durationSeconds,
            switchedSidesNotified = false,
            swappedOutIds = session.swappedOutIds + currentEx.exercise.id
        )
    }

    fun dismissBreakPlayer() {
        activeBreakState.value = null
    }

    fun snoozeBreak(minutes: Long = 15L) {
        viewModelScope.launch {
            val decision = container.scheduler.snooze(minutes)
            statusMessageState.value = if (decision != null) {
                "Break snoozed $minutes min"
            } else {
                "Reminders are currently off"
            }
        }
    }

    fun toggleFavorite(exerciseId: String) {
        viewModelScope.launch { container.repository.toggleFavorite(exerciseId) }
    }

    fun toggleHidden(exerciseId: String) {
        viewModelScope.launch { container.repository.toggleHidden(exerciseId) }
    }

    fun saveCustomYouTubeLink(exerciseId: String, rawInput: String, manualStartSeconds: Int?) {
        viewModelScope.launch {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) {
                container.repository.setCustomYouTube(exerciseId, null, 0)
                statusMessageState.value = "Cleared YouTube link"
                return@launch
            }
            val parsed = YouTubeUrlParser.parse(trimmed)
            if (parsed == null) {
                statusMessageState.value = "Couldn't read that YouTube link — paste a full URL or 11-char ID."
                return@launch
            }
            val startSec = manualStartSeconds ?: parsed.startSeconds
            container.repository.setCustomYouTube(exerciseId, parsed.videoId, startSec.coerceAtLeast(0))
            statusMessageState.value = "Saved YouTube demo"
        }
    }

    fun importLocalClip(exerciseId: String, uri: Uri) {
        viewModelScope.launch {
            val path = container.repository.importLocalClip(exerciseId, uri)
            statusMessageState.value = if (path != null) {
                "Saved local video clip offline"
            } else {
                "Could not import video clip"
            }
        }
    }

    fun clearLocalClip(exerciseId: String) {
        viewModelScope.launch {
            container.repository.clearLocalClip(exerciseId)
            statusMessageState.value = "Removed local video clip"
        }
    }

    fun addCustomExercise(
        name: String,
        equipment: Equipment,
        category: ExerciseCategory,
        targetRegions: List<BodyRegion>,
        durationSeconds: Int,
        isUnilateral: Boolean,
        requiresFloor: Boolean,
        setupNote: String,
        cues: List<String>,
        youtubeInput: String
    ) {
        val parsedYt = YouTubeUrlParser.parse(youtubeInput)
        val newEx = Exercise(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = name.trim(),
            equipment = equipment,
            category = category,
            targetRegions = targetRegions.ifEmpty { listOf(BodyRegion.SHOULDERS_THORACIC) },
            suitablePhases = TrainingPhase.entries,
            durationSeconds = durationSeconds.coerceIn(30, 300),
            isUnilateral = isUnilateral,
            requiresFloor = requiresFloor,
            setupNote = setupNote.trim().ifBlank { "Set up comfortably near your workspace." },
            cues = cues.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty {
                listOf("Move slowly and breathe calmly throughout.")
            },
            youtubeVideoId = parsedYt?.videoId,
            youtubeStartSeconds = parsedYt?.startSeconds ?: 0,
            youtubeSearchQuery = "${name.trim()} ${equipment.shortLabel} mobility exercise",
            isCustom = true
        )
        viewModelScope.launch {
            container.repository.addCustomExercise(newEx)
            statusMessageState.value = "Added \"${newEx.name}\" to library"
        }
    }

    fun updateSettingsAndReschedule(transform: (WorkdaySettings) -> WorkdaySettings) {
        viewModelScope.launch {
            container.repository.updateSettings(transform)
            container.scheduler.scheduleNext()
        }
    }

    fun addLiftingSession(dayOfWeek: Int, startHour: Int, startMinute: Int, endHour: Int, endMinute: Int, label: String) {
        val session = LiftingSession(
            id = "oly_${UUID.randomUUID().toString().take(8)}",
            dayOfWeek = dayOfWeek,
            startHour = startHour,
            startMinute = startMinute,
            endHour = endHour,
            endMinute = endMinute,
            label = label.trim().ifBlank { "Olympic Weightlifting" }
        )
        updateSettingsAndReschedule { settings ->
            val updated = (settings.liftingSchedule.filterNot { it.dayOfWeek == dayOfWeek } + session)
                .sortedBy { it.dayOfWeek }
            settings.copy(liftingSchedule = updated)
        }
    }

    fun removeLiftingSession(sessionId: String) {
        updateSettingsAndReschedule { settings ->
            settings.copy(liftingSchedule = settings.liftingSchedule.filterNot { it.id == sessionId })
        }
    }

    fun sendTestNotification() {
        val planned = uiState.value.upcomingBreak ?: return
        val sent = BreakNotificationHelper.showBreakNotification(
            context = appContext,
            plannedBreak = planned,
            isTest = true
        )
        statusMessageState.value = if (sent) {
            "Test notification sent — check your notification shade!"
        } else {
            "Notification permission not granted yet."
        }
    }

    private fun buildWeeklyConsistency(today: LocalDate, state: UserAppState): List<DayConsistency> {
        val monday = today.with(DayOfWeek.MONDAY)
        val liftingDays = state.settings.liftingSchedule.map { it.dayOfWeek }.toSet()
        return (0..6).map { offset ->
            val date = monday.plusDays(offset.toLong())
            val iso = date.toString()
            DayConsistency(
                date = date,
                shortLabel = date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                breaksCompleted = state.completedBreaks.count { it.dateIso == iso },
                isToday = date == today,
                isLiftingDay = date.dayOfWeek.value in liftingDays
            )
        }
    }

    class Factory(
        private val appContext: Context,
        private val container: AppContainer
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(appContext, container) as T
        }
    }
}
