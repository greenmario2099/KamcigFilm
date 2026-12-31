package com.kamcig.film.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kamcig.film.R
import kotlin.math.abs
import kotlin.math.roundToInt

/** Neutral greys only, because any tint around a photo changes how its colours look. One warm accent marks what is active. */
object Ink {
    val black = Color(0xFF111111); val paper = Color(0xFF1B1B1B); val raised = Color(0xFF282828); val line = Color(0xFF454545)
    val text = Color(0xFFF2F2F2); val soft = Color(0xFFB4B4B4); val hot = Color(0xFFFF6A3D); val onHot = Color(0xFF1A0A04)
}
private val Barlow = FontFamily(Font(R.font.barlow_regular), Font(R.font.barlow_medium, FontWeight.Medium))
private val Narrow = FontFamily(Font(R.font.barlow_condensed_medium, FontWeight.Medium), Font(R.font.barlow_condensed_semi_bold, FontWeight.SemiBold))
object Type {
    val title = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, color = Ink.text)
    val head = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, color = Ink.text)
    val value = TextStyle(fontFamily = Narrow, fontWeight = FontWeight.Medium, fontSize = 20.sp, color = Ink.text, fontFeatureSettings = "tnum")
    val body = TextStyle(fontFamily = Barlow, fontSize = 16.sp, lineHeight = 22.sp, color = Ink.text)
    val label = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink.text)
    val small = TextStyle(fontFamily = Barlow, fontSize = 13.sp, lineHeight = 17.sp, color = Ink.soft)
}

@Composable fun Text(text: String, style: TextStyle = Type.body, modifier: Modifier = Modifier, color: Color = Color.Unspecified, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    BasicText(text, modifier, style.copy(color = if (color == Color.Unspecified) style.color else color, textAlign = align ?: TextAlign.Unspecified), overflow = TextOverflow.Ellipsis, maxLines = lines)

private fun Modifier.press(enabled: Boolean, name: String?, role: Role = Role.Button, onClick: () -> Unit) = this.clickable(enabled = enabled, onClickLabel = name, role = role, onClick = onClick)

/** A plain icon with a full-size touch area. */
@Composable fun IconKey(icon: ImageVector, name: String, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Ink.text, onClick: () -> Unit) =
    Box(modifier.size(48.dp).clip(CircleShape).press(enabled, name, onClick = onClick), Alignment.Center) { Icon(icon, name, Modifier.size(24.dp), if (enabled) tint else Ink.line) }

/** An arrow bending back to the left; the icon set has none. */
val UndoIcon: ImageVector = ImageVector.Builder("Undo", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) { moveTo(9f, 5f); lineTo(4.5f, 9.5f); lineTo(9f, 14f); moveTo(4.5f, 9.5f); horizontalLineTo(14f); arcToRelative(5f, 5f, 0f, false, true, 0f, 10f); horizontalLineTo(9f) } }.build()

/** A strip of film with its holes; the icon set has none. */
val FilmIcon: ImageVector = ImageVector.Builder("Film", 24.dp, 24.dp, 24f, 24f).apply { path(stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) { moveTo(4f, 4f); lineTo(20f, 4f); lineTo(20f, 20f); lineTo(4f, 20f); close(); moveTo(8f, 4f); lineTo(8f, 20f); moveTo(16f, 4f); lineTo(16f, 20f); for (y in listOf(8f, 12f, 16f)) { moveTo(4f, y); lineTo(8f, y); moveTo(16f, y); lineTo(20f, y) }; moveTo(8f, 12f); lineTo(16f, 12f) } }.build()

/** The main action of a screen. */
@Composable fun MainKey(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.defaultMinSize(minWidth = 96.dp, minHeight = 48.dp).clip(RoundedCornerShape(6.dp)).background(if (enabled) Ink.hot else Ink.raised).press(enabled, text, onClick = onClick).padding(horizontal = 20.dp), Alignment.Center) { Text(text, Type.label.copy(fontSize = 16.sp), color = if (enabled) Ink.onHot else Ink.soft) }

@Composable fun SideKey(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) =
    Box(modifier.defaultMinSize(minHeight = 48.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, Ink.line, RoundedCornerShape(6.dp)).press(enabled, text, onClick = onClick).padding(horizontal = 16.dp), Alignment.Center) { Text(text, Type.label.copy(fontSize = 16.sp), color = if (enabled) Ink.text else Ink.soft) }

/** Name and current value of a setting. The one being turned is underlined in the accent colour. */
@Composable fun ValueKey(name: String, value: String, active: Boolean, modifier: Modifier = Modifier, changed: Boolean = false, enabled: Boolean = true, side: Dp = 10.dp, onClick: () -> Unit) =
    Column(modifier.defaultMinSize(minWidth = 64.dp, minHeight = 52.dp).press(enabled, name, Role.Tab, onClick).padding(horizontal = side, vertical = 5.dp).clearAndSetSemantics { contentDescription = "$name $value" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, Type.small, color = if (active) Ink.text else Ink.soft, lines = 1); Text(value, Type.value, color = if (!enabled) Ink.line else if (changed) Ink.hot else Ink.text, lines = 1)
        Box(Modifier.padding(top = 2.dp).size(width = 28.dp, height = 2.dp).background(if (active) Ink.hot else Color.Transparent))
    }

/**
 * Turns like the ring of a lens: swipe sideways, one notch per value, with a tick you can feel. A double tap goes back to [home].
 * [label] names a notch, [mark] says which notches get a long line. [tap]: a tap beside the middle jumps there; off in long lists, where a finger that only scrolls must not change anything.
 */
@Composable fun Ring(count: Int, index: Int, name: String, label: (Int) -> String, onTurn: (Int) -> Unit, modifier: Modifier = Modifier, home: Int = -1, mark: (Int) -> Boolean = { it % 5 == 0 }, notch: Dp = 11.dp, tap: Boolean = true, height: Dp = 56.dp, onStart: () -> Unit = {}) {
    val now by rememberUpdatedState(index); val turn by rememberUpdatedState(onTurn); val start by rememberUpdatedState(onStart); val touch = LocalHapticFeedback.current; val slip = remember { floatArrayOf(0f) }
    fun go(to: Int) { val t = to.coerceIn(0, count - 1); if (t != now) { touch.performHapticFeedback(if (mark(t) || t == home) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick); turn(t) } }
    Canvas(modifier.fillMaxWidth().height(height)
        .pointerInput(count, name) { detectHorizontalDragGestures(onDragStart = { slip[0] = 0f; start() }) { change, dx -> change.consume(); slip[0] -= dx; val n = (slip[0] / notch.toPx()).toInt(); if (n != 0) { slip[0] -= n * notch.toPx(); go(now + n) } } }
        .pointerInput(count, home, name) { detectTapGestures(onDoubleTap = { if (home >= 0) { start(); go(home) } }) { p -> if (tap) { start(); go(now + ((p.x - size.width / 2) / notch.toPx()).roundToInt()) } } }
        .clearAndSetSemantics { contentDescription = name; stateDescription = label(index); progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..(count - 1).toFloat(), 0); setProgress { v -> start(); go(v.roundToInt()); true } }
    ) {
        val step = notch.toPx(); val mid = size.width / 2; val reach = (mid / step).toInt() + 1
        for (i in index - reach..index + reach) {
            if (i !in 0 until count) continue; val x = mid + (i - index) * step; val fade = (1 - abs(x - mid) / mid).coerceIn(0f, 1f).let { it * (2 - it) }; val long = mark(i) || i == home
            drawLine((if (i == home) Ink.hot else Ink.text).copy(alpha = fade * if (long) .95f else .45f), Offset(x, size.height * if (long) .28f else .42f), Offset(x, size.height * .78f), if (long) 1.6.dp.toPx() else 1.2.dp.toPx(), StrokeCap.Round)
        }
        drawLine(Ink.hot, Offset(mid, size.height * .12f), Offset(mid, size.height * .9f), 2.5.dp.toPx(), StrokeCap.Round)
    }
}

/**
 * The ring for things that have names instead of numbers: swipe sideways and the next name clicks into the middle, or tap a name. A quick flick passes several.
 */
@Composable fun Wheel(names: List<String>, index: Int, name: String, onPick: (Int) -> Unit, modifier: Modifier = Modifier, home: Int = -1, notch: Dp = 112.dp, height: Dp = 48.dp, onStart: () -> Unit = {}) {
    val at = remember { intArrayOf(index) }; at[0] = index; val pick by rememberUpdatedState(onPick); val start by rememberUpdatedState(onStart); val touch = LocalHapticFeedback.current; var slip by remember { mutableFloatStateOf(0f) }
    fun go(to: Int) { val t = to.coerceIn(names.indices); if (t != at[0]) { touch.performHapticFeedback(HapticFeedbackType.SegmentTick); at[0] = t; pick(t) } }
    Box(modifier.fillMaxWidth().height(height).clipToBounds()
        .pointerInput(names, name) { val step = notch.toPx(); val speed = VelocityTracker(); 
            detectHorizontalDragGestures(onDragStart = { slip = 0f; speed.resetTracking(); start() }, onDragCancel = { slip = 0f }, onDragEnd = { slip = 0f; val v = speed.calculateVelocity().x; if (abs(v) > 900.dp.toPx()) go(at[0] - (v * .12f / step).roundToInt()) }) { change, dx ->
                change.consume(); speed.addPosition(change.uptimeMillis, change.position); slip += dx; val n = (-slip / step).roundToInt(); if (n != 0) { val to = (at[0] + n).coerceIn(names.indices); slip += (to - at[0]) * step; go(to) }; slip = slip.coerceIn(if (at[0] == names.lastIndex) 0f else -step, if (at[0] == 0) 0f else step) } }
        .pointerInput(names, name) { detectTapGestures { p -> start(); go(at[0] + ((p.x - size.width / 2) / notch.toPx()).roundToInt()) } }
        .clearAndSetSemantics { contentDescription = name; stateDescription = names.getOrElse(index) { "" }; progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..names.lastIndex.coerceAtLeast(1).toFloat(), 0); setProgress { v -> start(); go(v.roundToInt()); true } }, Alignment.Center) {
        for (i in index - 3..index + 3) if (i in names.indices) Box(Modifier.width(notch).graphicsLayer { translationX = (i - index) * notch.toPx() + slip; alpha = (1.15f - abs(translationX) / (2.2f * notch.toPx())).coerceIn(0f, 1f) }, Alignment.Center) { Text(names[i], Type.head.copy(fontSize = 17.sp), color = if (i == index) Ink.hot else if (i == home) Ink.text else Ink.soft, lines = 1) }
        for (side in listOf(-1, 1)) Box(Modifier.graphicsLayer { translationX = side * notch.toPx() / 2 }.size(1.5.dp, 22.dp).background(Ink.line))
    }
}

/** A row in a list of settings. */
@Composable fun SwitchRow(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp).press(true, title, Role.Switch) { onChange(!on) }.padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 16.dp)) { Text(title); if (note != null) Text(note, Type.small) }
    SwitchMark(on)
}
@Composable fun SwitchMark(on: Boolean) =
    Box(Modifier.size(width = 46.dp, height = 26.dp).clip(CircleShape).background(if (on) Ink.hot else Ink.raised).border(1.dp, if (on) Ink.hot else Ink.line, CircleShape).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) { Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) Ink.onHot else Ink.soft)) }

@Composable fun Bar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) = Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)

/** A short message at the bottom that goes away by itself or with a tap. */
@Composable fun BoxScope.Notice(text: String?, bottom: Dp = 24.dp, onDone: () -> Unit) { if (text == null) return
    androidx.compose.runtime.LaunchedEffect(text) { kotlinx.coroutines.delay(2500L + text.length * 45L); onDone() }
    Text(text, Type.label, Modifier.align(Alignment.BottomCenter).padding(start = 20.dp, end = 20.dp, bottom = bottom).clip(RoundedCornerShape(6.dp)).background(Ink.text).clickable(remember { MutableInteractionSource() }, ripple(), onClick = onDone).padding(horizontal = 16.dp, vertical = 12.dp), Ink.black)
}
