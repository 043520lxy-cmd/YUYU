package com.fengkao.timetable.data.local

/** Existing users bypass welcome; a new user's unfinished showcase resumes where left off. */
data class WelcomeProgress(val completed: Boolean, val step: Int) {
    companion object {
        const val PAGE_COUNT = 6
        const val LAST_STEP = PAGE_COUNT - 1

        fun resolve(initialized: Boolean, completed: Boolean, step: Int, hasExistingProfile: Boolean): WelcomeProgress =
            if (initialized) WelcomeProgress(completed, step.coerceIn(0, LAST_STEP))
            else WelcomeProgress(hasExistingProfile, if (hasExistingProfile) LAST_STEP else 0)
    }
}
