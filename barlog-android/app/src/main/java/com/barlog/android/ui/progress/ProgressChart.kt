package com.barlog.android.ui.progress

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.barlog.android.ui.theme.BarLogColors
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.pow

/**
 * One series at a time (no legend needed): a 2dp line with 8dp markers, or bars with 4dp rounded tops.
 * Grid and axis text stay recessive; tapping a point shows its date and value, the touch version of a tooltip.
 * Sage accent is used for both forms: the web's sky bars are only 2.45:1 on white.
 */
@Composable
fun ProgressChart(labels: List<String>, values: List<Int>, bars: Boolean, valueName: String) {
    val measurer = rememberTextMeasurer()
    var selected by remember(labels, values, bars) { mutableStateOf<Int?>(null) }
    val axisStyle = TextStyle(color = BarLogColors.Muted, fontSize = 11.sp)

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(260.dp)
            .pointerInput(labels, values) {
                detectTapGestures { tap ->
                    val left = 36.dp.toPx(); val right = size.width - 8.dp.toPx()
                    val slot = (right - left) / values.size
                    val i = ((tap.x - left) / slot).toInt()
                    selected = if (i in values.indices && selected != i) i else null
                }
            }
    ) {
        val left = 36.dp.toPx(); val right = size.width - 8.dp.toPx()
        val top = 28.dp.toPx(); val bottom = size.height - 22.dp.toPx()
        val max = niceMax(values.maxOrNull() ?: 0)
        val slot = (right - left) / values.size
        fun x(i: Int) = left + slot * i + slot / 2
        fun y(v: Int) = bottom - (bottom - top) * v / max

        // recessive grid with 4 steps and y labels
        for (k in 0..4) {
            val v = max * k / 4
            val gy = y(v)
            drawLine(BarLogColors.SegTrack, Offset(left, gy), Offset(right, gy), 1.dp.toPx())
            val t = measurer.measure("$v", axisStyle)
            drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), gy - t.size.height / 2))
        }
        // x labels: first, middle, last only, so they never collide
        listOf(0, values.size / 2, values.size - 1).distinct().forEach { i ->
            val t = measurer.measure(labels[i], axisStyle)
            val lx = (x(i) - t.size.width / 2).coerceIn(left, right - t.size.width)
            drawText(t, topLeft = Offset(lx, bottom + 6.dp.toPx()))
        }

        if (bars) {
            val w = minOf(slot * 0.6f, 28.dp.toPx())
            val r = 4.dp.toPx()
            values.forEachIndexed { i, v ->
                if (v <= 0) return@forEachIndexed
                val path = Path().apply {
                    addRoundRect(RoundRect(x(i) - w / 2, y(v), x(i) + w / 2, bottom,
                        topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r)))
                }
                drawPath(path, if (selected == null || selected == i) BarLogColors.Accent else BarLogColors.Accent.copy(alpha = 0.45f))
            }
        } else {
            val path = Path()
            values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
            drawPath(path, BarLogColors.Accent, style = Stroke(width = 2.dp.toPx()))
            values.forEachIndexed { i, v ->
                drawCircle(BarLogColors.Surface, 6.dp.toPx(), Offset(x(i), y(v)))   // 2dp surface ring
                drawCircle(BarLogColors.Accent, 4.dp.toPx(), Offset(x(i), y(v)))
            }
        }

        selected?.let { i ->
            drawLine(BarLogColors.Line, Offset(x(i), top), Offset(x(i), bottom), 1.dp.toPx())
            val t = measurer.measure("${labels[i]} · ${values[i]} $valueName",
                TextStyle(color = BarLogColors.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold))
            val pad = 6.dp.toPx()
            val boxW = t.size.width + pad * 2
            val bx = (x(i) - boxW / 2).coerceIn(0f, size.width - boxW)
            drawRoundRect(BarLogColors.Surface, Offset(bx, 0f), Size(boxW, t.size.height + pad * 2), CornerRadius(8.dp.toPx()))
            drawRoundRect(BarLogColors.Line, Offset(bx, 0f), Size(boxW, t.size.height + pad * 2), CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
            drawText(t, topLeft = Offset(bx + pad, pad))
        }
    }
}

/** Round the top of the axis up to 1, 2 or 5 × 10^n, divisible into 4 whole steps. */
private fun niceMax(v: Int): Int {
    if (v <= 4) return 4
    val mag = 10.0.pow(ceil(log10(v.toDouble())) - 1)
    val step = listOf(1, 2, 5, 10).map { it * mag }.first { it * 10 >= v }
    val top = (ceil(v / step) * step).toInt()
    return ((top + 3) / 4) * 4
}
