package com.exerciseinstructor

import android.app.Application
import com.exerciseinstructor.notification.BreakNotificationHelper

class ExerciseInstructorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        BreakNotificationHelper.ensureChannel(this)
    }
}
