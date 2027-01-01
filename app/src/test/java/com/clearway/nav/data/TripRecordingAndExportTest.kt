package com.clearway.nav.data

import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.RecordedTrip
import com.clearway.nav.domain.TripSpeedColorScale
import com.clearway.nav.domain.VehicleTelemetry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TripRecordingAndExportTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("clearway_trips_test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun speedColorScale_progressesThroughEight10MphBrackets() {
        assertEquals(8, TripSpeedColorScale.ALL_BRACKETS.size)
        assertEquals("#7EE8FA", TripSpeedColorScale.bracketForSpeedMph(0f).hexColor)
        assertEquals("#7EE8FA", TripSpeedColorScale.bracketForSpeedMph(9.9f).hexColor)
        assertEquals("#5CE1E6", TripSpeedColorScale.bracketForSpeedMph(15f).hexColor)
        assertEquals("#4ADE80", TripSpeedColorScale.bracketForSpeedMph(28f).hexColor)
        assertEquals("#FACC15", TripSpeedColorScale.bracketForSpeedMph(35f).hexColor)
        assertEquals("#FB923C", TripSpeedColorScale.bracketForSpeedMph(45f).hexColor)
        assertEquals("#F95738", TripSpeedColorScale.bracketForSpeedMph(55f).hexColor)
        assertEquals("#E11D48", TripSpeedColorScale.bracketForSpeedMph(65f).hexColor)
        assertEquals("#991B1B", TripSpeedColorScale.bracketForSpeedMph(74f).hexColor)
        assertEquals("#991B1B", TripSpeedColorScale.bracketForSpeedMph(110f).hexColor)
        // Line width strictly increases with speed bracket
        val widths = TripSpeedColorScale.ALL_BRACKETS.map { it.lineWidth }
        assertEquals(widths.sorted(), widths)
        // 30 mph ~= 13.41 m/s -> 30–40 bracket
        assertEquals("30–40", TripSpeedColorScale.bracketForSpeedMps(13.5f).label)
    }

    @Test
    fun tripRecorder_autoStarts_detectsPause_buildsLegs_andAutoFinalizesOnIdle() {
        val recorder = TripRecorder(
            pauseThresholdSeconds = 45L,
            idleFinalizeSeconds = 180L,
            minSaveDistanceMeters = 150.0
        )
        val t0 = 1_700_000_000_000L

        // Stationary initial fix does not auto-start
        val u0 = recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9800, -1.0750), 0f, 0.2f, 30, "Haxby Road"),
            nowMs = t0
        )
        assertFalse(u0.isRecording)

        // Start driving north on Haxby Road (30 mph limit)
        val u1 = recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9805, -1.0750), 0f, 12.0f, 30, "Haxby Road"),
            nowMs = t0 + 5_000L
        )
        assertTrue(u1.isRecording)

        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9820, -1.0750), 0f, 13.5f, 30, "Haxby Road"),
            nowMs = t0 + 18_000L
        )
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9840, -1.0750), 0f, 14.0f, 30, "Haxby Road"),
            nowMs = t0 + 34_000L
        )

        // Long pause (50 seconds stopped at traffic lights)
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9840, -1.0750), 0f, 0.0f, 30, "Haxby Road"),
            nowMs = t0 + 40_000L
        )
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9840, -1.0750), 0f, 0.0f, 30, "Haxby Road"),
            nowMs = t0 + 95_000L // 55s stopped -> registers pause
        )

        // Resume driving onto A1237 (50 mph limit)
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9860, -1.0750), 0f, 20.0f, 50, "A1237 Outer Ring"),
            nowMs = t0 + 110_000L
        )
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9890, -1.0750), 0f, 22.0f, 50, "A1237 Outer Ring"),
            nowMs = t0 + 125_000L
        )

        // Come to a long stop -> auto-finalizes after >= 180s
        recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9890, -1.0750), 0f, 0.0f, 50, "A1237 Outer Ring"),
            nowMs = t0 + 130_000L
        )
        val uFinal = recorder.onTelemetry(
            VehicleTelemetry(GeoPoint(53.9890, -1.0750), 0f, 0.0f, 50, "A1237 Outer Ring"),
            nowMs = t0 + 315_000L // 185s stopped -> auto-finalize!
        )

        assertFalse(uFinal.isRecording)
        val trip = uFinal.finalizedTrip
        assertNotNull(trip)
        assertTrue("Expected > 800m distance, got ${trip!!.totalDistanceMeters}", trip.totalDistanceMeters > 800.0)
        assertTrue("Expected >= 1 pause, got ${trip.pauses.size}", trip.pauses.size >= 1)
        assertTrue(trip.pauseDurationSeconds >= 55L)
        assertEquals(22.0f, trip.maxSpeedMps, 0.01f)
        assertEquals(2, trip.legs.size)
        assertEquals("Haxby Road", trip.legs[0].roadName)
        assertEquals(30, trip.legs[0].speedLimitMph)
        assertEquals("A1237 Outer Ring", trip.legs[1].roadName)
        assertEquals(50, trip.legs[1].speedLimitMph)
        assertEquals(22.0f, trip.legs[1].maxSpeedMps, 0.01f)

        // Inspection helpers
        val nearIdx = TripRecorder.findNearestPointIndex(trip, GeoPoint(53.9820, -1.0750))
        assertNotNull(nearIdx)
        val leg = TripRecorder.legForPointIndex(trip, nearIdx!!)
        assertEquals("Haxby Road", leg?.roadName)
        val nearPause = TripRecorder.findNearestPause(trip, GeoPoint(53.9840, -1.0750))
        assertNotNull(nearPause)
        assertNull(TripRecorder.findNearestPointIndex(trip, GeoPoint(54.2000, -1.5000)))
    }

    @Test
    fun tripHistoryStore_savesListsCheckpointsDeletesAndEnforces100TripCap() {
        val store = TripHistoryStore(FileTripStorage(tempDir))
        val sample = buildSampleTrip(id = "t_main", endTimeMs = 5_000L)

        store.saveActiveCheckpoint(sample.copy(isInProgress = true))
        assertEquals("t_main", store.loadActiveCheckpoint()?.id)
        store.saveActiveCheckpoint(null)
        assertNull(store.loadActiveCheckpoint())

        store.saveTrip(sample)
        assertEquals("t_main", store.getTrip("t_main")?.id)
        assertEquals(1, store.listTrips().size)

        store.deleteTrip("t_main")
        assertNull(store.getTrip("t_main"))
        assertTrue(store.listTrips().isEmpty())

        // Enforce 100-trip newest-first cap on in-memory store for speed
        val memStore = TripHistoryStore(InMemoryTripStorage())
        for (i in 1..105) {
            memStore.saveTrip(buildSampleTrip(id = "trip_$i", endTimeMs = i * 1_000L))
        }
        val listed = memStore.listTrips()
        assertEquals(100, listed.size)
        assertEquals("trip_105", listed.first().id)
        assertEquals("trip_6", listed.last().id)
    }

    @Test
    fun tripExporter_producesValidGpx11AndCsvWithEscaping() {
        val trip = buildSampleTrip(id = "exp_1", endTimeMs = 1_704_067_500_000L)

        val gpx = TripExporter.exportToGpxString(trip)
        assertTrue(gpx.startsWith("""<?xml version="1.0" encoding="UTF-8"?>"""))
        assertTrue(gpx.contains("""version="1.1""""))
        assertTrue(gpx.contains("<time>2024-01-01T00:00:00Z</time>"))
        assertTrue(gpx.contains("<wpt "))
        assertTrue(gpx.contains("Pause (60s): York &amp; North &lt;A19&gt;"))
        assertTrue(gpx.contains("<speed_limit_mph>30</speed_limit_mph>"))
        assertTrue(gpx.contains("<road>King&apos;s Way, North</road>"))

        val csv = TripExporter.exportToCsvString(trip)
        val lines = csv.trim().lines()
        assertEquals("timestamp_iso,lat,lon,speed_mph,speed_kmh,speed_limit_mph,road_name", lines.first())
        assertEquals(1 + trip.points.size, lines.size)
        // Comma in road name is properly RFC-4180 quoted
        assertTrue(lines[1].endsWith(""""King's Way, North""""))
    }

    private fun buildSampleTrip(id: String, endTimeMs: Long): RecordedTrip {
        val startMs = 1_704_067_200_000L // 2024-01-01T00:00:00Z
        val pts = listOf(
            com.clearway.nav.domain.TripTrackPoint(53.9800, -1.0750, startMs, 10.0f, 30, "King's Way, North", 0f),
            com.clearway.nav.domain.TripTrackPoint(53.9820, -1.0750, startMs + 60_000L, 14.0f, 30, "King's Way, North", 0f),
            com.clearway.nav.domain.TripTrackPoint(53.9850, -1.0750, endTimeMs, 18.0f, 50, "A1237", 0f)
        )
        val pauses = listOf(
            com.clearway.nav.domain.TripPause(
                id = "p1",
                location = GeoPoint(53.9820, -1.0750),
                roadName = "York & North <A19>",
                startTimeMs = startMs + 60_000L,
                endTimeMs = startMs + 120_000L,
                durationSeconds = 60L
            )
        )
        return RecordedTrip(
            id = id,
            startTimeMs = startMs,
            endTimeMs = endTimeMs,
            startLabel = "Start & Go",
            endLabel = "A1237",
            startLocation = GeoPoint(53.9800, -1.0750),
            endLocation = GeoPoint(53.9850, -1.0750),
            totalDistanceMeters = 556.0,
            totalDurationSeconds = 300L,
            movingDurationSeconds = 240L,
            pauseDurationSeconds = 60L,
            averageSpeedMps = 1.85f,
            movingAverageSpeedMps = 2.31f,
            maxSpeedMps = 18.0f,
            points = pts,
            pauses = pauses,
            legs = TripRecorder.buildLegs(pts)
        )
    }
}
