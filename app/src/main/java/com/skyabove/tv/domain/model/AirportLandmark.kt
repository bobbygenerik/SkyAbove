package com.skyabove.tv.domain.model

data class AirportLandmark(
    val icao: String,
    val iata: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val elevationFt: Int = 0
)

/**
 * Curated open-data reference list of major international airports & regional hubs
 * used for Live Map markers, 3D Airspace ground beacons, and quick location presets.
 */
object AirportDirectory {
    val majorAirports: List<AirportLandmark> = listOf(
        AirportLandmark("KJFK", "JFK", "John F. Kennedy Intl", 40.6413, -73.7781, 13),
        AirportLandmark("KLGA", "LGA", "LaGuardia", 40.7769, -73.8740, 21),
        AirportLandmark("KEWR", "EWR", "Newark Liberty Intl", 40.6895, -74.1745, 18),
        AirportLandmark("KTEB", "TEB", "Teterboro", 40.8501, -74.0608, 9),
        AirportLandmark("KLAX", "LAX", "Los Angeles Intl", 33.9416, -118.4085, 125),
        AirportLandmark("KSFO", "SFO", "San Francisco Intl", 37.6213, -122.3790, 13),
        AirportLandmark("KOAK", "OAK", "Oakland Intl", 37.7126, -122.2197, 9),
        AirportLandmark("KSJC", "SJC", "San Jose Intl", 37.3639, -121.9289, 62),
        AirportLandmark("KORD", "ORD", "Chicago O'Hare Intl", 41.9742, -87.9073, 680),
        AirportLandmark("KMDW", "MDW", "Chicago Midway", 41.7868, -87.7522, 620),
        AirportLandmark("KATL", "ATL", "Hartsfield-Jackson Atlanta", 33.6407, -84.4277, 1026),
        AirportLandmark("KDFW", "DFW", "Dallas/Fort Worth Intl", 32.8998, -97.0403, 607),
        AirportLandmark("KDEN", "DEN", "Denver Intl", 39.8561, -104.6737, 5434),
        AirportLandmark("KSEA", "SEA", "Seattle-Tacoma Intl", 47.4502, -122.3088, 433),
        AirportLandmark("KMIA", "MIA", "Miami Intl", 25.7959, -80.2870, 8),
        AirportLandmark("KBOS", "BOS", "Boston Logan Intl", 42.3656, -71.0096, 20),
        AirportLandmark("KIAD", "IAD", "Washington Dulles Intl", 38.9531, -77.4565, 313),
        AirportLandmark("KDCA", "DCA", "Reagan National", 38.8512, -77.0402, 15),
        AirportLandmark("KPHX", "PHX", "Phoenix Sky Harbor", 33.4352, -112.0101, 1135),
        AirportLandmark("KLAS", "LAS", "Harry Reid Intl", 36.0840, -115.1537, 2181),
        AirportLandmark("CYYZ", "YYZ", "Toronto Pearson Intl", 43.6777, -79.6248, 569),
        AirportLandmark("CYVR", "YVR", "Vancouver Intl", 49.1967, -123.1815, 14),
        AirportLandmark("EGLL", "LHR", "London Heathrow", 51.4700, -0.4543, 83),
        AirportLandmark("EGKK", "LGW", "London Gatwick", 51.1537, -0.1821, 203),
        AirportLandmark("EGLC", "LCY", "London City", 51.5048, 0.0495, 19),
        AirportLandmark("LFPG", "CDG", "Paris Charles de Gaulle", 49.0097, 2.5479, 392),
        AirportLandmark("EDDF", "FRA", "Frankfurt", 50.0379, 8.5622, 364),
        AirportLandmark("EHAM", "AMS", "Amsterdam Schiphol", 52.3105, 4.7683, -11),
        AirportLandmark("LEMD", "MAD", "Madrid Barajas", 40.4983, -3.5676, 2001),
        AirportLandmark("LIRF", "FCO", "Rome Fiumicino", 41.8003, 12.2389, 15),
        AirportLandmark("LSZH", "ZRH", "Zurich", 47.4582, 8.5555, 1416),
        AirportLandmark("RJTT", "HND", "Tokyo Haneda", 35.5494, 139.7798, 21),
        AirportLandmark("RJAA", "NRT", "Tokyo Narita", 35.7720, 140.3929, 141),
        AirportLandmark("WSSS", "SIN", "Singapore Changi", 1.3644, 103.9915, 22),
        AirportLandmark("YSSY", "SYD", "Sydney Kingsford Smith", -33.9399, 151.1753, 21),
        AirportLandmark("OMDB", "DXB", "Dubai Intl", 25.2532, 55.3657, 62)
    )

    val presetHomeLocations: List<HomeLocation> = listOf(
        HomeLocation(42.3656, -71.0096, "Boston (Logan)", isConfigured = true),
        HomeLocation(51.4700, -0.4543, "London (Heathrow)", isConfigured = true),
        HomeLocation(33.9416, -118.4085, "Los Angeles (LAX)", isConfigured = true),
        HomeLocation(41.9742, -87.9073, "Chicago (O'Hare)", isConfigured = true),
        HomeLocation(37.6213, -122.3790, "San Francisco Bay", isConfigured = true),
        HomeLocation(39.8561, -104.6737, "Denver (DEN)", isConfigured = true),
        HomeLocation(50.0379, 8.5622, "Frankfurt (FRA)", isConfigured = true),
        HomeLocation(35.5494, 139.7798, "Tokyo (Haneda)", isConfigured = true),
        HomeLocation(-33.9399, 151.1753, "Sydney (SYD)", isConfigured = true)
    )
}
