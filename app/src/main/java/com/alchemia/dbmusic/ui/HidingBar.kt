package com.alchemia.dbmusic.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * The top bar of DotBase for iPhone 4.3, in DB Music: it stays at the top of the page, slides away
 * while you scroll down and comes back as soon as you scroll up (or reach the top). Same rules as
 * DotBase's topbar.js: short pages and the top of a page always show it, and a move of more than
 * 6 dp either way decides. The bar sits above the page (4.3.3), like DotBase for iPhone.
 */

/** A page whose list is a LazyColumn. */
@Composable
fun HidingBarPage(state: LazyListState, bar: (@Composable () -> Unit)?, keep: Boolean = false, content: @Composable (top: Dp) -> Unit) {
    val near = with(LocalDensity.current) { 30.dp.roundToPx() }
    HidingBarPage(
        nearTop = { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < near },
        canScroll = { state.canScrollForward || state.canScrollBackward },
        bar = bar, keep = keep, content = content,
    )
}

/** A page whose list is a LazyVerticalGrid. */
@Composable
fun HidingBarPage(state: LazyGridState, bar: (@Composable () -> Unit)?, keep: Boolean = false, content: @Composable (top: Dp) -> Unit) {
    val near = with(LocalDensity.current) { 30.dp.roundToPx() }
    HidingBarPage(
        nearTop = { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < near },
        canScroll = { state.canScrollForward || state.canScrollBackward },
        bar = bar, keep = keep, content = content,
    )
}

/**
 * [content] gets the top padding its list needs so its first rows start under the bar.
 * With no [bar], the page draws as before and only gets the status bar's height.
 * [keep]: the bar stays (for example while there is text in the search field).
 */
@Composable
private fun HidingBarPage(
    nearTop: () -> Boolean,
    canScroll: () -> Boolean,
    bar: (@Composable () -> Unit)?,
    keep: Boolean,
    content: @Composable (top: Dp) -> Unit,
) {
    val density = LocalDensity.current
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (bar == null) { content(status); return }

    var hidden by remember { mutableStateOf(false) }
    val atTop by rememberUpdatedState(nearTop)
    val scrolls by rememberUpdatedState(canScroll)
    val keeping by rememberUpdatedState(keep)
    val step = with(density) { 6.dp.toPx() }
    val watch = remember {
        object : NestedScrollConnection {
            private var run = 0f   // how far the page moved in one direction
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val dy = -consumed.y   // > 0: the page moves down (finger goes up)
                if (keeping || atTop() || !scrolls()) { hidden = false; run = 0f; return Offset.Zero }
                if (dy == 0f) return Offset.Zero
                if ((dy > 0) != (run > 0)) run = 0f
                run += dy
                if (run > step) hidden = true else if (run < -step) hidden = false
                return Offset.Zero
            }
        }
    }
    // Reaching the top some other way (a tap that scrolls up, the list getting shorter) shows it too.
    LaunchedEffect(Unit) {
        snapshotFlow { keeping || atTop() || !scrolls() }.collect { if (it) hidden = false }
    }

    val shown by animateFloatAsState(if (hidden) 0f else 1f, tween(260, easing = FastOutSlowInEasing), label = "bar")

    // 4.3.3, like DotBase for iPhone: the bar sits above the page instead of over it, so nothing
    // scrolls under the bar or the status bar strip. Scrolling down folds the bar away and the page
    // moves up to the status bar; no band and no background of its own (the page's colour shows).
    Column(Modifier.fillMaxSize().nestedScroll(watch)) {
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars))
        Box(
            Modifier.fillMaxWidth().clipToBounds()
                .layout { m, c ->
                    val p = m.measure(c.copy(minHeight = 0))
                    val h = (p.height * shown).roundToInt()
                    layout(p.width, h) { p.placeRelative(0, h - p.height) }
                }
                .graphicsLayer { alpha = shown },
        ) { bar() }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) { content(0.dp) }
    }
}
