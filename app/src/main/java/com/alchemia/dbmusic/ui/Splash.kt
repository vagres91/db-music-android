package com.alchemia.dbmusic.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.painterResource
import com.alchemia.dbmusic.R
import com.alchemia.dbmusic.core.Haptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

/**
 * Same opening as desktop DotBase: a big dot shrinks to the centre, small dots fly out,
 * a ring draws itself, then the logo opens from the middle.
 */
@Composable
fun Splash(onDone: () -> Unit) {
    val shrink = remember { Animatable(0f) }
    val fly = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        shrink.animateTo(1f, tween(450, easing = CubicBezierEasing(0.7f, 0f, 0.25f, 1f)))
        launch { fly.animateTo(1f, tween(300, easing = CubicBezierEasing(0.2f, 0.7f, 0.3f, 1f))) }
        delay(150)
        ring.animateTo(1f, tween(300, easing = CubicBezierEasing(0.6f, 0f, 0.3f, 1f)))
        Haptics.tick()
        reveal.animateTo(1f, tween(300, easing = CubicBezierEasing(0.5f, 0f, 0.2f, 1f)))
        fade.animateTo(0f, tween(200, easing = LinearOutSlowInEasing))
        onDone()
    }
    BoxWithConstraints(Modifier.fillMaxSize().alpha(fade.value).background(Color(0xFF0A0B0F)), contentAlignment = Alignment.Center) {
        val sDp = minOf(maxWidth, maxHeight) * 0.46f
        Canvas(Modifier.fillMaxSize()) {
            val s = sDp.toPx()
            val c = center
            val dotScale = 40f + (1f - 40f) * shrink.value
            drawCircle(Color.White, s * 0.1276f / 2 * dotScale, c)
            if (shrink.value >= 1f && fly.value < 1f) {
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0 + 22.5)
                    val r = s * 0.229f * fly.value
                    drawCircle(Color.White, s * 0.014f, Offset(c.x + (cos(a) * r).toFloat(), c.y + (sin(a) * r).toFloat()))
                }
            }
            if (reveal.value < 1f && ring.value > 0f) {
                val d = s * 0.92f
                drawArc(Color.White, -90f, 360f * ring.value, false, Offset(c.x - d / 2, c.y - d / 2), androidx.compose.ui.geometry.Size(d, d),
                    style = Stroke(s * 0.0568f, cap = StrokeCap.Round))
            }
        }
        if (reveal.value > 0f) Image(
            painterResource(R.drawable.logo), null,
            Modifier.size(sDp).alpha(reveal.value).drawWithContent {
                val w = size.width * reveal.value
                clipRect(left = (size.width - w) / 2, right = (size.width + w) / 2) { this@drawWithContent.drawContent() }
            },
            colorFilter = ColorFilter.tint(Color.White),
        )
    }
}
