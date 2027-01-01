package com.clearway.nav.auto

import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.core.graphics.drawable.IconCompat
import com.clearway.nav.R
import com.clearway.nav.domain.AppMode
import com.clearway.nav.domain.CameraMode
import com.clearway.nav.domain.NavUiState

/**
 * Primary Android Auto driving screen backed by Clearway's live MapLibre surface renderer.
 *
 * Uses [NavigationTemplate] with dark obsidian chrome, 4-action primary strip
 * (Search, Roadworks, Traffic, Drive/Stop), and 4-action map strip
 * (Pan, Zoom In, Zoom Out, Recenter/Overview).
 */
class ClearwayCarMapScreen(
    carContext: CarContext,
    private val session: ClearwayCarSession
) : Screen(carContext) {

    override fun onGetTemplate(): Template {
        val state = session.navViewModel.uiState.value

        val builder = NavigationTemplate.Builder()
            .setBackgroundColor(CarTemplateMapper.ClearwayObsidian)
            .setActionStrip(buildPrimaryActionStrip(state))
            .setMapActionStrip(buildMapActionStrip(state))
            .setPanModeListener { isInPanMode ->
                session.onPanModeChanged(isInPanMode)
            }

        CarTemplateMapper.buildRoutingInfo(state)?.let { routingInfo ->
            builder.setNavigationInfo(routingInfo)
        }

        CarTemplateMapper.buildTravelEstimate(state)?.let { estimate ->
            builder.setDestinationTravelEstimate(estimate)
        }

        return builder.build()
    }

    private fun buildPrimaryActionStrip(state: NavUiState): ActionStrip {
        val searchAction = Action.Builder()
            .setIcon(carIcon(R.drawable.ic_car_search))
            .setOnClickListener {
                screenManager.push(CarSearchScreen(carContext, session))
            }
            .build()

        val roadworksAction = Action.Builder()
            .setIcon(carIcon(R.drawable.ic_car_roadworks))
            .setOnClickListener {
                screenManager.push(CarRoadSituationsScreen(carContext, session))
            }
            .build()

        val trafficAction = Action.Builder()
            .setIcon(
                CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_traffic))
                    .setTint(
                        if (state.prefs.showTrafficGlow) {
                            CarTemplateMapper.ClearwayEmerald
                        } else {
                            androidx.car.app.model.CarColor.DEFAULT
                        }
                    )
                    .build()
            )
            .setOnClickListener {
                val enabling = !state.prefs.showTrafficGlow
                session.navViewModel.toggleTrafficGlow()
                CarToast.makeText(
                    carContext,
                    if (enabling) "Traffic glow on" else "Traffic glow off",
                    CarToast.LENGTH_SHORT
                ).show()
            }
            .build()

        val driveOrStopAction = when (state.mode) {
            AppMode.NAVIGATING -> Action.Builder()
                .setIcon(
                    CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_stop))
                        .setTint(CarTemplateMapper.ClearwayRed)
                        .build()
                )
                .setOnClickListener {
                    session.navViewModel.endNavigation()
                }
                .build()

            AppMode.FREE_DRIVE -> Action.Builder()
                .setIcon(
                    CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_stop))
                        .setTint(CarTemplateMapper.ClearwayAmber)
                        .build()
                )
                .setOnClickListener {
                    session.navViewModel.onBackClick()
                }
                .build()

            else -> Action.Builder()
                .setIcon(
                    CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_car_drive))
                        .setTint(CarTemplateMapper.ClearwayBlue)
                        .build()
                )
                .setOnClickListener {
                    session.navViewModel.goFreeDrive()
                }
                .build()
        }

        return ActionStrip.Builder()
            .addAction(searchAction)
            .addAction(roadworksAction)
            .addAction(trafficAction)
            .addAction(driveOrStopAction)
            .build()
    }

    private fun buildMapActionStrip(state: NavUiState): ActionStrip {
        val zoomInAction = Action.Builder()
            .setIcon(carIcon(R.drawable.ic_car_zoom_in))
            .setOnClickListener { session.zoomIn() }
            .build()

        val zoomOutAction = Action.Builder()
            .setIcon(carIcon(R.drawable.ic_car_zoom_out))
            .setOnClickListener { session.zoomOut() }
            .build()

        val isFollowing = state.mode == AppMode.NAVIGATING && state.cameraMode == CameraMode.FOLLOW_HEADING
        val recenterIconRes = if (isFollowing) R.drawable.ic_car_overview else R.drawable.ic_car_recenter
        val recenterAction = Action.Builder()
            .setIcon(carIcon(recenterIconRes))
            .setOnClickListener { session.recenterOrOverview() }
            .build()

        return ActionStrip.Builder()
            .addAction(Action.PAN)
            .addAction(zoomInAction)
            .addAction(zoomOutAction)
            .addAction(recenterAction)
            .build()
    }

    private fun carIcon(resId: Int): CarIcon =
        CarIcon.Builder(IconCompat.createWithResource(carContext, resId)).build()
}
