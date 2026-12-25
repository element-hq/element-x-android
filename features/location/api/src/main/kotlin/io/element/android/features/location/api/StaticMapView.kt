/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.location.api

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import coil3.Extras
import coil3.asImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.element.android.compound.theme.ElementTheme
import io.element.android.features.enterprise.api.remoteconfig.MapTilerConfig
import io.element.android.features.location.api.internal.StaticMapPlaceholder
import io.element.android.features.location.api.internal.centerBottomEdge
import io.element.android.features.location.api.internal.rememberStaticMapBuilder
import io.element.android.libraries.designsystem.components.LocationPin
import io.element.android.libraries.designsystem.components.PinVariant
import io.element.android.libraries.designsystem.preview.ElementPreview
import io.element.android.libraries.designsystem.preview.PreviewsDayNight
import io.element.android.libraries.designsystem.utils.CommonDrawables

/**
 * Shows a static map image downloaded via a third party service's static maps API.
 *
 * Handles 5 distinct cases:
 * 1. Stale location (pinVariant is StaleLocation) - shows stale map with stale pin, no fetching
 * 2. Null location - shows blurred placeholder, no pin, no loading
 * 3. Null mapTilerConfig (no map provider configured) - shows blurred placeholder, no pin, no fetching
 * 4. Loading (location != null, fetching) - shows blurred placeholder with loading indicator
 * 5. Success (location != null, loaded) - shows actual map with pin
 */
@Composable
fun StaticMapView(
    mapTilerConfig: MapTilerConfig?,
    location: Location?,
    zoom: Double,
    pinVariant: PinVariant,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    darkMode: Boolean = !ElementTheme.isLightTheme,
) {
    // Using BoxWithConstraints to:
    // 1) Size the inner Image to the same Dp size of the outer BoxWithConstraints.
    // 2) Request the static map image of the exact required size in Px to fill the AsyncImage.
    BoxWithConstraints(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        // Case 1: Stale location - show stale map with stale pin, no fetching
        when {
            pinVariant is PinVariant.StaleLocation -> {
                StaleMapContent(
                    pinVariant = pinVariant,
                    contentDescription = contentDescription,
                    width = maxWidth,
                    height = maxHeight,
                )
            }
            // Case 2: Null location - show blurred placeholder, no pin, no loading
            // Case 3: No map provider configured - show blurred placeholder, no pin, no fetching
            location == null || mapTilerConfig == null && !LocalInspectionMode.current -> {
                StaticMapPlaceholder(
                    painter = painterResource(R.drawable.blurred_map),
                    canReload = false,
                    contentDescription = contentDescription,
                    width = maxWidth,
                    height = maxHeight,
                    onLoadMapClick = {}
                )
            }
            // Cases 4 & 5: Non-null location - fetch map
            else -> LoadableMapContent(
                mapTilerConfig = mapTilerConfig,
                location = location,
                zoom = zoom,
                pinVariant = pinVariant,
                contentDescription = contentDescription,
                darkMode = darkMode,
            )
        }
    }
}

@Composable
private fun BoxWithConstraintsScope.StaleMapContent(
    pinVariant: PinVariant,
    contentDescription: String?,
    width: Dp,
    height: Dp,
) {
    Box(contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(R.drawable.stale_map),
            contentDescription = contentDescription,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.size(width = width, height = height)
        )
        LocationPin(variant = pinVariant, modifier = Modifier.centerBottomEdge(this@StaleMapContent))
    }
}

@Composable
private fun BoxWithConstraintsScope.LoadableMapContent(
    mapTilerConfig: MapTilerConfig?,
    location: Location,
    zoom: Double,
    pinVariant: PinVariant,
    contentDescription: String?,
    darkMode: Boolean,
) {
    val context = LocalContext.current
    var retryHash by remember { mutableIntStateOf(0) }
    val builder = rememberStaticMapBuilder(mapTilerConfig)

    val (painter, state, contentScale) = if (LocalInspectionMode.current) {
        val painter = painterResource(CommonDrawables.sample_map)
        val state = AsyncImagePainter.State.Success(
            painter = painter,
            result = SuccessResult(
                image = createBitmap(1, 1, Bitmap.Config.ALPHA_8).asImage(),
                request = ImageRequest.Builder(context).build()
            )
        )
        Triple(painter, state, ContentScale.Crop)
    } else {
        val painter = rememberAsyncImagePainter(
            model = if (builder == null || constraints.isZero) {
                // Avoid building a URL if there is no map provider or if any of the size constraints is zero
                null
            } else {
                ImageRequest.Builder(context)
                    .data(
                        builder.build(
                            lat = location.lat,
                            lon = location.lon,
                            zoom = zoom,
                            darkMode = darkMode,
                            width = constraints.maxWidth,
                            height = constraints.maxHeight,
                            density = LocalDensity.current.density,
                        )
                    )
                    .size(width = constraints.maxWidth, height = constraints.maxHeight)
                    .apply {
                        extras.set(Extras.Key("retry_hash"), retryHash).build()
                    }
                    .build()
            }
        )

        val state by painter.state.collectAsState()
        Triple(painter, state, ContentScale.Fit)
    }

    // When the location changes, a new image is requested and the painter goes back to the Loading state.
    // Keep rendering the last loaded map until the new one is available, to avoid blinking with the placeholder.
    var lastSuccess by remember { mutableStateOf<AsyncImagePainter.State.Success?>(null) }
    val currentState = state
    SideEffect {
        when (currentState) {
            is AsyncImagePainter.State.Success -> lastSuccess = currentState
            is AsyncImagePainter.State.Error -> lastSuccess = null
            AsyncImagePainter.State.Empty,
            is AsyncImagePainter.State.Loading -> Unit
        }
    }
    val successPainter = when (currentState) {
        is AsyncImagePainter.State.Success -> painter
        is AsyncImagePainter.State.Loading -> lastSuccess?.painter
        AsyncImagePainter.State.Empty,
        is AsyncImagePainter.State.Error -> null
    }
    if (successPainter != null) {
        Image(
            painter = successPainter,
            contentDescription = contentDescription,
            modifier = Modifier.size(width = maxWidth, height = maxHeight),
            // The returned image can be smaller than the requested size due to the static maps API having
            // a max width and height of 2048 px. We apply ContentScale.Fit to handle this.
            contentScale = contentScale,
        )
        LocationPin(variant = pinVariant, modifier = Modifier.centerBottomEdge(this))
    } else {
        StaticMapPlaceholder(
            painter = painterResource(R.drawable.blurred_map),
            canReload = builder?.isServiceAvailable() == true && state is AsyncImagePainter.State.Error,
            contentDescription = contentDescription,
            width = maxWidth,
            height = maxHeight,
            onLoadMapClick = { retryHash++ }
        )
    }
}

@PreviewsDayNight
@Composable
internal fun StaticMapViewPreview() = ElementPreview {
    StaticMapView(
        mapTilerConfig = null,
        location = Location(0.0, 0.0),
        zoom = 0.0,
        contentDescription = null,
        pinVariant = PinVariant.PinnedLocation,
        modifier = Modifier.size(400.dp),
    )
}
