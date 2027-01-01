package com.clearway.nav.auto

import android.text.Spannable
import android.text.SpannableString
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.DurationSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.RoutePreviewNavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import com.clearway.nav.R
import com.clearway.nav.domain.NavRoute
import kotlin.math.roundToInt

/**
 * Displays up to 3 route alternatives over the live MapLibre surface using
 * [RoutePreviewNavigationTemplate], highlighting whichever route is focused.
 */
@Suppress("DEPRECATION")
class CarRoutePreviewScreen(
    carContext: CarContext,
    private val session: ClearwayCarSession
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val state = session.navViewModel.uiState.value
        val title = state.selectedDestination?.name?.takeIf { it.isNotBlank() } ?: "Route Preview"

        if (state.isRouting) {
            return RoutePreviewNavigationTemplate.Builder()
                .setHeaderAction(Action.BACK)
                .setTitle(title)
                .setLoading(true)
                .build()
        }

        val displayedRoutes = state.routes.take(MAX_ROUTES)
        if (displayedRoutes.isEmpty()) {
            val destination = state.selectedDestination
            val retryAction = if (destination != null) {
                Action.Builder()
                    .setTitle("Retry")
                    .setOnClickListener {
                        session.navViewModel.selectDestination(destination)
                        invalidate()
                    }
                    .build()
            } else {
                Action.Builder()
                    .setTitle("Back")
                    .setOnClickListener { screenManager.pop() }
                    .build()
            }
            return MessageTemplate.Builder(state.routeError ?: "Could not calculate a route.")
                .setHeaderAction(Action.BACK)
                .setTitle(title)
                .addAction(retryAction)
                .build()
        }

        val selectedIndex = displayedRoutes
            .indexOfFirst { it.id == state.selectedRouteId }
            .takeIf { it >= 0 } ?: 0

        val listBuilder = ItemList.Builder()
            .setSelectedIndex(selectedIndex)
            .setOnSelectedListener { index ->
                displayedRoutes.getOrNull(index)?.let { route ->
                    session.navViewModel.selectRoute(route.id)
                }
            }

        val unit = state.prefs.distanceUnit
        displayedRoutes.forEach { route ->
            listBuilder.addItem(buildRouteRow(route, unit))
        }

        val navigateAction = Action.Builder()
            .setTitle("Navigate")
            .setOnClickListener {
                session.navViewModel.startNavigation(simulate = false)
                screenManager.popToRoot()
            }
            .build()

        val simulateAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_sim))
                    .setTint(CarTemplateMapper.ClearwayBlue)
                    .build()
            )
            .setOnClickListener {
                session.navViewModel.startNavigation(simulate = true)
                screenManager.popToRoot()
            }
            .build()

        return RoutePreviewNavigationTemplate.Builder()
            .setHeaderAction(Action.BACK)
            .setTitle(title)
            .setLoading(false)
            .setItemList(listBuilder.build())
            .setNavigateAction(navigateAction)
            .setActionStrip(ActionStrip.Builder().addAction(simulateAction).build())
            .build()
    }

    private fun buildRouteRow(
        route: NavRoute,
        unit: com.clearway.nav.domain.DistanceUnit
    ): Row {
        val totalSeconds = (route.durationSeconds + route.delaySeconds).coerceAtLeast(60.0).toLong()
        val labelSuffix = " · ${route.label.ifBlank { "Route" }}"
        val titleSpannable = SpannableString(" $labelSuffix").apply {
            setSpan(DurationSpan.create(totalSeconds), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val delayMinutes = (route.delaySeconds / 60.0).roundToInt()
        val tagPart = when {
            delayMinutes >= 2 -> " · +$delayMinutes min delay"
            route.tag.isNotBlank() -> " · ${route.tag}"
            else -> " · Clear"
        }
        val distSpannable = SpannableString(" $tagPart").apply {
            setSpan(
                DistanceSpan.create(CarTemplateMapper.toCarDistance(route.distanceMeters, unit)),
                0,
                1,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        val rowBuilder = Row.Builder()
            .setTitle(titleSpannable)
            .addText(distSpannable)

        if (route.intersectingSituations.isNotEmpty()) {
            val count = route.intersectingSituations.size
            val lead = route.intersectingSituations.first()
            val summary = if (count == 1) {
                "${lead.title} on ${lead.roadName}"
            } else {
                "$count disruptions · ${lead.roadName}"
            }
            rowBuilder.addText(summary)
        }

        return rowBuilder.build()
    }

    companion object {
        private const val MAX_ROUTES = 3
    }
}
