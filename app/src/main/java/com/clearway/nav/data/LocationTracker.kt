package com.clearway.nav.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.VehicleTelemetry
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Pure-Android [LocationManager] tracker (no Google Play Services dependency) emitting
 * smoothed [VehicleTelemetry] updates from GPS and Network providers.
 */
class LocationTracker(private val context: Context) {

    @SuppressLint("MissingPermission")
    fun telemetryFlow(
        minTimeMs: Long = 500L,
        minDistanceMeters: Float = 2f
    ): Flow<VehicleTelemetry> = callbackFlow {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            close()
            return@callbackFlow
        }

        var smoothedBearing: Float? = null
        var smoothedSpeed = 0f
        var lastPoint: GeoPoint? = null

        fun emitLocation(location: Location) {
            val point = GeoPoint(location.latitude, location.longitude)
            val rawSpeed = if (location.hasSpeed()) location.speed.coerceAtLeast(0f) else 0f
            val clampedSpeed = if (rawSpeed < STATIONARY_SPEED_THRESHOLD_MPS) 0f else rawSpeed
            smoothedSpeed = smoothedSpeed * (1f - SPEED_ALPHA) + clampedSpeed * SPEED_ALPHA
            if (smoothedSpeed < STATIONARY_SPEED_THRESHOLD_MPS) smoothedSpeed = 0f

            val rawBearing = when {
                clampedSpeed >= STATIONARY_SPEED_THRESHOLD_MPS && location.hasBearing() -> location.bearing
                lastPoint != null && GeoMath.distanceMeters(lastPoint!!, point) > 3.5 ->
                    GeoMath.bearingDegrees(lastPoint!!, point)
                else -> smoothedBearing ?: 180f
            }

            smoothedBearing = smoothedBearing?.let { prev ->
                if (clampedSpeed < STATIONARY_SPEED_THRESHOLD_MPS) prev
                else GeoMath.lerpAngleDegrees(prev, rawBearing, BEARING_ALPHA)
            } ?: GeoMath.normalizeAngle(rawBearing)

            lastPoint = point
            val accuracy = if (location.hasAccuracy()) location.accuracy else 15f
            trySend(
                VehicleTelemetry(
                    location = point,
                    bearingDegrees = smoothedBearing ?: 180f,
                    speedMps = smoothedSpeed,
                    accuracyMeters = accuracy,
                    isSimulated = false
                )
            )
        }

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                emitLocation(location)
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }

        // Seed immediately from last known location if available.
        runCatching {
            val lastGps = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val lastNet = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            val best = when {
                lastGps != null && lastNet != null -> if (lastGps.time >= lastNet.time) lastGps else lastNet
                else -> lastGps ?: lastNet
            }
            if (best != null) emitLocation(best)
        }

        // Register GPS and Network providers safely.
        val registeredProviders = mutableListOf<String>()
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(
                        provider,
                        minTimeMs,
                        minDistanceMeters,
                        listener,
                        Looper.getMainLooper()
                    )
                    registeredProviders.add(provider)
                }
            }
        }

        if (registeredProviders.isEmpty()) {
            close()
            return@callbackFlow
        }

        awaitClose {
            runCatching { manager.removeUpdates(listener) }
        }
    }

    companion object {
        private const val STATIONARY_SPEED_THRESHOLD_MPS = 0.8f
        private const val BEARING_ALPHA = 0.28f
        private const val SPEED_ALPHA = 0.35f
    }
}
