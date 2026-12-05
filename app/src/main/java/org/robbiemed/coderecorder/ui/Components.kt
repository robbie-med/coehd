package org.robbiemed.coderecorder.ui

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.robbiemed.coderecorder.domain.Fmt
import org.robbiemed.coderecorder.domain.Level

object C {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF161616)
    val surface2 = Color(0xFF242424)
    val outline = Color(0xFF5A5A5A)
    val text = Color(0xFFFFFFFF)
    val dim = Color(0xFFB8B8B8)
    val amber = Color(0xFFFFB300)
    val red = Color(0xFFE53935)
    val green = Color(0xFF2E7D32)
    val greenText = Color(0xFF69F0AE)
    val rec = Color(0xFFFF1744)

    val epi = Color(0xFF1565C0)
    val shock = Color(0xFF6A1B9A)
    val rhythm = Color(0xFF00695C)
    val amio = Color(0xFF283593)
    val neutralBtn = Color(0xFF37474F)
    val chip = Color(0xFF263238)
    val start = Color(0xFFC62828)
}

private val darkHc: ColorScheme = darkColorScheme(
    primary = Color(0xFF90CAF9),
    onPrimary = Color.Black,
    secondary = Color(0xFFB0BEC5),
    background = C.bg,
    onBackground = C.text,
    surface = C.surface,
    onSurface = C.text,
    surfaceVariant = C.surface2,
    onSurfaceVariant = C.dim,
    surfaceContainerLow = C.surface,
    surfaceContainer = C.surface,
    surfaceContainerHigh = C.surface2,
    outline = C.outline,
    error = C.red,
)

/** Dark, high-contrast theme (the only theme in v1: the code screens are designed for it). */
@Composable
fun CodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkHc) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides C.text,
            content = content,
        )
    }
}

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum")

fun now(): Long = SystemClock.elapsedRealtime()

/**
 * A large button that captures the time on first touch (before release), then reports a tap or a hold.
 * Sliding a gloved finger inside the button does not cancel the tap; leaving the button does.
 */
@Composable
fun PressButton(
    modifier: Modifier = Modifier,
    color: Color = C.neutralBtn,
    contentColor: Color = C.text,
    onHold: ((Long) -> Unit)? = null,
    border: Color? = null,
    enabled: Boolean = true,
    onTap: (Long) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val haptic = LocalHapticFeedback.current
    val longPressMs = LocalViewConfiguration.current.longPressTimeoutMillis
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (pressed) color.copy(alpha = 0.6f) else if (enabled) color else color.copy(alpha = 0.35f))
            .then(if (border != null) Modifier.border(BorderStroke(2.dp, border), shape) else Modifier)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val t = now()
                    pressed = true
                    try {
                        var cancelled = false
                        val up = withTimeoutOrNull(longPressMs) {
                            waitForUpOrCancellation().also { if (it == null) cancelled = true }
                        }
                        if (cancelled) {
                            // Finger left the button or a scroll took the gesture.
                        } else if (up != null) {
                            up.consume()
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            tap(t)
                        } else {
                            // Held past the long-press timeout.
                            val h = hold
                            if (h != null) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                h(t)
                                waitForUpOrCancellation()?.consume()
                            } else {
                                val up2 = waitForUpOrCancellation()
                                if (up2 != null) {
                                    up2.consume()
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    tap(t)
                                }
                            }
                        }
                    } finally {
                        pressed = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor,
        ) { content() }
    }
}

/** Label + optional subtitle for a [PressButton]. */
@Composable
fun ButtonLabel(title: String, subtitle: String? = null, size: Int = 22) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 4.dp)) {
        Text(title, fontSize = size.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, lineHeight = (size + 2).sp, maxLines = 2)
        if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.85f), textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** Press and hold for [holdMs] to fire (END CODE). Progress fills while held. */
@Composable
fun HoldButton(
    modifier: Modifier = Modifier,
    holdMs: Int = 1500,
    color: Color = C.surface2,
    fill: Color = C.red,
    onComplete: (Long) -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val done by rememberUpdatedState(onComplete)
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(color)
            .border(BorderStroke(2.dp, C.outline), shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var job: Job? = scope.launch { progress.animateTo(1f, tween(holdMs, easing = LinearEasing)) }
                    var released = false
                    withTimeoutOrNull(holdMs.toLong()) { waitForUpOrCancellation(); released = true }
                    job?.cancel()
                    job = null
                    if (!released) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        done(now())
                        waitForUpOrCancellation()
                    }
                    scope.launch { progress.snapTo(0f) }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(progress.value)
                .background(fill.copy(alpha = 0.7f)),
        )
        content()
    }
}

/** Big chip-like toggle for sheets. */
@Composable
fun BigChip(text: String, selected: Boolean = false, modifier: Modifier = Modifier, minWidth: Dp = 72.dp, height: Dp = 56.dp, onClick: () -> Unit) {
    PressButton(
        modifier = modifier.heightIn(min = height).widthIn(min = minWidth),
        color = if (selected) Color(0xFF1E88E5) else C.chip,
        border = if (selected) Color.White else null,
        onTap = { onClick() },
    ) {
        Text(text, fontSize = 17.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(options: List<String>, selected: String?, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> BigChip(o, selected == o) { onSelect(o) } }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text.uppercase(), fontSize = 13.sp, letterSpacing = 1.sp, color = C.dim, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
}

/** − value + stepper. */
@Composable
fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f))
        PressButton(Modifier.size(56.dp), color = C.chip, onTap = { onMinus() }) { Text("−", fontSize = 26.sp) }
        Text(value, style = Mono, fontSize = 20.sp, modifier = Modifier.widthIn(min = 84.dp), textAlign = TextAlign.Center)
        PressButton(Modifier.size(56.dp), color = C.chip, onTap = { onPlus() }) { Text("+", fontSize = 26.sp) }
    }
}

/** Big-key number pad, usable with gloves. Works on a decimal string. */
@Composable
fun NumberPad(value: String, onChange: (String) -> Unit) {
    val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "⌫")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { k ->
                    PressButton(Modifier.weight(1f).height(60.dp), color = C.surface2, onTap = {
                        val next = when (k) {
                            "⌫" -> value.dropLast(1)
                            "." -> if (value.contains('.')) value else if (value.isEmpty()) "0." else "$value."
                            else -> if (value == "0") k else value + k
                        }
                        if (next.length <= 8) onChange(next)
                    }) { Text(k, fontSize = 26.sp, fontWeight = FontWeight.Medium) }
                }
            }
        }
    }
}

@Composable
fun RecordingDot(startElapsed: Long, nowElapsed: Long, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(14.dp).clip(CircleShape).background(C.rec))
        Spacer(Modifier.width(6.dp))
        Text(Fmt.duration(nowElapsed - startElapsed), style = Mono, fontSize = 16.sp, color = C.rec, fontWeight = FontWeight.Bold)
    }
}

fun levelColors(level: Level): Pair<Color, Color> = when (level) {
    Level.AMBER -> C.amber to Color.Black
    Level.RED -> C.red to Color.White
    Level.PAUSED -> C.surface to C.dim
    Level.NEUTRAL -> C.surface2 to C.text
}

@Composable
fun FullScreenColumn(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(C.bg)) { content() }
}
