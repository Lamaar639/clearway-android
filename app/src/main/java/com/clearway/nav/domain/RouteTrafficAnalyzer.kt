package com.clearway.nav.domain

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Intersects active [RoadSituation]s with candidate [NavRoute] geometries to produce
 * contiguous colored [TrafficSegment] overlays, realistic delay estimates, and proactive
 * [RerouteOffer] proposals.
 */
object RouteTrafficAnalyzer {
    private const val DEFAULT_PROXIMITY_METERS = 95.0
    private const val MIN_REROUTE_TIME_SAVED_SECONDS = 120.0

    /**
     * Returns an enriched copy of [route] containing intersecting situations,
     * contiguous traffic segments, and estimated delay seconds.
     */
    fun analyzeRoute(
        route: NavRoute,
        situations: List<RoadSituation>,
        proximityThresholdMeters: Double = DEFAULT_PROXIMITY_METERS
    ): NavRoute {
        if (route.geometry.size < 2 || situations.isEmpty()) {
            return route.copy(
                delaySeconds = 0.0,
                trafficSegments = emptyList(),
                intersectingSituations = emptyList()
            )
        }

        val perVertexSeverity = arrayOfNulls<Severity>(route.geometry.size)
        val intersecting = ArrayList<RoadSituation>()
        var totalDelaySeconds = 0.0

        for (situation in situations) {
            val effectiveThreshold = max(proximityThresholdMeters, situation.radiusMeters * 0.45)
            val hitsVertex = BooleanArray(route.geometry.size)
            var matched = false

            // First check direct distance to route geometry from situation center.
            val centerProj = GeoMath.distanceToPolylineMeters(situation.location, route.geometry)
            if (centerProj.distanceMeters <= effectiveThreshold) {
                matched = true
            }

            // Also check vertices within the situation's radius or near its affected segment.
            for (i in route.geometry.indices) {
                val pt = route.geometry[i]
                val distToCenter = GeoMath.distanceMeters(pt, situation.location)
                val nearSegment = situation.affectedSegment.size >= 2 &&
                    GeoMath.distanceToPolylineMeters(pt, situation.affectedSegment).distanceMeters <= proximityThresholdMeters
                if (distToCenter <= situation.radiusMeters || nearSegment) {
                    hitsVertex[i] = true
                    matched = true
                    val existing = perVertexSeverity[i]
                    if (existing == null || situation.severity.ordinal > existing.ordinal) {
                        perVertexSeverity[i] = situation.severity
                    }
                }
            }

            // Ensure even narrow intersections light up the nearest segment on the route.
            if (matched && hitsVertex.none { it } && centerProj.segmentIndex >= 0) {
                val a = centerProj.segmentIndex.coerceIn(0, route.geometry.lastIndex)
                val b = (a + 1).coerceIn(0, route.geometry.lastIndex)
                for (idx in listOf(a, b)) {
                    val existing = perVertexSeverity[idx]
                    if (existing == null || situation.severity.ordinal > existing.ordinal) {
                        perVertexSeverity[idx] = situation.severity
                    }
                }
            }

            if (matched) {
                intersecting.add(situation)
                totalDelaySeconds += if (situation.delayMinutes > 0) {
                    situation.delayMinutes * 60.0
                } else {
                    when (situation.severity) {
                        Severity.LOW -> 30.0
                        Severity.MODERATE -> 90.0
                        Severity.HIGH -> 180.0
                        Severity.CRITICAL -> 360.0
                    }
                }
            }
        }

        val segments = buildContiguousSegments(route.geometry, perVertexSeverity)
        return route.copy(
            delaySeconds = totalDelaySeconds,
            trafficSegments = segments,
            intersectingSituations = intersecting
        )
    }

    /**
     * Evaluates whether an alternative route should be offered mid-drive or in preview.
     * Triggers when an alternative saves >= 2 minutes OR avoids a HIGH/CRITICAL roadwork/closure.
     */
    fun evaluateRerouteOffer(
        currentRoute: NavRoute,
        alternatives: List<NavRoute>,
        situations: List<RoadSituation>
    ): RerouteOffer? {
        val analyzedCurrent = if (currentRoute.intersectingSituations.isEmpty() && situations.isNotEmpty()) {
            analyzeRoute(currentRoute, situations)
        } else {
            currentRoute
        }
        val currentTotal = analyzedCurrent.durationSeconds + analyzedCurrent.delaySeconds
        val severeCurrent = analyzedCurrent.intersectingSituations
            .filter {
                (it.severity == Severity.HIGH || it.severity == Severity.CRITICAL) &&
                    (it.type == SituationType.ROADWORKS || it.type == SituationType.CLOSURE || it.type == SituationType.ACCIDENT || it.type == SituationType.CONGESTION)
            }
            .maxByOrNull { it.severity.ordinal * 100 + it.delayMinutes }

        var bestCandidate: NavRoute? = null
        var bestScore = Double.NEGATIVE_INFINITY
        var bestSavedSeconds = 0.0
        var avoidedSituation: RoadSituation? = null

        for (rawAlt in alternatives) {
            if (rawAlt.id == currentRoute.id) continue
            val alt = if (rawAlt.intersectingSituations.isEmpty() && situations.isNotEmpty()) {
                analyzeRoute(rawAlt, situations)
            } else {
                rawAlt
            }
            val altTotal = alt.durationSeconds + alt.delaySeconds
            val savedSeconds = currentTotal - altTotal
            val altIds = alt.intersectingSituations.map { it.id }.toSet()
            val avoidsSevere = severeCurrent != null && severeCurrent.id !in altIds

            if (savedSeconds >= MIN_REROUTE_TIME_SAVED_SECONDS || (avoidsSevere && savedSeconds >= -90.0)) {
                val score = savedSeconds + if (avoidsSevere) 240.0 else 0.0
                if (score > bestScore) {
                    bestScore = score
                    bestCandidate = alt
                    bestSavedSeconds = savedSeconds
                    avoidedSituation = if (avoidsSevere) severeCurrent else null
                }
            }
        }

        val chosen = bestCandidate ?: return null
        val triggerSituation = avoidedSituation
            ?: severeCurrent
            ?: analyzedCurrent.intersectingSituations.firstOrNull()
        val timeSavedMinutes = (bestSavedSeconds / 60.0).roundToInt().coerceAtLeast(
            if (avoidedSituation != null) max(2, avoidedSituation.delayMinutes) else 2
        )
        val badgeType = triggerSituation?.type ?: SituationType.CONGESTION
        val affectedRoad = triggerSituation?.roadName ?: "route ahead"
        val badgeText = when (badgeType) {
            SituationType.ROADWORKS -> "Avoids Roadworks"
            SituationType.CLOSURE -> "Avoids Closure"
            SituationType.ACCIDENT -> "Avoids Incident"
            SituationType.CONGESTION -> "Saves $timeSavedMinutes min"
            SituationType.HAZARD -> "Avoids Hazard"
        }
        val headline = if (avoidedSituation != null) {
            "Faster route avoids ${avoidedSituation.roadName}"
        } else {
            "Save $timeSavedMinutes min via ${chosen.label}"
        }

        return RerouteOffer(
            id = "reroute_${chosen.id}_${triggerSituation?.id ?: "time"}",
            headline = headline,
            badgeText = badgeText,
            badgeType = badgeType,
            timeSavedMinutes = timeSavedMinutes,
            distanceDeltaMeters = chosen.distanceMeters - currentRoute.distanceMeters,
            affectedRoad = affectedRoad,
            alternateRoute = chosen,
            expiresInSeconds = 15
        )
    }

    private fun buildContiguousSegments(
        geometry: List<GeoPoint>,
        vertexSeverities: Array<Severity?>
    ): List<TrafficSegment> {
        val segments = ArrayList<TrafficSegment>()
        var i = 0
        while (i < geometry.size) {
            val sev = vertexSeverities[i]
            if (sev == null || sev == Severity.LOW) {
                i++
                continue
            }
            val start = i
            var end = i
            while (end + 1 < geometry.size && vertexSeverities[end + 1] == sev) {
                end++
            }
            // Include one neighboring vertex if single-point hit so Polyline renders visibly.
            val polyStart = if (end == start && start > 0) start - 1 else start
            val polyEnd = if (end == start && end < geometry.lastIndex) end + 1 else end
            segments.add(
                TrafficSegment(
                    startIndex = polyStart,
                    endIndex = polyEnd,
                    severity = sev,
                    points = geometry.subList(polyStart, polyEnd + 1).toList()
                )
            )
            i = end + 1
        }
        return segments
    }
}
