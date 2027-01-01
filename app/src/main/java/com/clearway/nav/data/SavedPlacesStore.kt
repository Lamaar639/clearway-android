package com.clearway.nav.data

import android.content.Context
import android.content.SharedPreferences
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapLayerPrefs
import com.clearway.nav.domain.SavedPlace
import com.clearway.nav.domain.SearchPlace
import kotlinx.serialization.encodeToString

/**
 * Simple key-value storage abstraction so [SavedPlacesStore] is cleanly unit-testable on JVM.
 */
interface KeyValueStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

/**
 * Android [SharedPreferences]-backed implementation of [KeyValueStorage].
 */
class SharedPrefsStorage(private val prefs: SharedPreferences) : KeyValueStorage {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}

/**
 * In-memory [KeyValueStorage] useful for JVM tests or fallback when Context is unavailable.
 */
class InMemoryStorage : KeyValueStorage {
    private val map = LinkedHashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) {
        map[key] = value
    }
}

/**
 * Persists user-saved destinations (Home/Work), recent searches (capped at 8),
 * [MapLayerPrefs], and the user's last known GPS location.
 */
class SavedPlacesStore(
    private val storage: KeyValueStorage = InMemoryStorage()
) {
    constructor(context: Context) : this(
        SharedPrefsStorage(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    )

    private val json = NetworkClient.json

    fun getSavedPlaces(): List<SavedPlace> {
        val raw = storage.getString(KEY_SAVED_PLACES) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<SavedPlace>>(raw)
        }.getOrDefault(emptyList())
    }

    fun savePlaces(places: List<SavedPlace>) {
        runCatching {
            storage.putString(KEY_SAVED_PLACES, json.encodeToString(places))
        }
    }

    fun upsertSavedPlace(place: SavedPlace): List<SavedPlace> {
        val current = getSavedPlaces().toMutableList()
        val idx = current.indexOfFirst {
            it.iconKey.equals(place.iconKey, ignoreCase = true) ||
                it.label.equals(place.label, ignoreCase = true)
        }
        if (idx >= 0) current[idx] = place else current.add(place)
        savePlaces(current)
        return current
    }

    fun removeSavedPlace(iconKey: String): List<SavedPlace> {
        val updated = getSavedPlaces().filterNot { it.iconKey.equals(iconKey, ignoreCase = true) }
        savePlaces(updated)
        return updated
    }

    fun getRecentPlaces(): List<SearchPlace> {
        val raw = storage.getString(KEY_RECENT_PLACES) ?: return emptyList()
        return runCatching {
            json.decodeFromString<List<SearchPlace>>(raw)
        }.getOrDefault(emptyList())
    }

    fun recordRecentPlace(place: SearchPlace): List<SearchPlace> {
        val updated = buildList {
            add(place)
            addAll(getRecentPlaces().filterNot { it.id == place.id || it.name.equals(place.name, ignoreCase = true) })
        }.take(MAX_RECENTS)
        runCatching {
            storage.putString(KEY_RECENT_PLACES, json.encodeToString(updated))
        }
        return updated
    }

    fun getPrefs(): MapLayerPrefs {
        val raw = storage.getString(KEY_MAP_PREFS) ?: return MapLayerPrefs()
        return runCatching {
            json.decodeFromString<MapLayerPrefs>(raw)
        }.getOrDefault(MapLayerPrefs())
    }

    fun savePrefs(prefs: MapLayerPrefs) {
        runCatching {
            storage.putString(KEY_MAP_PREFS, json.encodeToString(prefs))
        }
    }

    fun getLastKnownLocation(): GeoPoint? {
        val raw = storage.getString(KEY_LAST_KNOWN_LOCATION) ?: return null
        return runCatching {
            json.decodeFromString<GeoPoint>(raw)
        }.getOrNull()
    }

    fun saveLastKnownLocation(point: GeoPoint) {
        runCatching {
            storage.putString(KEY_LAST_KNOWN_LOCATION, json.encodeToString(point))
        }
    }

    fun getDrivingStats(): com.clearway.nav.domain.DrivingStats {
        val raw = storage.getString(KEY_DRIVING_STATS) ?: return com.clearway.nav.domain.DrivingStats()
        return runCatching {
            json.decodeFromString<com.clearway.nav.domain.DrivingStats>(raw)
        }.getOrDefault(com.clearway.nav.domain.DrivingStats())
    }

    fun saveDrivingStats(stats: com.clearway.nav.domain.DrivingStats) {
        runCatching {
            storage.putString(KEY_DRIVING_STATS, json.encodeToString(stats))
        }
    }

    companion object {
        private const val PREFS_NAME = "clearway_nav_prefs"
        private const val KEY_SAVED_PLACES = "saved_places_json"
        private const val KEY_RECENT_PLACES = "recent_places_json"
        private const val KEY_MAP_PREFS = "map_layer_prefs_json"
        private const val KEY_LAST_KNOWN_LOCATION = "last_known_location_json"
        private const val KEY_DRIVING_STATS = "driving_stats_json"
        const val MAX_RECENTS = 8
    }
}
