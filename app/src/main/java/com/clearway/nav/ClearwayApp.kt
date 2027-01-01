package com.clearway.nav

import android.app.Application
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.clearway.nav.data.ConnectivityMonitor
import com.clearway.nav.data.FileOfflineCacheStore
import com.clearway.nav.data.GeocodingRepository
import com.clearway.nav.data.LocalRoadGraphStore
import com.clearway.nav.data.LocationTracker
import com.clearway.nav.data.NetworkClient
import com.clearway.nav.data.RoadSituationsRepository
import com.clearway.nav.data.RoadSnapper
import com.clearway.nav.data.RouteCorridorCacheManager
import com.clearway.nav.data.RoutingRepository
import com.clearway.nav.data.SavedPlacesStore
import com.clearway.nav.data.TripHistoryStore
import com.clearway.nav.map.MapLibreOfflineMapController
import com.clearway.nav.map.OfflineMapManager
import com.clearway.nav.viewmodel.NavViewModel
import org.maplibre.android.MapLibre

class ClearwayApp : Application(), ViewModelStoreOwner {

    override val viewModelStore: ViewModelStore = ViewModelStore()

    val offlineCache: FileOfflineCacheStore by lazy {
        FileOfflineCacheStore(applicationContext)
    }

    val savedPlacesStore: SavedPlacesStore by lazy {
        SavedPlacesStore(applicationContext)
    }

    val tripHistoryStore: TripHistoryStore by lazy {
        TripHistoryStore(applicationContext)
    }

    val connectivityMonitor: ConnectivityMonitor by lazy {
        ConnectivityMonitor(applicationContext)
    }

    val offlineMapController: MapLibreOfflineMapController by lazy {
        MapLibreOfflineMapController(applicationContext)
    }

    val localRoadGraphStore: LocalRoadGraphStore by lazy {
        LocalRoadGraphStore(offlineCache = offlineCache)
    }

    val geocodingRepository: GeocodingRepository by lazy {
        GeocodingRepository(offlineCache = offlineCache)
    }

    val routingRepository: RoutingRepository by lazy {
        RoutingRepository(
            offlineCache = offlineCache,
            localRoadGraphStore = localRoadGraphStore
        )
    }

    val situationsRepository: RoadSituationsRepository by lazy {
        RoadSituationsRepository(offlineCache = offlineCache)
    }

    val routeCorridorCacheManager: RouteCorridorCacheManager by lazy {
        RouteCorridorCacheManager(
            localRoadGraphStore = localRoadGraphStore,
            situationsRepository = situationsRepository,
            geocodingRepository = geocodingRepository,
            offlineCache = offlineCache
        )
    }

    val roadSnapper: RoadSnapper by lazy {
        RoadSnapper(offlineCache = offlineCache)
    }

    val locationTracker: LocationTracker by lazy {
        LocationTracker(applicationContext)
    }

    val sharedNavViewModel: NavViewModel by lazy {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return NavViewModel(
                    geocodingRepository = geocodingRepository,
                    routingRepository = routingRepository,
                    situationsRepository = situationsRepository,
                    savedPlacesStore = savedPlacesStore,
                    tripHistoryStore = tripHistoryStore,
                    roadSnapper = roadSnapper,
                    localRoadGraphStore = localRoadGraphStore,
                    routeCorridorCacheManager = routeCorridorCacheManager,
                    locationTracker = locationTracker,
                    offlineCache = offlineCache,
                    offlineMapController = offlineMapController,
                    connectivityFlow = connectivityMonitor.onlineFlow,
                    initialOnline = connectivityMonitor.isCurrentlyOnline()
                ) as T
            }
        }
        ViewModelProvider(this, factory)[NavViewModel::class.java]
    }

    override fun onCreate() {
        super.onCreate()
        try {
            NetworkClient.initialize(applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize NetworkClient HTTP cache", t)
        }
        try {
            MapLibre.getInstance(applicationContext)
            OfflineMapManager.configureAmbientCache(applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to initialize MapLibre or configure ambient cache", t)
        }
    }

    companion object {
        private const val TAG = "ClearwayApp"
    }
}
