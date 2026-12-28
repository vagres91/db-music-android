package com.alchemia.dbmusic.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val Purple = Color(0xFF8B4AF0)
private val Pink = Color(0xFFE254A8)
private val Amber = Color(0xFFFFB347)
private fun num(n: Number): String = "%,d".format(n.toLong())
private fun plural(n: Int, one: String, many: String) = "${num(n)} ${if (n == 1) L(one) else L(many)}"

// MARK: Small pieces

/** A number that counts up from 0 when it appears. */
@Composable
fun CountUp(to: Double, style: androidx.compose.ui.text.TextStyle, color: Color = Color.White, durationMs: Int = 1600, delayMs: Int = 0) {
    val a = remember(to) { Animatable(0f) }
    LaunchedEffect(to) { delay(delayMs.toLong()); a.animateTo(1f, tween(durationMs, easing = { 1 - (1 - it).pow(3) })) }
    Text(num((to * a.value).roundToInt()), style = style, color = color, maxLines = 1)
}

/** Appears after a delay: fades and slides up. */
@Composable
fun Late(delayMs: Int, content: @Composable () -> Unit) {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(delayMs.toLong()); on = true }
    val p by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 180f), label = "late")
    Box(Modifier.graphicsLayer { alpha = p; translationY = (1 - p) * 60f }) { content() }
}

/** Soft coloured blobs that drift slowly: the background of the summaries. */
@Composable
fun Aurora(colors: List<Color>, modifier: Modifier = Modifier) {
    val t by rememberInfiniteTransition(label = "aurora").animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(18000, easing = LinearEasing)), label = "t")
    val cs = colors.map { animateColorAsState(it, tween(1200), label = "c").value }
    Canvas(modifier.fillMaxSize().background(Color(0xFF07080C)).blur(80.dp)) {
        for (i in 0 until 4) {
            val a = t + i * 1.7f
            val r = size.width * 0.55f
            val c = Offset(size.width / 2 + cos(a.toDouble()).toFloat() * size.width * 0.3f,
                size.height / 2 + sin(a * 1.3).toFloat() * size.height * 0.28f + (i - 2) * 120f)
            drawCircle(cs[i % cs.size].copy(alpha = 0.75f), r, c)
        }
    }
}

/** Falling confetti, with a burst from the middle at the start. */
@Composable
fun Confetti(modifier: Modifier = Modifier, count: Int = 80, burst: Boolean = true) {
    val cols = listOf(T.accent, Amber, Pink, Color(0xFF5D67EE), Color(0xFF19C0E6), Color.White)
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (isActive) withFrameNanos { t = (it - start) / 1e9f }
    }
    Canvas(modifier.fillMaxSize()) {
        val W = size.width; val H = size.height
        for (i in 0 until count) {
            val r = java.util.Random(i * 7919L + 17)
            val w = 10f + r.nextFloat() * 14f; val h = 14f + r.nextFloat() * 18f
            val x: Float; val y: Float; val al: Float
            if (burst && t < 2.2f) {
                val ang = r.nextFloat() * 6.283f; val v = 500f + r.nextFloat() * 1100f
                x = W / 2 + cos(ang) * v * t; y = H * 0.42f + sin(ang) * v * t + 900f * t * t; al = 1 - t / 2.2f
            } else {
                val sp = 120f + r.nextFloat() * 200f; val tt = if (burst) t - 2.2f else t
                x = r.nextFloat() * W + sin(tt + i) * 40f
                y = ((r.nextFloat() * H + tt * sp) % (H + 60f)) - 30f
                al = minOf(1f, tt / 1.2f) * 0.75f
            }
            translate(x, y) { rotate(t * (90 + r.nextFloat() * 200) + i * 37f, Offset.Zero) {
                drawRect(cols[i % cols.size].copy(alpha = al.coerceIn(0f, 1f)), Offset(-w / 2, -h / 2), Size(w, h))
            } }
        }
    }
}

@Composable
private fun GradientBox(colors: List<Color>, modifier: Modifier = Modifier, corner: Dp = 16.dp, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.clip(RoundedCornerShape(corner)).background(Brush.linearGradient(colors)), content = content)
}

// MARK: Top page

private enum class TopRange(val raw: String) { MONTH("This Month"), LAST("Last Month"), YEAR("This Year"), ALL("All Time") }

@Composable
fun TopScreen() {
    var range by remember { mutableStateOf(runCatching { TopRange.valueOf(com.alchemia.dbmusic.Env.prefs.getString("top.range", "MONTH") ?: "MONTH") }.getOrDefault(TopRange.MONTH)) }
    val rev = Library.statsRev
    val per = when (range) { TopRange.MONTH -> Period.monthKey(); TopRange.LAST -> Period.lastMonthKey(); TopRange.YEAR -> Period.thisYear; TopRange.ALL -> "all" }
    val sum = remember(rev, per) { Summary.make(Library.statItems(), per) }
    val label = when (range) {
        TopRange.MONTH -> L("Your %s").format(Period.monthName(Period.monthKey()))
        TopRange.LAST -> L("Your %s").format(Period.monthName(Period.lastMonthKey()))
        TopRange.YEAR -> L("Your %s").format(Period.thisYear)
        TopRange.ALL -> L("All time")
    }
    LaunchedEffect(Unit) { ComputerLink.syncStats() }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Spacer(Modifier.statusBarsPadding().height(8.dp))
                BackRow()
                PageTitle(L("LIBRARY"), L("Top"), L("Phone and computer together"))
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TopRange.entries.forEach { r ->
                        val on = r == range
                        Text(L(r.raw), style = dm(14f, W6), color = if (on) Color.White else T.text,
                            modifier = Modifier.clip(CircleShape).background(if (on) T.accent else T.panel2)
                                .press(0.95f) { Haptics.tick(); range = r; com.alchemia.dbmusic.Env.prefs.edit().putString("top.range", r.name).apply() }
                                .padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
            item { SummariesButton() }
            if (sum.isEmpty) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.BarChart, null, Modifier.size(40.dp), tint = T.accent)
                    Text(L("Nothing here yet"), style = dm(18f, W7), color = T.text)
                    Text(L("Play some music. A song counts after about 30 seconds."), style = dm(14f), color = T.muted, textAlign = TextAlign.Center)
                }
            } else {
                item(key = "hero-$per") {
                    GradientBox(listOf(T.accent, Pink), Modifier.fillMaxWidth(), 20.dp) {
                        Column(Modifier.padding(18.dp)) {
                            Text(label.uppercase(), style = dm(11f, W7, 1.4f), color = Color.White.copy(alpha = 0.85f))
                            Row(verticalAlignment = Alignment.Bottom) {
                                CountUp(sum.minutes.toDouble(), dm(48f, W8, -1.5f))
                                Spacer(Modifier.width(6.dp))
                                Text(L("minutes"), style = dm(18f, W7), color = Color.White, modifier = Modifier.padding(bottom = 8.dp))
                            }
                            Text("${plural(sum.plays, "play", "plays")} · ${plural(sum.songs.size, "song", "songs")} · ${plural(sum.artists.size, "artist", "artists")}",
                                style = dm(13.5f, W6), color = Color.White.copy(alpha = 0.85f))
                        }
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        sum.artists.firstOrNull()?.let { NumberOne(L("Top artist"), it, true, "${plural(it.n, "play", "plays")} · ${fmtListen(it.s)}") }
                        sum.songs.firstOrNull()?.let { NumberOne(L("Top song"), it, false, "${it.sub} · ${plural(it.n, "play", "plays")}") }
                        sum.albums.firstOrNull()?.let { NumberOne(L("Top album"), it, false, "${it.sub} · ${plural(it.n, "play", "plays")}") }
                    }
                }
                item { Text(L("Top songs"), style = dm(20f, W8), color = T.text) }
                itemsIndexed(sum.songs.take(25)) { i, s -> RankRow(i + 1, s, false) { playTop(sum, i) } }
                if (sum.artists.size > 1) item { Shelf(L("Top artists"), sum.artists.take(10), true) }
                if (sum.albums.size > 1) item { Shelf(L("Top albums"), sum.albums.take(10), false) }
            }
        }
    }
}

@Composable
private fun BackRow() {
    IconBtn(Icons.AutoMirrored.Rounded.ArrowBack, Modifier.offset(x = (-10).dp)) { Nav.pop() }
}

private fun playTop(sum: Summary, i: Int) {
    val list = sum.songs.take(50).mapNotNull { it.track }
    val t = sum.songs[i].track
    val start = list.indexOfFirst { it.id == t?.id }
    if (t == null || start < 0) { Library.say(L("This song is only on the computer")); return }
    Player.play(list, start, shuffled = false)
}

@Composable
fun SummariesButton() {
    GradientBox(listOf(Purple, Pink), Modifier.fillMaxWidth().press(0.97f) { Haptics.tap(); Nav.push(Route.Summaries) }) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(22.dp), tint = Color.White)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(L("Monthly & yearly summaries"), style = dm(15f, W7), color = Color.White)
                Text(L("Every month you listened, and each year's story"), style = dm(12f), color = Color.White.copy(alpha = 0.85f))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White)
        }
    }
}

@Composable
private fun NumberOne(kind: String, r: Ranked, round: Boolean, sub: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.panel2).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(r.track, Modifier.size(56.dp), seed = r.name, corner = if (round) 28.dp else 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(kind.uppercase(), style = dm(10f, W7, 1.2f), color = T.accent)
            Text(r.name, style = dm(15f, W7), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = dm(12f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun RankRow(rank: Int, r: Ranked, light: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowPress { onClick() }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = dm(14f, W8, mono = true), color = if (rank <= 3) T.accent else if (light) Color.White.copy(alpha = 0.6f) else T.dim, modifier = Modifier.width(28.dp))
        Artwork(r.track, Modifier.size(42.dp), seed = r.name, corner = 7.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(r.name, style = dm(15f, W6), color = if (light) Color.White else T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(r.sub, style = dm(13f), color = if (light) Color.White.copy(alpha = 0.7f) else T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(plural(r.n, "play", "plays"), style = dm(12.5f, W6), color = if (light) Color.White.copy(alpha = 0.8f) else T.muted)
    }
}

@Composable
private fun Shelf(title: String, list: List<Ranked>, round: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = dm(20f, W8), color = T.text)
        LazyRow(Modifier.padding(horizontal = 0.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(list) { i, r ->
                Column(Modifier.width(120.dp), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box {
                        Artwork(r.track, Modifier.size(116.dp), seed = r.name, corner = if (round) 58.dp else 10.dp)
                        Box(Modifier.size(26.dp).clip(CircleShape).background(T.accent), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", style = dm(13f, W8), color = Color.White)
                        }
                    }
                    Text(r.name, style = dm(13f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(plural(r.n, "play", "plays"), style = dm(11.5f), color = T.muted)
                }
            }
        }
    }
}

// MARK: Home banner

/** Home, under Play / Shuffle: "Your November summary is ready · Tap to view". */
@Composable
fun RecapBanner() {
    val k = Recap.ready ?: return
    val year = k is Recap.Kind.Year
    val title = when (k) {
        is Recap.Kind.Month -> L("Your %s summary is ready").format(Period.monthName(k.key))
        is Recap.Kind.Year -> L("Your %s in music is ready").format(k.key)
    }
    GradientBox(if (year) listOf(Purple, Pink, T.accent) else listOf(T.accent, Color(0xFFFF8A3D)),
        Modifier.padding(top = 14.dp).fillMaxWidth().press(0.97f) { Haptics.tap(); Recap.open(k) }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(if (year) Icons.Rounded.AutoAwesome else Icons.Rounded.CalendarMonth, null, Modifier.size(20.dp), tint = Color.White)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = dm(15f, W7), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(L("Tap to view"), style = dm(12.5f, W6), color = Color.White.copy(alpha = 0.85f))
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White)
        }
    }
}

// MARK: Summaries page

@Composable
fun SummariesScreen() {
    val rev = Library.statsRev
    val items = remember(rev) { Library.statItems() }
    val (months, years) = remember(rev) { Recap.available(items) }
    LaunchedEffect(Unit) { ComputerLink.syncStats() }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Spacer(Modifier.statusBarsPadding().height(8.dp))
                BackRow()
                PageTitle(L("LIBRARY"), L("Summaries"), L("A new one every month. Your year story comes on December 30."))
            }
            if (months.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(40.dp), tint = T.accent)
                    Text(L("No summaries yet"), style = dm(18f, W7), color = T.text)
                    Text(L("Listen to some music. Your first summary comes at the start of next month."), style = dm(14f), color = T.muted, textAlign = TextAlign.Center)
                }
            }
            for (y in years) item(key = "y$y") {
                val s = remember(rev, y) { Summary.make(items, y) }
                GradientBox(listOf(Purple, Pink, T.accent), Modifier.fillMaxWidth().height(96.dp).press(0.97f) { Haptics.tap(); Recap.open(Recap.Kind.Year(y)) }, 20.dp) {
                    Confetti(count = 24, burst = false)
                    Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(y, style = dm(40f, W8, -1.5f), color = Color.White)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(L("Your year in music"), style = dm(15f, W7), color = Color.White)
                            Text("${num(s.minutes)} ${L("minutes")} · ${s.artists.firstOrNull()?.name ?: ""}", style = dm(12.5f), color = Color.White.copy(alpha = 0.85f), maxLines = 1)
                        }
                        Icon(Icons.Rounded.PlayCircle, null, Modifier.size(32.dp), tint = Color.White)
                    }
                }
            }
            val byYear = months.groupBy { it.take(4) }
            for (y in byYear.keys.sortedDescending()) {
                item(key = "h$y") { Text(y, style = dm(20f, W8), color = T.text, modifier = Modifier.padding(top = 4.dp)) }
                val list = byYear[y] ?: emptyList()
                for (row in list.chunked(2)) item(key = "r${row.first()}") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        for (m in row) MonthCard(m, items, rev, Modifier.weight(1f))
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthCard(m: String, items: List<StatItem>, rev: Int, modifier: Modifier) {
    val s = remember(rev, m) { Summary.make(items, m) }
    val c = T.worlds[T.stableHash(m) % T.worlds.size]
    GradientBox(listOf(c, c.copy(alpha = 0.55f)), modifier.height(130.dp).press(0.96f) { Haptics.tap(); Recap.open(Recap.Kind.Month(m)) }, 18.dp) {
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Text(Period.monthName(m), style = dm(19f, W8), color = Color.White)
            Text("${num(s.minutes)} min", style = dm(13f, W6), color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.weight(1f))
            s.artists.firstOrNull()?.let { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Artwork(a.track, Modifier.size(30.dp), seed = a.name, corner = 15.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(a.name, style = dm(12f, W6), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// MARK: Overlays (monthly summary, year story)

/** Drawn over everything when a summary is open. */
@Composable
fun RecapOverlay() {
    val k = Recap.showing ?: return
    BackHandler { Recap.showing = null }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
        when (k) {
            is Recap.Kind.Month -> MonthRecap(k.key)
            is Recap.Kind.Year -> YearStory(k.key)
        }
    }
}

@Composable
private fun CloseBtn(modifier: Modifier = Modifier) {
    Box(modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)).press { Recap.showing = null }, contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp), tint = Color.White)
    }
}

@Composable
private fun GlassCard(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color.White.copy(alpha = 0.12f))
        .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(22.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun MonthRecap(key: String) {
    val sum = remember(key) { Summary.make(Library.statItems(), key) }
    Box(Modifier.fillMaxSize()) {
        Aurora(listOf(T.accent, Pink, Amber, Purple))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 70.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Late(100) { Column {
                Text(L("MONTHLY SUMMARY"), style = dm(12f, W7, 1.6f), color = Color.White.copy(alpha = 0.8f))
                Text(L("Your %s").format(Period.monthName(key, true)), style = dm(36f, W8, -1f), color = Color.White)
            } } }
            if (sum.isEmpty) item { Text(L("No listening this month yet."), style = dm(16f), color = Color.White) }
            else {
                item { Late(450) { GlassCard {
                    Text(L("YOU LISTENED FOR"), style = dm(11f, W7, 1.4f), color = Color.White.copy(alpha = 0.75f))
                    Row(verticalAlignment = Alignment.Bottom) {
                        CountUp(sum.minutes.toDouble(), dm(56f, W8, -2f), durationMs = 2000, delayMs = 400)
                        Text(" min", style = dm(20f, W7), color = Color.White, modifier = Modifier.padding(bottom = 10.dp))
                    }
                    Text("${plural(sum.plays, "play", "plays")} · ${plural(sum.songs.size, "different song", "different songs")}",
                        style = dm(13.5f, W6), color = Color.White.copy(alpha = 0.8f))
                } } }
                sum.artists.firstOrNull()?.let { a -> item { Late(800) { Spotlight(L("Artist of the month"), a, true,
                    L("%d%% of your listening").format((a.s / maxOf(sum.secs, 1.0) * 100).roundToInt())) } } }
                sum.songs.firstOrNull()?.let { s -> item { Late(1150) { Spotlight(L("Song of the month"), s, false, "${plural(s.n, "time", "times")} · ${fmtListen(s.s)}") } } }
                sum.albums.firstOrNull()?.let { al -> item { Late(1500) { Spotlight(L("Album of the month"), al, false, "${al.sub} · ${plural(al.n, "play", "plays")}") } } }
                item { Late(1850) { GlassCard {
                    Text(L("TOP 5"), style = dm(11f, W7, 1.4f), color = Color.White.copy(alpha = 0.75f))
                    sum.songs.take(5).forEachIndexed { i, s -> RankRow(i + 1, s, true) {} }
                } } }
                item { Late(2200) { PlayTopButton(L("Play your top songs"), sum) } }
            }
        }
        CloseBtn(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp))
    }
}

@Composable
private fun PlayTopButton(title: String, sum: Summary) {
    Row(Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Color.White).press(0.96f) {
        val list = sum.songs.take(50).mapNotNull { it.track }
        if (list.isNotEmpty()) { Player.play(list, 0, shuffled = false); Recap.showing = null }
    }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Color.Black)
        Spacer(Modifier.width(6.dp))
        Text(title, style = dm(16f, W7), color = Color.Black)
    }
}

@Composable
private fun Spotlight(title: String, r: Ranked, round: Boolean, extra: String) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Artwork(r.track, Modifier.size(84.dp), seed = r.name, corner = if (round) 42.dp else 12.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(title.uppercase(), style = dm(10.5f, W7, 1.3f), color = Color.White.copy(alpha = 0.75f))
                Text(r.name, style = dm(21f, W8), color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(extra, style = dm(13f), color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// MARK: Year story

private class YearData(val year: String, items: List<StatItem>) {
    val sum = Summary.make(items, year)
    val days: Double = if (year == Period.thisYear) Calendar.getInstance().get(Calendar.DAY_OF_YEAR).toDouble() else 365.0
    val hours get() = sum.secs / 3600
    val perDay get() = (sum.minutes / maxOf(days, 1.0)).roundToInt()
    val share get() = ((sum.artists.firstOrNull()?.s ?: 0.0) / maxOf(sum.secs, 1.0) * 100).roundToInt()
    val busiest: Int get() = sum.months.withIndex().maxByOrNull { it.value.second }?.takeIf { it.value.second > 0 }?.index ?: -1
    val every: Int get() = sum.songs.firstOrNull()?.n?.takeIf { it > 0 }?.let { maxOf(1, (days / it).roundToInt()) } ?: 0
    val persona: Triple<String, ImageVector, String> get() {
        val a = sum.artists.firstOrNull()
        return when {
            share >= 25 && a != null -> Triple(L("The Loyal Fan"), Icons.Rounded.Favorite, L("A quarter of your year went to %s. That's real love.").format(a.name))
            (sum.songs.firstOrNull()?.n ?: 0) >= 40 -> Triple(L("On Repeat"), Icons.Rounded.Repeat, L("When you love a song, you really love it. Again. And again."))
            sum.artists.size >= 40 -> Triple(L("The Explorer"), Icons.Rounded.Explore, L("%d artists. You never stay in one place for long.").format(sum.artists.size))
            else -> Triple(L("The Mood Mixer"), Icons.Rounded.Tune, L("A bit of everything, picked for the moment. Never boring."))
        }
    }
    val pages: Int get() = if (sum.isEmpty) 1 else 9
}

private val storyPalettes = listOf(
    listOf(0xFFFF5B37, 0xFFE254A8, 0xFF8B4AF0, 0xFFFFB347), listOf(0xFF5D67EE, 0xFF19C0E6, 0xFF8B4AF0, 0xFF2F93D6),
    listOf(0xFF22C58B, 0xFF19C0E6, 0xFF5D67EE, 0xFF22C58B), listOf(0xFFE254A8, 0xFFFF5B37, 0xFF8B4AF0, 0xFFFF3D5A),
    listOf(0xFFFF8A3D, 0xFFF2B01E, 0xFFFF5B37, 0xFFE254A8), listOf(0xFF8B4AF0, 0xFF5D67EE, 0xFFE254A8, 0xFF19C0E6),
    listOf(0xFF19C0E6, 0xFF2F93D6, 0xFF22C58B, 0xFF5D67EE), listOf(0xFFFF3D5A, 0xFF8B4AF0, 0xFFFFB347, 0xFFE254A8),
    listOf(0xFFFF5B37, 0xFF8B4AF0, 0xFF19C0E6, 0xFFFFB347),
).map { p -> p.map { Color(it) } }

@Composable
private fun YearStory(year: String) {
    val d = remember(year) { YearData(year, Library.statItems()) }
    var page by remember { mutableIntStateOf(0) }
    var progress by remember { mutableFloatStateOf(0f) }
    var paused by remember { mutableStateOf(false) }
    LaunchedEffect(page) {
        progress = 0f
        while (isActive) {
            delay(50)
            if (paused) continue
            progress += 0.05f / 7f
            if (progress >= 1f) { if (page < d.pages - 1) { Haptics.tick(); page++ }; break }
        }
    }
    Box(Modifier.fillMaxSize()) {
        Aurora(storyPalettes[page % storyPalettes.size])
        key(page) {
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 60.dp, start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                if (d.sum.isEmpty) StoryEmpty(year) else when (page) {
                    0 -> StoryIntro(year)
                    1 -> StoryMinutes(d)
                    2 -> StoryVariety(d)
                    3 -> StoryArtist(d)
                    4 -> StorySongs(d)
                    5 -> StoryAlbum(d)
                    6 -> StoryMonths(d)
                    7 -> StoryPersona(d)
                    else -> StoryOutro(d)
                }
            }
        }
        if (page < d.pages - 1) Row(Modifier.fillMaxSize().padding(top = 80.dp)) {
            Box(Modifier.weight(1f).fillMaxHeight().pointerInput(page) {
                detectTapGestures(onPress = { paused = true; tryAwaitRelease(); paused = false }, onTap = { if (page > 0) { Haptics.tick(); page-- } else progress = 0f })
            })
            Box(Modifier.weight(1f).fillMaxHeight().pointerInput(page) {
                detectTapGestures(onPress = { paused = true; tryAwaitRelease(); paused = false }, onTap = { if (page < d.pages - 1) { Haptics.tick(); page++ } })
            })
        }
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (i in 0 until d.pages) {
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.25f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(if (i < page) 1f else if (i == page) progress.coerceIn(0f, 1f) else 0f).background(Color.White))
                    }
                }
            }
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DB MUSIC · $year WRAPPED", style = dm(11f, W7, 1.4f), color = Color.White.copy(alpha = 0.85f), modifier = Modifier.weight(1f))
                CloseBtn()
            }
        }
    }
}

@Composable private fun W(text: String, size: Float, weight: androidx.compose.ui.text.font.FontWeight = W7, alpha: Float = 1f, center: Boolean = false) =
    Text(text, style = dm(size, weight), color = Color.White.copy(alpha = alpha), textAlign = if (center) TextAlign.Center else TextAlign.Start)

@Composable
private fun StoryEmpty(year: String) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        W(year, 80f, W8); W(L("Not much music this year yet."), 18f, W6, center = true); W(L("Listen a bit and come back."), 15f, W4, 0.8f)
    }
}

@Composable
private fun StoryIntro(year: String) {
    Box(Modifier.fillMaxSize()) {
        Confetti()
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                year.forEachIndexed { i, ch ->
                    var on by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { delay(150L + i * 120L); on = true }
                    val p by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 160f), label = "d")
                    Text(ch.toString(), style = dm(104f, W8, -4f), color = Color.White,
                        modifier = Modifier.graphicsLayer { rotationX = (1 - p) * 90f; translationY = (1 - p) * 120f; alpha = p.coerceIn(0f, 1f) })
                }
            }
            Late(900) { W(L("Your year in music"), 26f, W8) }
            Late(1300) { W(L("Phone, computer and TV together.\nLet's see what you've been up to."), 16f, W4, 0.85f, true) }
            Spacer(Modifier.height(40.dp))
            Late(2200) { W(L("Tap to continue"), 13f, W6, 0.6f) }
        }
    }
}

@Composable
private fun StoryMinutes(d: YearData) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Late(100) { W(L("This year you listened for"), 22f) }
        CountUp(d.sum.minutes.toDouble(), dm(76f, W8, -3f), durationMs = 2400, delayMs = 500)
        Late(600) { W(L("minutes"), 28f, W8, 0.9f) }
        Late(2900) { W(if (d.hours >= 48) L("That's %s hours. %s full days of nothing but music.").format(num(d.hours.toInt()), "%.1f".format(d.hours / 24))
                       else L("That's %s hours of music.").format("%.1f".format(d.hours)), 19f, W6) }
        val flights = (d.hours / 11).toInt()
        if (flights >= 1) Late(3600) { Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Flight, null, Modifier.size(20.dp), tint = Color.White); Spacer(Modifier.width(8.dp))
            W(L("Enough to fly Istanbul to New York %d times, with music the whole way.").format(flights), 16f, W4, 0.9f)
        } }
        Late(4200) { W(L("About %d minutes every single day.").format(d.perDay), 16f, W4, 0.85f) }
    }
}

@Composable
private fun StoryVariety(d: YearData) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterVertically)) {
        Late(100) { W(L("You pressed play"), 22f) }
        for ((v, label, t) in listOf(Triple(d.sum.plays, L("times"), 400), Triple(d.sum.songs.size, L("different songs"), 1400), Triple(d.sum.artists.size, L("artists"), 2400))) {
            Late(t) { Row(verticalAlignment = Alignment.Bottom) {
                CountUp(v.toDouble(), dm(58f, W8, -2f), durationMs = 1400, delayMs = t)
                Spacer(Modifier.width(10.dp)); W(label, 20f, W7, 0.9f)
            } }
        }
        if (d.sum.songs.isNotEmpty()) Late(3600) { W(L("Each song you played, you came back to about %d times.").format(maxOf(1, d.sum.plays / d.sum.songs.size)), 16f, W4, 0.85f) }
    }
}

@Composable
private fun StoryArtist(d: YearData) {
    val a = d.sum.artists.firstOrNull()
    val spin by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(6000, easing = LinearEasing)), label = "r")
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); on = true }
    val zoom by animateFloatAsState(if (on) 1f else 0.3f, spring(dampingRatio = 0.55f, stiffness = 120f), label = "z")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Late(100) { W(L("Your #1 artist"), 22f) }
        Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
            for (i in 0 until 3) {
                Canvas(Modifier.size((230 + i * 34).dp).rotate(if (i % 2 == 0) spin else -spin)) {
                    drawArc(Brush.sweepGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.8f))), 0f, 250f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
            }
            Artwork(a?.track, Modifier.size(210.dp).scale(zoom).graphicsLayer { alpha = zoom.coerceIn(0f, 1f) }, seed = a?.name ?: "artist", corner = 105.dp)
        }
        Late(900) { W(a?.name ?: "", 34f, W8, center = true) }
        Late(1500) { W("${num(a?.n ?: 0)} ${L("plays")} · ${fmtListen(a?.s ?: 0.0)}", 17f, W6, 0.9f) }
        Late(2300) { W(L("%d%% of everything you heard this year.").format(d.share), 16f, W4, 0.85f, true) }
        if (d.sum.artists.size > 1) Late(3100) { W(L("Then came %s.").format(d.sum.artists.drop(1).take(3).joinToString(", ") { it.name }), 15f, W4, 0.75f, true) }
    }
}

@Composable
private fun StorySongs(d: YearData) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
        Late(100) { W(L("Your top songs"), 30f, W8) }
        d.sum.songs.take(5).forEachIndexed { i, s ->
            var on by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(500L + i * 350L); on = true }
            val p by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 160f), label = "s")
            Row(Modifier.graphicsLayer { translationX = (1 - p) * 700f; alpha = p.coerceIn(0f, 1f) }, verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = dm(if (i == 0) 34f else 24f, W8), color = Color.White, modifier = Modifier.width(36.dp))
                Artwork(s.track, Modifier.size(if (i == 0) 78.dp else 56.dp), seed = s.name, corner = 10.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(s.name, style = dm(if (i == 0) 20f else 16f, W7), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${s.sub} · ${s.n} ${L("plays")}", style = dm(13f), color = Color.White.copy(alpha = 0.8f), maxLines = 1)
                }
            }
        }
        d.sum.songs.firstOrNull()?.let { s -> Late(2600) {
            W(if (d.every <= 1) L("You played “%s” %d times. More than once a day!").format(s.name, s.n)
              else L("You played “%s” %d times. About once every %d days.").format(s.name, s.n, d.every), 16f, W6)
        } }
    }
}

@Composable
private fun StoryAlbum(d: YearData) {
    val al = d.sum.albums.firstOrNull()
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(500); on = true }
    val p by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 60f), label = "v")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Late(100) { W(L("The album you couldn't put down"), 22f, center = true) }
        Box(Modifier.size(300.dp, 260.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(220.dp).graphicsLayer { translationX = p * 200f; rotationZ = p * 200f }) {
                drawCircle(Color(0xFF151515)); for (k in 1..6) drawCircle(Color(0xFF242424), size.minDimension / 2 * (0.4f + k * 0.09f), style = Stroke(1f))
                drawCircle(T.accent, size.minDimension * 0.18f); drawCircle(Color(0xFF111111), size.minDimension * 0.03f)
            }
            Artwork(al?.track, Modifier.size(230.dp).graphicsLayer { translationX = -p * 80f }, seed = al?.name ?: "album", corner = 8.dp)
        }
        Late(1200) { W(al?.name ?: "", 30f, W8, center = true) }
        Late(1600) { W(al?.sub ?: "", 18f, W6, 0.85f) }
        Late(2200) { W("${num(al?.n ?: 0)} ${L("plays")} · ${fmtListen(al?.s ?: 0.0)}", 16f, W4, 0.85f) }
    }
}

@Composable
private fun StoryMonths(d: YearData) {
    val mx = maxOf(d.sum.months.maxOfOrNull { it.second } ?: 1.0, 1.0)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)) {
        Late(100) { W(L("Your year, month by month"), 26f, W8) }
        Row(Modifier.fillMaxWidth().height(250.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            d.sum.months.forEachIndexed { i, m ->
                var on by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { delay(400L + i * 80L); on = true }
                val h by animateFloatAsState(if (on) (m.second / mx).toFloat() else 0f, spring(dampingRatio = 0.7f, stiffness = 120f), label = "h")
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().height((220 * h.coerceAtLeast(0.02f)).dp).clip(RoundedCornerShape(5.dp))
                        .background(if (i == d.busiest) Color.White else Color.White.copy(alpha = 0.45f)))
                    Spacer(Modifier.height(6.dp))
                    Text(Period.monthOf(i).take(1), style = dm(12f, W7), color = Color.White.copy(alpha = 0.8f))
                }
            }
        }
        if (d.busiest >= 0) Late(1800) { W(L("%s was your biggest month: %s of music.").format(Period.monthOf(d.busiest), fmtListen(d.sum.months[d.busiest].second)), 18f, W6) }
    }
}

@Composable
private fun StoryPersona(d: YearData) {
    val p = d.persona
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0.95f, 1.12f, infiniteRepeatable(tween(1400), repeatMode = RepeatMode.Reverse), label = "p")
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); on = true }
    val q by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = 120f), label = "q")
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Late(100) { W(L("Your listening type is"), 20f) }
        Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(220.dp).scale(pulse).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)))
            Box(Modifier.size(160.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)))
            Icon(p.second, null, Modifier.size(64.dp).graphicsLayer { rotationZ = (1 - q) * -180f; scaleX = 0.2f + 0.8f * q; scaleY = 0.2f + 0.8f * q }, tint = Color.White)
        }
        Late(900) { W(p.first, 38f, W8, center = true) }
        Late(1500) { W(p.third, 17f, W4, 0.9f, true) }
    }
}

@Composable
private fun StoryOutro(d: YearData) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Late(100) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White.copy(alpha = 0.13f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(24.dp)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                W("${d.year} WRAPPED", 12f, W7, 0.8f)
                Row {
                    Artwork(d.sum.artists.firstOrNull()?.track, Modifier.size(96.dp), seed = d.sum.artists.firstOrNull()?.name ?: "a", corner = 12.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        W(L("MINUTES"), 10f, W7, 0.7f); W(num(d.sum.minutes), 18f, W8)
                        W(L("PLAYS"), 10f, W7, 0.7f); W(num(d.sum.plays), 18f, W8)
                        W(L("TYPE"), 10f, W7, 0.7f); W(d.persona.first, 18f, W8)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        W(L("TOP ARTISTS"), 10f, W7, 0.7f)
                        d.sum.artists.take(5).forEachIndexed { i, z -> Text("${i + 1}. ${z.name}", style = dm(13.5f, W6), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        W(L("TOP SONGS"), 10f, W7, 0.7f)
                        d.sum.songs.take(5).forEachIndexed { i, z -> Text("${i + 1}. ${z.name}", style = dm(13.5f, W6), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        Late(700) { PlayTopButton(L("Play your top songs of %s").format(d.year), d.sum) }
        Late(1100) { W(L("See you in %d.").format((d.year.toIntOrNull() ?: 2026) + 1), 18f, W8) }
    }
}
