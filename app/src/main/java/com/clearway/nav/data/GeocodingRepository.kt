package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.SearchPlace
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Real Nominatim (OpenStreetMap) geocoding & reverse-geocoding repository with
 * persistent offline caching, a fuzzy-searchable Offline Place Index (up to 250 places),
 * and seamless fallback to curated York, UK destinations.
 */
class GeocodingRepository(
    private val fetchUrl: suspend (String) -> Result<String> = { url -> NetworkClient.get(url) },
    private val offlineCache: OfflineCacheStore = InMemoryOfflineCacheStore(),
    private val isOffline: () -> Boolean = { NetworkClient.forceOffline }
) {
    /**
     * Searches destinations matching [query], biased around [near] (defaults to York).
     * Serves fresh cache, live Nominatim, stale cache, Offline Place Index, or York fallback.
     */
    suspend fun search(
        query: String,
        near: GeoPoint = FallbackDemoData.defaultOrigin,
        limit: Int = 8
    ): List<SearchPlace> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return FallbackDemoData.yorkPlaces.take(limit)

        val cacheKey = trimmed.lowercase(Locale.UK)
        val freshCached = offlineCache.getFresh(NS_GEOCODE_SEARCH, cacheKey)
            ?.let { parseSearchJson(it) }
            ?.takeIf { it.isNotEmpty() }

        val localMatches = matchOfflinePlaces(trimmed, limit)

        if (isOffline()) {
            val staleCached = freshCached ?: offlineCache.getStale(NS_GEOCODE_SEARCH, cacheKey)
                ?.let { parseSearchJson(it) }
                ?.takeIf { it.isNotEmpty() }
            return when {
                staleCached != null -> mergePlaces(staleCached, localMatches, limit)
                localMatches.isNotEmpty() -> localMatches
                else -> FallbackDemoData.yorkPlaces.take(limit)
            }
        }

        if (freshCached != null) {
            return if (trimmed.length <= 4) {
                mergePlaces(localMatches, freshCached, limit)
            } else {
                mergePlaces(freshCached, localMatches, limit)
            }
        }

        val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.toString())

        // Soft viewbox (~25 km around near) to favor local York/UK results without excluding farther places.
        val minLon = near.lon - 0.35
        val maxLon = near.lon + 0.35
        val minLat = near.lat - 0.22
        val maxLat = near.lat + 0.22

        val url = buildString {
            append("https://nominatim.openstreetmap.org/search")
            append("?q=").append(encoded)
            append("&format=jsonv2")
            append("&limit=").append(limit)
            append("&addressdetails=1")
            append("&countrycodes=gb")
            append("&viewbox=").append(minLon).append(',').append(maxLat)
            append(',').append(maxLon).append(',').append(minLat)
        }

        val remoteRaw = fetchUrl(url).getOrNull()
        val remoteResults = remoteRaw?.let { parseSearchJson(it) }.orEmpty()

        if (remoteRaw != null && remoteResults.isNotEmpty()) {
            offlineCache.put(NS_GEOCODE_SEARCH, cacheKey, remoteRaw, SEARCH_TTL_MS)
            indexPlaces(remoteResults)
        }

        if (remoteResults.isEmpty()) {
            val staleCached = offlineCache.getStale(NS_GEOCODE_SEARCH, cacheKey)
                ?.let { parseSearchJson(it) }
                ?.takeIf { it.isNotEmpty() }
            if (staleCached != null) return mergePlaces(staleCached, localMatches, limit)
            return if (localMatches.isNotEmpty()) localMatches else FallbackDemoData.yorkPlaces.take(limit)
        }

        return if (trimmed.length <= 4) {
            mergePlaces(localMatches, remoteResults, limit)
        } else {
            mergePlaces(remoteResults, localMatches, limit)
        }
    }

    /**
     * Reverse-geocodes [point] into a concise road or place name using a 7-day grid cache
     * and offline nearest-place fallback.
     */
    suspend fun reverseGeocode(point: GeoPoint): String? {
        val gridKey = gridKey(point)
        offlineCache.getFresh(NS_REVERSE_GEOCODE, gridKey)?.let { return it }

        if (!isOffline()) {
            val url = "https://nominatim.openstreetmap.org/reverse?lat=${point.lat}&lon=${point.lon}&format=jsonv2"
            val remoteName = fetchUrl(url)
                .mapCatching { parseReverseGeocodeJson(it) }
                .getOrNull()
            if (!remoteName.isNullOrBlank()) {
                offlineCache.put(NS_REVERSE_GEOCODE, gridKey, remoteName, REVERSE_TTL_MS)
                return remoteName
            }
        }

        offlineCache.getStale(NS_REVERSE_GEOCODE, gridKey)?.let { return it }
        return nearestKnownPlaceName(point)
    }

    /**
     * Returns the number of places currently persisted in the Offline Place Index.
     */
    fun cachedPlaceCount(): Int = offlineCache.countEntries(NS_PLACE_INDEX)

    /**
     * Pre-warms the persistent Offline Place Index with curated or user-selected destinations.
     */
    suspend fun prewarmPlaces(places: List<SearchPlace>) {
        if (places.isEmpty()) return
        indexPlaces(places)
    }

    private fun indexPlaces(newPlaces: List<SearchPlace>) {
        val merged = LinkedHashMap<String, SearchPlace>()
        newPlaces.forEach { place ->
            merged.putIfAbsent(place.id, place)
        }
        offlineCache.listPayloads(NS_PLACE_INDEX).forEach { raw ->
            runCatching { NetworkClient.json.decodeFromString<SearchPlace>(raw) }
                .getOrNull()
                ?.let { place -> merged.putIfAbsent(place.id, place) }
        }

        val capped = merged.values.take(MAX_INDEXED_PLACES)
        if (merged.size > MAX_INDEXED_PLACES) {
            offlineCache.clearNamespace(NS_PLACE_INDEX)
        }
        val now = System.currentTimeMillis()
        capped.forEach { place ->
            val encoded = runCatching { NetworkClient.json.encodeToString(place) }.getOrNull() ?: return@forEach
            offlineCache.put(NS_PLACE_INDEX, place.id, encoded, PLACE_INDEX_TTL_MS, now)
        }
    }

    private fun loadIndexedPlaces(): List<SearchPlace> =
        offlineCache.listPayloads(NS_PLACE_INDEX).mapNotNull { raw ->
            runCatching { NetworkClient.json.decodeFromString<SearchPlace>(raw) }.getOrNull()
        }

    private fun matchOfflinePlaces(query: String, limit: Int): List<SearchPlace> {
        val needle = query.lowercase(Locale.UK)
        val combined = LinkedHashMap<String, SearchPlace>()
        loadIndexedPlaces().forEach { combined.putIfAbsent(it.name.lowercase(Locale.UK), it) }
        FallbackDemoData.yorkPlaces.forEach { combined.putIfAbsent(it.name.lowercase(Locale.UK), it) }

        return combined.values
            .filter {
                it.name.lowercase(Locale.UK).contains(needle) ||
                    it.subtitle.lowercase(Locale.UK).contains(needle) ||
                    it.category.lowercase(Locale.UK).contains(needle)
            }
            .take(limit)
    }

    private fun nearestKnownPlaceName(point: GeoPoint): String? {
        val candidates = loadIndexedPlaces() + FallbackDemoData.yorkPlaces
        val nearest = candidates.minByOrNull { GeoMath.distanceMeters(point, it.location) } ?: return null
        return if (GeoMath.distanceMeters(point, nearest.location) <= 4_000.0) nearest.name else null
    }

    private fun mergePlaces(
        primary: List<SearchPlace>,
        secondary: List<SearchPlace>,
        limit: Int
    ): List<SearchPlace> {
        val merged = LinkedHashMap<String, SearchPlace>()
        primary.forEach { merged.putIfAbsent(it.name.lowercase(Locale.UK), it) }
        secondary.forEach { merged.putIfAbsent(it.name.lowercase(Locale.UK), it) }
        return merged.values.take(limit)
    }

    private fun gridKey(point: GeoPoint): String =
        String.format(Locale.US, "%.3f,%.3f", point.lat, point.lon)

    internal fun parseSearchJson(rawJson: String): List<SearchPlace> {
        val root = runCatching { NetworkClient.json.parseToJsonElement(rawJson) }.getOrNull()
        val array = root as? JsonArray ?: return emptyList()

        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val lat = obj["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                ?: obj["lat"]?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null
            val lon = obj["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()
                ?: obj["lon"]?.jsonPrimitive?.doubleOrNull
                ?: return@mapNotNull null

            val displayName = obj["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val addressObj = obj["address"] as? JsonObject
            val primaryName = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: addressObj?.stringOf("road", "amenity", "shop", "suburb", "city")
                ?: displayName.substringBefore(',').trim().ifBlank { "Selected location" }

            val subtitle = buildSubtitle(addressObj, displayName, primaryName)
            val id = obj["place_id"]?.jsonPrimitive?.contentOrNull?.let { "nom_$it" }
                ?: "nom_${lat}_${lon}"
            val category = obj["type"]?.jsonPrimitive?.contentOrNull
                ?: obj["category"]?.jsonPrimitive?.contentOrNull
                ?: "place"

            SearchPlace(
                id = id,
                name = primaryName,
                subtitle = subtitle,
                location = GeoPoint(lat, lon),
                category = category
            )
        }
    }

    internal fun parseReverseGeocodeJson(rawJson: String): String? {
        val obj = runCatching { NetworkClient.json.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return null
        val addressObj = obj["address"] as? JsonObject
        val road = addressObj?.stringOf("road", "pedestrian", "suburb", "neighbourhood", "city", "town")
        if (!road.isNullOrBlank()) return road
        return obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: obj["display_name"]?.jsonPrimitive?.contentOrNull?.substringBefore(',')?.trim()
                ?.takeIf { it.isNotBlank() }
    }

    private fun buildSubtitle(address: JsonObject?, displayName: String, primaryName: String): String {
        if (address != null) {
            val parts = listOfNotNull(
                address.stringOf("road")?.takeIf { !it.equals(primaryName, ignoreCase = true) },
                address.stringOf("suburb", "neighbourhood", "village"),
                address.stringOf("city", "town"),
                address.stringOf("postcode")
            ).distinct()
            if (parts.isNotEmpty()) return parts.joinToString(", ")
        }
        val remainder = displayName.split(',').map { it.trim() }
            .filter { it.isNotBlank() && !it.equals(primaryName, ignoreCase = true) }
            .take(3)
        return if (remainder.isNotEmpty()) remainder.joinToString(", ") else "United Kingdom"
    }

    private fun JsonObject.stringOf(vararg keys: String): String? {
        for (key in keys) {
            val value = this[key]?.jsonPrimitive?.contentOrNull?.trim()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    companion object {
        const val NS_GEOCODE_SEARCH = "geocode_search"
        const val NS_REVERSE_GEOCODE = "reverse_geocode"
        const val NS_PLACE_INDEX = "place_index"
        private const val MAX_INDEXED_PLACES = 250
        private const val SEARCH_TTL_MS = 24L * 60L * 60L * 1000L
        private const val REVERSE_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        private const val PLACE_INDEX_TTL_MS = 30L * 24L * 60L * 60L * 1000L
    }
}
