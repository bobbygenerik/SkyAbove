package com.skyabove.tv.data.provider

import com.skyabove.tv.domain.model.AircraftCategory
import com.skyabove.tv.domain.model.RawAircraftObservation

/**
 * Classifies aircraft into Military, Cargo, Private, Helicopter, Commercial, or Unknown
 * based strictly on observed ADS-B telemetry (dbFlags, emitter category, callsign prefix,
 * ICAO aircraft type code). Never fabricates flight data.
 */
object AircraftClassifier {

    private val cargoAirlines = setOf(
        "FDX", "UPS", "GEC", "CLX", "ABX", "ATN", "GTI", "PAC", "KAL", "SQC",
        "BOX", "BCS", "DHK", "AZG", "CKS", "CJT", "MNB", "NCR", "SOO", "TAY",
        "WIG", "AMF", "MTN", "FPO", "MPH"
    )

    private val militaryPrefixes = setOf(
        "RCH", "REACH", "CNV", "NAVY", "USAF", "SPAR", "SAM", "EXEC", "AF1", "AF2",
        "RRR", "ASCOT", "GAF", "FAF", "IAM", "CFC", "ASY", "KIW", "PAT", "EVAC",
        "DUKE", "KING", "JOLLY", "PACK", "TEAL", "GOLD", "CLEAN", "IRON", "VADER",
        "NATO", "MMF", "PLF", "SVF", "SHF", "HVK", "BAF", "RNL"
    )

    private val militaryTypes = setOf(
        "C17", "C130", "C30J", "KC10", "K35R", "KC46", "C5M", "P8", "E3TF", "E6",
        "F16", "F15", "F18", "F22", "F35", "EUFI", "RFAL", "T38", "T6", "V22",
        "H60", "UH60", "CH47", "AH64", "A400", "MRTT", "C295", "B52", "B1", "B2"
    )

    private val helicopterTypes = setOf(
        "R22", "R44", "R66", "B06", "B206", "B407", "B412", "B429", "AS50", "AS55",
        "EC30", "EC35", "EC45", "EC55", "H125", "H130", "H135", "H145", "H160",
        "S76", "S92", "A109", "A139", "AW39", "AW89", "MD52", "MD60", "BK17", "UH1"
    )

    private val privateTypes = setOf(
        "C150", "C152", "C172", "C182", "C206", "C208", "SR20", "SR22", "PA28", "PA32",
        "PA46", "BE36", "BE58", "BE9L", "B350", "PC12", "TBM7", "TBM8", "TBM9", "DA40",
        "DA42", "DA62", "M20P", "C510", "C525", "C56X", "C680", "C750", "CL30", "CL35",
        "CL60", "GLF4", "GLF5", "GLF6", "GLEX", "G280", "G550", "G650", "FA7X", "FA8X",
        "F2TH", "LJ35", "LJ45", "LJ60", "LJ75", "E50P", "E55P", "HDJT", "SF50", "PRM1"
    )

    private val airlineLookup = mapOf(
        "AAL" to "American Airlines",
        "DAL" to "Delta Air Lines",
        "UAL" to "United Airlines",
        "SWA" to "Southwest Airlines",
        "JBU" to "JetBlue Airways",
        "ASA" to "Alaska Airlines",
        "NKS" to "Spirit Airlines",
        "FFT" to "Frontier Airlines",
        "HAL" to "Hawaiian Airlines",
        "RPA" to "Republic Airways",
        "SKW" to "SkyWest Airlines",
        "ENY" to "Envoy Air",
        "EDV" to "Endeavor Air",
        "ASH" to "Mesa Airlines",
        "ACA" to "Air Canada",
        "WJA" to "WestJet",
        "BAW" to "British Airways",
        "VIR" to "Virgin Atlantic",
        "DLH" to "Lufthansa",
        "AFR" to "Air France",
        "KLM" to "KLM Royal Dutch Airlines",
        "SWR" to "SWISS",
        "IBE" to "Iberia",
        "RYR" to "Ryanair",
        "EZY" to "easyJet",
        "EIN" to "Aer Lingus",
        "SAS" to "Scandinavian Airlines",
        "FIN" to "Finnair",
        "TAP" to "TAP Air Portugal",
        "ITY" to "ITA Airways",
        "THY" to "Turkish Airlines",
        "UAE" to "Emirates",
        "QTR" to "Qatar Airways",
        "ETD" to "Etihad Airways",
        "ANA" to "All Nippon Airways",
        "JAL" to "Japan Airlines",
        "SIA" to "Singapore Airlines",
        "CPA" to "Cathay Pacific",
        "QFA" to "Qantas",
        "ANZ" to "Air New Zealand",
        "KAL" to "Korean Air",
        "AAR" to "Asiana Airlines",
        "FDX" to "FedEx Express",
        "UPS" to "UPS Airlines",
        "GEC" to "Lufthansa Cargo",
        "CLX" to "Cargolux",
        "GTI" to "Atlas Air",
        "ABX" to "ABX Air",
        "EJA" to "NetJets",
        "LXJ" to "Flexjet",
        "VJT" to "VistaJet"
    )

    private val modelLookup = mapOf(
        "A319" to "Airbus A319",
        "A320" to "Airbus A320",
        "A20N" to "Airbus A320neo",
        "A321" to "Airbus A321",
        "A21N" to "Airbus A321neo",
        "A332" to "Airbus A330-200",
        "A333" to "Airbus A330-300",
        "A339" to "Airbus A330-900neo",
        "A359" to "Airbus A350-900",
        "A35K" to "Airbus A350-1000",
        "A388" to "Airbus A380-800",
        "BCS1" to "Airbus A220-100",
        "BCS3" to "Airbus A220-300",
        "B737" to "Boeing 737-700",
        "B738" to "Boeing 737-800",
        "B739" to "Boeing 737-900",
        "B38M" to "Boeing 737 MAX 8",
        "B39M" to "Boeing 737 MAX 9",
        "B744" to "Boeing 747-400",
        "B748" to "Boeing 747-8",
        "B752" to "Boeing 757-200",
        "B753" to "Boeing 757-300",
        "B763" to "Boeing 767-300",
        "B764" to "Boeing 767-400",
        "B772" to "Boeing 777-200",
        "B77W" to "Boeing 777-300ER",
        "B77L" to "Boeing 777F",
        "B788" to "Boeing 787-8 Dreamliner",
        "B789" to "Boeing 787-9 Dreamliner",
        "B78X" to "Boeing 787-10 Dreamliner",
        "E170" to "Embraer E170",
        "E75S" to "Embraer E175",
        "E75L" to "Embraer E175 (Long Wing)",
        "E190" to "Embraer E190",
        "E195" to "Embraer E195",
        "CRJ2" to "Bombardier CRJ-200",
        "CRJ7" to "Bombardier CRJ-700",
        "CRJ9" to "Bombardier CRJ-900",
        "DH8D" to "De Havilland Dash 8-400",
        "AT76" to "ATR 72-600",
        "MD11" to "McDonnell Douglas MD-11",
        "C172" to "Cessna 172 Skyhawk",
        "SR22" to "Cirrus SR22",
        "PC12" to "Pilatus PC-12",
        "C56X" to "Cessna Citation Excel",
        "G650" to "Gulfstream G650",
        "GLF5" to "Gulfstream V",
        "CL35" to "Bombardier Challenger 350",
        "C17" to "Boeing C-17 Globemaster III",
        "C130" to "Lockheed C-130 Hercules",
        "K35R" to "Boeing KC-135 Stratotanker",
        "H135" to "Airbus H135",
        "EC35" to "Airbus EC135",
        "S76" to "Sikorsky S-76",
        "R44" to "Robinson R44"
    )

    fun classify(obs: RawAircraftObservation): AircraftCategory {
        // dbFlags bit 0 (1) marks military aircraft in readsb/adsb.fi/adsb.lol databases
        if ((obs.dbFlags and 1) != 0) return AircraftCategory.MILITARY

        val cs = obs.callsign?.trim()?.uppercase().orEmpty()
        val type = obs.aircraftTypeCode?.trim()?.uppercase().orEmpty()
        val cat = obs.emitterCategory?.trim()?.uppercase().orEmpty()

        if (cat == "A7" || type in helicopterTypes) return AircraftCategory.HELICOPTER

        val prefix3 = cs.take(3)
        if (type in militaryTypes || militaryPrefixes.any { cs.startsWith(it) }) {
            return AircraftCategory.MILITARY
        }
        if (prefix3 in cargoAirlines || type == "B77L" || type == "MD11") {
            return AircraftCategory.CARGO
        }
        if (prefix3 in setOf("EJA", "LXJ", "VJT", "NJE") || type in privateTypes || cat == "A1") {
            return AircraftCategory.PRIVATE
        }
        // Standard ICAO 3-letter airline callsign + digits
        if (cs.length >= 4 && cs.take(3).all { it.isLetter() } && cs[3].isDigit()) {
            return AircraftCategory.COMMERCIAL
        }
        // US N-number / EU G- / D- / C- registration as callsign typically indicates private GA
        if (cs.matches(Regex("^N[1-9][0-9A-Z]{1,4}$")) ||
            cs.matches(Regex("^(G|D|F|C|VH)[A-Z0-9]{4}$"))
        ) {
            return AircraftCategory.PRIVATE
        }
        if (cat in setOf("A3", "A4", "A5")) return AircraftCategory.COMMERCIAL
        if (cat == "A2") return AircraftCategory.PRIVATE

        return AircraftCategory.UNKNOWN
    }

    fun resolveAirlineFromCallsign(callsign: String?): String? {
        if (callsign.isNullOrBlank()) return null
        val prefix = callsign.trim().uppercase().take(3)
        return airlineLookup[prefix]
    }

    fun resolveModelFromTypeCode(typeCode: String?): String? {
        if (typeCode.isNullOrBlank()) return null
        return modelLookup[typeCode.trim().uppercase()]
    }
}
