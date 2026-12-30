package dev.lima.limaboot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

fun useColumns(width: Float, height: Float) = width >= 580f && width > height

/** DeX draws a 1080p TV at desktop scale, which is unreadable from a couch. Grow with the window instead. */
internal fun tvScale(width: Float, height: Float) = minOf(width / 1280f, height / 720f).coerceIn(1f, 2f)

@Composable
internal fun TvScale(tv: Boolean, content: @Composable () -> Unit) {
    if (!tv) return content()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val factor = tvScale(maxWidth.value, maxHeight.value)
        CompositionLocalProvider(LocalDensity provides Density(base.density * factor, base.fontScale), content)
    }
}

/** The size decisions of the current window. Every screen reads the same ones. */
internal data class Space(val wide: Boolean = false, val large: Boolean = false)

internal val LocalSpace = staticCompositionLocalOf { Space() }

/**
 * One frame for every screen. The header and both panes keep their place while the user moves around, so a
 * landscape window never falls back to a narrow column in the middle.
 */
@Composable
internal fun Frame(tv: Boolean, header: @Composable RowScope.() -> Unit, side: @Composable ColumnScope.() -> Unit,
                   main: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val space = Space(useColumns(maxWidth.value, maxHeight.value),
            maxWidth >= 960.dp && maxHeight >= 600.dp && maxWidth > maxHeight)
        val gutter = if (space.wide) (maxWidth * .05f).coerceIn(20.dp, 96.dp) else 20.dp
        val top = if (space.large) maxHeight * .1f else 12.dp
        if (tv && space.wide) VantaBackdrop()
        CompositionLocalProvider(LocalSpace provides space) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = gutter,
                vertical = if (space.large) 32.dp else 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp), content = header)
                if (space.wide) Row(Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (space.large) gutter * 1.25f else 28.dp)) {
                    for (pane in listOf(main, side)) Column(Modifier.weight(1f).fillMaxHeight()
                        .verticalScroll(rememberScrollState()).padding(top = top, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp), content = pane)
                } else Column(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(top = top, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    main()
                    Spacer(Modifier.height(12.dp))
                    side()
                }
            }
        }
    }
}

@Composable
internal fun RowScope.Brand() {
    Glyph(Symbol.Logo, 24)
    Text("limaboot", Modifier.weight(1f), fontSize = 21.sp, letterSpacing = (-.7).sp,
        fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
internal fun RowScope.BackTitle(title: String, close: () -> Unit) {
    RoundControl(Symbol.Back, "Back", click = close)
    Spacer(Modifier.width(4.dp))
    Text(title, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Medium)
}

/** The live title. It names what is happening now, and the line below says what that means. */
@Composable
internal fun Headline(title: String, detail: String? = null, tone: Tone? = null) {
    val large = LocalSpace.current.large
    if (tone != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(tone.symbol, if (large) 22 else 18, tone.ink)
        Text(tone.label, color = tone.ink, fontSize = if (large) 18.sp else 16.sp, fontWeight = FontWeight.SemiBold)
    }
    androidx.compose.animation.AnimatedContent(title, label = "Headline") {
        Text(it, fontSize = if (large) 50.sp else 34.sp, lineHeight = if (large) 56.sp else 40.sp,
            letterSpacing = (-1.3).sp, fontWeight = FontWeight.Medium)
    }
    if (!detail.isNullOrBlank()) Text(detail, color = ash, fontSize = if (large) 18.sp else 16.sp, lineHeight = 24.sp)
}

/** Whole seconds since [start], in the elapsed realtime clock. */
@Composable
internal fun elapsed(start: Long): Int {
    val seconds by produceState(0, start) {
        while (true) {
            value = ((android.os.SystemClock.elapsedRealtime() - start) / 1000).coerceAtLeast(0).toInt()
            kotlinx.coroutines.delay(1_000)
        }
    }
    return seconds
}
