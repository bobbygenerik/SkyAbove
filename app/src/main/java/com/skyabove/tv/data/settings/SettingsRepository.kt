package com.skyabove.tv.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.AltitudeUnit
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.DataProviderMode
import com.skyabove.tv.domain.model.DistanceUnit
import com.skyabove.tv.domain.model.GraphicsQuality
import com.skyabove.tv.domain.model.HomeLocation
import com.skyabove.tv.domain.model.LabelDensity
import com.skyabove.tv.domain.model.MapStyleOption
import com.skyabove.tv.domain.model.RadarColorScheme
import com.skyabove.tv.domain.model.SpeedUnit
import com.skyabove.tv.domain.model.ThemeMode
import com.skyabove.tv.domain.model.VisualizationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.skyAboveDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "skyabove_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val HOME_LAT = doublePreferencesKey("home_lat")
        val HOME_LON = doublePreferencesKey("home_lon")
        val HOME_LABEL = stringPreferencesKey("home_label")
        val HOME_CONFIGURED = booleanPreferencesKey("home_configured")
        val RADIUS_MILES = intPreferencesKey("radius_miles")
        val DISTANCE_UNIT = stringPreferencesKey("distance_unit")
        val ALTITUDE_UNIT = stringPreferencesKey("altitude_unit")
        val SPEED_UNIT = stringPreferencesKey("speed_unit")
        val VIS_MODE = stringPreferencesKey("vis_mode")
        val RADAR_SCHEME = stringPreferencesKey("radar_scheme")
        val MAP_STYLE = stringPreferencesKey("map_style")
        val CAMERA_SPEED = floatPreferencesKey("camera_speed")
        val ALT_EXAGGERATION = floatPreferencesKey("alt_exaggeration")
        val DROP_LINES = booleanPreferencesKey("drop_lines")
        val TRAIL_MINUTES = intPreferencesKey("trail_minutes")
        val LABEL_DENSITY = stringPreferencesKey("label_density")
        val MIN_ALT_FT = intPreferencesKey("min_alt_ft")
        val MAX_ALT_FT = intPreferencesKey("max_alt_ft")
        val ENABLED_CATS = stringSetPreferencesKey("enabled_cats")
        val REFRESH_SEC = intPreferencesKey("refresh_sec")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GRAPHICS_QUALITY = stringPreferencesKey("graphics_quality")
        val TARGET_FPS = intPreferencesKey("target_fps")
        val AMBIENT_CYCLE = booleanPreferencesKey("ambient_cycle")
        val AMBIENT_CYCLE_SEC = intPreferencesKey("ambient_cycle_sec")
        val AMBIENT_SPOTLIGHT = booleanPreferencesKey("ambient_spotlight")
        val AMBIENT_MINIMALIST = booleanPreferencesKey("ambient_minimalist")
        val AMBIENT_OLED_SHIFT = booleanPreferencesKey("ambient_oled_shift")
        val AMBIENT_WEATHER = booleanPreferencesKey("ambient_weather")
        val AMBIENT_AUDIO = booleanPreferencesKey("ambient_audio")
        val BRIGHTNESS = floatPreferencesKey("brightness")
        val ANIM_INTENSITY = floatPreferencesKey("anim_intensity")
        val DATA_PROVIDER = stringPreferencesKey("data_provider")
        val LOCAL_RECEIVER_URL = stringPreferencesKey("local_receiver_url")
        val AIRPLANES_LIVE_KEY = stringPreferencesKey("airplanes_live_key")
        val VSKY_PANORAMIC = booleanPreferencesKey("vsky_panoramic")
    }

    val settingsFlow: Flow<AppSettings> = context.skyAboveDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { p ->
            val defaults = AppSettings()
            val cats = p[Keys.ENABLED_CATS]?.mapNotNull { name ->
                runCatching { AircraftCategory.valueOf(name) }.getOrNull()
            }?.toSet()?.takeIf { it.isNotEmpty() } ?: defaults.enabledCategories

            AppSettings(
                homeLocation = HomeLocation(
                    latitude = p[Keys.HOME_LAT] ?: defaults.homeLocation.latitude,
                    longitude = p[Keys.HOME_LON] ?: defaults.homeLocation.longitude,
                    label = p[Keys.HOME_LABEL] ?: defaults.homeLocation.label,
                    isConfigured = p[Keys.HOME_CONFIGURED] ?: false
                ),
                trackingRadiusMiles = (p[Keys.RADIUS_MILES] ?: defaults.trackingRadiusMiles).coerceIn(5, 200),
                distanceUnit = p[Keys.DISTANCE_UNIT].enumOrDefault(defaults.distanceUnit),
                altitudeUnit = p[Keys.ALTITUDE_UNIT].enumOrDefault(defaults.altitudeUnit),
                speedUnit = p[Keys.SPEED_UNIT].enumOrDefault(defaults.speedUnit),
                visualizationMode = p[Keys.VIS_MODE].enumOrDefault(defaults.visualizationMode),
                radarColorScheme = p[Keys.RADAR_SCHEME].enumOrDefault(defaults.radarColorScheme),
                mapStyle = p[Keys.MAP_STYLE].enumOrDefault(defaults.mapStyle),
                cameraSpeed = (p[Keys.CAMERA_SPEED] ?: defaults.cameraSpeed).coerceIn(0.25f, 2.5f),
                altitudeExaggeration = (p[Keys.ALT_EXAGGERATION] ?: defaults.altitudeExaggeration).coerceIn(1.0f, 6.0f),
                showGroundDropLines = p[Keys.DROP_LINES] ?: defaults.showGroundDropLines,
                trailLengthMinutes = (p[Keys.TRAIL_MINUTES] ?: defaults.trailLengthMinutes).coerceIn(1, 15),
                labelDensity = p[Keys.LABEL_DENSITY].enumOrDefault(defaults.labelDensity),
                minAltitudeFt = (p[Keys.MIN_ALT_FT] ?: defaults.minAltitudeFt).coerceIn(0, 50000),
                maxAltitudeFt = (p[Keys.MAX_ALT_FT] ?: defaults.maxAltitudeFt).coerceIn(1000, 60000),
                enabledCategories = cats,
                refreshIntervalSeconds = (p[Keys.REFRESH_SEC] ?: defaults.refreshIntervalSeconds).coerceIn(5, 60),
                themeMode = p[Keys.THEME_MODE].enumOrDefault(defaults.themeMode),
                graphicsQuality = p[Keys.GRAPHICS_QUALITY].enumOrDefault(defaults.graphicsQuality),
                targetFps = if ((p[Keys.TARGET_FPS] ?: defaults.targetFps) <= 30) 30 else 60,
                ambientAutoCycle = p[Keys.AMBIENT_CYCLE] ?: defaults.ambientAutoCycle,
                ambientCycleIntervalSec = (p[Keys.AMBIENT_CYCLE_SEC] ?: defaults.ambientCycleIntervalSec).coerceIn(30, 300),
                ambientSpotlight = p[Keys.AMBIENT_SPOTLIGHT] ?: defaults.ambientSpotlight,
                ambientMinimalist = p[Keys.AMBIENT_MINIMALIST] ?: defaults.ambientMinimalist,
                ambientOledShift = p[Keys.AMBIENT_OLED_SHIFT] ?: defaults.ambientOledShift,
                ambientWeatherEnabled = p[Keys.AMBIENT_WEATHER] ?: defaults.ambientWeatherEnabled,
                ambientAudioAlert = p[Keys.AMBIENT_AUDIO] ?: defaults.ambientAudioAlert,
                screenBrightness = (p[Keys.BRIGHTNESS] ?: defaults.screenBrightness).coerceIn(0.35f, 1.0f),
                animationIntensity = (p[Keys.ANIM_INTENSITY] ?: defaults.animationIntensity).coerceIn(0.25f, 1.5f),
                dataProvider = p[Keys.DATA_PROVIDER].enumOrDefault(defaults.dataProvider),
                localReceiverUrl = p[Keys.LOCAL_RECEIVER_URL] ?: defaults.localReceiverUrl,
                airplanesLiveApiKey = p[Keys.AIRPLANES_LIVE_KEY] ?: defaults.airplanesLiveApiKey,
                virtualSkyPanoramic = p[Keys.VSKY_PANORAMIC] ?: defaults.virtualSkyPanoramic
            )
        }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.skyAboveDataStore.edit { p ->
            val current = AppSettings(
                homeLocation = HomeLocation(
                    latitude = p[Keys.HOME_LAT] ?: 39.8561,
                    longitude = p[Keys.HOME_LON] ?: -104.6737,
                    label = p[Keys.HOME_LABEL] ?: "Detecting location...",
                    isConfigured = p[Keys.HOME_CONFIGURED] ?: false
                ),
                trackingRadiusMiles = p[Keys.RADIUS_MILES] ?: 50,
                distanceUnit = p[Keys.DISTANCE_UNIT].enumOrDefault(DistanceUnit.MILES),
                altitudeUnit = p[Keys.ALTITUDE_UNIT].enumOrDefault(AltitudeUnit.FEET),
                speedUnit = p[Keys.SPEED_UNIT].enumOrDefault(SpeedUnit.KNOTS),
                visualizationMode = p[Keys.VIS_MODE].enumOrDefault(VisualizationMode.CINEMATIC_3D),
                radarColorScheme = p[Keys.RADAR_SCHEME].enumOrDefault(RadarColorScheme.GREEN),
                mapStyle = p[Keys.MAP_STYLE].enumOrDefault(MapStyleOption.DARK),
                cameraSpeed = p[Keys.CAMERA_SPEED] ?: 1.0f,
                altitudeExaggeration = p[Keys.ALT_EXAGGERATION] ?: 2.5f,
                showGroundDropLines = p[Keys.DROP_LINES] ?: true,
                trailLengthMinutes = p[Keys.TRAIL_MINUTES] ?: 6,
                labelDensity = p[Keys.LABEL_DENSITY].enumOrDefault(LabelDensity.BALANCED),
                minAltitudeFt = p[Keys.MIN_ALT_FT] ?: 0,
                maxAltitudeFt = p[Keys.MAX_ALT_FT] ?: 55000,
                enabledCategories = p[Keys.ENABLED_CATS]?.mapNotNull {
                    runCatching { AircraftCategory.valueOf(it) }.getOrNull()
                }?.toSet() ?: AircraftCategory.entries.toSet(),
                refreshIntervalSeconds = p[Keys.REFRESH_SEC] ?: 8,
                themeMode = p[Keys.THEME_MODE].enumOrDefault(ThemeMode.AUTO),
                graphicsQuality = p[Keys.GRAPHICS_QUALITY].enumOrDefault(GraphicsQuality.MEDIUM),
                targetFps = p[Keys.TARGET_FPS] ?: 60,
                ambientAutoCycle = p[Keys.AMBIENT_CYCLE] ?: false,
                ambientCycleIntervalSec = p[Keys.AMBIENT_CYCLE_SEC] ?: 90,
                ambientSpotlight = p[Keys.AMBIENT_SPOTLIGHT] ?: true,
                ambientMinimalist = p[Keys.AMBIENT_MINIMALIST] ?: false,
                ambientOledShift = p[Keys.AMBIENT_OLED_SHIFT] ?: true,
                ambientWeatherEnabled = p[Keys.AMBIENT_WEATHER] ?: true,
                ambientAudioAlert = p[Keys.AMBIENT_AUDIO] ?: false,
                screenBrightness = p[Keys.BRIGHTNESS] ?: 1.0f,
                animationIntensity = p[Keys.ANIM_INTENSITY] ?: 1.0f,
                dataProvider = p[Keys.DATA_PROVIDER].enumOrDefault(DataProviderMode.AUTO),
                localReceiverUrl = p[Keys.LOCAL_RECEIVER_URL] ?: "http://192.168.1.100:8080/data/aircraft.json",
                airplanesLiveApiKey = p[Keys.AIRPLANES_LIVE_KEY] ?: "",
                virtualSkyPanoramic = p[Keys.VSKY_PANORAMIC] ?: true
            )
            val next = transform(current)
            p[Keys.HOME_LAT] = next.homeLocation.latitude
            p[Keys.HOME_LON] = next.homeLocation.longitude
            p[Keys.HOME_LABEL] = next.homeLocation.label
            p[Keys.HOME_CONFIGURED] = next.homeLocation.isConfigured
            p[Keys.RADIUS_MILES] = next.trackingRadiusMiles
            p[Keys.DISTANCE_UNIT] = next.distanceUnit.name
            p[Keys.ALTITUDE_UNIT] = next.altitudeUnit.name
            p[Keys.SPEED_UNIT] = next.speedUnit.name
            p[Keys.VIS_MODE] = next.visualizationMode.name
            p[Keys.RADAR_SCHEME] = next.radarColorScheme.name
            p[Keys.MAP_STYLE] = next.mapStyle.name
            p[Keys.CAMERA_SPEED] = next.cameraSpeed
            p[Keys.ALT_EXAGGERATION] = next.altitudeExaggeration
            p[Keys.DROP_LINES] = next.showGroundDropLines
            p[Keys.TRAIL_MINUTES] = next.trailLengthMinutes
            p[Keys.LABEL_DENSITY] = next.labelDensity.name
            p[Keys.MIN_ALT_FT] = next.minAltitudeFt
            p[Keys.MAX_ALT_FT] = next.maxAltitudeFt
            p[Keys.ENABLED_CATS] = next.enabledCategories.map { it.name }.toSet()
            p[Keys.REFRESH_SEC] = next.refreshIntervalSeconds
            p[Keys.THEME_MODE] = next.themeMode.name
            p[Keys.GRAPHICS_QUALITY] = next.graphicsQuality.name
            p[Keys.TARGET_FPS] = next.targetFps
            p[Keys.AMBIENT_CYCLE] = next.ambientAutoCycle
            p[Keys.AMBIENT_CYCLE_SEC] = next.ambientCycleIntervalSec
            p[Keys.AMBIENT_SPOTLIGHT] = next.ambientSpotlight
            p[Keys.AMBIENT_MINIMALIST] = next.ambientMinimalist
            p[Keys.AMBIENT_OLED_SHIFT] = next.ambientOledShift
            p[Keys.AMBIENT_WEATHER] = next.ambientWeatherEnabled
            p[Keys.AMBIENT_AUDIO] = next.ambientAudioAlert
            p[Keys.BRIGHTNESS] = next.screenBrightness
            p[Keys.ANIM_INTENSITY] = next.animationIntensity
            p[Keys.DATA_PROVIDER] = next.dataProvider.name
            p[Keys.LOCAL_RECEIVER_URL] = next.localReceiverUrl
            p[Keys.AIRPLANES_LIVE_KEY] = next.airplanesLiveApiKey
            p[Keys.VSKY_PANORAMIC] = next.virtualSkyPanoramic
        }
    }

    private inline fun <reified T : Enum<T>> String?.enumOrDefault(default: T): T {
        if (this == null) return default
        return runCatching { enumValueOf<T>(this) }.getOrDefault(default)
    }
}
