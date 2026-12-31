@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.isActive

// MARK: Press feedback

/** Shrinks a little when pressed — used for every tappable control (iOS PressScale). */
fun Modifier.press(scale: Float = 0.88f, enabled: Boolean = true, onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) scale else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    this
        .graphicsLayer { scaleX = s; scaleY = s; alpha = if (pressed) 0.8f else 1f }
        .combinedClickable(interactionSource = src, indication = null, enabled = enabled,
            onLongClick = onLongClick?.let { l -> { Haptics.medium(); l() } }, onClick = onClick)
}

/** List-row highlight without tinting the text. */
fun Modifier.rowPress(onLongClick: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    this
        .background(if (pressed) T.fg.copy(alpha = 0.07f) else Color.Transparent)
        .combinedClickable(interactionSource = src, indication = null,
            onLongClick = onLongClick?.let { l -> { Haptics.medium(); l() } }, onClick = onClick)
}

/** Seconds that keep counting only while `running` (for the slowly moving colour blobs). */
@Composable
fun rememberSeconds(running: Boolean): State<Float> {
    val t = remember { mutableFloatStateOf((System.nanoTime() / 1e9 % 10000).toFloat()) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                // ~24 frames a second is plenty for slow blobs.
                if (now - last > 40_000_000L) { t.floatValue += (now - last) / 1e9f; last = now }
            }
        }
    }
    return t
}

// MARK: The 8-point star

private val starPts = listOf(
    12.00f to 1.80f, 13.76f to 7.75f, 19.21f to 4.79f, 16.25f to 10.24f, 22.20f to 12.00f, 16.25f to 13.76f,
    19.21f to 19.21f, 13.76f to 16.25f, 12.00f to 22.20f, 10.24f to 16.25f, 4.79f to 19.21f, 7.75f to 13.76f,
    1.80f to 12.00f, 7.75f to 10.24f, 4.79f to 4.79f, 10.24f to 7.75f,
)

fun starPath(w: Float, h: Float): Path {
    val k = minOf(w, h) / 24f
    val ox = w / 2 - 12 * k
    val oy = h / 2 - 12 * k
    return Path().apply {
        starPts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(ox + x * k, oy + y * k) else lineTo(ox + x * k, oy + y * k) }
        close()
    }
}

/** The desktop "starAz" favourite star (8 points). Never a normal star. */
@Composable
fun StarAz(modifier: Modifier = Modifier, color: Color = T.accent, outline: Boolean = false, strokeWidth: Dp = 1.4.dp) {
    Canvas(modifier) {
        val p = starPath(size.width, size.height)
        if (outline) drawPath(p, color, style = Stroke(width = strokeWidth.toPx(), join = StrokeJoin.Miter))
        else drawPath(p, color)
    }
}

// MARK: Artwork

@Composable
fun Artwork(track: Track?, modifier: Modifier = Modifier, seed: String? = null, corner: Dp = 8.dp) {
    var img by remember(track?.id) { mutableStateOf(ArtLoader.cached(track)) }
    LaunchedEffect(track?.id) { if (img == null) img = ArtLoader.load(track) }
    Box(modifier.clip(RoundedCornerShape(corner))) {
        val i = img
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else GenCover(seed ?: track?.id ?: "DotBase")
    }
}

@Composable
fun Placeholder(seed: String, icon: ImageVector = Icons.Rounded.MusicNote) {
    val c = T.worlds[T.stableHash(seed) % T.worlds.size]
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c.copy(alpha = 0.95f), c.copy(alpha = 0.35f)))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(maxOf(10.dp, maxWidth * 0.4f)), tint = Color.White.copy(alpha = 0.85f))
    }
}

/** Square accent tile with an icon (used where the desktop shows a symbol instead of a cover). */
@Composable
fun IconArt(icon: ImageVector?, star: Boolean = false) {
    if (star) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            StarAz(Modifier.fillMaxSize(0.48f))
        }
    } else {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(T.accent, T.accent.mix(Color.Black, 0.45f)))), contentAlignment = Alignment.Center) {
            Icon(icon ?: Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(0.42f), tint = Color.White)
        }
    }
}

/** Playlist picture: the user's photo, else a 2×2 mosaic of its album covers, else a gradient. */
@Composable
fun PlaylistCover(p: Playlist, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val tracks = p.trackIDs.mapNotNull { Library.track(it) }
    val seen = HashSet<String>()
    val arts = tracks.filter { it.hasArt && seen.add(it.album) }.take(4)
    var photo by remember(p.id, p.coverRev) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(p.id, p.coverRev) {
        photo = if (Library.hasCover(p)) ArtLoader.loadFile(Library.coverFile(p), "pl-${p.id}-${p.coverRev}") else null
    }
    Box(modifier.clip(RoundedCornerShape(corner))) {
        val ph = photo
        when {
            ph != null -> Image(ph, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            arts.size >= 4 -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) { Artwork(arts[0], Modifier.weight(1f).fillMaxHeight(), corner = 0.dp); Artwork(arts[1], Modifier.weight(1f).fillMaxHeight(), corner = 0.dp) }
                Row(Modifier.weight(1f)) { Artwork(arts[2], Modifier.weight(1f).fillMaxHeight(), corner = 0.dp); Artwork(arts[3], Modifier.weight(1f).fillMaxHeight(), corner = 0.dp) }
            }
            arts.isNotEmpty() -> Artwork(arts[0], Modifier.fillMaxSize(), corner = 0.dp)
            else -> Artwork(null, Modifier.fillMaxSize(), seed = p.name, corner = 0.dp)
        }
    }
}

// MARK: Little pieces

@Composable
fun NowBars(active: Boolean, color: Color = T.accent) {
    val inf = rememberInfiniteTransition(label = "bars")
    val speeds = listOf(450, 350, 550)
    val maxH = listOf(14f, 8f, 11f)
    Row(Modifier.size(16.dp, 14.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        for (i in 0..2) {
            val h by inf.animateFloat(4f, maxH[i], infiniteRepeatable(tween(speeds[i], easing = FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "b$i")
            Box(Modifier.width(3.dp).height((if (active) h else 4f).dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
fun ToastView(text: String) {
    Text(
        text, style = dm(15f, W6), color = T.text,
        modifier = Modifier
            .shadow(12.dp, CircleShape)
            .clip(CircleShape)
            .background(T.panel2.copy(alpha = 0.97f))
            .border(1.dp, T.fg.copy(alpha = 0.08f), CircleShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** "LIBRARY" · big title · subtitle, like the desktop page headers. */
@Composable
fun PageTitle(label: String, title: String, subtitle: String?, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = dm(11f, W7, 1.4f), color = T.accent)
        Text(title, style = dm(32f, W8, -0.8f), color = T.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (subtitle != null) Text(subtitle, style = dm(13f), color = T.muted)
    }
}

@Composable
fun IconBtn(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = T.text, size: Dp = 22.dp, box: Dp = 44.dp,
            enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.size(box).press(enabled = enabled) { Haptics.tap(); onClick() }, contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size), tint = if (enabled) tint else tint.copy(alpha = 0.4f))
    }
}

/** Back chevron and actions at the top of a pushed page. */
@Composable
fun NavBar(back: Boolean = true, inset: Boolean = true, actions: @Composable RowScope.() -> Unit = {}) {
    // inset = false: the page's hiding top bar already sits under the status bar.
    Row(Modifier.fillMaxWidth().then(if (inset) Modifier.statusBarsPadding() else Modifier).height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) IconBtn(Icons.Rounded.ChevronLeft, tint = T.accent, size = 30.dp) { Nav.pop() }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
fun PillLabel(icon: ImageVector, title: String, primary: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(11.dp)).background(if (primary) T.accent else T.accent.copy(alpha = 0.13f)),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (primary) Color.White else T.accent)
        Spacer(Modifier.width(8.dp))
        Text(title, style = dm(14f, W7), color = if (primary) Color.White else T.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PillButton(icon: ImageVector, title: String, primary: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    PillLabel(icon, title, primary, modifier.alpha(if (enabled) 1f else 0.5f).press(0.97f, enabled) { onClick() })
}

@Composable
fun SmallPill(title: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(title, style = dm(13.5f, W7), color = T.accent, modifier = Modifier
        .alpha(if (enabled) 1f else 0.5f)
        .press(0.94f, enabled) { Haptics.tap(); onClick() }
        .clip(CircleShape).background(T.accent.copy(alpha = 0.14f))
        .padding(horizontal = 14.dp, vertical = 6.dp))
}


/** iOS-style segmented control. */
@Composable
fun <K> Segmented(options: List<Pair<K, String>>, selected: K, modifier: Modifier = Modifier, onSelect: (K) -> Unit) {
    Row(modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(9.dp)).background(T.panel2).padding(2.dp)) {
        for ((k, label) in options) {
            val on = k == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(7.dp))
                    .background(if (on) (if (T.dark) Color(0xFF5A5E6B) else Color.White) else Color.Transparent)
                    .clickable(remember { MutableInteractionSource() }, null) { if (!on) { Haptics.tick(); onSelect(k) } },
                contentAlignment = Alignment.Center,
            ) { Text(label, style = dm(13f, if (on) W6 else W5), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(11.dp)).background(T.fg.copy(alpha = 0.09f)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(19.dp), tint = T.muted)
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, style = dm(16f), color = T.muted, maxLines = 1)
            BasicTextField(value, onChange, singleLine = true, textStyle = dm(16f).copy(color = T.text), cursorBrush = SolidColor(T.accent), modifier = Modifier.fillMaxWidth())
        }
        if (value.isNotEmpty()) Icon(Icons.Rounded.Cancel, null, Modifier.size(18.dp).clickable { onChange("") }, tint = T.muted)
    }
}

@Composable
fun Field(label: String, hint: String, value: String, onChange: (String) -> Unit, secure: Boolean = false, keyboard: KeyboardType = KeyboardType.Text) {
    var focused by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label.uppercase(), style = dm(11f, W7, 1f), color = T.dim)
        Box(
            Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp)).background(T.panel)
                .border(1.dp, if (focused) T.accent else T.line, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty()) Text(hint, style = dm(16f, W6), color = T.dim)
            BasicTextField(value, onChange, singleLine = true, textStyle = dm(16f, W6).copy(color = T.text), cursorBrush = SolidColor(T.accent),
                visualTransformation = if (secure) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (secure) KeyboardType.Password else keyboard, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused })
        }
    }
}


// MARK: Sheets and dialogs

data class Action(val title: String, val icon: ImageVector? = null, val star: Boolean = false, val destructive: Boolean = false, val run: () -> Unit)

/** Like the iOS action sheet: a title and a list of actions. */
@Composable
fun ActionSheet(title: String?, actions: List<Action>, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.panel, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            if (title != null) Text(title, style = dm(14f, W6), color = T.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 22.dp).padding(bottom = 8.dp))
            for (a in actions) {
                Row(
                    Modifier.fillMaxWidth().rowPress { onDismiss(); a.run() }.padding(horizontal = 22.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val c = if (a.destructive) T.red else T.text
                    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                        if (a.star) StarAz(Modifier.size(20.dp), color = T.accent)
                        else if (a.icon != null) Icon(a.icon, null, Modifier.size(22.dp), tint = if (a.destructive) T.red else T.accent)
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(a.title, style = dm(16f, W5), color = c)
                }
            }
        }
    }
}

@Composable
fun Confirm(title: String, message: String?, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.panel,
        title = { Text(title, style = dm(18f, W7), color = T.text) },
        text = message?.let { { Text(it, style = dm(14f), color = T.muted) } },
        confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action, style = dm(15f, W7), color = T.red) } },
        dismissButton = { TextButton(onDismiss) { Text(L("Cancel"), style = dm(15f, W6), color = T.text) } },
    )
}

@Composable
fun Prompt(title: String, initial: String = "", action: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.panel,
        title = { Text(title, style = dm(18f, W7), color = T.text) },
        text = {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(T.panel2).padding(12.dp)) {
                if (text.isEmpty()) Text(L("Name"), style = dm(16f), color = T.dim)
                BasicTextField(text, { text = it }, singleLine = true, textStyle = dm(16f).copy(color = T.text), cursorBrush = SolidColor(T.accent), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton({ val n = text.trim(); if (n.isNotEmpty()) { onDismiss(); onDone(n) } }) { Text(action, style = dm(15f, W7), color = T.accent) }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Cancel"), style = dm(15f, W6), color = T.text) } },
    )
}

/** Add songs to a playlist (or a new one). */
@Composable
fun PlaylistPicker(ids: List<String>, onDismiss: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = T.panel) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 12.dp)) {
            Text(L("Add to Playlist"), style = dm(17f, W7), color = T.text, modifier = Modifier.padding(horizontal = 22.dp, vertical = 6.dp))
            Row(Modifier.fillMaxWidth().rowPress { asking = true }.padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Add, null, tint = T.accent)
                Spacer(Modifier.width(14.dp))
                Text(L("New Playlist"), style = dm(16f, W6), color = T.accent)
            }
            for (p in Library.playlists) {
                Row(
                    Modifier.fillMaxWidth().rowPress {
                        Library.add(ids, p.id); Haptics.success(); Library.say(L("Added to %s").format(p.name)); onDismiss()
                    }.padding(horizontal = 22.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlaylistCover(p, Modifier.size(40.dp), corner = 7.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(p.name, style = dm(16f, W5), color = T.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.trackIDs.size}", style = dm(14f), color = T.muted)
                }
            }
        }
    }
    if (asking) Prompt(L("New Playlist"), action = L("Create"), onDismiss = { asking = false }) { n ->
        val p = Library.createPlaylist(n)
        Library.add(ids, p.id)
        Haptics.success()
        Library.say(L("Added to %s").format(n))
        onDismiss()
    }
}

// MARK: Page tint

/** Desktop page tint: four soft blobs in the playing song's colours behind the top of every page. */
@Composable
fun PageTint(modifier: Modifier = Modifier) {
    val cur = Player.current
    val target by produceState(ArtLoader.fallback, cur?.id) { value = ArtLoader.palette(cur) }
    val cols = target.map { animateColorAsState(it, tween(1000), label = "tint").value }
    val t by rememberSeconds(Player.isPlaying && !Player.showFull)
    val light = !T.dark
    Box(modifier.fillMaxSize().background(T.bg)) {
        if (cur != null) Canvas(Modifier.fillMaxWidth().height(520.dp)) {
            val w = size.width
            val k = density
            fun blob(i: Int, bw: Float, bh: Float, x: Float, y: Float, dx: Float, dy: Float, period: Float) {
                val a = t / period * Math.PI.toFloat()
                val cx = (x + kotlin.math.sin(a) * dx + bw / 2) * k
                val cy = (y + kotlin.math.cos(a) * dy + bh / 2) * k
                val c = cols[i % cols.size].mix(if (light) Color.White else Color.Black, if (light) 0.2f else 0.35f)
                val r = maxOf(bw, bh) * k * 0.75f
                drawCircle(Brush.radialGradient(listOf(c, c.copy(alpha = 0f)), Offset(cx, cy), r), r, Offset(cx, cy))
            }
            val wd = w / k
            blob(0, 300f, 220f, -60f, -110f, 40f, 25f, 14f)
            blob(1, 260f, 240f, wd * 0.55f, 20f, -40f, 30f, 17f)
            blob(2, 300f, 200f, wd * 0.1f, 230f, 30f, -35f, 12f)
            blob(3, 200f, 170f, wd * 0.6f, -80f, -35f, 25f, 19f)
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to T.bg))
        }
        if (cur != null) Box(Modifier.fillMaxWidth().height(520.dp).background(T.bg.copy(alpha = if (light) 0.55f else 0.38f)))
    }
}

// MARK: Headers and buttons on song pages

@Composable
fun PlayShuffleButtons(tracks: List<Track>, sort: (@Composable () -> Unit)? = null) {
    val empty = tracks.isEmpty()
    Row(Modifier.fillMaxWidth().alpha(if (empty) 0.4f else 1f), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.press(0.95f, !empty) { Haptics.medium(); Player.play(tracks, 0, false) }
                .height(36.dp).clip(RoundedCornerShape(10.dp)).background(T.accent).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(17.dp), tint = Color.White)
            Spacer(Modifier.width(6.dp))
            Text(L("Play all"), style = dm(14f, W7), color = Color.White)
        }
        Row(
            Modifier.press(0.95f, !empty) { Haptics.medium(); Player.shuffleAll(tracks) }
                .height(36.dp).clip(RoundedCornerShape(10.dp)).background(T.panel).border(1.dp, T.line2, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(15.dp), tint = T.text)
            Spacer(Modifier.width(7.dp))
            Text(L("Shuffle"), style = dm(14f, W7), color = T.text)
        }
        Spacer(Modifier.weight(1f))
        if (sort != null && tracks.size > 1) sort()
    }
}

/** "Sort" pill: opens the list of orders, like the desktop's Sort menu. */
@Composable
fun SortMenu(page: SortPage) {
    var raw by remember { mutableStateOf(Env.prefs.getString(page.storageKey, "") ?: "") }
    val choice = SortChoice.of(raw, page)
    var open by remember { mutableStateOf(false) }
    fun set(c: SortChoice) {
        raw = c.raw
        Env.prefs.edit().putString(page.storageKey, c.raw).apply()
        SortState.bump()
        Haptics.tap()
    }
    Box {
        Row(
            Modifier.press(0.95f) { open = true }.height(36.dp).clip(RoundedCornerShape(10.dp)).background(T.panel)
                .border(1.dp, T.line2, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.SwapVert, null, Modifier.size(16.dp), tint = T.text)
            Spacer(Modifier.width(6.dp))
            Text(choice.key.short(page), style = dm(14f, W7), color = T.text, maxLines = 1)
        }
        DropdownMenu(open, { open = false }, containerColor = T.panel2) {
            Text(L("Sort By"), style = dm(12f, W7, 0.6f), color = T.muted, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            for (k in page.keys) DropdownMenuItem(
                text = { Text(k.label(page), style = dm(15f, if (k == choice.key) W7 else W5), color = T.text) },
                trailingIcon = { if (k == choice.key) Icon(Icons.Rounded.Check, null, tint = T.accent) },
                onClick = { set(SortChoice(k, k.startsAscending)) },
            )
            HorizontalDivider(color = T.line)
            val (asc, desc) = choice.key.directions()
            for ((up, label) in listOf(true to asc, false to desc)) DropdownMenuItem(
                text = { Text(label, style = dm(15f, if (up == choice.ascending) W7 else W5), color = T.text) },
                trailingIcon = { if (up == choice.ascending) Icon(Icons.Rounded.Check, null, tint = T.accent) },
                onClick = { set(SortChoice(choice.key, up)) },
            )
        }
    }
}

/** Pages read their saved order through this, so they re-sort when a Sort menu changes. */
object SortState {
    var rev by mutableIntStateOf(0); private set
    fun bump() { rev++ }
    @Composable fun choice(page: SortPage): SortChoice { rev; return SortChoice.load(page) }
}

/** Big header like the desktop pages: cover · LABEL · Title · info · Play all / Shuffle. */
@Composable
fun HeroHeader(label: String, title: String, subtitle: String, tracks: List<Track>, sort: (@Composable () -> Unit)?, art: @Composable () -> Unit) {
    Column(Modifier.padding(top = 8.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(112.dp).shadow(20.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))) { art() }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, style = dm(11f, W7, 1.4f), color = T.accent)
                Text(title, style = dm(27f, W8, -0.8f), color = T.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = dm(13f), color = T.muted, maxLines = 1)
            }
        }
        PlayShuffleButtons(tracks, sort)
    }
}

@Composable
fun TableHead() {
    Column {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#", style = dm(11f, W7, 1f), color = T.dim, modifier = Modifier.width(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(L("TITLE"), style = dm(11f, W7, 1f), color = T.dim)
            Spacer(Modifier.weight(1f))
            Text(L("TIME"), style = dm(11f, W7, 1f), color = T.dim, modifier = Modifier.padding(end = 36.dp))
        }
        HorizontalDivider(color = T.line)
    }
}

fun DrawScope.noop() {}

// MARK: Edit a song's name (4.3.0)

/** Name and artist as the app shows them. Opened from a song's menu and the player's … menu. */
@Composable
fun EditSongDialog(t: Track, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(t.title) }
    var artist by remember { mutableStateOf(t.artist) }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.panel,
        title = { Text(L("Edit Song"), style = dm(18f, W7), color = T.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(L("Song name"), L("Song name"), title, { title = it })
                Field(L("Artist"), L("Artist"), artist, { artist = it })
            }
        },
        confirmButton = {
            TextButton({ Library.rename(t.id, title, artist); Haptics.success(); onDismiss() }, enabled = title.isNotBlank()) {
                Text(L("Save"), style = dm(15f, W7), color = T.accent)
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(L("Cancel"), style = dm(15f, W6), color = T.muted) } },
    )
}
