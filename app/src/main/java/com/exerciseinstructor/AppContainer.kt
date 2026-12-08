package com.exerciseinstructor

import android.content.Context
import com.exerciseinstructor.calendar.CalendarMeetingChecker
import com.exerciseinstructor.data.ExerciseRepository
import com.exerciseinstructor.domain.BreakPlanner
import com.exerciseinstructor.domain.ScheduleCalculator
import com.exerciseinstructor.domain.ScheduleTrainingLoadProvider
import com.exerciseinstructor.domain.TrainingLoadProvider
import com.exerciseinstructor.media.BreakAudioCues
import com.exerciseinstructor.notification.BreakScheduler

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val repository = ExerciseRepository(appContext)
    val calendarChecker = CalendarMeetingChecker(appContext)
    val scheduleCalculator = ScheduleCalculator()
    val trainingLoadProvider: TrainingLoadProvider = ScheduleTrainingLoadProvider()
    val breakPlanner = BreakPlanner()
    val audioCues = BreakAudioCues(appContext)
    val scheduler = BreakScheduler(
        context = appContext,
        repository = repository,
        calendarChecker = calendarChecker,
        calculator = scheduleCalculator
    )
}
