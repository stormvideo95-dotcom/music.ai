package com.metrolist.shared.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

// Desktop reaches TVs and speakers through its own cast manager, not AirPlay.
@Composable
internal actual fun MobileAirPlayButton(
    tint: Color,
    modifier: Modifier,
) {
}
