package com.example

import android.app.Application
import com.example.audio.SystemAudioController
import com.example.data.local.SplitSoundsDatabase
import com.example.data.local.SplitSoundsLocalRepository
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.update.GitHubUpdateRepository
import com.example.shizuku.ShizukuRoutingManager

class SplitSoundsApp : Application() {

    lateinit var audioController: SystemAudioController
        private set

    lateinit var shizukuRoutingManager: ShizukuRoutingManager
        private set

    lateinit var localRepository: SplitSoundsLocalRepository
        private set

    lateinit var preferencesRepository: UserPreferencesRepository
        private set

    lateinit var updateRepository: GitHubUpdateRepository
        private set

    override fun onCreate() {
        super.onCreate()
        audioController = SystemAudioController(this)
        shizukuRoutingManager = ShizukuRoutingManager(this)
        val db = SplitSoundsDatabase.getInstance(this)
        localRepository = SplitSoundsLocalRepository(
            ruleDao = db.appRouteRuleDao(),
            profileDao = db.soundProfileDao(),
        )
        preferencesRepository = UserPreferencesRepository(this)
        updateRepository = GitHubUpdateRepository()
    }
}
