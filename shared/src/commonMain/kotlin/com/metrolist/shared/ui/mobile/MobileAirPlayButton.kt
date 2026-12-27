package com.metrolist.shared.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * A native AirPlay route button. On iOS this renders a system `AVRoutePickerView`, which shows the
 * AirPlay glyph and presents the route picker when tapped. Other platforms expose casting through
 * their own cast managers, so their implementation is a no-op.
 */
@Composable
internal expect fun MobileAirPlayButton(
    tint: Color,
    modifier: Modifier,
)
