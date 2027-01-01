package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.ManeuverType
import com.clearway.nav.domain.NavRoute
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.RouteStep
import com.clearway.nav.domain.RouteTrafficAnalyzer
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.max

/**
 * Pure-Kotlin A* turn-by-turn router operating directly over a cached [LocalRoadGraph].
 * Supports heading-aware start matching, one-way obedience, closure hard-avoidance,
 * roadwork/congestion delay penalties, alternative route generation, and step synthesis.
 */
object OnDeviceRouter {
    private const val MAX_SPEED_HEURISTIC_MPS = 33.5 // ~75 mph admissible upper bound
    private const val MPH_TO_MPS = 0.44704
    private const val CLOSURE_PENALTY_SECONDS = 10_000.0
    private const val MAX_EXPANDED_STATES = 25_000

    /**
     * Computes up to [maxAlternatives] turn-by-turn [NavRoute]s entirely on-device between
     * [origin] and [destination] on [graph].
     */
    fun route(
        graph: LocalRoadGraph,
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String = "Destination",
        situations: List<RoadSituation> = emptyList(),
        originBearing: Float? = null,
        maxAlternatives: Int = 2
    ): List<NavRoute> {
        if (graph.edges.isEmpty()) return emptyList()

        val startCandidates = graph.findCandidateEdges(origin, maxDistanceMeters = 160.0)
        val endCandidates = graph.findCandidateEdges(destination, maxDistanceMeters = 160.0)
        if (startCandidates.isEmpty() || endCandidates.isEmpty()) return emptyList()

        val endEdgeIds = endCandidates.map { it.edge.id }.toSet()
        val endNodeIds = endCandidates.map { it.edge.toNodeId }.toSet() +
            endCandidates.map { it.edge.fromNodeId }.toSet()

        val edgeSituationPenalties = computeEdgePenalties(graph.edges, situations)
        val results = ArrayList<NavRoute>()
        val discouragedEdgeIds = HashSet<String>()

        for (attempt in 0 until maxAlternatives.coerceAtLeast(1)) {
            val path = findBestPath(
                graph = graph,
                origin = origin,
                destination = destination,
                startCandidates = startCandidates,
                endEdgeIds = endEdgeIds,
                endNodeIds = endNodeIds,
                originBearing = originBearing,
                edgePenalties = edgeSituationPenalties,
                discouragedEdgeIds = discouragedEdgeIds
            ) ?: break

            val built = buildNavRoute(
                id = "local_route_$attempt",
                edgePath = path,
                origin = origin,
                destination = destination,
                destinationName = destinationName,
                situations = situations,
                isPrimary = attempt == 0
            ) ?: break

            // Skip identical duplicate route geometries on alternative attempts.
            val signature = path.joinToString("|") { it.wayId.toString() }
            if (results.none { r -> r.id == built.id || r.geometry == built.geometry } &&
                (attempt == 0 || !isNearDuplicate(results.first(), built))
            ) {
                results.add(built)
            } else if (attempt > 0 && signature.isNotEmpty()) {
                // Keep searching stopped if no meaningfully different alternative exists
                break
            }

            // Discourage interior edges of the winning route to uncover distinct bypass alternatives.
            if (path.size >= 3) {
                for (i in 1 until path.lastIndex) {
                    discouragedEdgeIds.add(path[i].id)
                }
            } else {
                path.forEach { discouragedEdgeIds.add(it.id) }
            }
        }

        if (results.size <= 1) return results

        val primaryHasRoadworks = results.first().intersectingSituations.any {
            it.type == SituationType.ROADWORKS || it.type == SituationType.CLOSURE
        }
        return results.mapIndexed { idx, navRoute ->
            val tag = when {
                idx == 0 && navRoute.intersectingSituations.isEmpty() -> "Fastest · On-Device"
                idx == 0 -> "Fastest · On-Device"
                primaryHasRoadworks && navRoute.intersectingSituations.isEmpty() -> "Avoids Roadworks"
                navRoute.intersectingSituations.isEmpty() -> "Clear · On-Device"
                else -> "Alternative · On-Device"
            }
            navRoute.copy(tag = tag)
        }
    }

    private data class SearchNode(
        val edge: RoadEdge,
        val gCost: Double,
        val fCost: Double,
        val parent: SearchNode?
    ) : Comparable<SearchNode> {
        override fun compareTo(other: SearchNode): Int = fCost.compareTo(other.fCost)
    }

    private fun findBestPath(
        graph: LocalRoadGraph,
        origin: GeoPoint,
        destination: GeoPoint,
        startCandidates: List<EdgeProjection>,
        endEdgeIds: Set<String>,
        endNodeIds: Set<Long>,
        originBearing: Float?,
        edgePenalties: Map<String, Double>,
        discouragedEdgeIds: Set<String>
    ): List<RoadEdge>? {
        val openSet = PriorityQueue<SearchNode>()
        val bestCost = HashMap<String, Double>()

        for (cand in startCandidates) {
            val edge = cand.edge
            val headingPenalty = if (originBearing != null) {
                val diff = angleDiff(originBearing, cand.segmentBearingDegrees)
                when {
                    edge.oneWay && diff > 105f -> 180.0
                    diff > 120f -> 40.0
                    diff > 70f -> 16.0
                    else -> diff * 0.12
                }
            } else {
                0.0
            }
            val startSnapPenalty = cand.distanceMeters * 0.35
            val remainMeters = max(0.0, edge.lengthMeters - cand.distanceAlongEdgeMeters)
            val edgeBaseCost = travelSeconds(edge, remainMeters) + (edgePenalties[edge.id] ?: 0.0)
            val discourage = if (edge.id in discouragedEdgeIds) 120.0 else 0.0
            val g = startSnapPenalty + headingPenalty + edgeBaseCost + discourage
            val h = GeoMath.distanceMeters(edge.geometry.last(), destination) / MAX_SPEED_HEURISTIC_MPS
            if (g < (bestCost[edge.id] ?: Double.POSITIVE_INFINITY)) {
                bestCost[edge.id] = g
                openSet.add(SearchNode(edge, g, g + h, null))
            }
        }

        var expanded = 0
        while (openSet.isNotEmpty() && expanded < MAX_EXPANDED_STATES) {
            val current = openSet.poll() ?: break
            expanded++

            if (current.gCost > (bestCost[current.edge.id] ?: Double.POSITIVE_INFINITY) + 1e-6) {
                continue
            }

            if (current.edge.id in endEdgeIds || current.edge.toNodeId in endNodeIds) {
                return reconstruct(current)
            }

            val nextEdges = graph.outgoingEdges(current.edge.toNodeId)
            for (next in nextEdges) {
                // Prevent trivial immediate backtracking onto the reverse edge unless dead-end.
                val isImmediateUturn = next.wayId == current.edge.wayId &&
                    next.fromNodeId == current.edge.toNodeId &&
                    next.toNodeId == current.edge.fromNodeId
                if (isImmediateUturn && nextEdges.size > 1) continue

                val turnPenalty = computeTurnPenalty(current.edge, next)
                val situationPenalty = edgePenalties[next.id] ?: 0.0
                val discouragePenalty = if (next.id in discouragedEdgeIds) {
                    max(60.0, travelSeconds(next, next.lengthMeters) * 2.5)
                } else {
                    0.0
                }
                val newG = current.gCost + travelSeconds(next, next.lengthMeters) +
                    turnPenalty + situationPenalty + discouragePenalty

                if (newG < (bestCost[next.id] ?: Double.POSITIVE_INFINITY)) {
                    bestCost[next.id] = newG
                    val h = GeoMath.distanceMeters(next.geometry.last(), destination) / MAX_SPEED_HEURISTIC_MPS
                    openSet.add(SearchNode(next, newG, newG + h, current))
                }
            }
        }

        // Prevent unused warning on origin if future snap adjustment is needed.
        if (origin.lat.isNaN()) return null
        return null
    }

    private fun reconstruct(node: SearchNode): List<RoadEdge> {
        val list = ArrayList<RoadEdge>()
        var cur: SearchNode? = node
        while (cur != null) {
            list.add(cur.edge)
            cur = cur.parent
        }
        list.reverse()
        return list
    }

    private fun travelSeconds(edge: RoadEdge, lengthMeters: Double): Double {
        val speedMps = (edge.maxSpeedMph.coerceIn(10, 70) * MPH_TO_MPS)
        val classFactor = when (edge.highwayClass) {
            "motorway", "motorway_link" -> 0.96
            "trunk", "trunk_link" -> 1.00
            "primary", "primary_link" -> 1.08
            "secondary", "secondary_link" -> 1.15
            "tertiary", "tertiary_link" -> 1.22
            "residential", "unclassified" -> 1.32
            "living_street", "service" -> 1.65
            else -> 1.25
        }
        return (lengthMeters / speedMps) * classFactor
    }

    private fun computeTurnPenalty(from: RoadEdge, to: RoadEdge): Double {
        if (from.wayId == to.wayId) return 0.0
        val inBearing = edgeEndBearing(from)
        val outBearing = to.bearingDegrees
        val diff = angleDiff(inBearing, outBearing)
        return when {
            to.isRoundabout && !from.isRoundabout -> 4.0
            diff < 25f -> 1.5
            diff < 65f -> 5.0
            diff < 120f -> 9.0
            else -> 18.0
        }
    }

    private fun computeEdgePenalties(
        edges: List<RoadEdge>,
        situations: List<RoadSituation>
    ): Map<String, Double> {
        if (situations.isEmpty()) return emptyMap()
        val penalties = HashMap<String, Double>()
        for (edge in edges) {
            var extra = 0.0
            for (sit in situations) {
                val threshold = max(65.0, sit.radiusMeters * 0.55)
                val proj = GeoMath.distanceToPolylineMeters(sit.location, edge.geometry)
                if (proj.distanceMeters <= threshold) {
                    extra += when (sit.type) {
                        SituationType.CLOSURE -> CLOSURE_PENALTY_SECONDS
                        SituationType.ROADWORKS -> max(120.0, sit.delayMinutes * 60.0)
                        SituationType.ACCIDENT -> max(180.0, sit.delayMinutes * 60.0)
                        SituationType.CONGESTION -> max(60.0, sit.delayMinutes * 60.0)
                        SituationType.HAZARD -> when (sit.severity) {
                            Severity.CRITICAL -> 240.0
                            Severity.HIGH -> 120.0
                            else -> 45.0
                        }
                    }
                }
            }
            if (extra > 0.0) penalties[edge.id] = extra
        }
        return penalties
    }

    private fun buildNavRoute(
        id: String,
        edgePath: List<RoadEdge>,
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        situations: List<RoadSituation>,
        isPrimary: Boolean
    ): NavRoute? {
        if (edgePath.isEmpty()) return null

        val fullGeometry = ArrayList<GeoPoint>()
        for (edge in edgePath) {
            for (pt in edge.geometry) {
                if (fullGeometry.isEmpty() || fullGeometry.last() != pt) {
                    fullGeometry.add(pt)
                }
            }
        }
        if (fullGeometry.size < 2) return null

        val totalDistance = edgePath.sumOf { it.lengthMeters }
        val totalDuration = edgePath.sumOf { travelSeconds(it, it.lengthMeters) }
        val steps = buildSteps(edgePath, destinationName)
        val primaryRoad = edgePath
            .firstOrNull { it.roadName.isNotBlank() }
            ?.roadName
            ?: "Local Roads"

        val baseRoute = NavRoute(
            id = id,
            label = "Via $primaryRoad",
            tag = if (isPrimary) "Fastest · On-Device" else "Alternative · On-Device",
            geometry = fullGeometry,
            steps = steps,
            distanceMeters = totalDistance,
            durationSeconds = totalDuration
        )
        return RouteTrafficAnalyzer.analyzeRoute(baseRoute, situations)
    }

    private fun buildSteps(edgePath: List<RoadEdge>, destinationName: String): List<RouteStep> {
        val steps = ArrayList<RouteStep>()
        var idx = 0
        var i = 0

        while (i < edgePath.size) {
            val startEdge = edgePath[i]
            val groupName = startEdge.roadName.ifBlank { startEdge.highwayClass.replace('_', ' ') }
            val groupPoints = ArrayList<GeoPoint>()
            var groupDist = 0.0
            var groupDur = 0.0
            var j = i

            if (startEdge.isRoundabout) {
                while (j < edgePath.size && edgePath[j].isRoundabout) {
                    appendPoints(groupPoints, edgePath[j].geometry)
                    groupDist += edgePath[j].lengthMeters
                    groupDur += travelSeconds(edgePath[j], edgePath[j].lengthMeters)
                    j++
                }
                val exitEdge = edgePath.getOrNull(j)
                val exitRoad = exitEdge?.roadName?.takeIf { it.isNotBlank() } ?: destinationName
                val exitNum = (j - i).coerceIn(1, 5)
                steps.add(
                    RouteStep(
                        index = idx++,
                        instruction = "At roundabout, take ${ordinal(exitNum)} exit onto $exitRoad",
                        roadName = exitRoad,
                        towardsRoad = exitEdge?.roadName?.takeIf { it.isNotBlank() },
                        maneuver = ManeuverType.ROUNDABOUT,
                        roundaboutExit = exitNum,
                        distanceMeters = groupDist,
                        durationSeconds = groupDur,
                        startLocation = groupPoints.first(),
                        geometry = groupPoints
                    )
                )
                i = j
                continue
            }

            while (j < edgePath.size &&
                !edgePath[j].isRoundabout &&
                (edgePath[j].roadName.ifBlank { edgePath[j].highwayClass.replace('_', ' ') }) == groupName
            ) {
                appendPoints(groupPoints, edgePath[j].geometry)
                groupDist += edgePath[j].lengthMeters
                groupDur += travelSeconds(edgePath[j], edgePath[j].lengthMeters)
                j++
            }

            val prevEdge = if (i > 0) edgePath[i - 1] else null
            val nextEdge = edgePath.getOrNull(j)
            val maneuver = when {
                prevEdge == null -> ManeuverType.DEPART
                else -> classifyTurn(edgeEndBearing(prevEdge), startEdge.bearingDegrees)
            }
            val roadDisplay = startEdge.roadName.ifBlank { groupName }
            val instruction = when (maneuver) {
                ManeuverType.DEPART -> "Head toward $roadDisplay"
                ManeuverType.STRAIGHT -> "Continue on $roadDisplay"
                ManeuverType.SLIGHT_RIGHT -> "Keep slight right onto $roadDisplay"
                ManeuverType.RIGHT -> "Turn right onto $roadDisplay"
                ManeuverType.SHARP_RIGHT -> "Turn sharp right onto $roadDisplay"
                ManeuverType.SLIGHT_LEFT -> "Keep slight left onto $roadDisplay"
                ManeuverType.LEFT -> "Turn left onto $roadDisplay"
                ManeuverType.SHARP_LEFT -> "Turn sharp left onto $roadDisplay"
                ManeuverType.UTURN -> "Make a U-turn onto $roadDisplay"
                ManeuverType.ROUNDABOUT -> "Enter roundabout onto $roadDisplay"
                ManeuverType.MERGE -> "Merge onto $roadDisplay"
                ManeuverType.ARRIVE -> "Arrive at $destinationName"
            }

            steps.add(
                RouteStep(
                    index = idx++,
                    instruction = instruction,
                    roadName = roadDisplay,
                    towardsRoad = nextEdge?.roadName?.takeIf { it.isNotBlank() && it != roadDisplay },
                    maneuver = maneuver,
                    distanceMeters = groupDist,
                    durationSeconds = groupDur,
                    startLocation = groupPoints.first(),
                    geometry = groupPoints
                )
            )
            i = j
        }

        val lastPoint = edgePath.last().geometry.last()
        steps.add(
            RouteStep(
                index = idx,
                instruction = "Arrive at $destinationName",
                roadName = destinationName,
                maneuver = ManeuverType.ARRIVE,
                distanceMeters = 0.0,
                durationSeconds = 0.0,
                startLocation = lastPoint,
                geometry = listOf(lastPoint)
            )
        )
        return steps
    }

    internal fun classifyTurn(inBearing: Float, outBearing: Float): ManeuverType {
        val signed = signedAngleDiff(inBearing, outBearing)
        val absDiff = abs(signed)
        return when {
            absDiff < 22f -> ManeuverType.STRAIGHT
            absDiff > 150f -> ManeuverType.UTURN
            signed > 0f && absDiff < 55f -> ManeuverType.SLIGHT_RIGHT
            signed > 0f && absDiff < 120f -> ManeuverType.RIGHT
            signed > 0f -> ManeuverType.SHARP_RIGHT
            absDiff < 55f -> ManeuverType.SLIGHT_LEFT
            absDiff < 120f -> ManeuverType.LEFT
            else -> ManeuverType.SHARP_LEFT
        }
    }

    private fun isNearDuplicate(a: NavRoute, b: NavRoute): Boolean {
        val aSet = a.geometry.map { "${"%.4f".format(it.lat)},${"%.4f".format(it.lon)}" }.toSet()
        val bList = b.geometry.map { "${"%.4f".format(it.lat)},${"%.4f".format(it.lon)}" }
        if (bList.isEmpty()) return true
        val overlap = bList.count { it in aSet }.toDouble() / bList.size
        return overlap > 0.90
    }

    private fun appendPoints(target: MutableList<GeoPoint>, incoming: List<GeoPoint>) {
        for (pt in incoming) {
            if (target.isEmpty() || target.last() != pt) target.add(pt)
        }
    }

    private fun edgeEndBearing(edge: RoadEdge): Float =
        if (edge.geometry.size >= 2) {
            GeoMath.bearingDegrees(edge.geometry[edge.geometry.lastIndex - 1], edge.geometry.last())
        } else {
            edge.bearingDegrees
        }

    private fun signedAngleDiff(from: Float, to: Float): Float {
        var delta = GeoMath.normalizeAngle(to) - GeoMath.normalizeAngle(from)
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    private fun angleDiff(a: Float, b: Float): Float = abs(signedAngleDiff(a, b))

    private fun ordinal(n: Int): String = when {
        n % 100 in 11..13 -> "${n}th"
        n % 10 == 1 -> "${n}st"
        n % 10 == 2 -> "${n}nd"
        n % 10 == 3 -> "${n}rd"
        else -> "${n}th"
    }
}
