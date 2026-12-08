package com.skyabove.tv.ui.visualizations

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import com.skyabove.tv.domain.math.AviationMath
import com.skyabove.tv.domain.model.Aircraft
import com.skyabove.tv.domain.model.AirportDirectory
import com.skyabove.tv.domain.model.AppSettings
import com.skyabove.tv.domain.model.MapStyleOption
import com.skyabove.tv.ui.theme.SkyColors
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

data class MapCameraCommand(
    val deltaLat: Double = 0.0,
    val deltaLon: Double = 0.0,
    val deltaZoom: Double = 0.0,
    val recenterHome: Boolean = false,
    val nonce: Long = System.nanoTime()
)

/**
 * Visualization Mode 4: Live Geographic Map powered by MapLibre Native Android SDK.
 *
 * Uses completely free, keyless map tiles:
 * - Dark: OpenFreeMap Dark vector style
 * - Terrain: OpenFreeMap Liberty vector style
 * - Satellite: Esri World Imagery public raster tiles
 */
@Composable
fun LiveMapScreen(
    aircraft: List<Aircraft>,
    settings: AppSettings,
    spotlightIcao24: String?,
    cameraCommand: MapCameraCommand?,
    onCameraCommandConsumed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var mapLibreRef by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyleOption by remember { mutableStateOf<MapStyleOption?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, mapViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapViewRef?.onStart()
                Lifecycle.Event.ON_RESUME -> mapViewRef?.onResume()
                Lifecycle.Event.ON_PAUSE -> mapViewRef?.onPause()
                Lifecycle.Event.ON_STOP -> mapViewRef?.onStop()
                Lifecycle.Event.ON_DESTROY -> mapViewRef?.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Apply style changes (Dark / Satellite / Terrain)
    LaunchedEffect(mapLibreRef, settings.mapStyle) {
        val map = mapLibreRef ?: return@LaunchedEffect
        if (loadedStyleOption == settings.mapStyle && styleReady) return@LaunchedEffect
        styleReady = false
        loadedStyleOption = settings.mapStyle

        val styleBuilder = when (settings.mapStyle) {
            MapStyleOption.DARK -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/dark")
            MapStyleOption.TERRAIN -> Style.Builder().fromUri("https://tiles.openfreemap.org/styles/liberty")
            MapStyleOption.SATELLITE -> Style.Builder().fromJson(SATELLITE_STYLE_JSON)
        }
        map.setStyle(styleBuilder) { style ->
            setupAviationLayers(style, settings)
            styleReady = true
            updateGeoJsonData(style, aircraft, settings, spotlightIcao24)
        }
    }

    // Smoothly update aircraft positions & altitude-colored trails
    LaunchedEffect(aircraft, spotlightIcao24, styleReady, settings.homeLocation) {
        val style = mapLibreRef?.style ?: return@LaunchedEffect
        if (!styleReady || !style.isFullyLoaded) return@LaunchedEffect
        updateGeoJsonData(style, aircraft, settings, spotlightIcao24)
    }

    // Handle TV remote pan / zoom / recenter commands
    LaunchedEffect(cameraCommand, mapLibreRef) {
        val cmd = cameraCommand ?: return@LaunchedEffect
        val map = mapLibreRef ?: return@LaunchedEffect
        val current = map.cameraPosition
        if (cmd.recenterHome) {
            val target = CameraPosition.Builder()
                .target(LatLng(settings.homeLocation.latitude, settings.homeLocation.longitude))
                .zoom(9.2)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(target), 650)
        } else {
            val curTarget = current.target ?: LatLng(settings.homeLocation.latitude, settings.homeLocation.longitude)
            val newZoom = (current.zoom + cmd.deltaZoom).coerceIn(5.0, 14.5)
            val panScale = 1.0 / Math.pow(2.0, (newZoom - 7.0).coerceAtLeast(0.0))
            val next = CameraPosition.Builder()
                .target(LatLng(curTarget.latitude + cmd.deltaLat * panScale, curTarget.longitude + cmd.deltaLon * panScale))
                .zoom(newZoom)
                .build()
            map.animateCamera(CameraUpdateFactory.newCameraPosition(next), 320)
        }
        onCameraCommandConsumed()
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapLibre.getInstance(ctx)
                MapView(ctx).apply {
                    onCreate(null)
                    onStart()
                    onResume()
                    getMapAsync { map ->
                        map.uiSettings.isAttributionEnabled = true
                        map.uiSettings.isCompassEnabled = false
                        map.uiSettings.isLogoEnabled = false
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(settings.homeLocation.latitude, settings.homeLocation.longitude))
                            .zoom(9.2)
                            .build()
                        mapLibreRef = map
                    }
                    mapViewRef = this
                }
            }
        )

        // Bottom-center map mode & attribution hint
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
                .background(SkyColors.GlassPanel, RoundedCornerShape(20.dp))
                .border(1.dp, SkyColors.GlassBorder, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            Text(
                text = "MAP: ${settings.mapStyle.label.uppercase()} · D-PAD PAN · CENTER RECENTER · ${settings.homeLocation.label}",
                color = SkyColors.CyanGlow,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private const val SRC_TRAILS = "skyabove-trails"
private const val SRC_AIRCRAFT = "skyabove-aircraft"
private const val SRC_AIRPORTS = "skyabove-airports"
private const val SRC_HOME = "skyabove-home"
private const val ICON_AIRCRAFT = "skyabove-plane-icon"
private const val ICON_SPOTLIGHT = "skyabove-plane-spot-icon"

private fun setupAviationLayers(style: Style, settings: AppSettings) {
    style.addImage(ICON_AIRCRAFT, createAircraftBitmap(0xFF38BDF8.toInt(), 0xFFE0F2FE.toInt()))
    style.addImage(ICON_SPOTLIGHT, createAircraftBitmap(0xFFF59E0B.toInt(), 0xFFFEF3C7.toInt()))

    style.addSource(GeoJsonSource(SRC_TRAILS))
    style.addSource(GeoJsonSource(SRC_AIRCRAFT))
    style.addSource(GeoJsonSource(SRC_AIRPORTS, buildAirportsGeoJson(settings)))
    style.addSource(GeoJsonSource(SRC_HOME, buildHomeGeoJson(settings)))

    // Color-coded altitude trails
    style.addLayer(
        LineLayer("skyabove-trails-layer", SRC_TRAILS).withProperties(
            PropertyFactory.lineColor(Expression.get("color")),
            PropertyFactory.lineWidth(2.6f),
            PropertyFactory.lineOpacity(0.78f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
    )

    // Nearby airports
    style.addLayer(
        CircleLayer("skyabove-airports-circle", SRC_AIRPORTS).withProperties(
            PropertyFactory.circleRadius(5.5f),
            PropertyFactory.circleColor("#0A1526"),
            PropertyFactory.circleStrokeColor("#38BDF8"),
            PropertyFactory.circleStrokeWidth(1.8f)
        )
    )
    style.addLayer(
        SymbolLayer("skyabove-airports-label", SRC_AIRPORTS).withProperties(
            PropertyFactory.textField(Expression.get("code")),
            PropertyFactory.textSize(12f),
            PropertyFactory.textColor("#7DD3FC"),
            PropertyFactory.textHaloColor("#040811"),
            PropertyFactory.textHaloWidth(1.5f),
            PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
            PropertyFactory.textAllowOverlap(true)
        )
    )

    // Home marker
    style.addLayer(
        CircleLayer("skyabove-home-ring", SRC_HOME).withProperties(
            PropertyFactory.circleRadius(10f),
            PropertyFactory.circleColor("#33F59E0B"),
            PropertyFactory.circleStrokeColor("#F59E0B"),
            PropertyFactory.circleStrokeWidth(2.2f)
        )
    )

    // Aircraft icons & callsign labels
    style.addLayer(
        SymbolLayer("skyabove-aircraft-layer", SRC_AIRCRAFT).withProperties(
            PropertyFactory.iconImage(Expression.get("icon")),
            PropertyFactory.iconRotate(Expression.get("heading")),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            PropertyFactory.iconSize(Expression.get("scale")),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.textField(Expression.get("label")),
            PropertyFactory.textSize(12f),
            PropertyFactory.textColor("#F1F5F9"),
            PropertyFactory.textHaloColor("#040811"),
            PropertyFactory.textHaloWidth(1.8f),
            PropertyFactory.textOffset(arrayOf(0f, 1.55f)),
            PropertyFactory.textAllowOverlap(false)
        )
    )
}

private fun updateGeoJsonData(
    style: Style,
    aircraft: List<Aircraft>,
    settings: AppSettings,
    spotlightIcao24: String?
) {
    val acFeatures = ArrayList<Feature>(aircraft.size)
    val trailFeatures = ArrayList<Feature>(aircraft.size)

    for (ac in aircraft) {
        val isSpot = ac.icao24 == spotlightIcao24
        val f = Feature.fromGeometry(Point.fromLngLat(ac.longitude, ac.latitude))
        f.addStringProperty("icon", if (isSpot) ICON_SPOTLIGHT else ICON_AIRCRAFT)
        f.addNumberProperty("heading", (ac.headingDeg ?: 0.0).toFloat())
        f.addNumberProperty("scale", if (isSpot) 1.05f else 0.78f)
        val altShort = AviationMath.formatAltitude(ac.effectiveAltitudeFt, settings.altitudeUnit)
        f.addStringProperty("label", "${ac.displayIdentifier}\n$altShort")
        acFeatures.add(f)

        if (ac.trail.size >= 2) {
            val pts = ac.trail.map { Point.fromLngLat(it.longitude, it.latitude) }
            val tf = Feature.fromGeometry(LineString.fromLngLats(pts))
            val alt = ac.effectiveAltitudeFt ?: 0.0
            val hexColor = when {
                isSpot -> "#F59E0B"
                alt < 6000.0 -> "#22D3EE"
                alt < 18000.0 -> "#38BDF8"
                alt < 32000.0 -> "#818CF8"
                else -> "#FBBF24"
            }
            tf.addStringProperty("color", hexColor)
            trailFeatures.add(tf)
        }
    }

    style.getSourceAs<GeoJsonSource>(SRC_AIRCRAFT)?.setGeoJson(FeatureCollection.fromFeatures(acFeatures))
    style.getSourceAs<GeoJsonSource>(SRC_TRAILS)?.setGeoJson(FeatureCollection.fromFeatures(trailFeatures))
    style.getSourceAs<GeoJsonSource>(SRC_HOME)?.setGeoJson(buildHomeGeoJson(settings))
    style.getSourceAs<GeoJsonSource>(SRC_AIRPORTS)?.setGeoJson(buildAirportsGeoJson(settings))
}

private fun buildHomeGeoJson(settings: AppSettings): FeatureCollection =
    FeatureCollection.fromFeature(
        Feature.fromGeometry(Point.fromLngLat(settings.homeLocation.longitude, settings.homeLocation.latitude))
    )

private fun buildAirportsGeoJson(settings: AppSettings): FeatureCollection {
    val features = AirportDirectory.majorAirports
        .filter {
            AviationMath.haversineDistanceNm(
                settings.homeLocation.latitude, settings.homeLocation.longitude,
                it.latitude, it.longitude
            ) <= (settings.trackingRadiusNm * 2.5).coerceAtLeast(150.0)
        }
        .map { ap ->
            Feature.fromGeometry(Point.fromLngLat(ap.longitude, ap.latitude)).apply {
                addStringProperty("code", ap.iata)
            }
        }
    return FeatureCollection.fromFeatures(features)
}

private fun createAircraftBitmap(strokeColor: Int, fillColor: Int): Bitmap {
    val size = 64
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val path = Path().apply {
        moveTo(32f, 6f)
        lineTo(37f, 24f)
        lineTo(58f, 36f)
        lineTo(58f, 41f)
        lineTo(37f, 36f)
        lineTo(36f, 50f)
        lineTo(44f, 56f)
        lineTo(44f, 59f)
        lineTo(32f, 55f)
        lineTo(20f, 59f)
        lineTo(20f, 56f)
        lineTo(28f, 50f)
        lineTo(27f, 36f)
        lineTo(6f, 41f)
        lineTo(6f, 36f)
        lineTo(27f, 24f)
        close()
    }
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
        color = strokeColor
    }
    canvas.drawPath(path, fill)
    canvas.drawPath(path, stroke)
    return bmp
}

private const val SATELLITE_STYLE_JSON = """
{
  "version": 8,
  "name": "SkyAbove Satellite",
  "sources": {
    "esri-world-imagery": {
      "type": "raster",
      "tiles": [
        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"
      ],
      "tileSize": 256,
      "attribution": "Tiles © Esri — Source: Esri, Maxar, Earthstar Geographics"
    }
  },
  "layers": [
    {
      "id": "satellite-layer",
      "type": "raster",
      "source": "esri-world-imagery",
      "paint": {
        "raster-brightness-max": 0.78,
        "raster-contrast": 0.12
      }
    }
  ]
}
"""
