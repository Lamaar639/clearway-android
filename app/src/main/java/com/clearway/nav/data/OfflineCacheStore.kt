package com.clearway.nav.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Thread-safe persistent key-value cache partitioned by [namespace] for offline
 * geocoding, routing, road situations, speed limits, and user reports.
 */
interface OfflineCacheStore {
    fun getFresh(namespace: String, key: String, nowMs: Long = System.currentTimeMillis()): String?
    fun getStale(namespace: String, key: String): String?
    fun put(namespace: String, key: String, payload: String, ttlMs: Long, nowMs: Long = System.currentTimeMillis())
    fun listPayloads(namespace: String): List<String>
    fun countEntries(namespace: String): Int
    fun totalSizeBytes(): Long
    fun lastSavedAtMs(): Long?
    fun clearNamespace(namespace: String)
    fun clearAll()
}

@Serializable
internal data class CacheEnvelope(
    val savedAtMs: Long,
    val ttlMs: Long,
    val payload: String
)

/**
 * Atomic JSON file-backed implementation of [OfflineCacheStore] stored under
 * `<baseDir>/<namespace>/<sha256(key)>.json`. Uses pure `kotlinx.serialization`.
 */
class FileOfflineCacheStore(
    private val baseDir: File
) : OfflineCacheStore {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, CACHE_DIR_NAME))

    private val lock = ReentrantReadWriteLock()
    private val json = NetworkClient.json

    override fun getFresh(namespace: String, key: String, nowMs: Long): String? = lock.read {
        val env = readEnvelope(namespace, key) ?: return null
        val isExpired = env.ttlMs >= 0L && (nowMs - env.savedAtMs) > env.ttlMs
        if (isExpired) null else env.payload
    }

    override fun getStale(namespace: String, key: String): String? = lock.read {
        readEnvelope(namespace, key)?.payload
    }

    override fun put(namespace: String, key: String, payload: String, ttlMs: Long, nowMs: Long) {
        lock.write {
            runCatching {
                val dir = namespaceDir(namespace)
                if (!dir.exists()) dir.mkdirs()
                val target = entryFile(dir, key)
                val temp = File(dir, "${target.name}.${System.nanoTime()}.tmp")
                val encoded = json.encodeToString(CacheEnvelope(savedAtMs = nowMs, ttlMs = ttlMs, payload = payload))
                temp.writeText(encoded, Charsets.UTF_8)
                if (!temp.renameTo(target)) {
                    // Fallback overwrite on filesystems where renameTo does not replace existing targets.
                    target.writeText(encoded, Charsets.UTF_8)
                    temp.delete()
                }
            }
        }
    }

    override fun listPayloads(namespace: String): List<String> = lock.read {
        val dir = namespaceDir(namespace)
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return emptyList()
        files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                json.decodeFromString<CacheEnvelope>(file.readText(Charsets.UTF_8)).payload
            }.getOrNull()
        }
    }

    override fun countEntries(namespace: String): Int = lock.read {
        val dir = namespaceDir(namespace)
        if (!dir.exists() || !dir.isDirectory) return 0
        dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }?.size ?: 0
    }

    override fun totalSizeBytes(): Long = lock.read {
        if (!baseDir.exists()) return 0L
        baseDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".json") }
            .sumOf { it.length() }
    }

    override fun lastSavedAtMs(): Long? = lock.read {
        if (!baseDir.exists()) return null
        var latest: Long? = null
        baseDir.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".json") }
            .forEach { file ->
                val savedAt = runCatching {
                    json.decodeFromString<CacheEnvelope>(file.readText(Charsets.UTF_8)).savedAtMs
                }.getOrNull()
                if (savedAt != null && (latest == null || savedAt > latest!!)) {
                    latest = savedAt
                }
            }
        latest
    }

    override fun clearNamespace(namespace: String) {
        lock.write {
            runCatching {
                val dir = namespaceDir(namespace)
                if (dir.exists()) dir.deleteRecursively()
            }
        }
    }

    override fun clearAll() {
        lock.write {
            runCatching {
                if (baseDir.exists()) baseDir.deleteRecursively()
            }
        }
    }

    private fun readEnvelope(namespace: String, key: String): CacheEnvelope? {
        val file = entryFile(namespaceDir(namespace), key)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            json.decodeFromString<CacheEnvelope>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun namespaceDir(namespace: String): File {
        val safeNamespace = namespace.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(baseDir, safeNamespace)
    }

    private fun entryFile(dir: File, key: String): File = File(dir, "${sha256(key)}.json")

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        val hex = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }

    companion object {
        const val CACHE_DIR_NAME = "clearway_offline_cache"
    }
}

/**
 * Thread-safe in-memory [OfflineCacheStore] for pure-JVM unit tests and default instances.
 */
class InMemoryOfflineCacheStore : OfflineCacheStore {
    private val lock = ReentrantReadWriteLock()
    private val namespaces = LinkedHashMap<String, LinkedHashMap<String, CacheEnvelope>>()

    override fun getFresh(namespace: String, key: String, nowMs: Long): String? = lock.read {
        val env = namespaces[namespace]?.get(key) ?: return null
        val isExpired = env.ttlMs >= 0L && (nowMs - env.savedAtMs) > env.ttlMs
        if (isExpired) null else env.payload
    }

    override fun getStale(namespace: String, key: String): String? = lock.read {
        namespaces[namespace]?.get(key)?.payload
    }

    override fun put(namespace: String, key: String, payload: String, ttlMs: Long, nowMs: Long) {
        lock.write {
            val map = namespaces.getOrPut(namespace) { LinkedHashMap() }
            map.remove(key)
            map[key] = CacheEnvelope(savedAtMs = nowMs, ttlMs = ttlMs, payload = payload)
        }
    }

    override fun listPayloads(namespace: String): List<String> = lock.read {
        namespaces[namespace]?.values?.reversed()?.map { it.payload }.orEmpty()
    }

    override fun countEntries(namespace: String): Int = lock.read {
        namespaces[namespace]?.size ?: 0
    }

    override fun totalSizeBytes(): Long = lock.read {
        namespaces.values.sumOf { map ->
            map.values.sumOf { it.payload.toByteArray(Charsets.UTF_8).size.toLong() }
        }
    }

    override fun lastSavedAtMs(): Long? = lock.read {
        namespaces.values
            .flatMap { it.values }
            .maxOfOrNull { it.savedAtMs }
    }

    override fun clearNamespace(namespace: String) {
        lock.write { namespaces.remove(namespace) }
    }

    override fun clearAll() {
        lock.write { namespaces.clear() }
    }
}
