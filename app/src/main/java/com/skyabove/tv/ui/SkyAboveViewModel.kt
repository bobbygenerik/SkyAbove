package com.skyabove.tv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.skyabove.tv.SkyAboveApplication
import com.skyabove.tv.audio.OverheadAudioNotifier
import com.skyabove.tv.data.terrain.OsmLandscapeData
import com.skyabove.tv.data.terrain.TerrainHeightmap
import com.skyabove.tv.domain.engine.AircraftMotionEngine
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.math.SolarState
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.GeocodingResult
import com.skyabove.tv.domain.model.VisualizationMode
import com.skyabove.tv.domain.model.WeatherInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class SkyAboveUiState(
    val settings: AppSettings = AppSettings(),
    val activeMode: VisualizationMode = VisualizationMode.CINEMATIC_3D,
    val aircraft: List<Aircraft> = emptyList(),
    val spotlightIcao24: String? = null,
    val weather: WeatherInfo? = null,
    val solarState: SolarState = AviationMath.computeSolarState(39.8561, -104.6737),
    val providerStatus: String = "Connecting...",
    val isSimulated: Boolean = false,
    val errorBanner: String? = null,
    val geocodingResults: List<GeocodingResult> = emptyList(),
    val geocodingLoading: Boolean = false,
    val detectingLocation: Boolean = false,
    val terrainHeightmap: TerrainHeightmap? = null,
    val osmLandscape: OsmLandscapeData? = null
) {
    val spotlightAircraft: Aircraft?
        get() = aircraft.firstOrNull { it.icao24 == spotlightIcao24 } ?: aircraft.firstOrNull()
}

class SkyAboveViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SkyAboveApplication
    private val settingsRepo = app.settingsRepository
    private val airspaceRepo = app.airspaceRepository
    private val weatherService = app.openMeteoService
    private val terrainService = app.terrainElevationService
    private val osmLandscapeService = app.osmLandscapeService
    private val motionEngine = AircraftMotionEngine()
    private val audioNotifier = OverheadAudioNotifier()

    private val _uiState = MutableStateFlow(SkyAboveUiState())
    val uiState: StateFlow<SkyAboveUiState> = _uiState.asStateFlow()

    private val enrichedCallsigns = ConcurrentHashMap.newKeySet<String>()
    private var manualSpotlightUntilMs = 0L
    private var lastAutoSpotlightSwitchMs = 0L
    private var lastModeCycleMs = System.currentTimeMillis()
    private var lastWeatherFetchMs = 0L
    private var lastWeatherLat = Double.NaN
    private var lastWeatherLon = Double.NaN
    private var lastTerrainLat = Double.NaN
    private var lastTerrainLon = Double.NaN
    private var lastTerrainRadius = -1
    private var autoDetectTriggered = false

    init {
        observeSettings()
        loadPersistedTrails()
        startPollingLoop()
        startAnimationLoop()
        startAmbientLoop()
    }

    private fun observeSettings() {
        viewModelScope.launch {
            var firstEmit = true
            settingsRepo.settingsFlow.collect { newSettings ->
                val prev = _uiState.value.settings
                val movedHome = prev.homeLocation.latitude != newSettings.homeLocation.latitude ||
                    prev.homeLocation.longitude != newSettings.homeLocation.longitude
                val changedProvider = prev.dataProvider != newSettings.dataProvider

                if (movedHome || changedProvider) {
                    motionEngine.clear()
                }
                _uiState.update { state ->
                    state.copy(
                        settings = newSettings,
                        activeMode = if (firstEmit || prev.visualizationMode != newSettings.visualizationMode) {
                            newSettings.visualizationMode
                        } else state.activeMode,
                        solarState = AviationMath.computeSolarState(
                            newSettings.homeLocation.latitude,
                            newSettings.homeLocation.longitude
                        )
                    )
                }
                firstEmit = false
                if (!newSettings.homeLocation.isConfigured && !autoDetectTriggered) {
                    autoDetectTriggered = true
                    autoDetectHomeLocation()
                }
                refreshWeatherIfNeeded(newSettings, force = movedHome)
                refreshTerrainIfNeeded(newSettings)
            }
        }
    }

    private fun refreshTerrainIfNeeded(settings: AppSettings) {
        val lat = settings.homeLocation.latitude
        val lon = settings.homeLocation.longitude
        val rad = settings.trackingRadiusMiles
        if (lat == lastTerrainLat && lon == lastTerrainLon && rad == lastTerrainRadius) return
        lastTerrainLat = lat
        lastTerrainLon = lon
        lastTerrainRadius = rad
        viewModelScope.launch {
            terrainService.fetchTerrainHeightmap(
                homeLat = lat,
                homeLon = lon,
                radiusNm = settings.trackingRadiusNm,
                gridSize = 64
            ).onSuccess { heightmap ->
                _uiState.update { it.copy(terrainHeightmap = heightmap) }
            }
        }
        viewModelScope.launch {
            osmLandscapeService.fetchLandscape(lat, lon).onSuccess { osm ->
                _uiState.update { it.copy(osmLandscape = osm) }
            }
        }
    }

    fun autoDetectHomeLocation() {
        viewModelScope.launch {
            _uiState.update { it.copy(detectingLocation = true) }
            weatherService.detectApproximateLocation()
                .onSuccess { detected ->
                    settingsRepo.update { it.copy(homeLocation = detected) }
                }
            _uiState.update { it.copy(detectingLocation = false) }
        }
    }

    private fun loadPersistedTrails() {
        viewModelScope.launch {
            val trails = airspaceRepo.loadRecentTrails(_uiState.value.settings.trailLengthMinutes)
            motionEngine.seedTrails(trails)
        }
    }

    private fun startPollingLoop() {
        viewModelScope.launch {
            while (isActive) {
                val settings = _uiState.value.settings
                val result = airspaceRepo.fetchLiveOrFallback(settings)
                if (result.isSuccess) {
                    val fetched = result.getOrThrow()
                    motionEngine.ingestObservations(fetched.observations)
                    _uiState.update {
                        it.copy(
                            providerStatus = fetched.providerName,
                            isSimulated = fetched.isSimulated,
                            errorBanner = null
                        )
                    }
                    if (!fetched.isSimulated) {
                        scheduleRouteEnrichment(fetched.observations.mapNotNull { obs ->
                            obs.callsign?.let { obs.icao24 to it }
                        })
                    }
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "Network unavailable"
                    _uiState.update {
                        it.copy(
                            providerStatus = "Reconnecting",
                            errorBanner = "Feed interrupted ($msg) — displaying cached/predicted tracks"
                        )
                    }
                }

                val intervalMs = settings.refreshIntervalSeconds.coerceIn(5, 60) * 1000L
                delay(intervalMs)
            }
        }
    }

    private fun startAnimationLoop() {
        viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val settings = state.settings
                val stepped = motionEngine.step(settings)

                // Overhead audio notification for very close overhead aircraft (< 4 NM)
                if (settings.ambientAudioAlert) {
                    val overhead = stepped.firstOrNull { it.distanceNm < 4.0 && !it.onGround }
                    if (overhead != null) {
                        launch { audioNotifier.notifyIfEligible(overhead.icao24) }
                    }
                }

                // Automatic spotlighting of interesting / closest aircraft
                val now = System.currentTimeMillis()
                var nextSpotlight = state.spotlightIcao24
                val currentStillExists = stepped.any { it.icao24 == nextSpotlight }
                if (!currentStillExists || (settings.ambientSpotlight && now > manualSpotlightUntilMs && now - lastAutoSpotlightSwitchMs > 28_000L)) {
                    nextSpotlight = selectInterestingAircraft(stepped, nextSpotlight)
                    lastAutoSpotlightSwitchMs = now
                }

                _uiState.update {
                    it.copy(
                        aircraft = stepped,
                        spotlightIcao24 = nextSpotlight
                    )
                }

                val frameDelayMs = if (settings.targetFps <= 30) 66L else 33L
                delay(frameDelayMs)
            }
        }
    }

    private fun startAmbientLoop() {
        viewModelScope.launch {
            while (isActive) {
                delay(5_000L)
                val state = _uiState.value
                val settings = state.settings
                val now = System.currentTimeMillis()

                // Refresh solar lighting state every tick
                val solar = AviationMath.computeSolarState(
                    settings.homeLocation.latitude,
                    settings.homeLocation.longitude
                )

                var nextMode = state.activeMode
                if (settings.ambientAutoCycle &&
                    now - lastModeCycleMs >= settings.ambientCycleIntervalSec * 1000L
                ) {
                    val modes = VisualizationMode.entries
                    nextMode = modes[(state.activeMode.ordinal + 1) % modes.size]
                    lastModeCycleMs = now
                }

                _uiState.update { it.copy(solarState = solar, activeMode = nextMode) }
                refreshWeatherIfNeeded(settings, force = false)
            }
        }
    }

    private fun scheduleRouteEnrichment(pairs: List<Pair<String, String>>) {
        val toFetch = pairs.filter { (_, cs) ->
            cs.length >= 4 && enrichedCallsigns.add(cs.uppercase())
        }.take(6)

        if (toFetch.isEmpty()) return
        viewModelScope.launch {
            for ((icao, callsign) in toFetch) {
                val enriched = airspaceRepo.enrichCallsign(callsign)
                if (enriched != null) {
                    motionEngine.applyRouteEnrichment(
                        icao24 = icao,
                        airlineName = enriched.airlineName,
                        origin = enriched.origin,
                        destination = enriched.destination
                    )
                }
            }
        }
    }

    private fun refreshWeatherIfNeeded(settings: AppSettings, force: Boolean) {
        if (!settings.ambientWeatherEnabled) return
        val now = System.currentTimeMillis()
        val lat = settings.homeLocation.latitude
        val lon = settings.homeLocation.longitude
        if (!force && now - lastWeatherFetchMs < 15 * 60_000L && lat == lastWeatherLat && lon == lastWeatherLon) {
            return
        }
        lastWeatherFetchMs = now
        lastWeatherLat = lat
        lastWeatherLon = lon
        viewModelScope.launch {
            weatherService.fetchCurrentWeather(lat, lon).onSuccess { info ->
                _uiState.update { it.copy(weather = info) }
            }
        }
    }

    private fun selectInterestingAircraft(aircraft: List<Aircraft>, currentIcao: String?): String? {
        if (aircraft.isEmpty()) return null
        // Prioritize closest airborne aircraft or military/interesting approaches, rotating smoothly
        val airborne = aircraft.filter { !it.onGround }.ifEmpty { aircraft }
        val pool = airborne.take(5)
        val idx = pool.indexOfFirst { it.icao24 == currentIcao }
        return pool[(idx + 1) % pool.size].icao24
    }

    fun selectVisualizationMode(mode: VisualizationMode) {
        lastModeCycleMs = System.currentTimeMillis()
        _uiState.update { it.copy(activeMode = mode) }
    }

    fun selectSpotlightAircraft(icao24: String) {
        manualSpotlightUntilMs = System.currentTimeMillis() + 90_000L
        _uiState.update { it.copy(spotlightIcao24 = icao24) }
    }

    fun cycleSpotlightAircraft(step: Int) {
        val list = _uiState.value.aircraft
        if (list.isEmpty()) return
        val curIdx = list.indexOfFirst { it.icao24 == _uiState.value.spotlightIcao24 }.coerceAtLeast(0)
        val nextIdx = (curIdx + step + list.size) % list.size
        selectSpotlightAircraft(list[nextIdx].icao24)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepo.update(transform)
        }
    }

    fun searchLocation(query: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(geocodingLoading = true) }
            val results = weatherService.geocodeLocation(query).getOrDefault(emptyList())
            _uiState.update { it.copy(geocodingResults = results, geocodingLoading = false) }
        }
    }
}
