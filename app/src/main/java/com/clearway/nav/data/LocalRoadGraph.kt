package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Graph vertex representing an OSM road node in WGS84 coordinates.
 */
@Serializable
data class RoadNode(
    val id: Long,
    val lat: Double,
    val lon: Double
)

/**
 * Directed navigable road segment between two OSM intersection/endpoint nodes.
 */
@Serializable
data class RoadEdge(
    val id: String,
    val wayId: Long,
    val fromNodeId: Long,
    val toNodeId: Long,
    val roadName: String,
    val highwayClass: String,
    val maxSpeedMph: Int,
    val oneWay: Boolean,
    val isRoundabout: Boolean,
    val lengthMeters: Double,
    val bearingDegrees: Float,
    val geometry: List<GeoPoint>
)

/**
 * Result of projecting a coordinate onto a candidate [RoadEdge].
 */
data class EdgeProjection(
    val edge: RoadEdge,
    val snappedPoint: GeoPoint,
    val distanceMeters: Double,
    val distanceAlongEdgeMeters: Double,
    val segmentBearingDegrees: Float
)

/**
 * Lightweight in-memory directed road graph indexed on a ~500m spatial grid for
 * instant offline heading-aware snapping and pure-Kotlin A* routing.
 */
class LocalRoadGraph(
    val nodes: Map<Long, RoadNode>,
    val edges: List<RoadEdge>
) {
    private val outgoingMap: Map<Long, List<RoadEdge>> = edges.groupBy { it.fromNodeId }
    private val spatialGrid: Map<Long, List<RoadEdge>> = buildSpatialGrid(edges)

    /** Directed edges originating at [nodeId]. */
    fun outgoingEdges(nodeId: Long): List<RoadEdge> = outgoingMap[nodeId].orEmpty()

    /**
     * Finds all road edges within [maxDistanceMeters] of [point], sorted nearest-first.
     */
    fun findCandidateEdges(
        point: GeoPoint,
        maxDistanceMeters: Double = 65.0
    ): List<EdgeProjection> {
        if (edges.isEmpty()) return emptyList()
        val latRadiusCells = max(1, ((maxDistanceMeters / 111_000.0) * GRID_SCALE).toInt() + 1)
        val cosLat = kotlin.math.cos(Math.toRadians(point.lat)).coerceAtLeast(0.1)
        val lonRadiusCells = max(1, ((maxDistanceMeters / (111_000.0 * cosLat)) * GRID_SCALE).toInt() + 1)

        val centerRow = cellCoord(point.lat)
        val centerCol = cellCoord(point.lon)

        val seenIds = HashSet<String>()
        val results = ArrayList<EdgeProjection>()

        for (row in (centerRow - latRadiusCells)..(centerRow + latRadiusCells)) {
            for (col in (centerCol - lonRadiusCells)..(centerCol + lonRadiusCells)) {
                val cellEdges = spatialGrid[packCell(row, col)] ?: continue
                for (edge in cellEdges) {
                    if (!seenIds.add(edge.id)) continue
                    val proj = GeoMath.distanceToPolylineMeters(point, edge.geometry)
                    if (proj.distanceMeters <= maxDistanceMeters) {
                        val segBearing = if (edge.geometry.size >= 2 && proj.segmentIndex >= 0) {
                            val idx = proj.segmentIndex.coerceIn(0, edge.geometry.lastIndex - 1)
                            GeoMath.bearingDegrees(edge.geometry[idx], edge.geometry[idx + 1])
                        } else {
                            edge.bearingDegrees
                        }
                        results.add(
                            EdgeProjection(
                                edge = edge,
                                snappedPoint = proj.projectedPoint,
                                distanceMeters = proj.distanceMeters,
                                distanceAlongEdgeMeters = proj.distanceAlongMeters,
                                segmentBearingDegrees = segBearing
                            )
                        )
                    }
                }
            }
        }

        results.sortBy { it.distanceMeters }
        return results
    }

    /**
     * Checks via directed BFS whether [edgeB] is legally reachable from [edgeA]'s end node
     * within [maxHops] junction hops (or shares the same OSM wayId).
     */
    fun areConnected(edgeA: RoadEdge, edgeB: RoadEdge, maxHops: Int = 2): Boolean {
        if (edgeA.id == edgeB.id || edgeA.wayId == edgeB.wayId) return true
        if (edgeA.toNodeId == edgeB.fromNodeId) return true
        if (maxHops <= 0) return false

        val visitedNodes = HashSet<Long>()
        val queue = ArrayDeque<Pair<Long, Int>>()
        visitedNodes.add(edgeA.toNodeId)
        queue.addLast(edgeA.toNodeId to 0)

        while (queue.isNotEmpty()) {
            val (nodeId, depth) = queue.removeFirst()
            if (depth >= maxHops) continue
            val nextEdges = outgoingMap[nodeId] ?: continue
            for (next in nextEdges) {
                if (next.id == edgeB.id || next.fromNodeId == edgeB.fromNodeId || next.wayId == edgeB.wayId) {
                    return true
                }
                if (depth + 1 < maxHops && visitedNodes.add(next.toNodeId)) {
                    queue.addLast(next.toNodeId to (depth + 1))
                }
            }
        }
        return false
    }

    /**
     * Returns true if at least one road edge passes within [maxDistanceMeters] of [point].
     */
    fun isCovered(point: GeoPoint, maxDistanceMeters: Double = 140.0): Boolean =
        findCandidateEdges(point, maxDistanceMeters).isNotEmpty()

    /**
     * Merges [other] into this graph, deduplicating nodes by ID and directed edges by ID.
     */
    fun merge(other: LocalRoadGraph): LocalRoadGraph {
        if (edges.isEmpty()) return other
        if (other.edges.isEmpty()) return this

        val mergedNodes = LinkedHashMap<Long, RoadNode>(nodes.size + other.nodes.size)
        mergedNodes.putAll(nodes)
        mergedNodes.putAll(other.nodes)

        val mergedEdges = LinkedHashMap<String, RoadEdge>(edges.size + other.edges.size)
        edges.forEach { mergedEdges[it.id] = it }
        other.edges.forEach { mergedEdges[it.id] = it }

        return LocalRoadGraph(mergedNodes, mergedEdges.values.toList())
    }

    private fun buildSpatialGrid(edgeList: List<RoadEdge>): Map<Long, List<RoadEdge>> {
        if (edgeList.isEmpty()) return emptyMap()
        val grid = HashMap<Long, MutableList<RoadEdge>>()
        for (edge in edgeList) {
            if (edge.geometry.isEmpty()) continue
            var minRow = Int.MAX_VALUE
            var maxRow = Int.MIN_VALUE
            var minCol = Int.MAX_VALUE
            var maxCol = Int.MIN_VALUE
            for (pt in edge.geometry) {
                val r = cellCoord(pt.lat)
                val c = cellCoord(pt.lon)
                minRow = min(minRow, r)
                maxRow = max(maxRow, r)
                minCol = min(minCol, c)
                maxCol = max(maxCol, c)
            }
            // Guard against degenerate huge bounding boxes
            if ((maxRow - minRow) * (maxCol - minCol) > 64) {
                for (pt in edge.geometry) {
                    val key = packCell(cellCoord(pt.lat), cellCoord(pt.lon))
                    grid.getOrPut(key) { ArrayList(4) }.add(edge)
                }
            } else {
                for (r in minRow..maxRow) {
                    for (c in minCol..maxCol) {
                        grid.getOrPut(packCell(r, c)) { ArrayList(4) }.add(edge)
                    }
                }
            }
        }
        return grid
    }

    private fun cellCoord(deg: Double): Int = floor(deg * GRID_SCALE).toInt()

    private fun packCell(row: Int, col: Int): Long =
        (row.toLong() shl 32) xor (col.toLong() and 0xFFFFFFFFL)

    companion object {
        private const val GRID_SCALE = 200.0 // ~0.005 deg (~550 m latitude)
        val EMPTY = LocalRoadGraph(emptyMap(), emptyList())
    }
}
