package com.clearway.nav.map

import android.content.Context
import com.clearway.nav.domain.CorridorBounds
import com.clearway.nav.domain.GeoPoint
import com.clearway.nav.domain.MapTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.math.cos

private const val DEFAULT_AMBIENT_CACHE_BYTES = 250L * 1024L * 1024L // 250 MB
private const val MAX_CORRIDOR_BOXES = 12

/**
 * Snapshot of MapLibre offline tile region downloads and cached storage footprint.
 */
data class OfflineDownloadProgress(
    val isDownloading: Boolean = false,
    val progress: Float = 0f,
    val completedTiles: Long = 0L,
    val requiredTiles: Long = 0L,
    val downloadedBytes: Long = 0L,
    val regionCount: Int = 0,
    val errorMessage: String? = null
)

/**
 * Contract for querying, downloading, and clearing MapLibre offline vector map regions.
 */
interface OfflineMapController {
    val progressFlow: StateFlow<OfflineDownloadProgress>
    fun refreshStatus()
    fun downloadArea(
        regionName: String,
        center: GeoPoint,
        radiusKm: Double = 16.0,
        minZoom: Double = 9.0,
        maxZoom: Double = 14.5,
        styleUri: String = MapTheme.SERIOUS.styleAssetUri
    )
    fun downloadRouteCorridor(
        corridorName: String,
        boxes: List<CorridorBounds>,
        minZoom: Double = 9.0,
        maxZoom: Double = 14.0,
        styleUri: String = MapTheme.SERIOUS.styleAssetUri
    )
    fun clearOfflineMaps(onComplete: (Boolean) -> Unit = {})
}

/**
 * Static helper for configuring MapLibre's persistent ambient vector tile/font/sprite cache.
 */
object OfflineMapManager {
    fun configureAmbientCache(
        context: Context,
        maxBytes: Long = DEFAULT_AMBIENT_CACHE_BYTES
    ) {
        runCatching {
            val manager = OfflineManager.getInstance(context.applicationContext)
            manager.setMaximumAmbientCacheSize(
                maxBytes,
                object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() = Unit
                    override fun onError(message: String) = Unit
                }
            )
        }
    }
}

/**
 * Live MapLibre 11.8.0 implementation of [OfflineMapController] storing vector tile pyramids,
 * sprites, and fonts in MapLibre's persistent SQLite offline database.
 */
class MapLibreOfflineMapController(context: Context) : OfflineMapController {

    private val appContext: Context = context.applicationContext
    private val pixelRatio: Float = appContext.resources.displayMetrics.density.coerceIn(1f, 3f)

    private val _progressFlow = MutableStateFlow(OfflineDownloadProgress())
    override val progressFlow: StateFlow<OfflineDownloadProgress> = _progressFlow.asStateFlow()

    @Volatile
    private var activeRegion: OfflineRegion? = null

    @Volatile
    private var corridorToken: Int = 0

    private fun managerOrNull(): OfflineManager? = runCatching {
        OfflineManager.getInstance(appContext)
    }.getOrNull()

    override fun refreshStatus() {
        val manager = managerOrNull() ?: return
        runCatching {
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val regions = offlineRegions ?: emptyArray()
                    if (regions.isEmpty()) {
                        _progressFlow.value = _progressFlow.value.copy(
                            isDownloading = false,
                            progress = 0f,
                            completedTiles = 0L,
                            requiredTiles = 0L,
                            downloadedBytes = 0L,
                            regionCount = 0
                        )
                        return
                    }

                    var remaining = regions.size
                    var totalCompleted = 0L
                    var totalRequired = 0L
                    var totalBytes = 0L
                    var anyDownloading = false

                    for (region in regions) {
                        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                            override fun onStatus(status: OfflineRegionStatus?) {
                                if (status != null) {
                                    totalCompleted += status.completedResourceCount
                                    totalRequired += status.requiredResourceCount
                                    totalBytes += status.completedResourceSize
                                    if (status.downloadState == OfflineRegion.STATE_ACTIVE && !status.isComplete) {
                                        anyDownloading = true
                                    }
                                }
                                remaining -= 1
                                if (remaining <= 0) {
                                    val fraction = if (totalRequired > 0L) {
                                        (totalCompleted.toFloat() / totalRequired.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        1f
                                    }
                                    _progressFlow.value = OfflineDownloadProgress(
                                        isDownloading = anyDownloading,
                                        progress = fraction,
                                        completedTiles = totalCompleted,
                                        requiredTiles = totalRequired,
                                        downloadedBytes = totalBytes,
                                        regionCount = regions.size,
                                        errorMessage = null
                                    )
                                }
                            }

                            override fun onError(error: String?) {
                                remaining -= 1
                                if (remaining <= 0) {
                                    _progressFlow.value = _progressFlow.value.copy(
                                        regionCount = regions.size,
                                        downloadedBytes = totalBytes,
                                        errorMessage = error
                                    )
                                }
                            }
                        })
                    }
                }

                override fun onError(error: String) {
                    _progressFlow.value = _progressFlow.value.copy(
                        isDownloading = false,
                        errorMessage = error
                    )
                }
            })
        }.onFailure { err ->
            _progressFlow.value = _progressFlow.value.copy(
                isDownloading = false,
                errorMessage = err.message
            )
        }
    }

    override fun downloadArea(
        regionName: String,
        center: GeoPoint,
        radiusKm: Double,
        minZoom: Double,
        maxZoom: Double,
        styleUri: String
    ) {
        val manager = managerOrNull() ?: run {
            _progressFlow.value = _progressFlow.value.copy(
                isDownloading = false,
                errorMessage = "Offline map engine unavailable"
            )
            return
        }

        corridorToken += 1
        val latDelta = radiusKm / 111.32
        val cosLat = cos(Math.toRadians(center.lat)).coerceAtLeast(0.2)
        val lonDelta = radiusKm / (111.32 * cosLat)

        val northEast = LatLng(
            (center.lat + latDelta).coerceIn(-85.0, 85.0),
            (center.lon + lonDelta).coerceIn(-180.0, 180.0)
        )
        val southWest = LatLng(
            (center.lat - latDelta).coerceIn(-85.0, 85.0),
            (center.lon - lonDelta).coerceIn(-180.0, 180.0)
        )
        val bounds = LatLngBounds.Builder()
            .include(northEast)
            .include(southWest)
            .build()

        val definition = OfflineTilePyramidRegionDefinition(
            styleUri,
            bounds,
            minZoom,
            maxZoom,
            pixelRatio
        )
        val metadata = regionName.toByteArray(Charsets.UTF_8)

        _progressFlow.value = _progressFlow.value.copy(
            isDownloading = true,
            progress = 0f,
            errorMessage = null
        )

        runCatching {
            manager.createOfflineRegion(
                definition,
                metadata,
                object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) {
                        activeRegion = offlineRegion
                        observeAndStartRegion(offlineRegion)
                    }

                    override fun onError(error: String) {
                        _progressFlow.value = _progressFlow.value.copy(
                            isDownloading = false,
                            errorMessage = error
                        )
                    }
                }
            )
        }.onFailure { err ->
            _progressFlow.value = _progressFlow.value.copy(
                isDownloading = false,
                errorMessage = err.message
            )
        }
    }

    override fun downloadRouteCorridor(
        corridorName: String,
        boxes: List<CorridorBounds>,
        minZoom: Double,
        maxZoom: Double,
        styleUri: String
    ) {
        val cappedBoxes = boxes.take(MAX_CORRIDOR_BOXES)
        if (cappedBoxes.isEmpty()) return

        val manager = managerOrNull() ?: run {
            _progressFlow.value = _progressFlow.value.copy(
                isDownloading = false,
                errorMessage = "Offline map engine unavailable"
            )
            return
        }

        // Cancel any previous corridor/area download cleanly before starting this sequence
        activeRegion?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        activeRegion = null
        corridorToken += 1
        val token = corridorToken

        _progressFlow.value = _progressFlow.value.copy(
            isDownloading = true,
            progress = 0f,
            completedTiles = 0L,
            requiredTiles = 0L,
            downloadedBytes = 0L,
            errorMessage = null
        )

        var cumulativeCompletedTiles = 0L
        var cumulativeRequiredTiles = 0L
        var cumulativeBytes = 0L
        var lastError: String? = null

        fun downloadNext(index: Int) {
            if (token != corridorToken) return
            if (index >= cappedBoxes.size) {
                _progressFlow.value = _progressFlow.value.copy(
                    isDownloading = false,
                    progress = 1f,
                    completedTiles = cumulativeCompletedTiles,
                    requiredTiles = cumulativeRequiredTiles,
                    downloadedBytes = cumulativeBytes,
                    errorMessage = lastError
                )
                refreshStatus()
                return
            }

            val box = cappedBoxes[index]
            val bounds = runCatching {
                LatLngBounds.from(
                    box.north.coerceIn(-85.0, 85.0),
                    box.east.coerceIn(-180.0, 180.0),
                    box.south.coerceIn(-85.0, 85.0),
                    box.west.coerceIn(-180.0, 180.0)
                )
            }.getOrElse { err ->
                lastError = err.message
                downloadNext(index + 1)
                return
            }

            val definition = OfflineTilePyramidRegionDefinition(
                styleUri,
                bounds,
                minZoom,
                maxZoom,
                pixelRatio
            )
            val metadata = "${corridorName}_${index + 1}".toByteArray(Charsets.UTF_8)

            runCatching {
                manager.createOfflineRegion(
                    definition,
                    metadata,
                    object : OfflineManager.CreateOfflineRegionCallback {
                        override fun onCreate(offlineRegion: OfflineRegion) {
                            if (token != corridorToken) {
                                offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                return
                            }
                            activeRegion = offlineRegion
                            var finishedThisBox = false
                            offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                                override fun onStatusChanged(status: OfflineRegionStatus) {
                                    if (token != corridorToken || finishedThisBox) return
                                    val req = status.requiredResourceCount
                                    val done = status.completedResourceCount
                                    val boxFraction = if (req > 0L) {
                                        (done.toFloat() / req.toFloat()).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    val overall = ((index + boxFraction) / cappedBoxes.size.toFloat())
                                        .coerceIn(0f, 1f)

                                    _progressFlow.value = _progressFlow.value.copy(
                                        isDownloading = true,
                                        progress = overall,
                                        completedTiles = cumulativeCompletedTiles + done,
                                        requiredTiles = cumulativeRequiredTiles + req,
                                        downloadedBytes = cumulativeBytes + status.completedResourceSize,
                                        regionCount = (_progressFlow.value.regionCount).coerceAtLeast(index + 1),
                                        errorMessage = lastError
                                    )

                                    if (status.isComplete) {
                                        finishedThisBox = true
                                        cumulativeCompletedTiles += done
                                        cumulativeRequiredTiles += req
                                        cumulativeBytes += status.completedResourceSize
                                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                        activeRegion = null
                                        downloadNext(index + 1)
                                    }
                                }

                                override fun onError(error: OfflineRegionError) {
                                    if (token != corridorToken || finishedThisBox) return
                                    finishedThisBox = true
                                    lastError = "${error.reason}: ${error.message}"
                                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                    activeRegion = null
                                    downloadNext(index + 1)
                                }

                                override fun mapboxTileCountLimitExceeded(limit: Long) {
                                    if (token != corridorToken || finishedThisBox) return
                                    finishedThisBox = true
                                    lastError = "Tile limit exceeded ($limit tiles)"
                                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                                    activeRegion = null
                                    downloadNext(index + 1)
                                }
                            })
                            offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
                        }

                        override fun onError(error: String) {
                            if (token != corridorToken) return
                            lastError = error
                            downloadNext(index + 1)
                        }
                    }
                )
            }.onFailure { err ->
                lastError = err.message
                downloadNext(index + 1)
            }
        }

        downloadNext(0)
    }

    override fun clearOfflineMaps(onComplete: (Boolean) -> Unit) {
        val manager = managerOrNull() ?: run {
            onComplete(false)
            return
        }

        corridorToken += 1
        activeRegion?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        activeRegion = null

        runCatching {
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val regions = offlineRegions ?: emptyArray()
                    val finishAmbientClear = {
                        manager.clearAmbientCache(object : OfflineManager.FileSourceCallback {
                            override fun onSuccess() {
                                _progressFlow.value = OfflineDownloadProgress()
                                onComplete(true)
                            }

                            override fun onError(message: String) {
                                _progressFlow.value = OfflineDownloadProgress(errorMessage = message)
                                onComplete(false)
                            }
                        })
                    }

                    if (regions.isEmpty()) {
                        finishAmbientClear()
                        return
                    }

                    var remaining = regions.size
                    for (region in regions) {
                        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                            override fun onDelete() {
                                remaining -= 1
                                if (remaining <= 0) finishAmbientClear()
                            }

                            override fun onError(error: String) {
                                remaining -= 1
                                if (remaining <= 0) finishAmbientClear()
                            }
                        })
                    }
                }

                override fun onError(error: String) {
                    _progressFlow.value = _progressFlow.value.copy(errorMessage = error)
                    onComplete(false)
                }
            })
        }.onFailure { err ->
            _progressFlow.value = _progressFlow.value.copy(errorMessage = err.message)
            onComplete(false)
        }
    }

    private fun observeAndStartRegion(region: OfflineRegion) {
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val required = status.requiredResourceCount
                val completed = status.completedResourceCount
                val fraction = if (required > 0L) {
                    (completed.toFloat() / required.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                val isDone = status.isComplete
                _progressFlow.value = OfflineDownloadProgress(
                    isDownloading = !isDone,
                    progress = if (isDone) 1f else fraction,
                    completedTiles = completed,
                    requiredTiles = required,
                    downloadedBytes = status.completedResourceSize,
                    regionCount = _progressFlow.value.regionCount.coerceAtLeast(1),
                    errorMessage = null
                )

                if (isDone) {
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    activeRegion = null
                    refreshStatus()
                }
            }

            override fun onError(error: OfflineRegionError) {
                _progressFlow.value = _progressFlow.value.copy(
                    isDownloading = false,
                    errorMessage = "${error.reason}: ${error.message}"
                )
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                _progressFlow.value = _progressFlow.value.copy(
                    isDownloading = false,
                    errorMessage = "Tile limit exceeded ($limit tiles)"
                )
            }
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }
}

/**
 * Pure-JVM no-op implementation used in unit tests and previews.
 */
class NoOpOfflineMapController : OfflineMapController {
    private val _progressFlow = MutableStateFlow(OfflineDownloadProgress())
    override val progressFlow: StateFlow<OfflineDownloadProgress> = _progressFlow.asStateFlow()

    var lastCorridorName: String? = null
    var lastCorridorBoxes: List<CorridorBounds> = emptyList()

    override fun refreshStatus() = Unit

    override fun downloadArea(
        regionName: String,
        center: GeoPoint,
        radiusKm: Double,
        minZoom: Double,
        maxZoom: Double,
        styleUri: String
    ) = Unit

    override fun downloadRouteCorridor(
        corridorName: String,
        boxes: List<CorridorBounds>,
        minZoom: Double,
        maxZoom: Double,
        styleUri: String
    ) {
        lastCorridorName = corridorName
        lastCorridorBoxes = boxes
    }

    override fun clearOfflineMaps(onComplete: (Boolean) -> Unit) {
        lastCorridorName = null
        lastCorridorBoxes = emptyList()
        _progressFlow.value = OfflineDownloadProgress()
        onComplete(true)
    }
}
