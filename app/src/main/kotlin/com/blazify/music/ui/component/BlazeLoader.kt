/**
 * Pookify Project (C) 2026
 * Licensed under GPL-3.0 | See NOTICE for contributors
 */

package com.blazify.music.ui.component

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Lightweight Pookify loading spinner replacing the legacy flame path animation. */
@Composable
fun BlazeLoader(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    strokeWidth: Dp = Dp.Unspecified,
    trackColor: Color = Color.Unspecified,
    strokeCap: StrokeCap = StrokeCap.Round,
) {
    val resolvedColor = if (color.isSpecified) color else MaterialTheme.colorScheme.primary
    val resolvedStroke = if (strokeWidth != Dp.Unspecified) strokeWidth else 3.dp
    CircularProgressIndicator(
        modifier = modifier.size(36.dp),
        color = resolvedColor,
        strokeWidth = resolvedStroke,
        trackColor = if (trackColor.isSpecified) trackColor else Color.Transparent,
        strokeCap = strokeCap,
    )
}

/** Lightweight download progress indicator matching [BlazeLoader]. */
@Composable
fun BlazeDownloadLoader(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    strokeWidth: Dp = Dp.Unspecified,
) {
    val resolvedColor = if (color.isSpecified) color else MaterialTheme.colorScheme.primary
    val resolvedStroke = if (strokeWidth != Dp.Unspecified) strokeWidth else 3.dp
    CircularProgressIndicator(
        modifier = modifier.size(36.dp),
        color = resolvedColor,
        strokeWidth = resolvedStroke,
        strokeCap = StrokeCap.Round,
    )
}
