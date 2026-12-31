@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

val LocalBottomPad = compositionLocalOf { 0.dp }

/** One row of the desktop track table: # · cover · title/artist · ★ · time · ••• */
@Composable
fun TrackRow(track: Track, number: Int?, showArt: Boolean = true, onMenu: () -> Unit) {
    val isCur = Player.current?.id == track.id
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
            if (isCur) NowBars(Player.isPlaying)
            else if (number != null) Text("$number", style = dm(13f, mono = true), color = T.dim, maxLines = 1)
        }
        Spacer(Modifier.width(12.dp))
        if (showArt) { Artwork(track, Modifier.size(40.dp), corner = 7.dp); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(track.title, style = dm(15f, W6), color = if (isCur) T.accent else T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = dm(13f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        AnimatedVisibility(Library.isFavorite(track.id), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
            StarAz(Modifier.padding(end = 8.dp).size(15.dp))
        }
        Text(fmtTime(track.duration), style = dm(12.5f, mono = true), color = T.muted)
        Box(Modifier.size(30.dp, 40.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { Haptics.tick(); onMenu() },
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MoreHoriz, null, Modifier.size(18.dp), tint = T.dim)
        }
    }
}

class SwipeAct(val label: String, val icon: ImageVector?, val color: Color, val star: Boolean = false, val run: () -> Unit)

/** Swipe right: Favorite / Play Next / Queue. Swipe left: Delete (or Remove) / Playlist. Like iOS swipe actions. */
@Composable
fun SwipeRow(leading: List<SwipeAct>, trailing: List<SwipeAct>, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val actW = with(density) { 74.dp.toPx() }
    val off = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(1f) }
    val leadW = actW * leading.size
    val trailW = actW * trailing.size
    fun settle(to: Float) = scope.launch { off.animateTo(to, spring(dampingRatio = 0.85f, stiffness = 500f)) }
    Box(Modifier.fillMaxWidth().onSizeChanged { width = it.width.toFloat() }) {
        if (off.value > 0) Row(Modifier.matchParentSize()) {
            leading.forEachIndexed { i, a ->
                val w = if (i == 0 && off.value > leadW) off.value - actW * (leading.size - 1) else actW
                ActBox(a, Modifier.width(with(density) { (w * (off.value / maxOf(off.value, leadW))).toDp() }).fillMaxHeight()) { settle(0f); a.run() }
            }
        }
        if (off.value < 0) Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.End) {
            trailing.reversed().forEach { a ->
                ActBox(a, Modifier.width(with(density) { (actW * (-off.value / maxOf(-off.value, trailW))).toDp() }).fillMaxHeight()) { settle(0f); a.run() }
            }
        }
        Box(
            Modifier.offset { IntOffset(off.value.roundToInt(), 0) }.background(if (off.value != 0f) T.bg else Color.Transparent)
                .draggable(
                    rememberDraggableState { d ->
                        scope.launch { off.snapTo((off.value + d).coerceIn(if (trailing.isEmpty()) 0f else -trailW * 1.1f, if (leading.isEmpty()) 0f else width * 0.9f)) }
                    },
                    Orientation.Horizontal,
                    onDragStopped = { v ->
                        val x = off.value
                        when {
                            x > width * 0.55f && leading.isNotEmpty() -> { Haptics.medium(); settle(0f); leading[0].run() }
                            x > leadW * 0.5f || (v > 1200 && x > 0) -> settle(leadW)
                            x < -trailW * 0.5f || (v < -1200 && x < 0) -> settle(-trailW)
                            else -> settle(0f)
                        }
                    },
                ),
        ) { content() }
    }
}

@Composable
private fun ActBox(a: SwipeAct, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.background(a.color).clickable { Haptics.tap(); onClick() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (a.star) StarAz(Modifier.size(20.dp), color = Color.White) else if (a.icon != null) Icon(a.icon, null, Modifier.size(20.dp), tint = Color.White)
        Spacer(Modifier.height(3.dp))
        Text(a.label, style = dm(11f, W6), color = Color.White, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

/** A song row with all its actions: swipe, ••• and long press. */
@Composable
fun TrackItem(track: Track, number: Int?, showArt: Boolean, onTap: () -> Unit, onRemove: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // A song picked from search: the keyboard goes away (4.3.0).
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun favorite() {
        Library.toggleFavorite(track.id)
        Haptics.success()
        Library.say(if (Library.isFavorite(track.id)) L("Added to Favorites") else L("Removed from Favorites"))
    }
    fun playNext() { Player.playNext(listOf(track)); Haptics.success(); Library.say(L("Playing next")) }
    fun queue() { Player.addToQueue(listOf(track)); Haptics.success(); Library.say(L("Added to queue")) }
    val fav = Library.isFavorite(track.id)
    SwipeRow(
        leading = listOf(
            SwipeAct(if (fav) L("Unfavorite") else L("Favorite"), null, Color(0xFFE8B517), star = true) { favorite() },
            SwipeAct(L("Play Next"), Icons.Rounded.QueuePlayNext, T.accent) { playNext() },
            SwipeAct(L("Queue"), Icons.AutoMirrored.Rounded.PlaylistPlay, Color(0xFF5856D6)) { queue() },
        ),
        trailing = listOf(
            if (onRemove != null) SwipeAct(L("Remove"), Icons.Rounded.RemoveCircleOutline, T.red) { onRemove() }
            else SwipeAct(L("Delete"), Icons.Rounded.Delete, T.red) { confirmDelete = true },
            SwipeAct(L("Playlist"), Icons.AutoMirrored.Rounded.PlaylistAdd, Color(0xFF8E8E93)) { picker = true },
        ),
    ) {
        Box(Modifier.rowPress(onLongClick = { menu = true }) { Haptics.tap(); keyboard?.hide(); focus.clearFocus(); onTap() }.padding(start = 16.dp, end = 12.dp)) {
            TrackRow(track, number, showArt) { menu = true }
        }
    }
    if (menu) ActionSheet(track.title, buildList {
        add(Action(if (fav) L("Remove from Favorites") else L("Add to Favorites"), star = true) { favorite() })
        add(Action(L("Play Next"), Icons.Rounded.QueuePlayNext) { playNext() })
        add(Action(L("Add to Queue"), Icons.AutoMirrored.Rounded.PlaylistPlay) { queue() })
        add(Action(L("Add to Playlist…"), Icons.AutoMirrored.Rounded.PlaylistAdd) { picker = true })
        add(Action(L("Edit Name…"), Icons.Rounded.Edit) { renaming = true })
        if (onRemove != null) add(Action(L("Remove from Playlist"), Icons.Rounded.RemoveCircleOutline, destructive = true) { onRemove() })
        add(Action(L("Delete from phone"), Icons.Rounded.Delete, destructive = true) { confirmDelete = true })
    }) { menu = false }
    if (picker) PlaylistPicker(listOf(track.id)) { picker = false }
    if (renaming) EditSongDialog(track) { renaming = false }
    if (confirmDelete) Confirm(L("Delete “%s” from this phone?").format(track.title), null, L("Delete"), { confirmDelete = false }) { Library.delete(track) }
}

/** Desktop-style page: tinted background, hero header, table head, rows. */
@Composable
fun TrackPage(
    label: String, title: String, tracks: List<Track>,
    numbers: List<Int>? = null, showArt: Boolean = true,
    onRemove: ((Int) -> Unit)? = null, onMove: ((Int, Int) -> Unit)? = null,
    emptyText: String = L("Nothing here yet"), find: String = "", sort: SortPage? = null,
    back: Boolean = true, navActions: @Composable RowScope.() -> Unit = {},
    top: (@Composable () -> Unit)? = null,
    art: @Composable () -> Unit,
) {
    val editing = onMove != null && EditState.on
    val density = LocalDensity.current
    var rowH by remember { mutableFloatStateOf(with(density) { 64.dp.toPx() }) }
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragY by remember { mutableFloatStateOf(0f) }
    // Stable row ids (song id + how many times it appeared before).
    val keys = remember(tracks) {
        val seen = HashMap<String, Int>()
        tracks.map { t -> val n = seen[t.id] ?: 0; seen[t.id] = n + 1; if (n == 0) t.id else "${t.id}#$n" }
    }
    val listState = rememberLazyListState()
    // Back, the page's buttons and (on Songs) search stay at the top and slide away while you
    // scroll down, like DotBase for iPhone 4.3. A page with none of them has no bar.
    val bar: (@Composable () -> Unit)? = if (!back && top == null) null else ({
        Column {
            if (back) NavBar(inset = false, actions = navActions) else Spacer(Modifier.height(8.dp))
            if (top != null) Box(Modifier.padding(horizontal = 16.dp)) { top() }
        }
    })
    Box(Modifier.fillMaxSize()) {
        PageTint()
        HidingBarPage(listState, bar = bar, keep = find.isNotBlank()) { topPad ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = topPad, bottom = LocalBottomPad.current + 16.dp)) {
            if (bar == null) item("nav") { Spacer(Modifier.height(8.dp)) }
            item("hero") {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    val mins = (tracks.sumOf { it.duration } / 60).toInt()
                    HeroHeader(label, title, L("%d songs · %d min").format(tracks.size, mins), tracks, sort?.let { { SortMenu(it) } }, art)
                }
            }
            item("head") { Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) { TableHead() } }
            itemsIndexed(tracks, key = { i, _ -> keys[i] }) { i, t ->
                val dragging = dragIndex == i
                Column(
                    Modifier.zIndex(if (dragging) 1f else 0f)
                        .graphicsLayer { translationY = if (dragging) dragY else 0f; shadowElevation = if (dragging) 12f else 0f }
                        .background(if (dragging) T.panel else Color.Transparent)
                        .onSizeChanged { if (it.height > 0) rowH = it.height.toFloat() }
                        .animateItem(),
                ) {
                    if (editing) {
                        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconBtn(Icons.Rounded.RemoveCircle, tint = T.red, size = 22.dp) { onRemove?.invoke(i) }
                            Box(Modifier.weight(1f)) { TrackRow(t, numbers?.getOrNull(i) ?: (i + 1), showArt) {} }
                            Box(
                                Modifier.size(44.dp).pointerInput(i, tracks.size) {
                                    detectDragGestures(
                                        onDragStart = { dragIndex = i; dragY = 0f; Haptics.medium() },
                                        onDragEnd = {
                                            val to = (i + (dragY / rowH).roundToInt()).coerceIn(0, tracks.size - 1)
                                            dragIndex = null; dragY = 0f
                                            if (to != i) { Haptics.tap(); onMove?.invoke(i, to) }
                                        },
                                        onDragCancel = { dragIndex = null; dragY = 0f },
                                    ) { c, d -> c.consume(); dragY += d.y }
                                },
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Rounded.DragHandle, null, tint = T.muted) }
                        }
                    } else {
                        TrackItem(t, numbers?.getOrNull(i) ?: (i + 1), showArt, onTap = { Player.play(tracks, i) },
                            onRemove = onRemove?.let { r -> { r(i) } })
                    }
                    HorizontalDivider(Modifier.padding(start = if (showArt) 100.dp else 48.dp), color = T.line.copy(alpha = 0.7f))
                }
            }
            if (find.isNotBlank()) item("find") { Box(Modifier.padding(horizontal = 16.dp)) { FindBox(find, tracks.size) } }
            else if (tracks.isEmpty()) item("empty") {
                Text(emptyText, style = dm(14f), color = T.muted, modifier = Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 24.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
        }
    }
}

/** "Edit" on a playlist page (drag rows to reorder). */
object EditState { var on by mutableStateOf(false) }
