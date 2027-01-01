package com.clearway.nav.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarLocation
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.PlaceMarker
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat
import com.clearway.nav.R
import com.clearway.nav.domain.DataSourceBadge
import com.clearway.nav.domain.DistanceFormatter
import com.clearway.nav.domain.GeoMath
import com.clearway.nav.domain.RoadSituation
import com.clearway.nav.domain.Severity
import com.clearway.nav.domain.SituationType

/**
 * Lists live and cached roadworks, closures, and congestion sorted by proximity to the vehicle.
 * Provides a 1-tap `Report Roadworks` button and `Traffic` overlay toggle in the action strip.
 */
@Suppress("DEPRECATION")
class CarRoadSituationsScreen(
    carContext: CarContext,
    private val session: ClearwayCarSession
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val state = session.navViewModel.uiState.value
        val origin = state.vehicle.location
        val unit = state.prefs.distanceUnit

        val sortedSituations = state.situations
            .sortedBy { GeoMath.distanceMeters(origin, it.location) }
            .take(MAX_ITEMS)

        val builder = PlaceListNavigationTemplate.Builder()
            .setHeaderAction(Action.BACK)
            .setTitle("Road Situations")
            .setActionStrip(buildActionStrip(state.prefs.showTrafficGlow))
            .setLoading(state.isRefreshingSituations && sortedSituations.isEmpty())

        if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5) {
            builder.setOnContentRefreshListener {
                session.navViewModel.refreshSituations()
                invalidate()
            }
        }

        if (!(state.isRefreshingSituations && sortedSituations.isEmpty())) {
            val listBuilder = ItemList.Builder()
                .setNoItemsMessage("No active road disruptions nearby")

            sortedSituations.forEach { situation ->
                val distMeters = GeoMath.distanceMeters(origin, situation.location)
                val distText = DistanceFormatter.formatDistance(distMeters, unit)
                val delayTag = if (situation.delayMinutes > 0) " · +${situation.delayMinutes} min" else ""

                val place = Place.Builder(
                    CarLocation.create(situation.location.lat, situation.location.lon)
                )
                    .setMarker(
                        PlaceMarker.Builder()
                            .setColor(markerColorFor(situation))
                            .build()
                    )
                    .build()

                val row = Row.Builder()
                    .setTitle("${situation.title}$delayTag")
                    .addText("$distText · ${situation.roadName}")
                    .addText("${sourceBadgeLabel(situation.source)} · ${typeLabel(situation.type)}")
                    .setMetadata(Metadata.Builder().setPlace(place).build())
                    .setOnClickListener {
                        session.navViewModel.onSituationClicked(situation)
                        CarToast.makeText(
                            carContext,
                            "Focused ${situation.roadName}",
                            CarToast.LENGTH_SHORT
                        ).show()
                        screenManager.pop()
                    }
                    .build()

                listBuilder.addItem(row)
            }

            builder.setItemList(listBuilder.build())
        }

        return builder.build()
    }

    private fun buildActionStrip(trafficEnabled: Boolean): ActionStrip {
        val reportRoadworksAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_report))
                    .setTint(CarTemplateMapper.ClearwayAmber)
                    .build()
            )
            .setOnClickListener {
                session.navViewModel.submitUserReport(SituationType.ROADWORKS, Severity.HIGH)
                CarToast.makeText(carContext, "Roadworks reported", CarToast.LENGTH_SHORT).show()
                invalidate()
            }
            .build()

        val trafficToggleAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_traffic))
                    .setTint(
                        if (trafficEnabled) CarTemplateMapper.ClearwayEmerald else CarColor.DEFAULT
                    )
                    .build()
            )
            .setOnClickListener {
                val next = !trafficEnabled
                session.navViewModel.toggleTrafficGlow()
                CarToast.makeText(
                    carContext,
                    if (next) "Traffic glow on" else "Traffic glow off",
                    CarToast.LENGTH_SHORT
                ).show()
                invalidate()
            }
            .build()

        return ActionStrip.Builder()
            .addAction(reportRoadworksAction)
            .addAction(trafficToggleAction)
            .build()
    }

    private fun markerColorFor(situation: RoadSituation): CarColor = when (situation.severity) {
        Severity.CRITICAL -> CarTemplateMapper.ClearwayRed
        Severity.HIGH -> CarTemplateMapper.ClearwayAmber
        Severity.MODERATE -> CarColor.YELLOW
        Severity.LOW -> CarTemplateMapper.ClearwayBlue
    }

    private fun typeLabel(type: SituationType): String = when (type) {
        SituationType.ROADWORKS -> "Roadworks"
        SituationType.CONGESTION -> "Congestion"
        SituationType.CLOSURE -> "Closure"
        SituationType.ACCIDENT -> "Incident"
        SituationType.HAZARD -> "Hazard"
    }

    private fun sourceBadgeLabel(badge: DataSourceBadge): String = when (badge) {
        DataSourceBadge.LIVE_OSM -> "Live OSM"
        DataSourceBadge.LIVE_TOMTOM -> "Live TomTom"
        DataSourceBadge.USER_REPORTED -> "User Reported"
        DataSourceBadge.SIMULATED -> "Simulated"
    }

    companion object {
        private const val MAX_ITEMS = 6
    }
}
