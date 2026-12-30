package dev.lima.limaboot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

// The page stays black, which costs an OLED nothing. PaletteTest holds every pair below to its contrast.
val card = Color(0xFF12161B)
val raised = Color(0xFF1C222A)
val ash = Color(0xFFC3CAD3)
val steel = Color(0xFF8792A0)
val hairline = Color(0xFF2E3640)

/** What limaboot does: the main action, progress and the selected room. */
val sky = Color(0xFF8CC2FF)
val mint = Color(0xFF6FE0A6)
val amber = Color(0xFFFFC65C)
val coral = Color(0xFFFF9D91)

/** One meaning per color. Each also has its own shape and words, so color is never the only signal. */
internal enum class Tone(val ink: Color, val symbol: Symbol, val label: String) {
    ON(mint, Symbol.Check, "On"),
    READY(sky, Symbol.Power, "Ready to start"),
    WORKING(sky, Symbol.Refresh, "Working"),
    ATTENTION(amber, Symbol.Alert, "Needs attention"),
}

val stationColors = darkColorScheme(
    primary = sky, onPrimary = Color.Black,
    primaryContainer = raised, onPrimaryContainer = Color.White,
    secondary = ash, onSecondary = Color.Black, secondaryContainer = raised,
    onSecondaryContainer = Color.White, tertiary = mint, onTertiary = Color.Black,
    background = Color.Black, onBackground = Color.White, surface = Color.Black,
    onSurface = Color.White, surfaceVariant = raised, onSurfaceVariant = ash,
    outline = steel, outlineVariant = hairline, surfaceTint = Color.Transparent,
    surfaceContainerHigh = raised, error = coral, onError = Color.Black
)

enum class Symbol { Logo, Settings, Back, External, Pad, Plug, Plus, Down, Monitor, Power, Refresh, Expand, Check, Alert, Lock }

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
                Symbol.Check -> { line(5f,12.5f,10f,17.5f); line(10f,17.5f,19.5f,7f) }
                Symbol.Alert -> {
                    path { moveTo(12f,3.5f); lineTo(22f,20.5f); lineTo(2f,20.5f); close() }
                    line(12f,10f,12f,14.5f); drawCircle(ink, 1.1f, Offset(12f,17.6f))
                }
                Symbol.Lock -> {
                    drawRoundRect(ink, Offset(5f,11f), androidx.compose.ui.geometry.Size(14f,10f),
                        androidx.compose.ui.geometry.CornerRadius(2f), style = stroke)
                    path { moveTo(8f,11f); lineTo(8f,7.5f); cubicTo(8f,2.2f,16f,2.2f,16f,7.5f); lineTo(16f,11f) }
                }
                Symbol.Expand -> {
                    for (x in listOf(4f, 20f)) for (y in listOf(4f, 20f)) {
                        val inward = if (x < 12f) 5f else -5f
                        val down = if (y < 12f) 5f else -5f
                        line(x, y, x + inward, y); line(x, y, x, y + down)
                    }
                }
                Symbol.Refresh -> {
                    drawArc(ink,-10f,327f,false,Offset(3f,3f),androidx.compose.ui.geometry.Size(18f,18f),style=stroke)
                    line(18.7f,1f,18.7f,6f); line(13.7f,6f,18.7f,6f)
                }
            }
        }
    }
}
