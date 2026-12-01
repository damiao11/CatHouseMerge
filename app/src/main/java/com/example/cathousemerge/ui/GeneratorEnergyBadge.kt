package com.example.cathousemerge.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun GeneratorEnergyBadge(blocked: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.testTag(if (blocked) "generator_no_energy" else "generator_energy_badge")) {
        val w = size.width
        val h = size.height
        if (blocked) {
            val bolt = Path().apply {
                moveTo(w * 0.58f, h * 0.05f); lineTo(w * 0.19f, h * 0.55f)
                lineTo(w * 0.44f, h * 0.55f); lineTo(w * 0.36f, h * 0.95f)
                lineTo(w * 0.82f, h * 0.40f); lineTo(w * 0.56f, h * 0.40f); close()
            }
            drawPath(bolt, Color.White, style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))
            drawPath(bolt, Color(0xFF9A948B))
            drawLine(Ink, Offset(w * 0.13f, h * 0.13f), Offset(w * 0.87f, h * 0.87f), 2.dp.toPx(), StrokeCap.Round)
        } else {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFEA70).copy(alpha = 0.36f),
                        Color(0xFFFFCA28).copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = w * 0.58f,
                ),
                radius = w * 0.58f,
                center = center,
            )
            val bolt = Path().apply {
                moveTo(w * 0.57f, h * 0.10f)
                lineTo(w * 0.22f, h * 0.54f)
                lineTo(w * 0.46f, h * 0.54f)
                lineTo(w * 0.38f, h * 0.90f)
                lineTo(w * 0.78f, h * 0.44f)
                lineTo(w * 0.54f, h * 0.44f)
                close()
            }
            drawPath(bolt, Color(0xFFFFD84D).copy(alpha = 0.32f), style = Stroke(w * 0.20f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(bolt, Color(0xFFFFB700).copy(alpha = 0.78f), style = Stroke(w * 0.125f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(bolt, Color(0xFFFFE44D), style = Stroke(w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(bolt, Color(0xFFFFF6A8).copy(alpha = 0.45f))
            listOf(
                Offset(w * 0.24f, h * 0.28f),
                Offset(w * 0.80f, h * 0.68f),
                Offset(w * 0.74f, h * 0.22f),
            ).forEach { sparkle ->
                drawCircle(Color(0xFFFFD54F).copy(alpha = 0.30f), radius = w * 0.07f, center = sparkle)
                drawCircle(Color(0xFFFFF59D).copy(alpha = 0.78f), radius = w * 0.032f, center = sparkle)
            }
        }
    }
}
