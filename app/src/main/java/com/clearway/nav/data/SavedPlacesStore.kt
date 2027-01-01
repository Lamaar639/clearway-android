package com.clearway.nav.data

import android.content.Context
import android.content.SharedPreferences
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
 * Persists saved destinations (Home/Work), recent searches (capped at 8), and [MapLayerPrefs].
 */
class SavedPlacesStore(
    private val storage: KeyValueStorage = InMemoryStorage()
) {
    constructor(context: Context) : this(
        SharedPrefsStorage(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    )

    private val json = NetworkClient.json

    fun getSavedPlaces(): List<SavedPlace> {
        val raw = storage.getString(KEY_SAVED_PLACES) ?: return FallbackDemoData.defaultSavedPlaces
        return runCatching {
            val decoded = json.decodeFromString<List<SavedPlace>>(raw)
            if (decoded.isEmpty()) FallbackDemoData.defaultSavedPlaces else decoded
        }.getOrDefault(FallbackDemoData.defaultSavedPlaces)
    }

    fun savePlaces(places: List<SavedPlace>) {
        runCatching {
            storage.putString(KEY_SAVED_PLACES, json.encodeToString(places))
        }
    }

    fun upsertSavedPlace(place: SavedPlace): List<SavedPlace> {
        val current = getSavedPlaces().toMutableList()
        val idx = current.indexOfFirst { it.label.equals(place.label, ignoreCase = true) }
        if (idx >= 0) current[idx] = place else current.add(place)
        savePlaces(current)
        return current
    }

    fun getRecentPlaces(): List<SearchPlace> {
        val raw = storage.getString(KEY_RECENT_PLACES) ?: return FallbackDemoData.yorkPlaces.take(4)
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

    companion object {
        private const val PREFS_NAME = "clearway_nav_prefs"
        private const val KEY_SAVED_PLACES = "saved_places_json"
        private const val KEY_RECENT_PLACES = "recent_places_json"
        private const val KEY_MAP_PREFS = "map_layer_prefs_json"
        const val MAX_RECENTS = 8
    }
}
