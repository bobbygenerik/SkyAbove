# SkyAbove — Android TV Real-Time Airspace Window

**SkyAbove** is a native Kotlin + Jetpack Compose for TV application that transforms any Android TV or Google TV into an immersive, real-time virtual window into the airspace surrounding your home. It combines live free ADS-B tracking, hardware-accelerated OpenGL ES 3.0 3D rendering, smooth motion interpolation, and OLED-safe ambient display features with zero ads, zero subscriptions, and zero mandatory accounts.

---

## Visualization Modes

1. **Cinematic 3D Airspace (OpenGL ES 3.0)**
   - Procedural 3D topographic terrain with range rings and a glowing home beacon.
   - 3D aircraft models with automatic Level of Detail (LOD) switching and view-frustum culling.
   - Additive-blended, altitude color-coded 3D flight trails and optional vertical ground drop-lines.
   - Dynamic solar lighting (dawn, day, golden hour, dusk, starry night), drifting clouds, ground shadows, and distance atmospheric haze.
   - Smoothly orbiting cinematic camera with automatic aircraft spotlighting and D-pad manual override.
   - Razor-sharp 4K screen-space projected floating labels.

2. **Virtual Sky Window**
   - Projects live aircraft using real-world azimuth, Earth-curvature-corrected elevation angle, and slant distance.
   - Dynamic sky dome, stars, sun/moon position, horizon silhouette, and 360° compass tape.
   - Remote-controlled azimuth/elevation panning and optional automatic panoramic sweep.

3. **Aviation Radar**
   - Rotating ATC sweep beam with phosphor persistence wedge, concentric distance rings, velocity heading vectors, and glowing trails.
   - 4 selectable color palettes: **ATC Green**, **Tactical Amber**, **Glass Cyan**, and **Monochrome**.

4. **Live Geographic Map (MapLibre Native)**
   - Powered by open-source MapLibre Native Android SDK with zero API keys.
   - 3 free styles: **Dark Vector** (OpenFreeMap Dark), **Terrain/Liberty** (OpenFreeMap Liberty), and **Satellite** (Esri World Imagery).
   - Smoothly updated aircraft markers, altitude-colored trails, nearby airports, and D-pad pan/zoom.

---

## Verified Free Data Providers & Architecture

SkyAbove uses a modular `AdsbProvider` architecture (`data/provider/`) with automatic failover:

| Provider | Endpoint | Key Required | Verified Status & Notes |
| --- | --- | --- | --- |
| **adsb.fi Open Data** (Primary) | `https://opendata.adsb.fi/api/v3/lat/{lat}/lon/{lon}/dist/{dist}` | None | Verified live; free community ADS-B v3 with rich aircraft descriptions & operator metadata. |
| **adsb.lol API v2** (Secondary) | `https://api.adsb.lol/v2/point/{lat}/{lon}/{radius}` | None | Verified live; 500 keyless requests/day per IP. |
| **OpenSky Network** (Fallback) | `https://opensky-network.org/api/states/all` | None | Verified live; 400 credits/day anonymous (1 credit per <25 sq deg box). |
| **airplanes.live** (Optional) | `https://api.airplanes.live/v2/point/{lat}/{lon}/{radius}` | Optional Key | Verified: public endpoint currently returns an API-plans notice without a key; supported in settings if the user has a key. |
| **Local readsb / dump1090** | User LAN URL (e.g. `http://192.168.1.100:8080/data/aircraft.json`) | None | Connects directly to a local RTL-SDR / Raspberry Pi ADS-B receiver. |
| **Simulated Airspace** | On-device physics generator | None | Works 100% offline around any home location for testing and demos. |

Additional free, keyless services:
- **Route & Airline Enrichment:** [ADSBDB](https://api.adsbdb.com) (`GET /v0/callsign/{CALLSIGN}`), strictly rate-limited and cached for 12 hours in Room. Missing fields are never fabricated.
- **Weather & Geocoding:** [Open-Meteo](https://open-meteo.com) (CC BY 4.0) for live ambient weather and city/postal code home location search.

---

## Remote Control Navigation

- **MENU / BACK / CENTER:** Open/close the auto-hiding top TV navigation bar (`3D Airspace`, `Virtual Sky`, `Radar`, `Live Map`, `Flights`, `Minimal`, `Settings`).
- **3D Airspace:** D-pad Left/Right orbits camera; Up/Down tilts & zooms.
- **Virtual Sky:** D-pad Left/Right pans compass heading; Up/Down adjusts elevation pitch.
- **Radar:** D-pad Up/Down zooms radar range; Left/Right cycles spotlighted aircraft.
- **Live Map:** D-pad pans map; Center recenters on home; Channel Up/Down zooms in/out.

---

## Building & Testing

Open `/SkyAbove` directly in Android Studio, or build from the command line:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk` and can be installed on any Android TV / Google TV device or TV emulator via:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

---

## Attribution & Open-Source Licenses

- **MapLibre Native Android SDK** (BSD-2-Clause)
- **OpenFreeMap & OpenStreetMap Contributors** (ODbL)
- **Esri World Imagery** (Tiles © Esri, Maxar, Earthstar Geographics)
- **adsb.fi**, **adsb.lol**, **The OpenSky Network**, **ADSBDB**
- **Open-Meteo** (CC BY 4.0)
- **Jetpack Compose for TV**, **Room**, **DataStore**, **OkHttp**, **Kotlinx Serialization** (Apache 2.0)
