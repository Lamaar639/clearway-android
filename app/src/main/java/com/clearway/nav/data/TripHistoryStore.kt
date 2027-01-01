package com.clearway.nav.data

import android.content.Context
import com.clearway.nav.domain.RecordedTrip
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Storage abstraction so [TripHistoryStore] is cleanly unit-testable on pure JVM.
 */
interface TripStorage {
    fun writeTrip(id: String, payload: String)
    fun readTrip(id: String): String?
    fun deleteTrip(id: String)
    fun listTripPayloads(): List<String>
    fun writeCheckpoint(payload: String?)
    fun readCheckpoint(): String?
}

/**
 * In-memory [TripStorage] used in unit tests and default constructors.
 */
class InMemoryTripStorage : TripStorage {
    private val lock = ReentrantReadWriteLock()
    private val trips = LinkedHashMap<String, String>()
    private var checkpoint: String? = null

    override fun writeTrip(id: String, payload: String) = lock.write {
        trips[id] = payload
    }

    override fun readTrip(id: String): String? = lock.read {
        trips[id]
    }

    override fun deleteTrip(id: String) = lock.write {
        trips.remove(id)
        Unit
    }

    override fun listTripPayloads(): List<String> = lock.read {
        trips.values.toList()
    }

    override fun writeCheckpoint(payload: String?) = lock.write {
        checkpoint = payload
    }

    override fun readCheckpoint(): String? = lock.read {
        checkpoint
    }
}

/**
 * Atomic JSON file-backed [TripStorage] writing under `<baseDir>/<tripId>.json`
 * and `<baseDir>/active_checkpoint.json`.
 */
class FileTripStorage(
    private val baseDir: File
) : TripStorage {
    private val lock = ReentrantReadWriteLock()

    override fun writeTrip(id: String, payload: String) = lock.write {
        writeAtomic(File(baseDir, "${safeName(id)}.json"), payload)
    }

    override fun readTrip(id: String): String? = lock.read {
        val file = File(baseDir, "${safeName(id)}.json")
        if (!file.exists() || !file.isFile) return null
        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    override fun deleteTrip(id: String) = lock.write {
        runCatching {
            val file = File(baseDir, "${safeName(id)}.json")
            if (file.exists()) file.delete()
        }
        Unit
    }

    override fun listTripPayloads(): List<String> = lock.read {
        if (!baseDir.exists() || !baseDir.isDirectory) return emptyList()
        val files = baseDir.listFiles { f ->
            f.isFile && f.name.endsWith(".json") && f.name != CHECKPOINT_FILE_NAME
        } ?: return emptyList()
        files.mapNotNull { file ->
            runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
        }
    }

    override fun writeCheckpoint(payload: String?) = lock.write {
        val file = File(baseDir, CHECKPOINT_FILE_NAME)
        if (payload == null) {
            runCatching { if (file.exists()) file.delete() }
        } else {
            writeAtomic(file, payload)
        }
        Unit
    }

    override fun readCheckpoint(): String? = lock.read {
        val file = File(baseDir, CHECKPOINT_FILE_NAME)
        if (!file.exists() || !file.isFile) return null
        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    private fun writeAtomic(target: File, payload: String) {
        runCatching {
            if (!baseDir.exists()) baseDir.mkdirs()
            val temp = File(baseDir, "${target.name}.${System.nanoTime()}.tmp")
            temp.writeText(payload, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                target.writeText(payload, Charsets.UTF_8)
                temp.delete()
            }
        }
    }

    private fun safeName(id: String): String =
        id.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    companion object {
        private const val CHECKPOINT_FILE_NAME = "active_checkpoint.json"
    }
}

/**
 * Persists up to [MAX_TRIPS] newest [RecordedTrip]s plus a crash-resilient active checkpoint.
 */
class TripHistoryStore(
    private val storage: TripStorage = InMemoryTripStorage()
) {
    constructor(context: Context) : this(
        FileTripStorage(File(context.applicationContext.filesDir, TRIPS_DIR_NAME))
    )

    private val json = NetworkClient.json

    fun saveTrip(trip: RecordedTrip): List<RecordedTrip> {
        runCatching {
            storage.writeTrip(trip.id, json.encodeToString(trip))
        }
        val sorted = listTrips()
        if (sorted.size > MAX_TRIPS) {
            sorted.drop(MAX_TRIPS).forEach { overflow ->
                storage.deleteTrip(overflow.id)
            }
            return sorted.take(MAX_TRIPS)
        }
        return sorted
    }

    fun listTrips(): List<RecordedTrip> =
        storage.listTripPayloads()
            .mapNotNull { raw -> runCatching { json.decodeFromString<RecordedTrip>(raw) }.getOrNull() }
            .sortedByDescending { it.endTimeMs }

    fun getTrip(id: String): RecordedTrip? =
        storage.readTrip(id)?.let { raw ->
            runCatching { json.decodeFromString<RecordedTrip>(raw) }.getOrNull()
        }

    fun deleteTrip(id: String): List<RecordedTrip> {
        storage.deleteTrip(id)
        return listTrips()
    }

    fun saveActiveCheckpoint(trip: RecordedTrip?) {
        if (trip == null) {
            storage.writeCheckpoint(null)
        } else {
            runCatching { storage.writeCheckpoint(json.encodeToString(trip)) }
        }
    }

    fun loadActiveCheckpoint(): RecordedTrip? =
        storage.readCheckpoint()?.let { raw ->
            runCatching { json.decodeFromString<RecordedTrip>(raw) }.getOrNull()
        }

    companion object {
        const val TRIPS_DIR_NAME = "clearway_trips"
        const val MAX_TRIPS = 100
    }
}
