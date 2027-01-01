package com.clearway.nav.domain

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Projection result returned by [GeoMath.distanceToPolylineMeters].
 */
data class PolylineProjection(
    val distanceMeters: Double,
    val segmentIndex: Int,
    val projectedPoint: GeoPoint,
    val distanceAlongMeters: Double = 0.0
)

/**
 * Pure-JVM spherical & local-tangent geometry utilities for navigation,
 * route slicing, camera interpolation, and traffic intersection math.
 */
object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    /**
     * Great-circle Haversine distance between [a] and [b] in metres.
     */
    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        if (a.lat == b.lat && a.lon == b.lon) return 0.0
        val dLat = (b.lat - a.lat) * DEG_TO_RAD
        val dLon = (b.lon - a.lon) * DEG_TO_RAD
        val lat1 = a.lat * DEG_TO_RAD
        val lat2 = b.lat * DEG_TO_RAD

        val sinHalfLat = sin(dLat / 2.0)
        val sinHalfLon = sin(dLon / 2.0)
        val h = sinHalfLat * sinHalfLat + cos(lat1) * cos(lat2) * sinHalfLon * sinHalfLon
        return 2.0 * EARTH_RADIUS_METERS * asin(min(1.0, sqrt(max(0.0, h))))
    }

    /**
     * Initial forward azimuth (bearing) from [from] to [to] in degrees `[0, 360)`.
     */
    fun bearingDegrees(from: GeoPoint, to: GeoPoint): Float {
        if (from.lat == to.lat && from.lon == to.lon) return 0f
        val lat1 = from.lat * DEG_TO_RAD
        val lat2 = to.lat * DEG_TO_RAD
        val dLon = (to.lon - from.lon) * DEG_TO_RAD

        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val raw = atan2(y, x) * RAD_TO_DEG
        return normalizeAngle(raw.toFloat())
    }

    /**
     * Normalizes an angle in degrees to `[0, 360)`.
     */
    fun normalizeAngle(degrees: Float): Float {
        var angle = degrees % 360f
        if (angle < 0f) angle += 360f
        return angle
    }

    /**
     * Shortest-arc angular interpolation between [fromDegrees] and [toDegrees] for `t` in `[0, 1]`.
     */
    fun lerpAngleDegrees(fromDegrees: Float, toDegrees: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val start = normalizeAngle(fromDegrees)
        val end = normalizeAngle(toDegrees)
        var delta = end - start
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return normalizeAngle(start + delta * clamped)
    }

    /**
     * Linearly interpolates between two coordinates in lat/lon space for `t` in `[0, 1]`.
     */
    fun interpolatePoint(a: GeoPoint, b: GeoPoint, t: Float): GeoPoint {
        val f = t.coerceIn(0f, 1f).toDouble()
        return GeoPoint(
            lat = a.lat + (b.lat - a.lat) * f,
            lon = a.lon + (b.lon - a.lon) * f
        )
    }

    /**
     * Total length of a polyline in metres.
     */
    fun polylineLengthMeters(points: List<GeoPoint>): Double {
        if (points.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until points.lastIndex) {
            total += distanceMeters(points[i], points[i + 1])
        }
        return total
    }

    /**
     * Returns the prefix of [points] spanning `[0, fraction]` of total polyline length.
     * Used for crisp animated route draw-ins and progress slicing.
     */
    fun slicePolyline(points: List<GeoPoint>, fraction: Float): List<GeoPoint> {
        if (points.isEmpty()) return emptyList()
        if (points.size == 1) return listOf(points.first())
        val f = fraction.coerceIn(0f, 1f)
        if (f <= 0f) return listOf(points.first())
        if (f >= 1f) return points

        val totalLen = polylineLengthMeters(points)
        if (totalLen <= 0.0) return listOf(points.first())
        val targetDist = totalLen * f.toDouble()

        val result = ArrayList<GeoPoint>(points.size)
        result.add(points.first())
        var accumulated = 0.0
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = distanceMeters(a, b)
            if (accumulated + segLen >= targetDist) {
                val localT = if (segLen > 0.0) ((targetDist - accumulated) / segLen).toFloat() else 0f
                val endPoint = interpolatePoint(a, b, localT)
                if (result.last() != endPoint) {
                    result.add(endPoint)
                }
                break
            }
            accumulated += segLen
            result.add(b)
        }
        return result
    }

    /**
     * Returns the suffix of [points] starting at [distanceFromStart] metres along the polyline.
     */
    fun remainingPolyline(points: List<GeoPoint>, distanceFromStart: Double): List<GeoPoint> {
        if (points.size < 2) return points
        if (distanceFromStart <= 0.0) return points
        val totalLen = polylineLengthMeters(points)
        if (distanceFromStart >= totalLen) return listOf(points.last())

        val result = ArrayList<GeoPoint>(points.size)
        var accumulated = 0.0
        var started = false
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = distanceMeters(a, b)
            if (!started) {
                if (accumulated + segLen >= distanceFromStart) {
                    val localT = if (segLen > 0.0) ((distanceFromStart - accumulated) / segLen).toFloat() else 0f
                    result.add(interpolatePoint(a, b, localT))
                    result.add(b)
                    started = true
                }
            } else {
                result.add(b)
            }
            accumulated += segLen
        }
        return if (result.isEmpty()) listOf(points.last()) else result
    }

    /**
     * Samples the coordinate at [distanceFromStart] metres along [points].
     */
    fun pointAlongPolyline(points: List<GeoPoint>, distanceFromStart: Double): GeoPoint {
        if (points.isEmpty()) return GeoPoint(0.0, 0.0)
        if (points.size == 1 || distanceFromStart <= 0.0) return points.first()

        var accumulated = 0.0
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = distanceMeters(a, b)
            if (accumulated + segLen >= distanceFromStart) {
                val localT = if (segLen > 0.0) ((distanceFromStart - accumulated) / segLen).toFloat() else 0f
                return interpolatePoint(a, b, localT)
            }
            accumulated += segLen
        }
        return points.last()
    }

    /**
     * Computes forward bearing along [points] at [distanceFromStart] metres from start.
     */
    fun bearingAlongPolyline(points: List<GeoPoint>, distanceFromStart: Double): Float {
        if (points.size < 2) return 0f
        if (distanceFromStart <= 0.0) return bearingDegrees(points[0], points[1])

        var accumulated = 0.0
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            val segLen = distanceMeters(a, b)
            if (accumulated + segLen >= distanceFromStart && segLen > 0.0) {
                return bearingDegrees(a, b)
            }
            accumulated += segLen
        }
        return bearingDegrees(points[points.lastIndex - 1], points.last())
    }

    /**
     * Projects [point] onto the closest segment of [polyline] using a local equirectangular tangent plane.
     */
    fun distanceToPolylineMeters(point: GeoPoint, polyline: List<GeoPoint>): PolylineProjection {
        if (polyline.isEmpty()) {
            return PolylineProjection(
                distanceMeters = Double.POSITIVE_INFINITY,
                segmentIndex = -1,
                projectedPoint = point,
                distanceAlongMeters = 0.0
            )
        }
        if (polyline.size == 1) {
            val only = polyline.first()
            return PolylineProjection(
                distanceMeters = distanceMeters(point, only),
                segmentIndex = 0,
                projectedPoint = only,
                distanceAlongMeters = 0.0
            )
        }

        val cosLat = cos(point.lat * DEG_TO_RAD).coerceAtLeast(1e-6)
        var bestDist = Double.POSITIVE_INFINITY
        var bestSeg = 0
        var bestProj = polyline.first()
        var bestAlong = 0.0
        var accumulated = 0.0

        for (i in 0 until polyline.lastIndex) {
            val a = polyline[i]
            val b = polyline[i + 1]
            val segLen = distanceMeters(a, b)

            val ax = (a.lon - point.lon) * DEG_TO_RAD * EARTH_RADIUS_METERS * cosLat
            val ay = (a.lat - point.lat) * DEG_TO_RAD * EARTH_RADIUS_METERS
            val bx = (b.lon - point.lon) * DEG_TO_RAD * EARTH_RADIUS_METERS * cosLat
            val by = (b.lat - point.lat) * DEG_TO_RAD * EARTH_RADIUS_METERS

            val dx = bx - ax
            val dy = by - ay
            val lenSq = dx * dx + dy * dy
            val t = if (lenSq > 1e-9) (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0) else 0.0
            val px = ax + dx * t
            val py = ay + dy * t
            val dist = hypot(px, py)

            if (dist < bestDist) {
                bestDist = dist
                bestSeg = i
                bestProj = interpolatePoint(a, b, t.toFloat())
                bestAlong = accumulated + segLen * t
            }
            accumulated += segLen
        }

        // Refine distance using exact Haversine to projected point.
        return PolylineProjection(
            distanceMeters = distanceMeters(point, bestProj),
            segmentIndex = bestSeg,
            projectedPoint = bestProj,
            distanceAlongMeters = bestAlong
        )
    }
}
