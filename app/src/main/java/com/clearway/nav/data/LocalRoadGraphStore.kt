package com.clearway.nav.data

import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max

/**
 * Shared public Overpass API mirrors tried sequentially when an endpoint times out or rate-limits.
 */
val OVERPASS_MIRRORS: List<String> = listOf(
    "https://overpass-api.de/api/interpreter",
    "https://overpass.kumi.systems/api/interpreter",
    "https://lz4.overpass-api.de/api/interpreter"
)

/**
 * Posts an Overpass QL query across [OVERPASS_MIRRORS] until one returns a successful response.
 */
internal suspend fun postOverpassWithFailover(
    query: String,
    fetchPostForm: suspend (String, Map<String, String>) -> Result<String>
): Result<String> {
    var lastError: Throwable? = null
    for (mirror in OVERPASS_MIRRORS) {
        val result = fetchPostForm(mirror, mapOf("data" to query))
        if (result.isSuccess && !result.getOrNull().isNullOrBlank()) {
            return result
        }
        lastError = result.exceptionOrNull()
    }
    return Result.failure(lastError ?: IOException("All Overpass mirrors failed"))
}

@Serializable
private data class PersistedRoadGraphTile(
    val nodes: List<RoadNode>,
    val edges: List<RoadEdge>
)

/**
 * Downloads, parses, persists, and merges compact OSM road graph tiles (`road_graph_tiles`)
 * for instant offline road snapping and pure-Kotlin on-device A* routing.
 */
class LocalRoadGraphStore(
    private val fetchPostForm: suspend (String, Map<String, String>) -> Result<String> = { url, form ->
        NetworkClient.postForm(url, form)
    },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    @Volatile
    private var mergedGraph: LocalRoadGraph = LocalRoadGraph.EMPTY

    /** Current in-memory merged [LocalRoadGraph]. */
    fun currentGraph(): LocalRoadGraph = mergedGraph

    /**
     * Rehydrates all persisted `"road_graph_tiles"` from [offlineCache] into memory.
     * Safe to run completely offline at app startup.
     */
    fun loadCachedTiles(): LocalRoadGraph {
        var combined = LocalRoadGraph.EMPTY
        for (raw in offlineCache.listPayloads(NS_ROAD_GRAPH_TILES)) {
            val tile = runCatching {
                NetworkClient.json.decodeFromString<PersistedRoadGraphTile>(raw)
            }.getOrNull() ?: continue
            val tileGraph = LocalRoadGraph(
                nodes = tile.nodes.associateBy { it.id },
                edges = tile.edges
            )
            combined = combined.merge(tileGraph)
        }
        mergedGraph = combined
        return combined
    }

    /**
     * Downloads and merges road graph ways inside a square around [center] with half-width [radiusKm].
     */
    suspend fun downloadArea(center: GeoPoint, radiusKm: Double = 4.0): LocalRoadGraph {
        val latDelta = radiusKm / 111.0
        val cosLat = cos(Math.toRadians(center.lat)).coerceAtLeast(0.15)
        val lonDelta = radiusKm / (111.0 * cosLat)
        val bounds = CorridorBounds(
            south = center.lat - latDelta,
            west = center.lon - lonDelta,
            north = center.lat + latDelta,
            east = center.lon + lonDelta
        )
        return downloadCorridor(listOf(bounds))
    }

    /**
     * Downloads and persists road graph tiles for each bounding box in [boxes], merging them into memory.
     */
    suspend fun downloadCorridor(boxes: List<CorridorBounds>): LocalRoadGraph {
        if (boxes.isEmpty()) return mergedGraph
        if (isOffline()) {
            return if (mergedGraph.edges.isEmpty()) loadCachedTiles() else mergedGraph
        }

        var working = mergedGraph
        for (box in boxes) {
            val key = tileKey(box)
            val cachedTile = offlineCache.getFresh(NS_ROAD_GRAPH_TILES, key)
                ?.let { raw ->
                    runCatching { NetworkClient.json.decodeFromString<PersistedRoadGraphTile>(raw) }.getOrNull()
                }

            val tileGraph = if (cachedTile != null && cachedTile.edges.isNotEmpty()) {
                LocalRoadGraph(cachedTile.nodes.associateBy { it.id }, cachedTile.edges)
            } else {
                val query = buildRoadGraphQuery(box)
                val raw = postOverpassWithFailover(query, fetchPostForm).getOrNull()
                val parsed = raw?.let { parseOverpassRoadGraphJson(it) }
                if (parsed != null && parsed.edges.isNotEmpty()) {
                    val persisted = PersistedRoadGraphTile(
                        nodes = parsed.nodes.values.toList(),
                        edges = parsed.edges
                    )
                    runCatching { NetworkClient.json.encodeToString(persisted) }
                        .getOrNull()
                        ?.let { encoded ->
                            offlineCache.put(NS_ROAD_GRAPH_TILES, key, encoded, ROAD_GRAPH_TTL_MS)
                        }
                    parsed
                } else {
                    offlineCache.getStale(NS_ROAD_GRAPH_TILES, key)
                        ?.let { staleRaw ->
                            runCatching { NetworkClient.json.decodeFromString<PersistedRoadGraphTile>(staleRaw) }.getOrNull()
                        }
                        ?.let { stale -> LocalRoadGraph(stale.nodes.associateBy { it.id }, stale.edges) }
                        ?: LocalRoadGraph.EMPTY
                }
            }

            if (tileGraph.edges.isNotEmpty()) {
                working = working.merge(tileGraph)
            }
        }

        mergedGraph = working
        return working
    }

    /**
     * Checks whether [mergedGraph] covers origin, midpoint, and destination for offline on-device routing.
     */
    fun hasCoverageForTrip(origin: GeoPoint, destination: GeoPoint): Boolean {
        val graph = mergedGraph
        if (graph.edges.isEmpty()) return false
        val midpoint = GeoMath.interpolatePoint(origin, destination, 0.5f)
        return graph.isCovered(origin, 160.0) &&
            graph.isCovered(midpoint, 220.0) &&
            graph.isCovered(destination, 160.0)
    }

    /**
     * Clears in-memory graph state (call after wiping [offlineCache]).
     */
    fun clearMemory() {
        mergedGraph = LocalRoadGraph.EMPTY
    }

    /**
     * Parses Overpass `out tags geom;` JSON into a junction-split directed [LocalRoadGraph].
     */
    internal fun parseOverpassRoadGraphJson(rawJson: String): LocalRoadGraph {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return LocalRoadGraph.EMPTY
        val elements = root["elements"] as? JsonArray ?: return LocalRoadGraph.EMPTY

        // Pass 1: count node references across all ways to identify exact intersection nodes.
        val nodeRefCounts = HashMap<Long, Int>()
        val rawWays = ArrayList<ParsedWay>()

        for (el in elements) {
            val obj = el as? JsonObject ?: continue
            if (obj["type"]?.jsonPrimitive?.contentOrNull != "way") continue
            val wayId = obj["id"]?.jsonPrimitive?.longOrNull ?: continue
            val tags = obj["tags"] as? JsonObject ?: continue
            val highway = tags["highway"]?.jsonPrimitive?.contentOrNull ?: continue
            val nodesArr = obj["nodes"] as? JsonArray ?: continue
            val geomArr = obj["geometry"] as? JsonArray ?: continue
            val count = minOf(nodesArr.size, geomArr.size)
            if (count < 2) continue

            val nodeIds = LongArray(count)
            val points = ArrayList<GeoPoint>(count)
            var valid = true
            for (i in 0 until count) {
                val nid = nodesArr[i].jsonPrimitive.longOrNull
                val gObj = geomArr[i] as? JsonObject
                val lat = gObj?.get("lat")?.jsonPrimitive?.doubleOrNull
                val lon = gObj?.get("lon")?.jsonPrimitive?.doubleOrNull
                if (nid == null || lat == null || lon == null) {
                    valid = false
                    break
                }
                nodeIds[i] = nid
                points.add(GeoPoint(lat, lon))
            }
            if (!valid) continue

            for (nid in nodeIds) {
                nodeRefCounts[nid] = (nodeRefCounts[nid] ?: 0) + 1
            }

            val name = tags["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: tags["ref"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: ""
            val maxspeedTag = tags["maxspeed"]?.jsonPrimitive?.contentOrNull
            val maxSpeedMph = RoadSituationsRepository.resolveMaxSpeedMph(maxspeedTag, highway) ?: 30
            val junctionTag = tags["junction"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.US)
            val onewayTag = tags["oneway"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.US)
            val isRoundabout = junctionTag == "roundabout" || junctionTag == "circular"

            val direction = resolveDirection(highway, isRoundabout, onewayTag)
            rawWays.add(
                ParsedWay(
                    wayId = wayId,
                    nodeIds = nodeIds,
                    points = points,
                    roadName = name,
                    highwayClass = highway,
                    maxSpeedMph = maxSpeedMph,
                    direction = direction,
                    isRoundabout = isRoundabout
                )
            )
        }

        // Pass 2: split each way at shared intersection nodes (refCount >= 2) or way endpoints.
        val graphNodes = LinkedHashMap<Long, RoadNode>()
        val graphEdges = ArrayList<RoadEdge>()

        for (way in rawWays) {
            var segStart = 0
            var segIndex = 0
            for (i in 1 until way.nodeIds.size) {
                val isEnd = i == way.nodeIds.lastIndex
                val isIntersection = (nodeRefCounts[way.nodeIds[i]] ?: 0) >= 2
                if (!isEnd && !isIntersection) continue

                val subPoints = way.points.subList(segStart, i + 1).toList()
                val startNodeId = way.nodeIds[segStart]
                val endNodeId = way.nodeIds[i]
                val startPt = subPoints.first()
                val endPt = subPoints.last()
                val lenMeters = max(1.0, GeoMath.polylineLengthMeters(subPoints))

                graphNodes.putIfAbsent(startNodeId, RoadNode(startNodeId, startPt.lat, startPt.lon))
                graphNodes.putIfAbsent(endNodeId, RoadNode(endNodeId, endPt.lat, endPt.lon))

                val isOneWay = way.direction != WayDirection.TWO_WAY
                if (way.direction == WayDirection.FORWARD_ONLY || way.direction == WayDirection.TWO_WAY) {
                    val fwdBearing = GeoMath.bearingDegrees(subPoints[0], subPoints[1])
                    graphEdges.add(
                        RoadEdge(
                            id = "${way.wayId}_${segIndex}_f",
                            wayId = way.wayId,
                            fromNodeId = startNodeId,
                            toNodeId = endNodeId,
                            roadName = way.roadName,
                            highwayClass = way.highwayClass,
                            maxSpeedMph = way.maxSpeedMph,
                            oneWay = isOneWay,
                            isRoundabout = way.isRoundabout,
                            lengthMeters = lenMeters,
                            bearingDegrees = fwdBearing,
                            geometry = subPoints
                        )
                    )
                }

                if (way.direction == WayDirection.REVERSE_ONLY || way.direction == WayDirection.TWO_WAY) {
                    val revPoints = subPoints.asReversed()
                    val revBearing = GeoMath.bearingDegrees(revPoints[0], revPoints[1])
                    graphEdges.add(
                        RoadEdge(
                            id = "${way.wayId}_${segIndex}_r",
                            wayId = way.wayId,
                            fromNodeId = endNodeId,
                            toNodeId = startNodeId,
                            roadName = way.roadName,
                            highwayClass = way.highwayClass,
                            maxSpeedMph = way.maxSpeedMph,
                            oneWay = isOneWay,
                            isRoundabout = way.isRoundabout,
                            lengthMeters = lenMeters,
                            bearingDegrees = revBearing,
                            geometry = revPoints
                        )
                    )
                }

                segStart = i
                segIndex++
            }
        }

        return LocalRoadGraph(graphNodes, graphEdges)
    }

    private fun resolveDirection(highway: String, isRoundabout: Boolean, onewayTag: String?): WayDirection =
        when (onewayTag) {
            "yes", "1", "true" -> WayDirection.FORWARD_ONLY
            "-1", "reverse" -> WayDirection.REVERSE_ONLY
            "no", "0", "false" -> WayDirection.TWO_WAY
            else -> when {
                isRoundabout -> WayDirection.FORWARD_ONLY
                highway == "motorway" || highway == "motorway_link" -> WayDirection.FORWARD_ONLY
                else -> WayDirection.TWO_WAY
            }
        }

    private fun buildRoadGraphQuery(box: CorridorBounds): String {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", box.south, box.west, box.north, box.east)
        return """[out:json][timeout:18];way["highway"~"^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"]($bbox);out tags geom;"""
    }

    private fun tileKey(box: CorridorBounds): String =
        String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", box.south, box.west, box.north, box.east)

    private enum class WayDirection {
        TWO_WAY,
        FORWARD_ONLY,
        REVERSE_ONLY
    }

    private class ParsedWay(
        val wayId: Long,
        val nodeIds: LongArray,
        val points: List<GeoPoint>,
        val roadName: String,
        val highwayClass: String,
        val maxSpeedMph: Int,
        val direction: WayDirection,
        val isRoundabout: Boolean
    )

    companion object {
        const val NS_ROAD_GRAPH_TILES = "road_graph_tiles"
        private const val ROAD_GRAPH_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
