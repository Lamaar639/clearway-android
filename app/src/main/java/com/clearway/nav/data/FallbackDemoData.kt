package com.clearway.nav.data

import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.SavedPlace
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import com.clearway.nav.domain.TrafficHotspot
import kotlin.math.max

/**
 * Curated York, UK geography, destinations, realistic simulated road disruptions,
 * free-drive loop, and offline fallback routes so Clearway remains sleek and functional
 * even indoors or when public OSM/OSRM endpoints are rate-limited.
 */
object FallbackDemoData {
    val defaultOrigin = GeoPoint(53.9866, -1.0745) // Haxby Road, York

    val defaultSavedPlaces: List<SavedPlace> = listOf(
        SavedPlace(
            label = "Home",
            address = "New Earswick, York YO32 4BW",
            location = GeoPoint(53.9912, -1.0721),
            iconKey = "home"
        ),
        SavedPlace(
            label = "Work",
            address = "York City Centre, York YO1 8DT",
            location = GeoPoint(53.9590, -1.0815),
            iconKey = "work"
        )
    )

    val yorkPlaces: List<SearchPlace> = listOf(
        SearchPlace(
            id = "york_foss_islands",
            name = "Foss Islands Retail Park",
            subtitle = "Foss Islands Rd, York YO31 7UL",
            location = GeoPoint(53.9574, -1.0695),
            category = "shopping"
        ),
        SearchPlace(
            id = "york_station",
            name = "York Railway Station",
            subtitle = "Station Rd, York YO24 1AB",
            location = GeoPoint(53.9580, -1.0933),
            category = "transit"
        ),
        SearchPlace(
            id = "york_minster",
            name = "York Minster",
            subtitle = "Deangate, York YO1 7HH",
            location = GeoPoint(53.9623, -1.0819),
            category = "landmark"
        ),
        SearchPlace(
            id = "york_designer_outlet",
            name = "Designer Outlet York",
            subtitle = "St Nicholas Ave, Fulford YO19 4TA",
            location = GeoPoint(53.9178, -1.0771),
            category = "shopping"
        ),
        SearchPlace(
            id = "york_clifton_moor",
            name = "Clifton Moor Retail Park",
            subtitle = "Hurricane Way, York YO30 4XU",
            location = GeoPoint(53.9927, -1.1066),
            category = "shopping"
        ),
        SearchPlace(
            id = "york_monk_bar",
            name = "Monk Bar",
            subtitle = "Goodramgate, York YO1 7LQ",
            location = GeoPoint(53.9632, -1.0776),
            category = "landmark"
        ),
        SearchPlace(
            id = "york_hospital",
            name = "York Hospital",
            subtitle = "Wigginton Rd, York YO31 8HE",
            location = GeoPoint(53.9708, -1.0837),
            category = "hospital"
        ),
        SearchPlace(
            id = "york_university",
            name = "University of York",
            subtitle = "Heslington, York YO10 5DD",
            location = GeoPoint(53.9471, -1.0528),
            category = "education"
        ),
        SearchPlace(
            id = "york_mcarthurglen",
            name = "McArthurGlen York",
            subtitle = "Naburn Ln, Fulford YO19 4TA",
            location = GeoPoint(53.9182, -1.0758),
            category = "shopping"
        ),
        SearchPlace(
            id = "york_bishopthorpe_rd",
            name = "Bishopthorpe Road",
            subtitle = "Bishy Rd, York YO23 1NA",
            location = GeoPoint(53.9498, -1.0867),
            category = "street"
        ),
        SearchPlace(
            id = "york_racecourse",
            name = "Knavesmire / York Racecourse",
            subtitle = "Tadcaster Rd, York YO23 1EX",
            location = GeoPoint(53.9399, -1.0958),
            category = "venue"
        ),
        SearchPlace(
            id = "york_lner_stadium",
            name = "LNER Community Stadium",
            subtitle = "Kathryn Ave, Monks Cross YO32 9AF",
            location = GeoPoint(53.9879, -1.0457),
            category = "venue"
        )
    )

    /**
     * Realistic closed Free Drive loop around York:
     * Haxby Rd -> City Centre -> Foss Islands -> Fulford Rd -> A64 -> Bishopthorpe Rd -> Nunnery Ln -> Haxby Rd.
     */
    val freeDriveLoop: List<GeoPoint> = listOf(
        GeoPoint(53.9866, -1.0745), // Haxby Road near New Earswick
        GeoPoint(53.9822, -1.0752),
        GeoPoint(53.9776, -1.0757),
        GeoPoint(53.9721, -1.0751),
        GeoPoint(53.9672, -1.0743), // Clarence St / Haxby Rd junction
        GeoPoint(53.9632, -1.0776), // Monk Bar
        GeoPoint(53.9612, -1.0736), // Heworth / Layerthorpe approach
        GeoPoint(53.9592, -1.0694), // Foss Islands Rd north
        GeoPoint(53.9554, -1.0698), // Foss Islands roundabout
        GeoPoint(53.9522, -1.0725), // Fishergate
        GeoPoint(53.9462, -1.0750), // Fulford Rd
        GeoPoint(53.9388, -1.0741),
        GeoPoint(53.9315, -1.0726), // A19 / Fulford
        GeoPoint(53.9242, -1.0706), // A64 interchange
        GeoPoint(53.9231, -1.0789), // A64 westbound
        GeoPoint(53.9248, -1.0890), // Bishopthorpe / A64
        GeoPoint(53.9325, -1.0928), // Tadcaster / Racecourse east
        GeoPoint(53.9408, -1.0882), // Bishopthorpe Rd south
        GeoPoint(53.9498, -1.0867), // Bishopthorpe Rd
        GeoPoint(53.9547, -1.0886), // Scarcroft / Nunnery Ln
        GeoPoint(53.9571, -1.0912), // Nunnery Ln
        GeoPoint(53.9602, -1.0912), // Station Rd / Leeman Rd
        GeoPoint(53.9648, -1.0891), // Clifton Green
        GeoPoint(53.9708, -1.0837), // Wigginton Rd / Hospital
        GeoPoint(53.9766, -1.0802), // Wigginton Rd north
        GeoPoint(53.9830, -1.0783),
        GeoPoint(53.9866, -1.0745)  // Return to Haxby Road
    )

    val freeDriveRoadNames: List<String> = listOf(
        "Haxby Road", "Haxby Road", "Haxby Road", "Haxby Road",
        "Clarence Street", "Monk Bar", "Layerthorpe", "Foss Islands Road",
        "Foss Islands Road", "Fishergate", "Fulford Road", "Fulford Road",
        "A19 Fulford", "A64 Interchange", "A64 Westbound", "A64",
        "Knavesmire Road", "Bishopthorpe Road", "Bishopthorpe Road", "Nunnery Lane",
        "Nunnery Lane", "Station Road", "Bootham", "Wigginton Road",
        "Wigginton Road", "Haxby Road", "Haxby Road"
    )

    /**
     * Curated realistic York roadworks & traffic situations with simulated provenance tags.
     */
    fun curatedYorkSituations(nowMs: Long = System.currentTimeMillis()): List<RoadSituation> = listOf(
        RoadSituation(
            id = "sim_haxby_roadworks",
            type = SituationType.ROADWORKS,
            severity = Severity.HIGH,
            title = "Temporary Traffic Lights",
            roadName = "Haxby Road",
            description = "Utility resurfacing with two-way signals near the railway crossing.",
            location = GeoPoint(53.9769, -1.0756),
            affectedSegment = listOf(
                GeoPoint(53.9794, -1.0754),
                GeoPoint(53.9769, -1.0756),
                GeoPoint(53.9742, -1.0754)
            ),
            delayMinutes = 3,
            radiusMeters = 260.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        ),
        RoadSituation(
            id = "sim_a64_lane_closure",
            type = SituationType.CLOSURE,
            severity = Severity.CRITICAL,
            title = "Lane Closure · Eastbound",
            roadName = "A64",
            description = "Overnight barrier maintenance reducing eastbound carriageway to one lane.",
            location = GeoPoint(53.9242, -1.0706),
            affectedSegment = listOf(
                GeoPoint(53.9234, -1.0785),
                GeoPoint(53.9242, -1.0706),
                GeoPoint(53.9261, -1.0595)
            ),
            delayMinutes = 5,
            radiusMeters = 360.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        ),
        RoadSituation(
            id = "sim_nunnery_congestion",
            type = SituationType.CONGESTION,
            severity = Severity.MODERATE,
            title = "Slow-Moving Traffic",
            roadName = "Nunnery Lane",
            description = "Busy inner ring approach toward Micklegate Bar and Station Road.",
            location = GeoPoint(53.9554, -1.0902),
            affectedSegment = listOf(
                GeoPoint(53.9532, -1.0879),
                GeoPoint(53.9554, -1.0902),
                GeoPoint(53.9574, -1.0915)
            ),
            delayMinutes = 2,
            radiusMeters = 240.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        ),
        RoadSituation(
            id = "sim_foss_roundabout",
            type = SituationType.CONGESTION,
            severity = Severity.HIGH,
            title = "Queueing at Roundabout",
            roadName = "Foss Islands Road",
            description = "Heavy evening exits from retail park queueing toward Walmgate.",
            location = GeoPoint(53.9558, -1.0697),
            affectedSegment = listOf(
                GeoPoint(53.9585, -1.0695),
                GeoPoint(53.9558, -1.0697),
                GeoPoint(53.9533, -1.0712)
            ),
            delayMinutes = 3,
            radiusMeters = 250.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        ),
        RoadSituation(
            id = "sim_a1237_incident",
            type = SituationType.ACCIDENT,
            severity = Severity.HIGH,
            title = "Minor Incident · Caution",
            roadName = "A1237 Outer Ring",
            description = "Vehicle recovery near Clifton Moor roundabout; delays westbound.",
            location = GeoPoint(53.9918, -1.0940),
            affectedSegment = listOf(
                GeoPoint(53.9922, -1.0880),
                GeoPoint(53.9918, -1.0940),
                GeoPoint(53.9913, -1.1025)
            ),
            delayMinutes = 4,
            radiusMeters = 320.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        ),
        RoadSituation(
            id = "sim_gillygate_roadworks",
            type = SituationType.ROADWORKS,
            severity = Severity.MODERATE,
            title = "Gas Main Works",
            roadName = "Gillygate",
            description = "Single lane restriction outside Bootham Bar; expect short delays.",
            location = GeoPoint(53.9647, -1.0846),
            affectedSegment = listOf(
                GeoPoint(53.9658, -1.0830),
                GeoPoint(53.9647, -1.0846),
                GeoPoint(53.9635, -1.0858)
            ),
            delayMinutes = 2,
            radiusMeters = 200.0,
            source = DataSourceBadge.SIMULATED,
            timestampMs = nowMs
        )
    )

    /**
     * Generates ambient [TrafficHotspot] points from active [RoadSituation]s plus subtle baseline
     * York arterial glow nodes so the dark-map heatmap stays cohesive and calm.
     */
    fun buildTrafficHotspots(situations: List<RoadSituation>): List<TrafficHotspot> {
        val hotspots = ArrayList<TrafficHotspot>(situations.size * 3 + 6)
        for (sit in situations) {
            val baseIntensity = when (sit.severity) {
                Severity.LOW -> 0.30f
                Severity.MODERATE -> 0.56f
                Severity.HIGH -> 0.80f
                Severity.CRITICAL -> 1.0f
            }
            val delayLabel = if (sit.delayMinutes > 0) "${sit.delayMinutes} min" else null
            hotspots.add(
                TrafficHotspot(
                    id = "hs_${sit.id}_c",
                    location = sit.location,
                    intensity = baseIntensity,
                    delayLabel = delayLabel
                )
            )
            sit.affectedSegment.forEachIndexed { idx, pt ->
                hotspots.add(
                    TrafficHotspot(
                        id = "hs_${sit.id}_$idx",
                        location = pt,
                        intensity = (baseIntensity * 0.72f).coerceIn(0.25f, 1.0f),
                        delayLabel = null
                    )
                )
            }
        }

        // Subtle baseline arterial pulses around York inner ring
        val ambientPoints = listOf(
            Triple("amb_monk_bar", GeoPoint(53.9632, -1.0776), 0.34f),
            Triple("amb_station_rd", GeoPoint(53.9587, -1.0919), 0.42f),
            Triple("amb_fulford", GeoPoint(53.9436, -1.0748), 0.38f),
            Triple("amb_monks_cross", GeoPoint(53.9870, -1.0490), 0.31f),
            Triple("amb_clifton_green", GeoPoint(53.9675, -1.0928), 0.29f),
            Triple("amb_lawrence_st", GeoPoint(53.9540, -1.0645), 0.36f)
        )
        for ((id, pt, intensity) in ambientPoints) {
            hotspots.add(TrafficHotspot(id = id, location = pt, intensity = intensity, delayLabel = null))
        }
        return hotspots
    }

    /**
     * Generates a direct route + outer alternative offline so Route Preview and Simulation always succeed.
     */
    fun buildFallbackRoutes(
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        situations: List<RoadSituation>
    ): List<NavRoute> {
        val midDirect = GeoMath.interpolatePoint(origin, destination, 0.5f)
        val directWaypoints = listOf(
            origin,
            GeoMath.interpolatePoint(origin, midDirect, 0.5f),
            GeoPoint(midDirect.lat + 0.0018, midDirect.lon - 0.0012),
            GeoMath.interpolatePoint(midDirect, destination, 0.5f),
            destination
        )
        val directGeo = densifyPolyline(directWaypoints, 12)
        val directDist = max(400.0, GeoMath.polylineLengthMeters(directGeo))
        val directDur = directDist / 10.5 // ~23 mph city average

        // Outer Ring bypass curving eastward to avoid central York roadworks
        val bearing = GeoMath.bearingDegrees(origin, destination)
        val eastOffset = if (bearing in 90f..270f) 0.017 else -0.017
        val outerWaypoints = listOf(
            origin,
            GeoPoint(origin.lat - 0.002, origin.lon + eastOffset * 0.65),
            GeoPoint(midDirect.lat, midDirect.lon + eastOffset),
            GeoPoint(destination.lat + 0.002, destination.lon + eastOffset * 0.55),
            destination
        )
        val outerGeo = densifyPolyline(outerWaypoints, 12)
        val outerDist = max(500.0, GeoMath.polylineLengthMeters(outerGeo))
        val outerDur = outerDist / 13.0 // ~29 mph outer ring flow

        val primary = buildSyntheticRoute(
            id = "fallback_direct",
            label = "Via City Centre",
            tag = "Fastest",
            geometry = directGeo,
            distanceMeters = directDist,
            durationSeconds = directDur,
            destinationName = destinationName,
            midRoadName = "Haxby Road",
            secondaryRoadName = "Foss Islands Road"
        )
        val secondary = buildSyntheticRoute(
            id = "fallback_outer",
            label = "Via A1237 Outer Ring",
            tag = "Avoids Traffic",
            geometry = outerGeo,
            distanceMeters = outerDist,
            durationSeconds = outerDur,
            destinationName = destinationName,
            midRoadName = "A1237 Outer Ring",
            secondaryRoadName = "Heworth Green"
        )

        val analyzed = listOf(
            RouteTrafficAnalyzer.analyzeRoute(primary, situations),
            RouteTrafficAnalyzer.analyzeRoute(secondary, situations)
        ).sortedBy { it.durationSeconds + it.delaySeconds }

        return analyzed.mapIndexed { idx, route ->
            val tag = when {
                idx == 0 && route.intersectingSituations.isEmpty() -> "Fastest · Clear"
                idx == 0 -> "Fastest"
                route.intersectingSituations.any { it.type == SituationType.ROADWORKS } -> "Roadworks"
                route.intersectingSituations.isEmpty() -> "Avoids Roadworks"
                else -> "Alternative"
            }
            route.copy(tag = tag)
        }
    }

    private fun buildSyntheticRoute(
        id: String,
        label: String,
        tag: String,
        geometry: List<GeoPoint>,
        distanceMeters: Double,
        durationSeconds: Double,
        destinationName: String,
        midRoadName: String,
        secondaryRoadName: String
    ): NavRoute {
        val quarter = geometry.size / 4
        val half = geometry.size / 2
        val threeQuarter = (geometry.size * 3) / 4

        val s0Geo = geometry.subList(0, (quarter + 1).coerceAtMost(geometry.size))
        val s1Geo = geometry.subList(quarter, (half + 1).coerceAtMost(geometry.size))
        val s2Geo = geometry.subList(half, (threeQuarter + 1).coerceAtMost(geometry.size))
        val s3Geo = geometry.subList(threeQuarter, geometry.size)

        val steps = listOf(
            RouteStep(
                index = 0,
                instruction = "Head toward $midRoadName",
                roadName = midRoadName,
                towardsRoad = secondaryRoadName,
                maneuver = ManeuverType.DEPART,
                distanceMeters = distanceMeters * 0.25,
                durationSeconds = durationSeconds * 0.25,
                startLocation = s0Geo.first(),
                geometry = s0Geo
            ),
            RouteStep(
                index = 1,
                instruction = "At the roundabout, take the 2nd exit onto $secondaryRoadName",
                roadName = secondaryRoadName,
                towardsRoad = "York",
                maneuver = ManeuverType.ROUNDABOUT,
                roundaboutExit = 2,
                distanceMeters = distanceMeters * 0.25,
                durationSeconds = durationSeconds * 0.25,
                startLocation = s1Geo.first(),
                geometry = s1Geo
            ),
            RouteStep(
                index = 2,
                instruction = "Turn slight left toward $destinationName",
                roadName = secondaryRoadName,
                towardsRoad = destinationName,
                maneuver = ManeuverType.SLIGHT_LEFT,
                distanceMeters = distanceMeters * 0.25,
                durationSeconds = durationSeconds * 0.25,
                startLocation = s2Geo.first(),
                geometry = s2Geo
            ),
            RouteStep(
                index = 3,
                instruction = "Arrive at $destinationName",
                roadName = destinationName,
                maneuver = ManeuverType.ARRIVE,
                distanceMeters = distanceMeters * 0.25,
                durationSeconds = durationSeconds * 0.25,
                startLocation = s3Geo.first(),
                geometry = s3Geo
            )
        )

        return NavRoute(
            id = id,
            label = label,
            tag = tag,
            geometry = geometry,
            steps = steps,
            distanceMeters = distanceMeters,
            durationSeconds = durationSeconds
        )
    }

    private fun densifyPolyline(waypoints: List<GeoPoint>, stepsPerSegment: Int): List<GeoPoint> {
        if (waypoints.size < 2) return waypoints
        val out = ArrayList<GeoPoint>((waypoints.size - 1) * stepsPerSegment + 1)
        for (i in 0 until waypoints.lastIndex) {
            val a = waypoints[i]
            val b = waypoints[i + 1]
            for (step in 0 until stepsPerSegment) {
                out.add(GeoMath.interpolatePoint(a, b, step.toFloat() / stepsPerSegment))
            }
        }
        out.add(waypoints.last())
        return out
    }
}
