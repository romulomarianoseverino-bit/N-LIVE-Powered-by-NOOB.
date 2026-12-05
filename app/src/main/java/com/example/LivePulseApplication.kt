package com.example

import android.app.Application
import com.example.diagnostics.StartupFailureRecorder
import com.example.data.local.PreferencesRepository
import com.example.data.local.SecureTokenStore
import com.example.data.local.StudioDatabase
import com.example.data.auth.FirebaseGoogleAuthManager
import com.example.data.repository.StudioRepository
import com.example.engine.AudioStudioEngine
import com.example.engine.HardwareTelemetryMonitor
import com.example.engine.LocalAiAnalyzer
import com.example.engine.LocalSafetyFilter
import com.example.engine.SmartTtsManager
import com.example.media.LiveStreamEngine
import com.example.media.Media3ClipProcessor
import com.example.network.YouTubeApiService
import com.example.network.YouTubeOAuthManager
import com.example.service.LiveStreamForegroundService

class LivePulseApplication : Application() {

    lateinit var database: StudioDatabase
        private set
    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var secureTokenStore: SecureTokenStore
        private set
    lateinit var youtubeApiService: YouTubeApiService
        private set
    lateinit var oauthManager: YouTubeOAuthManager
        private set
    lateinit var firebaseGoogleAuthManager: FirebaseGoogleAuthManager
        private set
    lateinit var ttsManager: SmartTtsManager
        private set
    lateinit var audioEngine: AudioStudioEngine
        private set
    lateinit var liveStreamEngine: LiveStreamEngine
        private set
    lateinit var media3ClipProcessor: Media3ClipProcessor
        private set
    lateinit var telemetryMonitor: HardwareTelemetryMonitor
        private set
    lateinit var repository: StudioRepository
        private set

    override fun onCreate() {
        super.onCreate()
        StartupFailureRecorder.initialize(this)
        LiveStreamForegroundService.ensureChannels(this)

        database = StudioDatabase.getInstance(this)
        preferencesRepository = PreferencesRepository(this)
        secureTokenStore = SecureTokenStore(this)
        youtubeApiService = YouTubeApiService.create()
        oauthManager = YouTubeOAuthManager(this, secureTokenStore, youtubeApiService)
        firebaseGoogleAuthManager = FirebaseGoogleAuthManager(this)

        ttsManager = SmartTtsManager(this)
        audioEngine = AudioStudioEngine(this)
        liveStreamEngine = LiveStreamEngine(this)
        media3ClipProcessor = Media3ClipProcessor(this)
        telemetryMonitor = HardwareTelemetryMonitor(this)

        val safetyFilter = LocalSafetyFilter()
        val aiAnalyzer = LocalAiAnalyzer(safetyFilter)

        repository = StudioRepository(
            context = this,
            dao = database.studioDao(),
            prefsRepo = preferencesRepository,
            tokenStore = secureTokenStore,
            apiService = youtubeApiService,
            oauthManager = oauthManager,
            aiAnalyzer = aiAnalyzer,
            ttsManager = ttsManager
        )
    }
}
