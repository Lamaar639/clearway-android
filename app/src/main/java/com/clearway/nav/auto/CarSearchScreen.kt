package com.clearway.nav.auto

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.clearway.nav.R
import com.clearway.nav.domain.SearchPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Steering-wheel voice and keyboard destination search screen powered by [SearchTemplate].
 *
 * Uses [com.clearway.nav.viewmodel.NavViewModel.searchPlacesForAuto] with a 300 ms debounce
 * so online/offline searches never interfere with the phone's SearchOverlay query state.
 */
class CarSearchScreen(
    carContext: CarContext,
    private val session: ClearwayCarSession
) : Screen(carContext) {

    private val screenScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var searchJob: Job? = null

    private var currentQuery: String = ""
    private var isSearching: Boolean = false
    private var results: List<SearchPlace> = emptyList()

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                searchJob?.cancel()
                screenScope.cancel()
            }
        })
    }

    private val searchCallback = object : SearchTemplate.SearchCallback {
        override fun onSearchTextChanged(searchText: String) {
            currentQuery = searchText
            scheduleSearch(searchText, immediate = false)
        }

        override fun onSearchSubmitted(searchText: String) {
            currentQuery = searchText
            scheduleSearch(searchText, immediate = true)
        }
    }

    override fun onGetTemplate(): Template {
        val builder = SearchTemplate.Builder(searchCallback)
            .setHeaderAction(Action.BACK)
            .setSearchHint("Search destination")
            .setInitialSearchText(currentQuery)
            .setShowKeyboardByDefault(true)
            .setLoading(isSearching)

        if (!isSearching) {
            val itemsToShow = if (currentQuery.isBlank()) {
                buildQuickPickPlaces()
            } else {
                results
            }
            builder.setItemList(buildItemList(itemsToShow))
        }

        return builder.build()
    }

    private fun scheduleSearch(query: String, immediate: Boolean) {
        searchJob?.cancel()
        val trimmed = query.trim()

        if (trimmed.isEmpty()) {
            isSearching = false
            results = emptyList()
            invalidate()
            return
        }

        searchJob = screenScope.launch {
            isSearching = true
            invalidate()
            if (!immediate) {
                delay(SEARCH_DEBOUNCE_MS)
            }
            val found = runCatching {
                session.navViewModel.searchPlacesForAuto(trimmed)
            }.getOrDefault(emptyList())

            if (currentQuery.trim() == trimmed) {
                results = found
                isSearching = false
                invalidate()
            }
        }
    }

    private fun buildQuickPickPlaces(): List<SearchPlace> {
        val state = session.navViewModel.uiState.value
        val combined = ArrayList<SearchPlace>(MAX_ITEMS)
        val seenIds = HashSet<String>()

        val orderedSaved = state.savedPlaces.sortedBy {
            when (it.iconKey.lowercase()) {
                "home" -> 0
                "work" -> 1
                else -> 2
            }
        }
        for (saved in orderedSaved) {
            if (combined.size >= MAX_ITEMS) break
            val place = SearchPlace(
                id = "saved_${saved.label.lowercase()}",
                name = saved.label,
                subtitle = saved.address,
                location = saved.location,
                category = saved.iconKey
            )
            if (seenIds.add(place.id)) {
                combined.add(place)
            }
        }

        for (recent in state.recentPlaces) {
            if (combined.size >= MAX_ITEMS) break
            if (seenIds.add(recent.id)) {
                combined.add(recent)
            }
        }

        return combined.take(MAX_ITEMS)
    }

    private fun buildItemList(places: List<SearchPlace>): ItemList {
        val state = session.navViewModel.uiState.value
        val origin = state.vehicle.location
        val unit = state.prefs.distanceUnit

        val listBuilder = ItemList.Builder()
            .setNoItemsMessage(
                if (currentQuery.isBlank()) {
                    "Type or speak a destination, or save Home & Work in Clearway Settings"
                } else {
                    "No matching places found"
                }
            )

        places.take(MAX_ITEMS).forEach { place ->
            val subtitle = CarTemplateMapper.formatPlaceDistanceSubtitle(origin, place, unit)
            val iconRes = when (place.category.lowercase()) {
                "home" -> R.drawable.ic_car_home
                "work" -> R.drawable.ic_car_work
                else -> R.drawable.ic_car_place
            }
            val row = Row.Builder()
                .setTitle(place.name.ifBlank { "Destination" })
                .addText(subtitle)
                .setImage(
                    CarIcon.Builder(IconCompat.createWithResource(carContext, iconRes)).build()
                )
                .setOnClickListener {
                    session.navViewModel.selectDestination(place)
                    screenManager.push(CarRoutePreviewScreen(carContext, session))
                }
                .build()
            listBuilder.addItem(row)
        }

        return listBuilder.build()
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val MAX_ITEMS = 6
    }
}
