package dev.lima.limaboot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import kotlin.math.*

val ash = Color(0xFFB0B0B0)
val steel = Color(0xFF8D8D8D)
val hairline = Color.White.copy(alpha = .13f)
private val selection = Color(0xFF1A1A1A)
val stationColors = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = selection, onPrimaryContainer = Color.White,
    secondary = ash, onSecondary = Color.Black, secondaryContainer = selection,
    onSecondaryContainer = Color.White, tertiary = Color.White, onTertiary = Color.Black,
    background = Color.Black, onBackground = Color.White, surface = Color.Black,
    onSurface = Color.White, surfaceVariant = selection, onSurfaceVariant = ash,
    outline = steel, outlineVariant = hairline, surfaceTint = Color.Transparent,
    surfaceContainerHigh = selection, error = Color.White, onError = Color.Black
)

enum class Symbol { Logo, Settings, Back, External, Pad, Plug, Plus, Down, Monitor, Power, Refresh }

@Composable
fun Glyph(symbol: Symbol, sizeDp: Int = 24, ink: Color = Color.White) {
    Canvas(Modifier.size(sizeDp.dp)) {
        scale(size.width / 24, pivot = Offset.Zero) {
            val stroke = Stroke(1.65f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            fun line(x: Float, y: Float, u: Float, v: Float) =
                drawLine(ink, Offset(x, y), Offset(u, v), stroke.width, StrokeCap.Round)
            fun path(block: Path.() -> Unit) = drawPath(Path().apply(block), ink, style = stroke)
            when (symbol) {
                Symbol.Logo -> {
                    drawPath(Path().apply {
                        moveTo(7f, 2f); lineTo(12f, 2f); lineTo(7f, 17f)
                        lineTo(22f, 17f); lineTo(20f, 22f); lineTo(0f, 22f); close()
                    }, ink)
                    drawPath(Path().apply {
                        moveTo(15f, 2f); lineTo(20f, 2f); lineTo(16f, 14f); lineTo(11f, 14f); close()
                    }, ink)
                }
                Symbol.Settings -> {
                    line(3f, 7f, 6f, 7f); line(12f, 7f, 21f, 7f)
                    line(3f, 17f, 12f, 17f); line(18f, 17f, 21f, 17f)
                    drawCircle(ink, 2.8f, Offset(9f,7f), style = stroke)
                    drawCircle(ink, 2.8f, Offset(15f,17f), style = stroke)
                }
                Symbol.Pad -> {
                    path {
                        moveTo(8f, 6f); lineTo(16f, 6f)
                        cubicTo(20f, 6f, 20.6f, 10f, 22f, 16f)
                        cubicTo(22.9f, 20f, 19.4f, 21f, 17.3f, 18f)
                        lineTo(15.8f,16f); lineTo(8.2f,16f); lineTo(6.7f,18f)
                        cubicTo(4.6f,21f, 1.1f,20f, 2f,16f)
                        cubicTo(3.4f,10f,4f,6f,8f,6f)
                    }
                    line(6f,11f,10f,11f); line(8f,9f,8f,13f)
                    drawCircle(ink,1f,Offset(15f,12f)); drawCircle(ink,1f,Offset(17.5f,9.6f))
                }
                Symbol.Plug -> {
                    line(9f,2f,9f,7f); line(15f,2f,15f,7f); line(5f,7f,19f,7f)
                    path {
                        moveTo(6f,7f); lineTo(6f,11f)
                        cubicTo(6f,19f,18f,19f,18f,11f); lineTo(18f,7f)
                    }
                    line(12f,17f,12f,22f)
                }
                Symbol.External -> {
                    line(5f,19f,19f,5f); line(6f,5f,19f,5f); line(19f,5f,19f,18f)
                }
                Symbol.Plus -> { line(4f,12f,20f,12f); line(12f,4f,12f,20f) }
                Symbol.Back -> {
                    line(4f,12f,20f,12f); line(4f,12f,11f,5f); line(4f,12f,11f,19f)
                }
                Symbol.Down -> { line(5f,9f,12f,16f); line(12f,16f,19f,9f) }
                Symbol.Monitor -> {
                    drawRoundRect(ink, Offset(2f,4f), androidx.compose.ui.geometry.Size(20f,13f),
                        androidx.compose.ui.geometry.CornerRadius(2f), style = stroke)
                    line(12f,17f,12f,21f); line(7f,21f,17f,21f)
                }
                Symbol.Power -> {
                    line(12f,2f,12f,11f)
                    drawArc(ink,-54f,288f,false,Offset(3f,3f),androidx.compose.ui.geometry.Size(18f,18f),style=stroke)
                }
                Symbol.Refresh -> {
                    drawArc(ink,-10f,327f,false,Offset(3f,3f),androidx.compose.ui.geometry.Size(18f,18f),style=stroke)
                    line(18.7f,1f,18.7f,6f); line(13.7f,6f,18.7f,6f)
                }
            }
        }
    }
}

// Cache the contour paths until the available display size changes.
@Composable
fun Signal(modifier: Modifier) {
    Spacer(modifier.drawWithCache {
        val width = size.width
        val height = size.height
        val lines = (0..63).map { i ->
            val t = i / 63.0
            val path = Path()
            for (j in 0..320) {
                val x = j / 320.0
                val phase = (x * 2.2 - t * .72) * PI
                val envelope = sin(PI * x).pow(1.35)
                val y = .49 + (t - .5) * .38 +
                    envelope * (.23 * cos(phase) + .12 * sin(phase * 1.7 + t * 3.2) +
                        .13 * cos(x * 11.0 + t * 2.6))
                val px = width * x.toFloat()
                val py = height * (.53f + (y.toFloat() - .49f) * .83f)
                if (j == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path to (.15 + .65 * (1 - t).pow(1.6)).toFloat()
        }
        val fade = Brush.horizontalGradient(0f to Color.Transparent, .22f to Color.White,
            .8f to Color.White, 1f to Color.Transparent)
        val stroke = Stroke(.55.dp.toPx())
        onDrawBehind {
            lines.forEach { (path, alpha) -> drawPath(path, fade, alpha = alpha, style = stroke) }
        }
    })
}
