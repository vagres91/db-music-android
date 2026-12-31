@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class Panel { NONE, QUEUE, LYRICS, ABOUT }
private val pages = listOf(Panel.QUEUE, Panel.LYRICS, Panel.ABOUT)

/**
 * Full-screen player.
 * Artwork: tap = play/pause, swipe left/right = next/previous, swipe down = close.
 * Bottom bar: Lyrics · Devices · Up Next · About.
 */
@Composable
fun FullPlayer() {
    val t = Player.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dragY = remember { Animatable(0f) }
    val artDX = remember { Animatable(0f) }
    var panel by remember { mutableStateOf(Panel.NONE) }
    var picker by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // Opening the player puts the search keyboard away (4.3.0).
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(Unit) { keyboard?.hide(); focus.clearFocus() }
    var sleepSheet by remember { mutableStateOf(false) }
    var soundSheet by remember { mutableStateOf(false) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    fun close() { Player.showFull = false }
    LaunchedEffect(t == null) { if (t == null) close() }
    BackHandler { if (panel != Panel.NONE) panel = Panel.NONE else close() }

    fun finishDrag(total: Float, velocity: Float) {
        if (total > with(density) { 140.dp.toPx() } || velocity > 2200f) close()
        else scope.launch { dragY.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 500f)) }
    }
    val dismissDrag = Modifier.pointerInput(Unit) {
        val vt = VelocityTracker()
        detectVerticalDragGestures(
            onDragStart = { vt.resetTracking() },
            onDragEnd = { finishDrag(dragY.value, vt.calculateVelocity().y) },
            onDragCancel = { finishDrag(0f, 0f) },
        ) { c, d ->
            vt.addPosition(c.uptimeMillis, c.position)
            scope.launch { dragY.snapTo(maxOf(0f, dragY.value + d)) }
        }
    }
    fun swipeTrack(next: Boolean) = scope.launch {
        Haptics.medium()
        artDX.animateTo(if (next) -widthPx else widthPx, tween(140, easing = FastOutLinearInEasing))
        if (next) Player.next() else Player.previous(force = true)
        artDX.snapTo(if (next) widthPx else -widthPx)
        artDX.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = 380f))
    }

    val corner = if (dragY.value > 0) 34.dp else 0.dp
    Box(
        Modifier.fillMaxSize().onSizeChanged { widthPx = it.width.toFloat() }
            .offset { IntOffset(0, dragY.value.roundToInt()) }
            .clip(RoundedCornerShape(corner))
            .pointerInput(Unit) { detectTapGestures { } },   // nothing falls through to the page below
    ) {
        BlobBackground(t, Player.isPlaying)
        if (t == null) return@Box
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            TopBar(t, dismissDrag, onSleep = { sleepSheet = true }, onSound = { soundSheet = true }, onPicker = { picker = true }, onEdit = { renaming = true }, onClose = { close() })
            AnimatedContent(panel == Panel.NONE, Modifier.weight(1f), transitionSpec = {
                if (targetState) fadeIn(tween(220)) togetherWith fadeOut(tween(150))
                else (slideInVertically(spring(dampingRatio = 0.86f, stiffness = 400f)) { it / 3 } + fadeIn()) togetherWith fadeOut(tween(150))
            }, label = "panel") { none ->
                if (none) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f, fill = true).heightIn(min = 6.dp))
                    val playScale by animateFloatAsState(if (Player.isPlaying) 1f else 0.84f, spring(dampingRatio = 0.68f, stiffness = 260f), label = "artScale")
                    var axis by remember { mutableStateOf<Boolean?>(null) }
                    Artwork(
                        t,
                        Modifier.fillMaxWidth().aspectRatio(1f)
                            .graphicsLayer {
                                scaleX = playScale; scaleY = playScale
                                translationX = artDX.value
                                rotationZ = artDX.value / widthPx * 6f
                            }
                            .shadow(28.dp, RoundedCornerShape(14.dp), ambientColor = Color.Black, spotColor = Color.Black)
                            .pointerInput(Unit) { detectTapGestures { Haptics.medium(); Player.toggle() } }
                            .pointerInput(t.id) {
                                val vt = VelocityTracker()
                                var total = Offset.Zero
                                detectDragGestures(
                                    onDragStart = { axis = null; total = Offset.Zero; vt.resetTracking() },
                                    onDragEnd = {
                                        val v = vt.calculateVelocity()
                                        if (axis == true) {
                                            val p = total.x + v.x * 0.2f
                                            when {
                                                p < -widthPx * 0.35f -> swipeTrack(true)
                                                p > widthPx * 0.35f -> swipeTrack(false)
                                                else -> scope.launch { artDX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 500f)) }
                                            }
                                        } else finishDrag(dragY.value, v.y)
                                        axis = null
                                    },
                                ) { c, d ->
                                    c.consume()
                                    total += d
                                    vt.addPosition(c.uptimeMillis, c.position)
                                    if (axis == null && total.getDistance() > 10.dp.toPx()) axis = abs(total.x) > abs(total.y)
                                    if (axis == true) scope.launch { artDX.snapTo(total.x) }
                                    else if (axis == false) scope.launch { dragY.snapTo(maxOf(0f, total.y)) }
                                }
                            },
                        corner = 14.dp,
                    )
                    Spacer(Modifier.weight(1f, fill = true).heightIn(min = 6.dp))
                    TitleRow(t, dismissDrag)
                } else Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().then(dismissDrag).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { panel = Panel.NONE }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(t, Modifier.size(60.dp).shadow(8.dp, RoundedCornerShape(8.dp)), corner = 8.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.title, style = dm(17f, W7), color = T.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(t.artist, style = dm(15f), color = T.fg.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.press(scale = 0.95f) { Haptics.tap(); openArtist(t.artist) })
                        }
                    }
                    val pager = rememberPagerState(pages.indexOf(panel).coerceAtLeast(0)) { pages.size }
                    LaunchedEffect(panel) { val i = pages.indexOf(panel); if (i >= 0 && pager.currentPage != i) pager.animateScrollToPage(i) }
                    LaunchedEffect(pager.settledPage) { if (panel != Panel.NONE) panel = pages[pager.settledPage] }
                    HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), pageSpacing = 16.dp) { i ->
                        when (pages[i]) {
                            Panel.QUEUE -> QueuePanel()
                            Panel.LYRICS -> LyricsPanel()
                            else -> AboutPanel(t)
                        }
                    }
                }
            }
            Scrubber(Modifier.padding(top = 14.dp))
            Controls(Modifier.padding(top = 2.dp))
            VolumeRow(Modifier.padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                PanelButton(Icons.Rounded.FormatQuote, panel == Panel.LYRICS, dim = Player.lyrics == null) { panel = if (panel == Panel.LYRICS) Panel.NONE else Panel.LYRICS }
                Spacer(Modifier.weight(1f))
                DevicePill()
                Spacer(Modifier.weight(1f))
                PanelButton(Icons.AutoMirrored.Rounded.List, panel == Panel.QUEUE, dim = false) { panel = if (panel == Panel.QUEUE) Panel.NONE else Panel.QUEUE }
                Spacer(Modifier.weight(1f))
                PanelButton(Icons.Rounded.Info, panel == Panel.ABOUT, dim = false) { panel = if (panel == Panel.ABOUT) Panel.NONE else Panel.ABOUT }
            }
        }
    }
    if (picker && t != null) PlaylistPicker(listOf(t.id)) { picker = false }
    if (renaming && t != null) EditSongDialog(t) { renaming = false }
    if (sleepSheet) SleepSheet { sleepSheet = false }
    if (soundSheet) SoundSheet { soundSheet = false }
}

@Composable
private fun TopBar(t: Track, drag: Modifier, onSleep: () -> Unit, onSound: () -> Unit, onPicker: () -> Unit, onEdit: () -> Unit, onClose: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Column(drag.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(top = 6.dp).size(38.dp, 5.dp).clip(CircleShape).background(T.fg.copy(alpha = 0.35f)))
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBtn(Icons.Rounded.KeyboardArrowDown, tint = T.fg, size = 28.dp, box = 42.dp) { onClose() }
            SleepButton { onSleep() }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                val d = Player.remoteDevice
                Text(if (d != null) L("PLAYING ON %s").format(d.uppercase()) else L("PLAYING FROM"), style = dm(11f, W6, 0.6f), color = T.fg.copy(alpha = 0.55f), maxLines = 1)
                Text(t.album, style = dm(13f, W6), color = T.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconBtn(Icons.Rounded.Tune, tint = if (Player.eq.on) T.accent else T.fg, size = 21.dp, box = 42.dp) { onSound() }
            Box {
                IconBtn(Icons.Rounded.MoreHoriz, tint = T.fg, size = 24.dp, box = 42.dp) { menu = true }
                DropdownMenu(menu, { menu = false }, containerColor = T.panel2) {
                    if (ComputerLink.hasSaved) DropdownMenuItem(
                        { Text(L("Play on Computer"), style = dm(15f), color = T.text) }, leadingIcon = { Icon(Icons.Rounded.Laptop, null, tint = T.text) },
                        onClick = { menu = false; Env.scope.launch { ComputerLink.playOnComputer() } },
                    )
                    DropdownMenuItem(
                        { Text(L("Add to Playlist…"), style = dm(15f), color = T.text) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = T.text) },
                        onClick = { menu = false; onPicker() },
                    )
                    DropdownMenuItem(
                        { Text(L("Edit Name…"), style = dm(15f), color = T.text) }, leadingIcon = { Icon(Icons.Rounded.Edit, null, tint = T.text) },
                        onClick = { menu = false; onEdit() },
                    )
                    DropdownMenuItem(
                        { Text(L("Share File"), style = dm(15f), color = T.text) }, leadingIcon = { Icon(Icons.Rounded.Share, null, tint = T.text) },
                        onClick = { menu = false; shareTrack(ctx, t) },
                    )
                }
            }
        }
    }
}

fun shareTrack(ctx: Context, t: Track) {
    try {
        val uri = t.uri?.let { android.net.Uri.parse(it) } ?: FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", File(t.id))
        val send = Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, t.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { Library.say(L("Can't share this file")) }
}

/** Artist name tapped: close the big player and open that artist's page with all their songs on the open tab. */
private fun openArtist(name: String) {
    if (name.isEmpty() || Library.artists.none { it.name == name }) return
    Player.showFull = false
    val r = Route.ArtistDetail(name)
    if (Nav.stack.lastOrNull() != r) Nav.push(r)
}

@Composable
private fun TitleRow(t: Track, drag: Modifier) {
    Row(drag.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(t.id, Modifier.weight(1f), transitionSpec = {
            (slideInHorizontally { it / 2 } + fadeIn()) togetherWith (slideOutHorizontally { -it / 2 } + fadeOut())
        }, label = "title") { _ ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(t.title, style = dm(22f, W7), color = T.fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.basicMarquee())
                Text(t.artist, style = dm(19f), color = T.fg.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.press(scale = 0.95f) { Haptics.tap(); openArtist(t.artist) })
            }
        }
        Spacer(Modifier.width(12.dp))
        FavStar(t.id)
    }
}

/** The animated 8-point star (never a normal star): outline → filled, turning 45°. */
@Composable
fun FavStar(id: String, box: androidx.compose.ui.unit.Dp = 42.dp) {
    val fav = Library.isFavorite(id)
    val k by animateFloatAsState(if (fav) 1f else 0f, spring(dampingRatio = 0.5f, stiffness = 420f), label = "fav")
    Box(
        Modifier.size(box).clip(CircleShape).background(T.fg.copy(alpha = 0.14f))
            .press { Haptics.medium(); Library.toggleFavorite(id) },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(24.dp).rotate(45f * k), contentAlignment = Alignment.Center) {
            StarAz(Modifier.fillMaxSize().alpha(1f - k.coerceIn(0f, 1f)), color = T.fg, outline = true)
            StarAz(Modifier.fillMaxSize().scale(0.2f + 0.8f * k).alpha(k.coerceIn(0f, 1f)))
        }
    }
}

@Composable
private fun Controls(modifier: Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(Icons.Rounded.Shuffle, tint = if (Player.shuffle) T.accent else T.fg.copy(alpha = 0.6f), size = 22.dp) { Player.toggleShuffle() }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(64.dp).press { Haptics.medium(); Player.previous() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.FastRewind, null, Modifier.size(40.dp), tint = T.fg)
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(76.dp).press { Haptics.medium(); Player.toggle() }.clip(CircleShape).background(T.fg), contentAlignment = Alignment.Center) {
            AnimatedContent(Player.isPlaying, transitionSpec = { (scaleIn(initialScale = 0.5f) + fadeIn()) togetherWith (scaleOut(targetScale = 0.5f) + fadeOut()) }, label = "pp") { p ->
                Icon(if (p) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(40.dp), tint = T.fgInv)
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(64.dp).press { Haptics.medium(); Player.next() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.FastForward, null, Modifier.size(40.dp), tint = T.fg)
        }
        Spacer(Modifier.weight(1f))
        IconBtn(if (Player.repeatMode == com.alchemia.dbmusic.core.RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            tint = if (Player.repeatMode == com.alchemia.dbmusic.core.RepeatMode.OFF) T.fg.copy(alpha = 0.6f) else T.accent, size = 22.dp) { Player.cycleRepeat() }
    }
}

@Composable
private fun PanelButton(icon: androidx.compose.ui.graphics.vector.ImageVector, on: Boolean, dim: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) T.fg else Color.Transparent, label = "pb")
    Box(Modifier.size(44.dp).press { Haptics.tap(); onClick() }.clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(21.dp), tint = if (on) T.fgInv else T.fg.copy(alpha = if (dim) 0.35f else 0.8f))
    }
}

// MARK: Background

/** Desktop-style background: four big blurred blobs in the cover's colours, drifting slowly. */
@Composable
fun BlobBackground(track: Track?, playing: Boolean) {
    val target by produceState(ArtLoader.fallback, track?.id) { value = ArtLoader.palette(track) }
    val cs = (0..3).map { i -> animateColorAsState(target[i % target.size], tween(1600), label = "blob$i").value }
    val time by rememberSeconds(playing)
    val light = !T.dark
    Box(Modifier.fillMaxSize().background(if (light) Color(0xFFF6F5FA) else Color(0xFF07080B))) {
        Canvas(Modifier.fillMaxSize().alpha(if (light) 0.42f else 1f).blur(70.dp, BlurredEdgeTreatment.Unbounded)) {
            val w = size.width; val h = size.height; val m = maxOf(w, h)
            fun wave(p: Double, s: Boolean) = (if (s) sin(time / p * Math.PI) else cos(time / p * Math.PI)).toFloat()
            fun blob(i: Int, r: Float, x: Float, y: Float) = drawCircle(cs[i].copy(alpha = 0.95f), r / 2, Offset(x, y))
            blob(0, m * 0.7f, w * 0.15f + wave(11.0, true) * w * 0.25f, h * 0.15f + wave(11.0, false) * h * 0.12f)
            blob(1, m * 0.7f, w * 0.9f + wave(14.0, false) * w * 0.25f, h * 0.4f + wave(14.0, true) * h * 0.14f)
            blob(2, m * 0.7f, w * 0.3f + wave(16.0, true) * w * 0.28f, h * 0.9f + wave(16.0, false) * h * 0.12f)
            blob(3, m * 0.55f, w * 0.8f + wave(9.0, false) * w * 0.2f, h * 0.7f + wave(9.0, true) * h * 0.14f)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            if (light) listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.45f))
            else listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.5f)),
        )))
    }
}

// MARK: Scrubber

@Composable
fun Scrubber(modifier: Modifier = Modifier) {
    var dragging by remember { mutableStateOf(false) }
    var value by remember { mutableDoubleStateOf(0.0) }
    val dur = maxOf(Clock.duration, 0.01)
    val shown = if (dragging) value else minOf(Clock.time, dur)
    val barH by animateDpAsState(if (dragging) 12.dp else 6.dp, spring(dampingRatio = 0.7f, stiffness = 600f), label = "bar")
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) {
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f) * maxOf(Clock.duration, 0.01)
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragging = true; Haptics.tap()
                    value = at(down.position.x)
                    do {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        c.consume()
                        value = at(c.position.x)
                    } while (true)
                    Player.seek(value)
                    dragging = false
                    Haptics.tick()
                }
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(barH).clip(CircleShape).background(T.fg.copy(alpha = 0.2f)))
            Box(Modifier.fillMaxWidth((shown / dur).toFloat().coerceIn(0f, 1f)).height(barH).clip(CircleShape).background(T.fg.copy(alpha = if (dragging) 1f else 0.8f)))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            val c = T.fg.copy(alpha = if (dragging) 0.9f else 0.55f)
            Text(fmtTime(shown), style = dm(12f, mono = true), color = c)
            Spacer(Modifier.weight(1f))
            Text("-" + fmtTime(maxOf(0.0, dur - shown)), style = dm(12f, mono = true), color = c)
        }
    }
}

// MARK: Volume

@Composable
private fun VolumeRow(modifier: Modifier) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var vol by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    // Follow the hardware volume buttons.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(400)
            if (!dragging) vol = am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
        }
    }
    fun set(v: Float) {
        vol = v.coerceIn(0f, 1f)
        val steps = (vol * max).roundToInt()
        if (steps != am.getStreamVolume(AudioManager.STREAM_MUSIC)) am.setStreamVolume(AudioManager.STREAM_MUSIC, steps, 0)
    }
    val barH by animateDpAsState(if (dragging) 10.dp else 5.dp, label = "vol")
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeMute, null, Modifier.size(16.dp), tint = T.fg.copy(alpha = 0.6f))
        Box(
            Modifier.weight(1f).height(30.dp).padding(horizontal = 10.dp).pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    dragging = true
                    set(down.position.x / size.width)
                    do {
                        val e = awaitPointerEvent()
                        val c = e.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        c.consume()
                        set(c.position.x / size.width)
                    } while (true)
                    dragging = false
                }
            },
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(Modifier.fillMaxWidth().height(barH).clip(CircleShape).background(T.fg.copy(alpha = 0.2f)))
            Box(Modifier.fillMaxWidth(vol).height(barH).clip(CircleShape).background(T.fg.copy(alpha = 0.8f)))
        }
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(16.dp), tint = T.fg.copy(alpha = 0.6f))
    }
}

// MARK: Panels

@Composable
fun LyricsPanel() {
    val lines = Player.lyrics
    if (lines.isNullOrEmpty()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(Icons.Rounded.FormatQuote, null, Modifier.size(40.dp), tint = T.fg.copy(alpha = 0.45f))
            Spacer(Modifier.height(10.dp))
            Text(L("No lyrics"), style = dm(17f, W7), color = T.fg)
            Spacer(Modifier.height(6.dp))
            Text(L("Not found online (LRCLIB) or next to the song.\nYou can also add a .lrc file with the same name."),
                style = dm(13f), color = T.fg.copy(alpha = 0.55f), textAlign = TextAlign.Center)
        }
        return
    }
    val synced = lines.first().time != null
    val cur by remember(lines) { derivedStateOf { if (synced) Lyrics.current(lines, Clock.time) else -1 } }
    val state = rememberLazyListState(maxOf(cur, 0))
    var h by remember { mutableIntStateOf(0) }
    LaunchedEffect(cur) { if (cur >= 0) state.animateScrollToItem(cur, -(h * 0.3f).roundToInt()) }
    LazyColumn(
        Modifier.fillMaxSize().onSizeChanged { h = it.height }
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.06f to Color.Black, 0.85f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            },
        state = state,
        contentPadding = PaddingValues(top = 18.dp, bottom = 320.dp),
        verticalArrangement = Arrangement.spacedBy(if (synced) 22.dp else 8.dp),
    ) {
        itemsIndexed(lines, key = { _, l -> l.id }) { _, l ->
            val a = when {
                !synced -> 0.9f
                l.id == cur -> 1f
                l.id < cur -> 0.45f
                else -> 0.3f
            }
            val alpha by animateFloatAsState(a, tween(350), label = "ly")
            val s by animateFloatAsState(if (!synced || l.id == cur) 1f else 0.96f, tween(350), label = "lys")
            Text(
                l.text.ifEmpty { "♪" },
                style = if (synced) dm(26f, W7) else dm(19f, W5),
                color = T.fg.copy(alpha = alpha),
                modifier = Modifier.fillMaxWidth()
                    .graphicsLayer { scaleX = s; scaleY = s; transformOrigin = TransformOrigin(0f, 0.5f) }
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {
                        l.time?.let { Haptics.tap(); Player.seek(it); if (!Player.isPlaying) Player.play() }
                    },
            )
        }
    }
}

@Composable
fun QueuePanel() {
    val up = Player.upNext
    var editing by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    var rowH by remember { mutableFloatStateOf(with(density) { 60.dp.toPx() }) }
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(L("Up Next"), style = dm(17f, W7), color = T.fg)
            Spacer(Modifier.width(8.dp))
            Text(if (Player.shuffle) L("Shuffle · %d").format(up.size) else L("%d songs").format(up.size), style = dm(14f), color = T.fg.copy(alpha = 0.5f))
            Spacer(Modifier.weight(1f))
            if (up.isNotEmpty()) {
                Text(if (editing) L("Done") else L("Edit"), style = dm(14f, W6), color = T.fg, modifier = Modifier.press { editing = !editing }.padding(6.dp))
                Spacer(Modifier.width(8.dp))
                Text(L("Clear"), style = dm(14f, W6), color = T.fg, modifier = Modifier.press { Haptics.tap(); Player.clearUpNext() }.padding(6.dp))
            }
        }
        if (up.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(L("Nothing up next"), style = dm(15f), color = T.fg.copy(alpha = 0.5f)) }
            return
        }
        // Shuffle on or off: back to the top, so the new order shows (4.3.1).
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(Player.order) { listState.scrollToItem(0) }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 12.dp)) {
            itemsIndexed(up, key = { _, q -> q.id }) { i, item ->
                var menu by remember { mutableStateOf(false) }
                val dragging = dragIndex == i
                Box(
                    Modifier.animateItem().zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragY else 0f }
                        .onSizeChanged { if (it.height > 0) rowH = it.height.toFloat() }
                        .padding(vertical = 4.dp),
                ) {
                    SwipeRow(emptyList(), listOf(SwipeAct(L("Remove"), Icons.Rounded.Delete, T.red) { Player.removeUpNext(i) })) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(T.fg.copy(alpha = if (dragging) 0.14f else 0.06f))
                                .rowPress(onLongClick = { menu = true }) { Haptics.tap(); Player.jump(Player.index + 1 + i) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (editing) IconBtn(Icons.Rounded.RemoveCircle, tint = T.red, size = 22.dp, box = 34.dp) { Player.removeUpNext(i) }
                            Artwork(item.track, Modifier.size(42.dp), corner = 6.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.track.title, style = dm(14f, W6), color = T.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(item.track.artist, style = dm(12f), color = T.fg.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (editing) Box(
                                Modifier.size(40.dp).pointerInput(i, up.size) {
                                    detectDragGestures(
                                        onDragStart = { dragIndex = i; dragY = 0f; Haptics.medium() },
                                        onDragEnd = {
                                            val to = (i + (dragY / rowH).roundToInt()).coerceIn(0, up.size - 1)
                                            dragIndex = null; dragY = 0f
                                            if (to != i) { Haptics.tap(); Player.moveUpNext(i, to) }
                                        },
                                        onDragCancel = { dragIndex = null; dragY = 0f },
                                    ) { c, d -> c.consume(); dragY += d.y }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.DragHandle, null, tint = T.fg.copy(alpha = 0.6f)) }
                            else Text(fmtTime(item.track.duration), style = dm(12f, mono = true), color = T.fg.copy(alpha = 0.45f))
                        }
                    }
                }
                if (menu) ActionSheet(item.track.title, listOf(
                    Action(L("Play Next"), Icons.Rounded.QueuePlayNext) { Player.moveUpNext(i, 0) },
                    Action(L("Remove"), Icons.Rounded.Delete, destructive = true) { Player.removeUpNext(i) },
                )) { menu = false }
            }
        }
    }
}

@Composable
fun AboutPanel(track: Track) {
    val bitrate = if (track.duration > 1) (track.size * 8 / track.duration / 1000).toInt() else null
    val l = Player.lyrics
    val lyricsText = when {
        l.isNullOrEmpty() -> L("None")
        l.first().time != null -> L("Synced (%d lines)").format(l.size)
        else -> L("Plain text")
    }
    val rows = listOf(
        L("Title") to track.title, L("Artist") to track.artist, L("Album") to track.album,
        L("Album artist") to track.albumArtist, L("Genre") to track.genre, L("Year") to track.year,
        L("Track") to track.trackNo?.toString(), L("Duration") to fmtTime(track.duration),
        L("Format") to (track.ext + (bitrate?.let { " · $it kbps" } ?: "")),
        L("Size") to if (track.size > 0) fmtBytes(track.size.toDouble()) else null,
        L("Plays") to "${Library.plays[track.id] ?: 0}", L("Lyrics") to lyricsText,
        L("Added") to DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date((track.added * 1000).toLong())),
    ).filter { !it.second.isNullOrEmpty() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.fg.copy(alpha = 0.07f))) {
            rows.forEachIndexed { i, (k, v) ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Text(k, style = dm(14f), color = T.fg.copy(alpha = 0.5f), modifier = Modifier.width(104.dp))
                    Text(v!!, style = dm(14f), color = T.fg, modifier = Modifier.weight(1f))
                }
                if (i < rows.size - 1) Box(Modifier.padding(start = 14.dp).fillMaxWidth().height(1.dp).background(T.fg.copy(alpha = 0.06f)))
            }
        }
        Text(track.id, style = dm(11f).copy(fontFamily = FontFamily.Monospace), color = T.fg.copy(alpha = 0.4f), modifier = Modifier.padding(top = 10.dp, bottom = 20.dp))
    }
}
