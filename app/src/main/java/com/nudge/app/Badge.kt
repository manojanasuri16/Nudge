package com.nudge.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

/** Same 24x24 line icons as the design: pill, leaf, tick box, loop, dumbbell, star. */
private fun Reminder.iconPaths(): List<String> = if (custom.isNotBlank()) listOf("M12 3l2.6 5.6 6 .7-4.5 4.1 1.2 6L12 16.5 6.7 19.4l1.2-6L3.4 9.3l6-.7z") else when (kind) {
    Kind.MEDICINE -> listOf("M9.2 9.2l5.6 5.6")
    Kind.SUPPLEMENT -> listOf("M5 19C5 9 11 5 20 4c0 9-4 15-13 15z", "M5 19l8-8")
    Kind.TASK -> listOf("M8.5 12.5l2.5 2.5 4.5-5")
    Kind.HABIT -> listOf("M20 12a8 8 0 1 1-2.5-5.8", "M20 4v4h-4")
    Kind.WORKOUT -> listOf("M3 9v6M6.5 6.5v11M17.5 6.5v11M21 9v6M6.5 12h11")
}

/** Round coloured badge with the reminder type's icon. */
@Composable
fun KindBadge(r: Reminder, size: Dp = 34.dp, ring: Color = Ink) {
    val paths = remember(r.kind, r.custom) { r.iconPaths().map(::path) }
    val kind = if (r.custom.isNotBlank()) null else r.kind
    Box(Modifier.size(size).background(r.color(), CircleShape).border(2.dp, ring, CircleShape), Alignment.Center) {
        Canvas(Modifier.size(size * 0.6f)) {
            val k = this.size.width / 24f
            scale(k, k, Offset.Zero) {
                val line = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                when (kind) {
                    Kind.MEDICINE -> rotate(-45f, Offset(12f, 12f)) { drawRoundRect(Ink, Offset(3f, 8f), Size(18f, 8f), CornerRadius(4f), style = line) }
                    Kind.TASK -> drawRoundRect(Ink, Offset(4f, 4f), Size(16f, 16f), CornerRadius(4f), style = line)
                    else -> {}
                }
                paths.forEach { drawPath(it, Ink, style = line) }
            }
        }
    }
}
