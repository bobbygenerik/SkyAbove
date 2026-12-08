package com.skyabove.tv

import android.app.Application
import com.skyabove.tv.data.enrichment.AdsbDbEnrichmentService
import com.skyabove.tv.data.local.SkyAboveDatabase
import com.skyabove.tv.data.repository.AirspaceRepository
import com.skyabove.tv.data.settings.SettingsRepository
import com.skyabove.tv.data.terrain.OsmLandscapeService
import com.skyabove.tv.data.terrain.TerrainElevationService
import com.skyabove.tv.data.weather.OpenMeteoService
import com.skyabove.tv.domain.model.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class SkyAboveApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var latestSettings = AppSettings()

    lateinit var httpClient: OkHttpClient
        private set
    lateinit var database: SkyAboveDatabase
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var openMeteoService: OpenMeteoService
        private set
    lateinit var terrainElevationService: TerrainElevationService
        private set
    lateinit var osmLandscapeService: OsmLandscapeService
        private set
    lateinit var airspaceRepository: AirspaceRepository
        private set

    override fun onCreate() {
        super.onCreate()
        httpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        database = SkyAboveDatabase.build(this)
        settingsRepository = SettingsRepository(this)
        openMeteoService = OpenMeteoService(httpClient)
        terrainElevationService = TerrainElevationService(this, httpClient)
        osmLandscapeService = OsmLandscapeService(this, httpClient)

        appScope.launch {
            settingsRepository.settingsFlow.collect { latestSettings = it }
        }

        val enrichmentService = AdsbDbEnrichmentService(httpClient, database.routeCacheDao())
        airspaceRepository = AirspaceRepository(
            client = httpClient,
            trailDao = database.trailDao(),
            enrichmentService = enrichmentService,
            settingsSnapshot = { latestSettings }
        )
    }
}
