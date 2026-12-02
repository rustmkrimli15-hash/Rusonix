package dev.rusonix.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

internal val LocalDockInset = compositionLocalOf { 0.dp }
internal val LocalGlassState = compositionLocalOf<HazeState?> { null }

@Composable internal fun dockPadding(spacing: Dp) =
    PaddingValues(start = spacing, top = spacing, end = spacing, bottom = spacing + LocalDockInset.current)

internal fun Modifier.glassPanel(shape: Shape) = composed {
    val state = LocalGlassState.current
    val base = MaterialTheme.colorScheme.surface
    if (state == null || android.os.Build.VERSION.SDK_INT < 31) this
    else clip(shape).hazeEffect(state) {
        backgroundColor = base
        blurRadius = 22.dp
        noiseFactor = 0f
    }
}
