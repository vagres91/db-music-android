package com.alchemia.dbmusic.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** The bar above the tabs. Tap or swipe up → full player. Swipe left → next song, right → previous. */
@Composable
fun MiniPlayer() {
    val t = Player.current ?: return
    val scope = rememberCoroutineScope()
    val dx = remember { Animatable(0f) }
    fun open() { Haptics.tap(); Player.showFull = true }
    fun slide(out: Float, change: () -> Unit) = scope.launch {
        Haptics.medium()
        dx.animateTo(out, tween(120, easing = FastOutLinearInEasing))
        change()
        dx.snapTo(-out)
        dx.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 400f))
    }
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp).fillMaxWidth()
            .shadow(14.dp, shape).clip(shape).background(T.panel2.copy(alpha = 0.96f))
            .border(1.dp, T.fg.copy(alpha = 0.07f), shape)
            .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { open() }
            .pointerInput(t.id) {
                var horizontal: Boolean? = null
                var total = Offset.Zero
                val vt = VelocityTracker()
                detectDragGestures(
                    onDragStart = { horizontal = null; total = Offset.Zero; vt.resetTracking() },
                    onDragEnd = {
                        val v = vt.calculateVelocity()
                        if (horizontal == true) {
                            val w = total.x + v.x * 0.15f
                            when {
                                w < -70.dp.toPx() -> slide(-260.dp.toPx()) { Player.next() }
                                w > 70.dp.toPx() -> slide(260.dp.toPx()) { Player.previous(force = true) }
                                else -> scope.launch { dx.animateTo(0f, spring(dampingRatio = 0.75f)) }
                            }
                        } else if (total.y < -30.dp.toPx() || v.y < -800f) open()
                    },
                ) { c, d ->
                    total += d
                    vt.addPosition(c.uptimeMillis, c.position)
                    if (horizontal == null && total.getDistance() > 12.dp.toPx()) horizontal = abs(total.x) > abs(total.y)
                    if (horizontal == true) { c.consume(); scope.launch { dx.snapTo(total.x) } }
                }
            },
    ) {
        BarGlow(t)
        Row(Modifier.padding(start = 8.dp, end = 4.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Artwork(t, Modifier.size(44.dp).shadow(6.dp, RoundedCornerShape(7.dp)), corner = 7.dp)
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.weight(1f).clipToBounds().offset { IntOffset(dx.value.roundToInt(), 0) }
                    .alpha(1f - minOf(abs(dx.value) / 500f, 0.7f)),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(t.title, style = dm(14f, W7), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val d = Player.remoteDevice
                if (d != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Laptop, null, Modifier.size(14.dp), tint = T.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(d, style = dm(12.5f, W6), color = T.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Text(t.artist, style = dm(12.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (Library.isFavorite(t.id)) StarAz(Modifier.padding(horizontal = 6.dp).size(16.dp))
            Box(Modifier.size(44.dp).press { Haptics.medium(); Player.toggle() }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(T.text), contentAlignment = Alignment.Center) {
                    Icon(if (Player.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = T.bg)
                }
            }
            Box(Modifier.size(40.dp, 44.dp).press { Haptics.tap(); Player.next() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.FastForward, null, Modifier.size(26.dp), tint = T.text)
            }
        }
        MiniProgress(Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp))
    }
}

@Composable
private fun MiniProgress(modifier: Modifier) {
    val p = if (Clock.duration > 0) (Clock.time / Clock.duration).toFloat().coerceIn(0f, 1f) else 0f
    Box(modifier.fillMaxWidth().height(2.dp)) {
        Box(Modifier.fillMaxWidth(p).fillMaxHeight().clip(CircleShape).background(T.accent))
    }
}

/** Soft moving colour light inside the bar (desktop .player::before / ::after). */
@Composable
fun BoxScope.BarGlow(t: Track) {
    val target by produceState(ArtLoader.fallback, t.id) { value = ArtLoader.palette(t) }
    val c0 by animateColorAsState(target[0], tween(1000), label = "g0")
    val c1 by animateColorAsState(target[1], tween(1000), label = "g1")
    val time by rememberSeconds(Player.isPlaying && !Player.showFull)
    Canvas(Modifier.matchParentSize().alpha(0.42f)) {
        val p = ((kotlin.math.sin(time / 12 * Math.PI) + 1) / 2).toFloat()
        val w = size.width
        val a = Offset((-30 + p * (w / density * 0.225f + 30)) * density + 55 * density, size.height / 2 - 12 * density)
        val b = Offset((w / density * 0.175f - p * w / density * 0.325f) * density + w / 2, size.height / 2 + 15 * density)
        drawCircle(Brush.radialGradient(listOf(c0, c0.copy(alpha = 0f)), a, 70 * density), 70 * density, a)
        drawCircle(Brush.radialGradient(listOf(c1, c1.copy(alpha = 0f)), b, 64 * density), 64 * density, b)
    }
}

@Composable
fun rememberTicker(ms: Long): State<Long> = produceState(0L) { while (true) { delay(ms); value++ } }
