package com.skyabove.tv.domain.model

enum class VisualizationMode(val title: String, val shortLabel: String) {
    CINEMATIC_3D("Cinematic 3D Airspace", "3D Airspace"),
    OVERHEAD_3D("Overhead 3D Airspace", "Overhead 3D"),
    VIRTUAL_SKY("Virtual Sky Window", "Virtual Sky"),
    RADAR("Aviation Radar", "Radar"),
    LIVE_MAP("Live Geographic Map", "Live Map")
}

enum class DistanceUnit(val suffix: String, val label: String) {
    MILES("mi", "Miles"),
    KILOMETERS("km", "Kilometers")
}

enum class AltitudeUnit(val suffix: String, val label: String) {
    FEET("ft", "Feet"),
    METERS("m", "Meters")
}

enum class SpeedUnit(val suffix: String, val label: String) {
    KNOTS("kt", "Knots"),
    MPH("mph", "MPH"),
    KMH("km/h", "km/h")
}

enum class RadarColorScheme(val label: String) {
    GREEN("ATC Green"),
    AMBER("Tactical Amber"),
    BLUE("Glass Cyan"),
    MONOCHROME("Monochrome")
}

enum class MapStyleOption(val label: String) {
    DARK("Dark Vector"),
    SATELLITE("Satellite Imagery"),
    TERRAIN("Terrain / Liberty")
}

enum class LabelDensity(val label: String) {
    MINIMAL("Minimal"),
    BALANCED("Balanced"),
    DETAILED("Detailed")
}

enum class ThemeMode(val label: String) {
    AUTO("Auto (Solar)"),
    DAY("Day"),
    NIGHT("Night")
}

enum class GraphicsQuality(val label: String, val terrainGridSize: Int, val maxTrailPoints: Int, val cloudLayers: Int) {
    LOW("Low (Streaming Stick)", 48, 36, 1),
    MEDIUM("Medium (Balanced)", 72, 72, 2),
    HIGH("High (4K TV)", 96, 120, 2)
}

enum class DataProviderMode(val label: String, val description: String) {
    AUTO("Auto (Free Failover)", "adsb.fi → adsb.lol → OpenSky automatic failover"),
    ADSB_FI("adsb.fi Open Data", "Free community ADS-B v3 feed, no API key"),
    ADSB_LOL("adsb.lol API v2", "Free community ADS-B feed (500 req/day keyless)"),
    OPENSKY("OpenSky Network", "Research ADS-B network (400 credits/day anonymous)"),
    AIRPLANES_LIVE("airplanes.live", "Requires optional API key / plan"),
    LOCAL_RECEIVER("Local readsb / dump1090", "Connects to local LAN ADS-B receiver JSON"),
    SIMULATED("Simulated Airspace", "Offline realistic airspace generator for testing")
}

data class HomeLocation(
    val latitude: Double = 39.8561,
    val longitude: Double = -104.6737,
    val label: String = "Detecting location...",
    val isConfigured: Boolean = false
)

data class AppSettings(
    val homeLocation: HomeLocation = HomeLocation(),
    val trackingRadiusMiles: Int = 50,
    val distanceUnit: DistanceUnit = DistanceUnit.MILES,
    val altitudeUnit: AltitudeUnit = AltitudeUnit.FEET,
    val speedUnit: SpeedUnit = SpeedUnit.KNOTS,
    val visualizationMode: VisualizationMode = VisualizationMode.CINEMATIC_3D,
    val radarColorScheme: RadarColorScheme = RadarColorScheme.GREEN,
    val mapStyle: MapStyleOption = MapStyleOption.DARK,
    val cameraSpeed: Float = 1.0f,
    val altitudeExaggeration: Float = 2.5f,
    val showGroundDropLines: Boolean = true,
    val trailLengthMinutes: Int = 6,
    val labelDensity: LabelDensity = LabelDensity.BALANCED,
    val minAltitudeFt: Int = 0,
    val maxAltitudeFt: Int = 55000,
    val enabledCategories: Set<AircraftCategory> = AircraftCategory.entries.toSet(),
    val refreshIntervalSeconds: Int = 8,
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val graphicsQuality: GraphicsQuality = GraphicsQuality.MEDIUM,
    val targetFps: Int = 60,
    val ambientAutoCycle: Boolean = false,
    val ambientCycleIntervalSec: Int = 90,
    val ambientSpotlight: Boolean = true,
    val ambientMinimalist: Boolean = false,
    val ambientOledShift: Boolean = true,
    val ambientWeatherEnabled: Boolean = true,
    val ambientAudioAlert: Boolean = false,
    val screenBrightness: Float = 1.0f,
    val animationIntensity: Float = 1.0f,
    val dataProvider: DataProviderMode = DataProviderMode.AUTO,
    val localReceiverUrl: String = "http://192.168.1.100:8080/data/aircraft.json",
    val airplanesLiveApiKey: String = "",
    val virtualSkyPanoramic: Boolean = true
) {
    val trackingRadiusNm: Double
        get() = trackingRadiusMiles * 0.868976
}
