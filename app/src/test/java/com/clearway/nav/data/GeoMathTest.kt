package com.clearway.nav.data

import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoMathTest {

    @Test
    fun distanceMeters_yorkMinsterToStation_isRealistic() {
        val minster = GeoPoint(53.9623, -1.0819)
        val station = GeoPoint(53.9580, -1.0933)
        val dist = GeoMath.distanceMeters(minster, station)
        // Expected roughly ~885 m straight line
        assertTrue("Expected ~885 m, got $dist", dist in 840.0..930.0)
        assertEquals(0.0, GeoMath.distanceMeters(minster, minster), 0.0001)
    }

    @Test
    fun bearingDegrees_cardinalDirections() {
        val origin = GeoPoint(53.9800, -1.0700)
        assertEquals(0f, GeoMath.bearingDegrees(origin, GeoPoint(53.9900, -1.0700)), 0.5f)
        assertEquals(90f, GeoMath.bearingDegrees(origin, GeoPoint(53.9800, -1.0500)), 1.0f)
        assertEquals(180f, GeoMath.bearingDegrees(origin, GeoPoint(53.9700, -1.0700)), 0.5f)
        assertEquals(270f, GeoMath.bearingDegrees(origin, GeoPoint(53.9800, -1.0900)), 1.0f)
    }

    @Test
    fun lerpAngleDegrees_wrapsAcrossNorthShortestArc() {
        assertEquals(0f, GeoMath.lerpAngleDegrees(350f, 10f, 0.5f), 0.01f)
        assertEquals(355f, GeoMath.lerpAngleDegrees(350f, 10f, 0.25f), 0.01f)
        assertEquals(5f, GeoMath.lerpAngleDegrees(350f, 10f, 0.75f), 0.01f)
        // Reverse wraparound: 10 -> 350 passes through 0
        assertEquals(0f, GeoMath.lerpAngleDegrees(10f, 350f, 0.5f), 0.01f)
    }

    @Test
    fun slicePolyline_returnsProportionalPrefix() {
        val line = listOf(
            GeoPoint(53.9800, -1.0700),
            GeoPoint(53.9900, -1.0700),
            GeoPoint(54.0000, -1.0700)
        )
        val total = GeoMath.polylineLengthMeters(line)
        val half = GeoMath.slicePolyline(line, 0.5f)
        assertTrue(half.size >= 2)
        assertEquals(total * 0.5, GeoMath.polylineLengthMeters(half), 5.0)
        assertEquals(53.9900, half.last().lat, 0.0002)

        assertEquals(1, GeoMath.slicePolyline(line, 0f).size)
        assertEquals(line, GeoMath.slicePolyline(line, 1f))
    }

    @Test
    fun distanceToPolylineMeters_projectsOntoSegment() {
        val line = listOf(
            GeoPoint(53.9800, -1.0750),
            GeoPoint(53.9900, -1.0750)
        )
        val onLine = GeoPoint(53.9850, -1.0750)
        val projOnLine = GeoMath.distanceToPolylineMeters(onLine, line)
        assertEquals(0.0, projOnLine.distanceMeters, 1.0)
        assertEquals(0, projOnLine.segmentIndex)

        // Offset slightly east (~65 m)
        val offsetPt = GeoPoint(53.9850, -1.0740)
        val projOffset = GeoMath.distanceToPolylineMeters(offsetPt, line)
        assertTrue("Expected ~65 m, got ${projOffset.distanceMeters}", projOffset.distanceMeters in 55.0..75.0)
        assertEquals(53.9850, projOffset.projectedPoint.lat, 0.0002)
        assertEquals(-1.0750, projOffset.projectedPoint.lon, 0.0002)
    }

    @Test
    fun bearingAlongPolyline_matchesSegmentDirection() {
        val line = listOf(
            GeoPoint(53.9800, -1.0700),
            GeoPoint(53.9900, -1.0700),
            GeoPoint(53.9900, -1.0500)
        )
        val firstLeg = GeoMath.bearingAlongPolyline(line, 100.0)
        val secondLeg = GeoMath.bearingAlongPolyline(line, GeoMath.distanceMeters(line[0], line[1]) + 100.0)
        assertEquals(0f, firstLeg, 1.0f)
        assertEquals(90f, secondLeg, 1.5f)
    }
}
