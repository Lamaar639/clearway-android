package com.clearway.nav.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class OfflineCacheStoreTest {

    private lateinit var tempDir: File
    private lateinit var store: FileOfflineCacheStore

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("clearway_cache_test").toFile()
        store = FileOfflineCacheStore(tempDir)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun fileStore_freshVsExpiredVsStale_persistsAcrossInstances() {
        val t0 = 1_000_000L
        store.put(namespace = "routes", key = "a->b", payload = """{"ok":true}""", ttlMs = 60_000L, nowMs = t0)

        // Fresh inside TTL window
        assertEquals("""{"ok":true}""", store.getFresh("routes", "a->b", nowMs = t0 + 30_000L))

        // Reopen store from same directory to prove real disk persistence
        val reopened = FileOfflineCacheStore(tempDir)
        assertEquals("""{"ok":true}""", reopened.getFresh("routes", "a->b", nowMs = t0 + 59_999L))
        assertNull(reopened.getFresh("routes", "a->b", nowMs = t0 + 60_001L))
        // Stale still served offline
        assertEquals("""{"ok":true}""", reopened.getStale("routes", "a->b"))
        assertEquals(t0, reopened.lastSavedAtMs())
    }

    @Test
    fun fileStore_atomicOverwrite_noLeftoverTempFiles_andAccurateCounts() {
        store.put("places", "k1", "first", ttlMs = 10_000L, nowMs = 100L)
        store.put("places", "k1", "updated", ttlMs = 10_000L, nowMs = 200L)
        store.put("places", "k2", "second", ttlMs = 10_000L, nowMs = 300L)
        store.put("routes", "r1", "route_payload", ttlMs = 10_000L, nowMs = 400L)

        assertEquals(2, store.countEntries("places"))
        assertEquals(1, store.countEntries("routes"))
        assertEquals("updated", store.getStale("places", "k1"))
        assertEquals(setOf("updated", "second"), store.listPayloads("places").toSet())
        assertTrue(store.totalSizeBytes() > 0L)

        val tmpFiles = tempDir.walkTopDown().filter { it.isFile && it.name.endsWith(".tmp") }.toList()
        assertTrue("Expected zero leftover .tmp files, found $tmpFiles", tmpFiles.isEmpty())

        store.clearNamespace("places")
        assertEquals(0, store.countEntries("places"))
        assertEquals(1, store.countEntries("routes"))
        assertNotNull(store.getStale("routes", "r1"))

        store.clearAll()
        assertEquals(0, store.countEntries("routes"))
        assertEquals(0L, store.totalSizeBytes())
        assertNull(store.lastSavedAtMs())
    }
}
