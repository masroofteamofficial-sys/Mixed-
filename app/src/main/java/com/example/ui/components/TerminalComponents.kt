package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Candle
import com.example.data.model.SignalDirection
import com.example.data.model.TimeframeTechnicals
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonRisk
import com.example.ui.theme.CyanVector
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.ObsidianBorder
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary
import kotlin.math.max
import kotlin.math.min

@Composable
fun MetricCard(
    label: String,
    value: String,
    subtext: String? = null,
    accentColor: Color = MaterialTheme.colorScheme.onSurface,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtext != null) {
                Text(
                    text = subtext,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun DirectionBadge(direction: SignalDirection) {
    val (bg, fg, label) = when (direction) {
        SignalDirection.LONG -> Triple(EmeraldDim, EmeraldPulse, "LONG")
        SignalDirection.SHORT -> Triple(CrimsonDim, CrimsonRisk, "SHORT")
        SignalDirection.NO_TRADE -> Triple(ObsidianSurface, AmberWarn, "NO TRADE")
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.border(1.dp, fg.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun CandlestickTerminalChart(
    candles: List<Candle>,
    technicals: TimeframeTechnicals?,
    modifier: Modifier = Modifier
) {
    val visible = candles.takeLast(45)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp)
            .background(ObsidianSurface, RoundedCornerShape(14.dp))
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        if (visible.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading live OHLCV candles...", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val maxHigh = visible.maxOf { it.high }
                val minLow = visible.minOf { it.low }
                val range = max(1e-6, maxHigh - minLow)
                val w = size.width
                val h = size.height
                val step = w / visible.size.toFloat()
                val candleW = max(3f, step * 0.62f)

                fun yFor(price: Double): Float {
                    return h - (((price - minLow) / range).toFloat() * h)
                }

                // Support & Resistance dashed lines
                technicals?.let { tf ->
                    if (tf.supportLevel in minLow..maxHigh) {
                        val sy = yFor(tf.supportLevel)
                        drawLine(
                            color = EmeraldPulse.copy(alpha = 0.35f),
                            start = Offset(0f, sy),
                            end = Offset(w, sy),
                            strokeWidth = 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                    }
                    if (tf.resistanceLevel in minLow..maxHigh) {
                        val ry = yFor(tf.resistanceLevel)
                        drawLine(
                            color = CrimsonRisk.copy(alpha = 0.35f),
                            start = Offset(0f, ry),
                            end = Offset(w, ry),
                            strokeWidth = 1.5f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                    }
                    if (tf.vwap in minLow..maxHigh) {
                        val vy = yFor(tf.vwap)
                        drawLine(
                            color = CyanVector.copy(alpha = 0.55f),
                            start = Offset(0f, vy),
                            end = Offset(w, vy),
                            strokeWidth = 2f
                        )
                    }
                }

                visible.forEachIndexed { idx, c ->
                    val cx = idx * step + step / 2f
                    val isBull = c.close >= c.open
                    val color = if (isBull) EmeraldPulse else CrimsonRisk
                    val yHigh = yFor(c.high)
                    val yLow = yFor(c.low)
                    val yOpen = yFor(c.open)
                    val yClose = yFor(c.close)

                    drawLine(
                        color = color.copy(alpha = 0.8f),
                        start = Offset(cx, yHigh),
                        end = Offset(cx, yLow),
                        strokeWidth = 2f
                    )
                    val top = min(yOpen, yClose)
                    val bodyH = max(2.5f, kotlin.math.abs(yClose - yOpen))
                    drawRect(
                        color = color,
                        topLeft = Offset(cx - candleW / 2f, top),
                        size = Size(candleW, bodyH)
                    )
                }
            }

            if (technicals != null) {
                Row(
                    modifier = Modifier.align(Alignment.TopStart),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("VWAP ${"%.2f".format(technicals.vwap)}", style = MaterialTheme.typography.labelSmall, color = CyanVector)
                    Text("RSI ${"%.1f".format(technicals.rsi14)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text(technicals.candlestickPattern, style = MaterialTheme.typography.labelSmall, color = EmeraldPulse)
                }
            }
        }
    }
}

@Composable
fun EmptyTerminalState(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, ObsidianBorder, RoundedCornerShape(14.dp)),
        colors = CardDefaults.cardColors(containerColor = ObsidianSurfaceElevated)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = title,
                tint = CyanVector,
                modifier = Modifier.size(32.dp)
            )
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Spacer(modifier = Modifier.height(2.dp))
        }
    }
}
