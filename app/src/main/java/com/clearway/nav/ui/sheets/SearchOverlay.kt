package com.clearway.nav.ui.sheets

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stadium
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clearway.nav.domain.SavedPlace
import com.clearway.nav.domain.SearchPlace
import com.clearway.nav.ui.theme.ClearwayColors
import com.clearway.nav.ui.theme.ClearwayMotion
import kotlinx.coroutines.delay

private val SearchOverlayBg = Color(0xFF1B1C1E)

@Composable
fun SearchOverlay(
    visible: Boolean,
    query: String,
    isSearching: Boolean,
    searchResults: List<SearchPlace>,
    savedPlaces: List<SavedPlace>,
    recentPlaces: List<SearchPlace>,
    quickDestinations: List<SearchPlace>,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onSelectPlace: (SearchPlace) -> Unit,
    onSelectSavedPlace: (SavedPlace) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart)) +
            slideInVertically(
                animationSpec = tween(ClearwayMotion.HudTransitionMs, easing = ClearwayMotion.EaseOutQuart),
                initialOffsetY = { (it * 0.08f).toInt() }
            ),
        exit = fadeOut(animationSpec = tween(200)) +
            slideOutVertically(
                animationSpec = tween(200),
                targetOffsetY = { (it * 0.06f).toInt() }
            ),
        modifier = modifier
    ) {
        val focusRequester = remember { FocusRequester() }
        val keyboardController = LocalSoftwareKeyboardController.current

        LaunchedEffect(visible) {
            if (visible) {
                delay(120)
                runCatching { focusRequester.requestFocus() }
                keyboardController?.show()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SearchOverlayBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top rounded pill search bar matching Uber Driver dark charcoal aesthetic
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .height(52.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(ClearwayColors.SearchFieldBg)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        keyboardController?.hide()
                        onClose()
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = ClearwayColors.TextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search for places",
                            color = ClearwayColors.TextSecondary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = ClearwayColors.TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        cursorBrush = SolidColor(ClearwayColors.GoBlueBright),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                val firstResult = searchResults.firstOrNull()
                                if (firstResult != null) {
                                    keyboardController?.hide()
                                    onSelectPlace(firstResult)
                                }
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                }

                when {
                    isSearching -> {
                        Box(
                            modifier = Modifier.size(40.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ClearwayColors.TextSecondary
                            )
                        }
                    }

                    query.isNotEmpty() -> {
                        IconButton(
                            onClick = { onQueryChange("") },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = ClearwayColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    else -> {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }

            HorizontalDivider(color = ClearwayColors.HairlineDivider, thickness = 0.8.dp)

            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                if (query.isBlank()) {
                    if (savedPlaces.isNotEmpty()) {
                        itemsIndexed(savedPlaces, key = { idx, p -> "saved_${idx}_${p.label}" }) { index, saved ->
                            SavedPlaceRow(
                                place = saved,
                                onClick = {
                                    keyboardController?.hide()
                                    onSelectSavedPlace(saved)
                                }
                            )
                            if (index < savedPlaces.lastIndex) {
                                InsetDivider()
                            }
                        }
                        item(key = "saved_spacer") {
                            SectionSpacer()
                        }
                    }

                    if (recentPlaces.isNotEmpty()) {
                        item(key = "recent_header") {
                            SectionHeader(title = "Recent")
                        }
                        itemsIndexed(recentPlaces, key = { idx, p -> "recent_${idx}_${p.id}" }) { index, place ->
                            SearchPlaceRow(
                                place = place,
                                icon = Icons.Rounded.History,
                                iconTint = ClearwayColors.TextSecondary,
                                onClick = {
                                    keyboardController?.hide()
                                    onSelectPlace(place)
                                }
                            )
                            if (index < recentPlaces.lastIndex) {
                                InsetDivider()
                            }
                        }
                        item(key = "recent_spacer") {
                            SectionSpacer()
                        }
                    }

                    if (quickDestinations.isNotEmpty()) {
                        item(key = "quick_header") {
                            SectionHeader(title = "Quick York destinations")
                        }
                        itemsIndexed(quickDestinations, key = { idx, p -> "quick_${idx}_${p.id}" }) { index, place ->
                            SearchPlaceRow(
                                place = place,
                                icon = iconForCategory(place.category),
                                iconTint = ClearwayColors.TextPrimary,
                                onClick = {
                                    keyboardController?.hide()
                                    onSelectPlace(place)
                                }
                            )
                            if (index < quickDestinations.lastIndex) {
                                InsetDivider()
                            }
                        }
                    }
                } else {
                    if (searchResults.isEmpty() && !isSearching) {
                        item(key = "empty_state") {
                            EmptySearchState(query = query)
                        }
                    } else {
                        itemsIndexed(searchResults, key = { idx, p -> "res_${idx}_${p.id}" }) { index, place ->
                            SearchPlaceRow(
                                place = place,
                                icon = Icons.Rounded.LocationOn,
                                iconTint = ClearwayColors.TextPrimary,
                                onClick = {
                                    keyboardController?.hide()
                                    onSelectPlace(place)
                                }
                            )
                            if (index < searchResults.lastIndex) {
                                InsetDivider()
                            }
                        }
                    }
                }

                item(key = "bottom_pad") {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun SavedPlaceRow(
    place: SavedPlace,
    onClick: () -> Unit
) {
    val icon = when (place.iconKey.lowercase()) {
        "home" -> Icons.Rounded.Home
        "work" -> Icons.Rounded.Work
        else -> Icons.Rounded.Place
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(ClearwayColors.SearchFieldBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = place.label,
                tint = ClearwayColors.TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.label,
                color = ClearwayColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = place.address,
                color = ClearwayColors.TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "Saved",
            color = ClearwayColors.TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
private fun SearchPlaceRow(
    place: SearchPlace,
    icon: ImageVector,
    iconTint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(0xFF24262A)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.name,
                color = ClearwayColors.TextPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (place.subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = place.subtitle,
                    color = ClearwayColors.TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = ClearwayColors.TextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun SectionSpacer() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .background(Color(0xFF141517))
    )
}

@Composable
private fun InsetDivider() {
    HorizontalDivider(
        color = ClearwayColors.HairlineDivider,
        thickness = 0.75.dp,
        modifier = Modifier.padding(start = 72.dp, end = 20.dp)
    )
}

@Composable
private fun EmptySearchState(query: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(ClearwayColors.SearchFieldBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = ClearwayColors.TextMuted,
                modifier = Modifier.size(22.dp)
            )
        }
        Text(
            text = "No places found for \"$query\"",
            color = ClearwayColors.TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = "Try a street name, postcode, or landmark in York",
            color = ClearwayColors.TextSecondary,
            fontSize = 13.sp
        )
    }
}

private fun iconForCategory(category: String): ImageVector = when (category.lowercase()) {
    "retail", "shopping" -> Icons.Rounded.Storefront
    "station", "rail", "transit" -> Icons.Rounded.Train
    "hospital", "health" -> Icons.Rounded.LocalHospital
    "university", "education" -> Icons.Rounded.School
    "stadium", "sport", "leisure" -> Icons.Rounded.Stadium
    "home" -> Icons.Rounded.Home
    "work" -> Icons.Rounded.Work
    else -> Icons.Rounded.Place
}
