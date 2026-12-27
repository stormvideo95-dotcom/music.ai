package com.metrolist.shared.ui.mobile

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVKit.AVRoutePickerView
import platform.UIKit.UIColor

@OptIn(ExperimentalForeignApi::class)
@Composable
internal actual fun MobileAirPlayButton(
    tint: Color,
    modifier: Modifier,
) {
    val uiColor =
        UIColor(
            red = tint.red.toDouble(),
            green = tint.green.toDouble(),
            blue = tint.blue.toDouble(),
            alpha = tint.alpha.toDouble(),
        )
    UIKitView(
        factory = {
            AVRoutePickerView().apply {
                tintColor = uiColor
                activeTintColor = uiColor
                prioritizesVideoDevices = false
                backgroundColor = UIColor.clearColor
            }
        },
        modifier = modifier,
    )
}
