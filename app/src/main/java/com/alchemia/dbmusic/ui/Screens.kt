@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch
import java.util.Calendar

/** Things only the activity can open: file pickers, the photo picker, the QR scanner, permissions. */
object Pickers {
    var importFiles: () -> Unit = {}
    var importFolder: () -> Unit = {}
    var pickPhoto: (String) -> Unit = {}
    var scanQR: ((String) -> Unit) -> Unit = {}
    var askAudio: () -> Unit = {}
}

// MARK: Home

@Composable
fun HomeScreen() {
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val greeting = Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { h ->
        L(if (h < 6) "Good night" else if (h < 12) "Good morning" else if (h < 18) "Good afternoon" else "Good evening")
    }
    val tracks = Library.tracks
    val mixes = todayMixes()
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        PageTint()
        // The logo row stays at the top and slides away while you scroll down (DotBase 4.3).
        HidingBarPage(listState, bar = { BrandBar(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) }) { top ->
        PullToRefreshBox(refreshing, { scope.launch { refreshing = true; Library.refresh(); refreshing = false } }) {
            LazyColumn(Modifier.fillMaxSize(), state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 8.dp, bottom = LocalBottomPad.current + 20.dp)) {
                item {
                    Text(L("MUSIC"), style = dm(11f, W7, 1.4f), color = T.accent)
                    Text(greeting, style = dm(32f, W8, -0.8f), color = T.text)
                    Text(L("%d songs · %d albums · %d artists").format(tracks.size, Library.albums.size, Library.artists.size),
                        style = dm(13f), color = T.muted, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
                    PlayShuffleButtons(tracks)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(16.dp))
                            .background(T.panel2).press { Haptics.tap(); Nav.push(Route.WebSearch) }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Language, null, tint = T.accent, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Web music search", style = dm(14f, W7), color = T.text)
                            Text("Search on MP3 İndir Dur", style = dm(12f), color = T.muted)
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = T.muted)
                    }
                    RecapBanner()
                    UpdateBanner()
                    DupeBanner()
                }
                if (tracks.isEmpty()) item { Box(Modifier.padding(top = 40.dp)) { EmptyLibrary() } }
                else {
                    val plays = Library.plays
                    val played = tracks.filter { (plays[it.id] ?: 0) > 0 }.sortedByDescending { plays[it.id] ?: 0 }
                    // Made for today (4.3.0): mood lists from your songs, new every day.
                    if (mixes.isNotEmpty()) item {
                        HomeSection(L("Made for today"), null) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                                items(mixes, key = { it.id }) { m -> Box(Modifier.width(140.dp).press(0.95f) { Nav.push(Route.MoodMix(m.id)) }) { MoodCard(m) } }
                            }
                        }
                    }
                    if (played.isNotEmpty()) item { HomeSection(L("Jump back in"), null) { CardRow(played.take(10)) } }
                    item { HomeSection(L("Recently added"), null) { CardRow(tracks.sortedByDescending { it.added }.take(12)) } }
                    item {
                        HomeSection(L("Albums"), Route.Albums) {
                            LazyRow(Modifier.padding(horizontal = 0.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                                items(Library.albums.sortedByDescending { it.tracks.size }.take(10), key = { it.id }) { a ->
                                    Box(Modifier.width(140.dp).press(0.95f) { Nav.push(Route.AlbumDetail(a.id)) }) { AlbumCell(a) }
                                }
                            }
                        }
                    }
                    item {
                        HomeSection(L("Artists"), Route.Artists) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                                items(Library.artists.sortedByDescending { it.tracks.size }.take(10), key = { it.name }) { a ->
                                    Column(Modifier.width(120.dp).press(0.95f) { Nav.push(Route.ArtistDetail(a.name)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Artwork(a.artTrack, Modifier.size(110.dp), seed = a.name, corner = 60.dp)
                                        Spacer(Modifier.height(8.dp))
                                        Text(a.name, style = dm(13f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(L("%d songs").format(a.tracks.size), style = dm(11.5f), color = T.muted)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun HomeSection(title: String, all: Route?, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = dm(18f, W7), color = T.text)
            Spacer(Modifier.weight(1f))
            if (all != null) Text(L("See all"), style = dm(12.5f, W6), color = T.accent, modifier = Modifier.press { Nav.push(all) })
        }
        Box(Modifier.layout { m, c ->
            // Let horizontal rows run to the screen edges, like iOS.
            val extra = 32.dp.roundToPx()
            val p = m.measure(c.copy(maxWidth = c.maxWidth + extra, minWidth = c.minWidth + extra))
            layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
        }) { content() }
    }
}

@Composable
private fun CardRow(list: List<Track>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
            var menu by remember { mutableStateOf(false) }
            Column(Modifier.width(140.dp).press(0.95f, onLongClick = { menu = true }) { Haptics.tap(); Player.play(list, i) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(140.dp).shadow(10.dp, RoundedCornerShape(12.dp))) {
                    Artwork(t, Modifier.fillMaxSize(), corner = 12.dp)
                    Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(36.dp).shadow(6.dp, CircleShape).clip(CircleShape).background(T.accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp), tint = Color.White)
                    }
                }
                Text(t.title, style = dm(13.5f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(t.artist, style = dm(12f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (menu) ActionSheet(t.title, listOf(
                Action(L("Play Next"), Icons.Rounded.QueuePlayNext) { Player.playNext(listOf(t)) },
                Action(if (Library.isFavorite(t.id)) L("Remove from Favorites") else L("Add to Favorites"), star = true) { Library.toggleFavorite(t.id) },
            )) { menu = false }
        }
    }
}

/** Desktop logo row: [♫] DB music ………… computer · settings */
@Composable
fun BrandBar(modifier: Modifier = Modifier) {
    val on = ComputerLink.state == LinkState.On
    Row(modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(T.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(19.dp), tint = T.accent)
        }
        Spacer(Modifier.width(10.dp))
        Text("DB", style = dm(20f, W8), color = T.text)
        Spacer(Modifier.width(5.dp))
        Text("music", style = dm(13f, W7), color = T.accent, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(38.dp).press { Nav.push(Route.Computer) }.clip(CircleShape).background(T.panel), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Laptop, null, Modifier.size(19.dp), tint = if (on) T.accent else T.text)
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(top = 3.dp, end = 3.dp).size(8.dp).clip(CircleShape).background(Color(0xFF34C759)))
        }
        Spacer(Modifier.width(10.dp))
        // The profile (4.2.7): the computer profile's picture, Account, the computer and Settings.
        ProfileAvatar(38.dp, Modifier.press { Haptics.tap(); Nav.push(Route.Profile) }.border(1.dp, T.line, CircleShape))
    }
}

/** "DB Music X is ready — Update", like db İslam. */
@Composable
fun UpdateBanner() {
    val r = Updater.latest
    if (!Updater.available || r == null) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val p = Updater.progress
    Row(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.accent.copy(alpha = 0.1f))
            .border(1.dp, T.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .press(0.97f) { scope.launch { Updater.install(ctx) } }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(T.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(20.dp), tint = T.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(L("Update available"), style = dm(14.5f, W7), color = T.text)
            Text(if (p != null) L("Downloading… %d%%").format(p) else L("DB Music %s is ready. Tap to update.").format(r.name), style = dm(12.5f), color = T.muted)
            if (p != null) LinearProgressIndicator(progress = { p / 100f }, Modifier.fillMaxWidth().padding(top = 6.dp), color = T.accent, trackColor = T.line)
        }
    }
}

@Composable
fun EmptyLibrary() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(54.dp), tint = T.muted)
        Text(L("No music yet"), style = dm(22f, W7), color = T.text)
        Text(L("Let DB Music see the songs on this phone, or import songs or a whole folder."), style = dm(14f), color = T.muted, textAlign = TextAlign.Center)
        if (!Library.hasAudioPermission()) PillButton(Icons.Rounded.LibraryMusic, L("Use the music on this phone"), true) { Pickers.askAudio() }
        PillButton(Icons.Rounded.FileDownload, L("Import Music"), Library.hasAudioPermission()) { Pickers.importFiles() }
        PillButton(Icons.Rounded.Folder, L("Import a Folder"), false) { Pickers.importFolder() }
    }
}

// MARK: Songs

@Composable
fun SongsScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val choice = SortState.choice(SortPage.SONGS)
    val list = remember(Library.tracks, query, choice, Library.plays) {
        val words = query.split(" ").filter { it.isNotBlank() }
        val f = if (words.isEmpty()) Library.tracks else Library.tracks.filter { t ->
            val text = t.title + " " + t.artist + " " + t.album
            words.all { text.containsCI(it) }
        }
        Sorter.tracks(f, choice, Library.plays)
    }
    if (Library.tracks.isEmpty()) {
        Box(Modifier.fillMaxSize()) { PageTint(); Column(Modifier.align(Alignment.Center)) { EmptyLibrary() } }
        return
    }
    TrackPage(L("LIBRARY"), L("Songs"), list, find = query, sort = SortPage.SONGS, back = false,
        top = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    if (Library.scanning) CircularProgressIndicator(Modifier.size(22.dp), color = T.accent, strokeWidth = 2.dp)
                    else IconBtn(Icons.Rounded.AddCircle, tint = T.accent, size = 28.dp) { menu = true }
                }
                SearchField(query, { query = it }, L("Search music…"))
                Spacer(Modifier.height(4.dp))
            }
        }) { IconArt(Icons.Rounded.MusicNote) }
    if (menu) ActionSheet(null, listOfNotNull(
        Action(L("Import Songs"), Icons.Rounded.FileDownload) { Pickers.importFiles() },
        Action(L("Import a Folder"), Icons.Rounded.Folder) { Pickers.importFolder() },
        if (!Library.hasAudioPermission()) Action(L("Use the music on this phone"), Icons.Rounded.LibraryMusic) { Pickers.askAudio() } else null,
        Action(L("Rescan Library"), Icons.Rounded.Refresh) { com.alchemia.dbmusic.Env.scope.launch { Library.refresh() } },
    )) { menu = false }
}

// MARK: Albums

@Composable
fun AlbumCell(a: Album) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Artwork(a.artTrack, Modifier.fillMaxWidth().aspectRatio(1f).shadow(10.dp, RoundedCornerShape(12.dp)), seed = a.title, corner = 12.dp)
        Text(a.title, style = dm(13.5f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${a.artist} · " + L("%d songs").format(a.tracks.size), style = dm(12f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlbumsScreen(back: Boolean) {
    var query by rememberSaveable { mutableStateOf("") }
    val choice = SortState.choice(SortPage.ALBUMS)
    val albums = remember(Library.albums, query, choice, Library.plays) {
        Sorter.albums(Library.albums.filter { query.isEmpty() || it.title.containsCI(query) || it.artist.containsCI(query) }, choice, Library.plays)
    }
    val gridState = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        PageTint()
        // Back and search stay at the top and slide away while you scroll down.
        HidingBarPage(gridState, keep = query.isNotEmpty(), bar = {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                if (back) NavBar(inset = false) else Spacer(Modifier.height(8.dp))
                SearchField(query, { query = it }, L("Search"))
            }
        }) { top ->
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state = gridState,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top, bottom = LocalBottomPad.current + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item(span = { GridItemSpan(2) }) {
                Column {
                    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.Bottom) {
                        PageTitle(L("LIBRARY"), L("Albums"), L("%d albums").format(albums.size), Modifier.weight(1f))
                        if (albums.size > 1) SortMenu(SortPage.ALBUMS)
                    }
                }
            }
            items(albums, key = { it.id }) { a -> Box(Modifier.press(0.96f) { Nav.push(Route.AlbumDetail(a.id)) }) { AlbumCell(a) } }
        }
        }
    }
}

@Composable
fun AlbumDetailScreen(id: String) {
    val album = Library.albums.firstOrNull { it.id == id } ?: run { Gone(L("Album not found")); return }
    val choice = SortState.choice(SortPage.ALBUM)
    val tracks = Sorter.tracks(album.tracks, choice, Library.plays)
    TrackPage(L("ALBUM"), album.title, tracks, numbers = tracks.mapIndexed { i, t -> t.trackNo ?: (i + 1) },
        showArt = choice.key != SortKey.STANDARD, sort = SortPage.ALBUM) {
        Artwork(album.artTrack, Modifier.fillMaxSize(), seed = album.title, corner = 0.dp)
    }
}

@Composable
fun Gone(text: String) {
    Box(Modifier.fillMaxSize().background(T.bg)) {
        NavBar()
        Text(text, style = dm(17f, W6), color = T.muted, modifier = Modifier.align(Alignment.Center))
    }
}

// MARK: Artists

@Composable
fun ArtistsScreen() {
    var query by rememberSaveable { mutableStateOf("") }
    val artists = Library.artists.filter { query.isEmpty() || it.name.containsCI(query) }
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        PageTint()
        HidingBarPage(listState, keep = query.isNotEmpty(), bar = {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                NavBar(inset = false)
                SearchField(query, { query = it }, L("Search"))
            }
        }) { top ->
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(top = top, bottom = LocalBottomPad.current + 16.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    PageTitle(L("LIBRARY"), L("Artists"), L("%d artists").format(artists.size), Modifier.padding(top = 2.dp, bottom = 8.dp))
                }
            }
            items(artists, key = { it.name }) { a ->
                Row(Modifier.fillMaxWidth().rowPress { Nav.push(Route.ArtistDetail(a.name)) }.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(a.artTrack, Modifier.size(52.dp), seed = a.name, corner = 26.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(L("%d songs").format(a.tracks.size), style = dm(12.5f), color = T.muted)
                    }
                    Icon(Icons.Rounded.ChevronRight, null, tint = T.dim)
                }
            }
        }
        }
    }
}

@Composable
fun ArtistDetailScreen(name: String) {
    val a = Library.artists.firstOrNull { it.name == name } ?: run { Gone(L("Artist not found")); return }
    TrackPage(L("ARTIST"), a.name, Sorter.tracks(a.tracks, SortState.choice(SortPage.ARTIST), Library.plays), sort = SortPage.ARTIST) {
        Artwork(a.artTrack, Modifier.fillMaxSize(), seed = a.name, corner = 0.dp)
    }
}

// MARK: Playlists

@Composable
fun PlaylistsScreen() {
    var asking by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf<Playlist?>(null) }
    var menuFor by remember { mutableStateOf<Playlist?>(null) }
    val choice = SortState.choice(SortPage.PLAYLISTS)
    val sorted = Sorter.playlists(Library.playlists, choice, Library.plays) { Library.track(it) != null }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item(span = { GridItemSpan(2) }) {
                Column {
                    Spacer(Modifier.statusBarsPadding().height(16.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        PageTitle(L("LIBRARY"), L("Playlists"), L("%d playlists").format(Library.playlists.size), Modifier.weight(1f))
                        if (Library.playlists.size > 1) SortMenu(SortPage.PLAYLISTS)
                    }
                    Row(Modifier.padding(top = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.press(0.95f) { Haptics.tap(); Nav.push(Route.Summaries) }.height(38.dp).clip(CircleShape)
                                .background(Brush.horizontalGradient(listOf(Color(0xFF8B4AF0), Color(0xFFE254A8)))).padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(17.dp), tint = Color.White)
                            Spacer(Modifier.width(7.dp))
                            Text(L("Summaries"), style = dm(15f, W6), color = Color.White)
                        }
                        SmartChip(SmartKind.MOST_PLAYED, Icons.Rounded.BarChart)
                        SmartChip(SmartKind.RECENT, Icons.Rounded.Schedule)
                        SmartChip(SmartKind.NEVER, Icons.Rounded.AutoAwesome)
                    }
                }
            }
            item {
                Column(Modifier.press(0.96f) { asking = true }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).drawBehind {
                        drawRoundRect(T.fg.copy(alpha = 0.18f), cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
                    }, contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, Modifier.size(34.dp), tint = T.accent) }
                    Text(L("New Playlist"), style = dm(15f, W6), color = T.text)
                    Text(" ", style = dm(12f))
                }
            }
            items(sorted, key = { it.id }) { p ->
                Column(Modifier.animateItem().press(0.96f, onLongClick = { menuFor = p }) { Nav.push(Route.PlaylistDetail(p.id)) }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PlaylistCover(p, Modifier.fillMaxWidth().aspectRatio(1f).shadow(8.dp, RoundedCornerShape(12.dp)))
                    Text(p.name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(L("%d songs").format(p.trackIDs.size), style = dm(12f), color = T.muted)
                }
            }
        }
    }
    if (asking) Prompt(L("New Playlist"), action = L("Create"), onDismiss = { asking = false }) { Library.createPlaylist(it); Haptics.success() }
    rename?.let { p -> Prompt(L("Rename Playlist"), p.name, L("Save"), { rename = null }) { Library.renamePlaylist(p.id, it) } }
    menuFor?.let { p ->
        ActionSheet(p.name, listOfNotNull(
            Action(L("Rename"), Icons.Rounded.Edit) { rename = p },
            Action(L("Choose Photo"), Icons.Rounded.Image) { Pickers.pickPhoto(p.id) },
            if (Library.hasCover(p)) Action(L("Remove Photo"), Icons.Rounded.HideImage) { Library.removeCover(p.id) } else null,
            Action(L("Delete Playlist"), Icons.Rounded.Delete, destructive = true) { Library.deletePlaylist(p.id) },
        )) { menuFor = null }
    }
}

@Composable
private fun SmartChip(k: SmartKind, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(
        Modifier.press(0.95f) { Nav.push(if (k == SmartKind.MOST_PLAYED) Route.Top else Route.Smart(k)) }.height(38.dp).clip(CircleShape).background(T.panel2)
            .border(1.dp, T.fg.copy(alpha = 0.06f), CircleShape).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(17.dp), tint = T.accent)
        Spacer(Modifier.width(7.dp))
        Text(L(k.raw), style = dm(15f, W6), color = T.text)
    }
}

@Composable
fun SmartScreen(kind: SmartKind) {
    val plays = Library.plays
    val tracks = when (kind) {
        SmartKind.MOST_PLAYED -> Library.tracks.filter { (plays[it.id] ?: 0) > 0 }.sortedByDescending { plays[it.id] ?: 0 }.take(50)
        SmartKind.RECENT -> Library.tracks.sortedByDescending { it.added }.take(50)
        SmartKind.NEVER -> Library.tracks.filter { (plays[it.id] ?: 0) == 0 }
    }
    TrackPage(L("SMART LIST"), if (kind == SmartKind.MOST_PLAYED) L("Top") else L(kind.raw), tracks) {
        IconArt(when (kind) { SmartKind.MOST_PLAYED -> Icons.Rounded.BarChart; SmartKind.RECENT -> Icons.Rounded.Schedule; else -> Icons.Rounded.AutoAwesome })
    }
}

@Composable
fun FavoritesScreen() {
    TrackPage(L("LIBRARY"), L("Favorites"), Sorter.tracks(Library.favoriteTracks, SortState.choice(SortPage.FAVORITES), Library.plays),
        emptyText = L("Tap the star in the player, or swipe right on a song."), sort = SortPage.FAVORITES, back = false) {
        IconArt(null, star = true)
    }
}

@Composable
fun PlaylistDetailScreen(id: String) {
    val p = Library.playlists.firstOrNull { it.id == id } ?: run { Gone(L("Playlist deleted")); return }
    var renaming by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    DisposableEffect(id) { onDispose { EditState.on = false } }
    // (position in the saved playlist, song): songs that are gone are skipped but keep the positions right.
    val pairs = p.trackIDs.mapIndexedNotNull { i, tid -> Library.track(tid)?.let { i to it } }
    val all = pairs.map { it.second }
    val choice = SortState.choice(SortPage.PLAYLIST)
    val order = Sorter.order(all, choice, Library.plays)
    val tracks = order.map { all[it] }
    val movable = choice.key == SortKey.STANDARD && choice.ascending
    TrackPage(L("PLAYLIST"), p.name, tracks,
        onRemove = { i -> Library.removeFromPlaylist(id, pairs[order[i]].first) },
        onMove = if (movable) { a, b -> Library.movePlaylist(id, pairs[a].first, pairs[b].first) } else null,
        emptyText = L("Swipe left on any song and tap Playlist to add it here."), sort = SortPage.PLAYLIST,
        navActions = {
            if (movable && tracks.size > 1) Text(if (EditState.on) L("Done") else L("Edit"), style = dm(16f, W6), color = T.accent,
                modifier = Modifier.press { EditState.on = !EditState.on }.padding(horizontal = 10.dp))
            IconBtn(Icons.Rounded.MoreHoriz, tint = T.accent) { menu = true }
        }) {
        Box(Modifier.fillMaxSize().clickable { Pickers.pickPhoto(id) }) {
            PlaylistCover(p, Modifier.fillMaxSize(), corner = 0.dp)
            Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PhotoCamera, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
    }
    if (menu) ActionSheet(p.name, listOfNotNull(
        Action(L("Choose Photo"), Icons.Rounded.Image) { Pickers.pickPhoto(id) },
        if (Library.hasCover(p)) Action(L("Remove Photo"), Icons.Rounded.HideImage) { Library.removeCover(id) } else null,
        Action(L("Rename"), Icons.Rounded.Edit) { renaming = true },
        Action(L("Delete Playlist"), Icons.Rounded.Delete, destructive = true) { Nav.pop(); Library.deletePlaylist(id) },
    )) { menu = false }
    if (renaming) Prompt(L("Rename Playlist"), p.name, L("Save"), { renaming = false }) { Library.renamePlaylist(id, it) }
}
