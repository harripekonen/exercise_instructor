package com.exerciseinstructor.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate
import java.util.UUID

class ExerciseRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val writeMutex = Mutex()
    private val stateFile: File get() = File(context.filesDir, "user_app_state.json")
    private val clipsDir: File get() = File(context.filesDir, "clips").apply { mkdirs() }

    private val defaultExercises: List<Exercise> by lazy {
        loadDefaultExercisesFromAssets()
    }

    private val _state = MutableStateFlow(loadStateFromDisk())
    val state: StateFlow<UserAppState> = _state.asStateFlow()

    private fun loadDefaultExercisesFromAssets(): List<Exercise> {
        return runCatching {
            context.assets.open("default_exercises.json").bufferedReader().use { reader ->
                json.decodeFromString<List<Exercise>>(reader.readText())
            }
        }.getOrDefault(emptyList())
    }

    private fun loadStateFromDisk(): UserAppState {
        if (!stateFile.exists()) return UserAppState()
        return runCatching {
            json.decodeFromString<UserAppState>(stateFile.readText())
        }.getOrDefault(UserAppState())
    }

    fun getAllResolvedExercises(currentState: UserAppState = _state.value): List<ResolvedExercise> {
        val allRaw = defaultExercises + currentState.customExercises
        return allRaw.map { exercise ->
            val pref = currentState.preferences[exercise.id]
            val localPath = pref?.localVideoPath ?: exercise.localVideoPath
            val validLocalPath = localPath?.takeIf { File(it).exists() }
            ResolvedExercise(
                exercise = exercise,
                isFavorite = pref?.isFavorite ?: false,
                isHidden = pref?.isHidden ?: false,
                effectiveYoutubeId = pref?.customYoutubeVideoId ?: exercise.youtubeVideoId,
                effectiveYoutubeStartSeconds = pref?.customYoutubeStartSeconds ?: exercise.youtubeStartSeconds,
                effectiveLocalVideoPath = validLocalPath
            )
        }
    }

    fun getResolvedExerciseById(id: String): ResolvedExercise? {
        return getAllResolvedExercises().firstOrNull { it.exercise.id == id }
    }

    suspend fun updateState(transform: (UserAppState) -> UserAppState) {
        writeMutex.withLock {
            val updated = transform(_state.value)
            _state.value = updated
            withContext(Dispatchers.IO) {
                val tmp = File(context.filesDir, "user_app_state.json.tmp")
                tmp.writeText(json.encodeToString(updated))
                tmp.renameTo(stateFile)
            }
        }
    }

    suspend fun updateSettings(transform: (WorkdaySettings) -> WorkdaySettings) {
        updateState { it.copy(settings = transform(it.settings)) }
    }

    suspend fun toggleSoreRegion(region: BodyRegion, today: LocalDate = LocalDate.now()) {
        val todayIso = today.toString()
        updateState { current ->
            val existingRegions = if (current.sorenessCheckIn?.dateIso == todayIso) {
                current.sorenessCheckIn.soreRegions
            } else {
                emptySet()
            }
            val nextRegions = if (region in existingRegions) {
                existingRegions - region
            } else {
                existingRegions + region
            }
            current.copy(
                sorenessCheckIn = DailySorenessCheckIn(
                    dateIso = todayIso,
                    soreRegions = nextRegions
                )
            )
        }
    }

    suspend fun toggleFavorite(exerciseId: String) {
        updateState { current ->
            val pref = current.preferences[exerciseId] ?: ExercisePreference()
            val updatedPref = pref.copy(
                isFavorite = !pref.isFavorite,
                isHidden = if (!pref.isFavorite) false else pref.isHidden
            )
            current.copy(preferences = current.preferences + (exerciseId to updatedPref))
        }
    }

    suspend fun toggleHidden(exerciseId: String) {
        updateState { current ->
            val pref = current.preferences[exerciseId] ?: ExercisePreference()
            val updatedPref = pref.copy(
                isHidden = !pref.isHidden,
                isFavorite = if (!pref.isHidden) false else pref.isFavorite
            )
            current.copy(preferences = current.preferences + (exerciseId to updatedPref))
        }
    }

    suspend fun setCustomYouTube(exerciseId: String, videoId: String?, startSeconds: Int) {
        updateState { current ->
            val pref = current.preferences[exerciseId] ?: ExercisePreference()
            val updatedPref = pref.copy(
                customYoutubeVideoId = videoId,
                customYoutubeStartSeconds = startSeconds
            )
            current.copy(preferences = current.preferences + (exerciseId to updatedPref))
        }
    }

    suspend fun importLocalClip(exerciseId: String, sourceUri: Uri): String? = withContext(Dispatchers.IO) {
        val destFile = File(clipsDir, "${exerciseId}_${System.currentTimeMillis()}.mp4")
        val copied = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            destFile.exists() && destFile.length() > 0L
        }.getOrDefault(false)

        if (!copied) {
            destFile.delete()
            return@withContext null
        }

        // Clean up any previous clip for this exercise
        val oldPath = _state.value.preferences[exerciseId]?.localVideoPath
        if (oldPath != null && oldPath != destFile.absolutePath) {
            runCatching { File(oldPath).delete() }
        }

        updateState { current ->
            val pref = current.preferences[exerciseId] ?: ExercisePreference()
            current.copy(
                preferences = current.preferences + (exerciseId to pref.copy(localVideoPath = destFile.absolutePath))
            )
        }
        destFile.absolutePath
    }

    suspend fun clearLocalClip(exerciseId: String) {
        val oldPath = _state.value.preferences[exerciseId]?.localVideoPath
        if (oldPath != null) {
            withContext(Dispatchers.IO) { runCatching { File(oldPath).delete() } }
        }
        updateState { current ->
            val pref = current.preferences[exerciseId] ?: ExercisePreference()
            current.copy(
                preferences = current.preferences + (exerciseId to pref.copy(localVideoPath = null))
            )
        }
    }

    suspend fun addCustomExercise(exercise: Exercise) {
        updateState { current ->
            current.copy(customExercises = current.customExercises + exercise)
        }
    }

    suspend fun recordCompletedBreak(
        exerciseIds: List<String>,
        totalSeconds: Int,
        phase: TrainingPhase,
        today: LocalDate = LocalDate.now()
    ) {
        val entry = CompletedBreak(
            id = UUID.randomUUID().toString(),
            dateIso = today.toString(),
            completedAtEpochMillis = System.currentTimeMillis(),
            exerciseIds = exerciseIds,
            totalSeconds = totalSeconds,
            phase = phase
        )
        updateState { current ->
            // Retain up to 180 days of history
            val trimmed = (current.completedBreaks + entry).takeLast(500)
            current.copy(
                completedBreaks = trimmed,
                deferredReason = null
            )
        }
    }

    suspend fun updateNextScheduledBreak(epochMillis: Long?, deferredReason: String? = null) {
        updateState { current ->
            current.copy(
                nextScheduledBreakEpochMillis = epochMillis,
                deferredReason = deferredReason
            )
        }
    }
}
