package com.alchemia.dbmusic.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch

/** What to do when the computer isn't connected to Soulseek (null = all good, or not known yet). */
object AccountNote {
    fun text(state: String): String? = if (SongFinder.local) when (state) {
        "signed_out" -> L("Sign in to Soulseek to download.")
        "refused" -> Slsk.problem.ifEmpty { L("Soulseek refused the name or password.") }
        "connecting" -> L("Connecting to Soulseek…")
        "offline" -> L("Can't reach Soulseek. Check the internet; it keeps trying by itself.")
        "elsewhere" -> L("This Soulseek name was opened in another app, so the phone was signed out.")
        else -> null
    } else when (state) {
        "signed_out", "refused" -> L("On the computer, open DotBase → Music → Downloads and sign in once.")
        "connecting" -> L("The computer is connecting…")
        "offline" -> L("The computer can't reach Soulseek. It keeps trying by itself.")
        "elsewhere" -> L("The account was opened in another app, so the computer was signed out.")
        else -> null
    }
}

/** Under the search results: "not in your library, but you can download it". */
@Composable
fun FindBox(query: String, have: Int) {
    val text = query.trim()
    val asked = SongFinder.query == text
    var moreSongs by remember(text) { mutableStateOf(false) }
    var moreAlbums by remember(text) { mutableStateOf(false) }
    DisposableEffect(Unit) { SongFinder.appear(); onDispose { SongFinder.disappear() } }
    LaunchedEffect(Unit) { if (!SongFinder.local && ComputerLink.state == LinkState.Off && ComputerLink.hasSaved) ComputerLink.connect() }
    val on = SongFinder.ready
    // A song that is already downloading shows as its download row, not again as a result.
    val songs = if (SongFinder.kind == FindKind.ALBUMS) emptyList() else SongFinder.found.filter { f -> SongFinder.downloads.none { it.origin == f.id || it.id == f.id } }
    val albums = if (SongFinder.kind == FindKind.SONGS) emptyList() else SongFinder.albums
    val albumsFirst = albums.isNotEmpty() && (SongFinder.albumFirst || songs.isEmpty())
    val artist = if (SongFinder.kind == FindKind.ALBUMS) emptyList() else SongFinder.artistSongs
    var moreArtist by remember(text) { mutableStateOf(false) }
    val message = when {
        !on -> L("The phone can download it from Soulseek. Sign in once, or connect to DotBase on your computer.")
        !asked -> if (have > 0) L("Look for “%s” to download.").format(text) else L("But you can download it.")
        SongFinder.error.isNotEmpty() -> SongFinder.error
        AccountNote.text(SongFinder.account) != null -> AccountNote.text(SongFinder.account)!!
        artist.isNotEmpty() -> (if (artist.size == 1) L("1 song found.") else L("%d songs found.").format(artist.size)) + " " +
            L("Tap Download on each one you want; they download one after another.")
        SongFinder.current != null || SongFinder.currentAlbum.isNotEmpty() ->
            if (SongFinder.local) L("It downloads to this phone.") else L("It downloads on the computer, then comes to this phone.")
        songs.isNotEmpty() || albums.isNotEmpty() -> if (SongFinder.searched) L("But you can download it. This is the best copy:") else L("Best copy so far, still looking…")
        !SongFinder.searched -> if (SongFinder.everything) L("Looking…") else L("Looking for lossless copies…")
        !SongFinder.everything && SongFinder.lossy > 0 -> L("Nobody has a lossless copy right now, but there are MP3s or similar files. Choose “Everything” to see them.")
        SongFinder.kind == FindKind.ALBUMS && SongFinder.found.isNotEmpty() -> L("No whole album has this name, but there are songs. Choose “Songs” to see them.")
        SongFinder.kind == FindKind.ALBUMS -> L("Nobody online has an album with this name right now. Try the artist and the album name.")
        else -> L("Nobody online has it right now. Try the artist and the song name, or try later.")
    }

    @Composable
    fun more(n: Int, one: String, many: String, open: Boolean, toggle: () -> Unit) {
        if (n > 0) Text(
            (if (open) L("Hide %d %s") else L("Show %d %s")).format(n, if (n == 1) L(one) else L(many)),
            style = dm(13f, W7), color = T.accent, modifier = Modifier.press { Haptics.tap(); toggle() }.padding(vertical = 4.dp),
        )
    }

    @Composable
    fun albumRow(a: FoundAlbum, primary: Boolean) {
        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Album, null, Modifier.size(17.dp), tint = T.text)
                    Spacer(Modifier.width(6.dp))
                    Text(a.name, style = dm(15f, W6), color = T.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(a.detail, style = dm(12.5f), color = T.muted)
                Text(a.place, style = dm(12.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PillButton(Icons.Rounded.Download, L("Download album"), primary) { SongFinder.download(a) }
        }
    }

    @Composable
    fun songRow(f: FoundSong, primary: Boolean) {
        Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(f.name, style = dm(15f, W6), color = T.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(f.detail, style = dm(12.5f), color = T.muted)
                Text(f.place, style = dm(12.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(Icons.Rounded.Album, L("Whole album"), false, Modifier.weight(1f)) { SongFinder.downloadWhole(f) }
                PillButton(Icons.Rounded.Download, L("Download"), primary, Modifier.weight(1f)) { SongFinder.download(f) }
            }
        }
    }

    @Composable
    fun artistRow(f: FoundSong) {
        val d = SongFinder.downloadOf(f)
        if (d != null) { DownloadRow(d); return }
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(f.name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(f.detail, style = dm(12f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            SmallAction(L("Download")) { SongFinder.download(f) }
        }
    }

    @Composable
    fun artistPart() {
        val shown = if (moreArtist) artist else artist.take(15)
        shown.forEach { artistRow(it) }
        more(artist.size - 15, "more song", "more songs", moreArtist) { moreArtist = !moreArtist }
    }

    @Composable
    fun albumPart() {
        val best = albums.firstOrNull() ?: return
        albumRow(best, albumsFirst)
        if (moreAlbums) albums.drop(1).forEach { albumRow(it, false) }
        more(albums.size - 1, "other album", "other albums", moreAlbums) { moreAlbums = !moreAlbums }
    }

    @Composable
    fun songPart() {
        if (albumsFirst) {
            if (moreSongs) songs.forEach { songRow(it, false) }
            more(songs.size, "single song", "single songs", moreSongs) { moreSongs = !moreSongs }
        } else {
            val best = songs.firstOrNull() ?: return
            songRow(best, true)
            if (moreSongs) songs.drop(1).forEach { songRow(it, false) }
            more(songs.size - 1, "other file", "other files", moreSongs) { moreSongs = !moreSongs }
        }
    }

    Column(
        Modifier.padding(vertical = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.panel)
            .border(1.dp, T.line, RoundedCornerShape(14.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(if (have > 0) L("Not the one you want?") else L("“%s” isn't in your library").format(text), style = dm(16f, W7), color = T.text)
            Text(message, style = dm(13f), color = T.muted)
        }
        Segmented(FindKind.entries.map { it to it.title }, SongFinder.kind, Modifier.fillMaxWidth()) { Haptics.tap(); SongFinder.chooseKind(it) }
        Segmented(listOf(false to L("Lossless only"), true to L("Everything, MP3 too")), SongFinder.everything, Modifier.fillMaxWidth()) { Haptics.tap(); SongFinder.chooseEverything(it) }
        when {
            !on -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(Icons.Rounded.Download, L("Sign in to Soulseek"), true, Modifier.weight(1f)) { Nav.push(Route.Downloads) }
                PillButton(Icons.Rounded.Laptop, L("Computer"), false, Modifier.weight(1f)) { Nav.push(Route.Computer) }
            }
            !asked -> PillButton(Icons.Rounded.Download,
                if (have > 0) L("Find more") else if (SongFinder.kind == FindKind.ALBUMS) L("Find this album") else L("Find it"),
                have == 0, enabled = text.length >= 2) { SongFinder.find(text) }
            SongFinder.account == "elsewhere" -> PillButton(Icons.Rounded.Refresh, L("Connect again"), true) { SongFinder.reconnect() }
            else -> {
                // A running download sits above the results, so another song or album can be picked meanwhile.
                val busy = SongFinder.currentAlbum.isNotEmpty() || SongFinder.current != null
                if (SongFinder.currentAlbum.isNotEmpty()) AlbumDownloadRow(SongFinder.currentAlbum)
                // In an artist list each song shows its own download, so the running one isn't repeated on top.
                if (artist.isEmpty()) SongFinder.current?.let { DownloadRow(it) }
                when {
                    artist.isNotEmpty() -> { artistPart(); albumPart() }
                    songs.isNotEmpty() || albums.isNotEmpty() -> if (albumsFirst) { albumPart(); songPart() } else { songPart(); albumPart() }
                    busy -> {}
                    SongFinder.searched || SongFinder.error.isNotEmpty() -> PillButton(Icons.Rounded.Refresh, L("Look again"), false) { SongFinder.find(text) }
                    AccountNote.text(SongFinder.account) == null || SongFinder.account == "connecting" ->
                        CircularProgressIndicator(Modifier.size(24.dp), color = T.accent, strokeWidth = 2.5.dp)
                }
            }
        }
    }
}

@Composable
private fun SmallAction(title: String, onClick: () -> Unit) {
    Box(
        Modifier.press(0.94f) { onClick() }.height(30.dp).clip(CircleShape).background(T.accent.copy(alpha = 0.14f)).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(title, style = dm(13.5f, W7), color = T.accent) }
}

@Composable
private fun StatusDot(icon: ImageVector, ok: Boolean) {
    val c = if (ok) T.green else T.accent
    Box(Modifier.size(40.dp).clip(CircleShape).background(c.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = c)
    }
}

@Composable
fun DownloadRow(item: RemoteDownload) {
    val song = ComputerLink.songs.firstOrNull { it.id == item.song }
    val here = song != null && ComputerLink.onPhone(song)
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (item.finished) Icons.Rounded.Check else if (item.problem) Icons.Rounded.PriorityHigh else Icons.Rounded.ArrowDownward, item.finished)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (here) L("On this phone") else item.text, style = dm(12.5f, mono = true), color = T.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.loading) LinearProgressIndicator(progress = { item.progress.toFloat() }, Modifier.fillMaxWidth(), color = T.accent, trackColor = T.line)
        }
        Spacer(Modifier.width(6.dp))
        if (!SongFinder.local && song != null && !here) {
            if (ComputerLink.transfer == null) SmallAction(L("Get")) { Env.scope.launch { ComputerLink.download(listOf(song)) } }
        } else if (item.problem && item.others == 0) SmallAction(L("Retry")) { SongFinder.retry(item) }
        IconBtn(Icons.Rounded.Close, tint = T.muted, size = 16.dp, box = 34.dp) { SongFinder.remove(item) }
    }
}

/** All songs of one album: one row, its songs inside. */
@Composable
fun AlbumDownloadRow(songs: List<RemoteDownload>) {
    var open by remember { mutableStateOf(false) }
    val name = songs.firstOrNull()?.album ?: ""
    val listing = name in SongFinder.listing
    val done = songs.count { it.finished }
    val all = done == songs.size && !listing
    val size = songs.sumOf { it.size }
    val got = songs.sumOf { if (it.finished) it.size else it.done }
    val stuck = songs.any { it.problem && it.others == 0 } && songs.none { it.loading }
    val remote = songs.mapNotNull { d -> ComputerLink.songs.firstOrNull { it.id == d.song } }
    val onPhone = remote.filter { ComputerLink.onPhone(it) }
    val waiting = remote.filter { !ComputerLink.onPhone(it) }
    val n = L("%d songs").format(songs.size)
    val status = if (all) {
        if (SongFinder.local || onPhone.size == songs.size) L("%s, on this phone").format(n) else L("%s, on the computer").format(n)
    } else buildString {
        append(L("%d of %s").format(done, n))
        if (listing) append(" · " + L("Getting the list of songs…"))
        if (songs.any { it.loading }) append(" · " + L("%d%% of %s").format((if (size > 0) got / size * 100 else 0.0).toInt(), fmtBytes(size)))
        else songs.firstOrNull { !it.finished }?.let { append(" · " + it.text) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(if (all) Icons.Rounded.Check else if (stuck) Icons.Rounded.PriorityHigh else Icons.Rounded.Album, all)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(status, style = dm(12.5f, mono = true), color = T.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (name in SongFinder.partial) Text(L("Some songs may be missing: the sender didn't list the whole folder."), style = dm(12f), color = T.muted)
                if (!all) LinearProgressIndicator(progress = { if (size > 0) minOf(1.0, got / size).toFloat() else 0f }, Modifier.fillMaxWidth(), color = T.accent, trackColor = T.line)
            }
            IconBtn(Icons.Rounded.Close, tint = T.muted, size = 16.dp, box = 34.dp) { SongFinder.removeAlbum(name) }
        }
        Row(Modifier.padding(start = 52.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!SongFinder.local && waiting.isNotEmpty() && ComputerLink.transfer == null) SmallAction(L("Get %d").format(waiting.size)) { Env.scope.launch { ComputerLink.download(waiting) } }
            if (stuck) SmallAction(L("Retry")) { SongFinder.retryAlbum(name) }
            SmallAction(if (open) L("Hide songs") else L("Songs")) { Haptics.tap(); open = !open }
        }
        if (open) Column(Modifier.padding(start = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            songs.sortedWith { a, b -> Natural.compare(a.name, b.name) }.forEach { DownloadRow(it) }
        }
    }
}

/** Computer → Downloads. */
@Composable
fun DownloadsScreen() {
    var query by remember { mutableStateOf("") }
    DisposableEffect(Unit) { SongFinder.appear(); onDispose { SongFinder.disappear() } }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Box(Modifier.padding(horizontal = 0.dp)) { NavBar() } }
            item { PageTitle(if (SongFinder.local) L("THIS PHONE") else L("COMPUTER"), L("Downloads"), L("Songs and albums from Soulseek")) }
            item { SoulseekCard() }
            item { SearchField(query, { query = it }, L("Find a song or an album to download…")) }
            if (query.isNotBlank()) item { FindBox(query, 0) }
            item {
                val note = AccountNote.text(SongFinder.account)
                when {
                    SongFinder.error.isNotEmpty() -> Text(SongFinder.error, style = dm(13f, W6), color = T.accent)
                    note != null -> Text(note, style = dm(14f), color = T.muted)
                    SongFinder.downloads.isEmpty() && query.isEmpty() -> Text(L("No downloads yet. Search for a song or an album above."), style = dm(14f), color = T.muted)
                }
            }
            items(SongFinder.groups, key = { it.firstOrNull()?.id ?: "" }) { g ->
                val first = g.firstOrNull() ?: return@items
                if (first.album.isEmpty()) DownloadRow(first) else AlbumDownloadRow(g)
            }
        }
    }
}

/** The phone's own Soulseek account: with it the phone downloads by itself, without the computer. */
@Composable
fun SoulseekCard() {
    var name by remember { mutableStateOf(Slsk.user) }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf(!Slsk.enabled) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.panel).border(1.dp, T.line, RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (Slsk.enabled) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val on = Slsk.state == "online"
                Box(Modifier.size(9.dp).clip(CircleShape).background(if (on) T.green else if (Slsk.state == "connecting") T.accent else T.red))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(L("Soulseek on this phone"), style = dm(15f, W7), color = T.text)
                    Text(Slsk.user + " · " + when (Slsk.state) {
                        "online" -> L("Connected")
                        "connecting" -> L("Connecting…")
                        "refused" -> L("Refused")
                        "elsewhere" -> L("Opened in another app")
                        else -> L("Not connected")
                    }, style = dm(12.5f), color = T.muted)
                }
                if (Slsk.state != "online" && Slsk.state != "connecting") SmallAction(L("Connect")) { Env.scope.launch { try { Slsk.handle(org.json.JSONObject().put("op", "connect")) } catch (_: Exception) {} } }
                Spacer(Modifier.width(6.dp))
                SmallAction(L("Sign out")) { Slsk.signOut(); name = ""; open = true }
            }
            if (Slsk.problem.isNotEmpty()) Text(Slsk.problem, style = dm(12.5f, W6), color = T.accent)
            Text(L("The phone shares nothing and only reaches people whose port is open, so some songs may not come."), style = dm(12f), color = T.dim)
        } else {
            Text(L("Download on this phone, without the computer"), style = dm(15f, W7), color = T.text)
            Text(L("Choose a Soulseek name and password. A new name is created the first time you sign in. Remember the password: it can't be reset."),
                style = dm(12.5f), color = T.muted)
            if (open) {
                Field(L("Soulseek name"), L("Your name"), name, { name = it })
                Field(L("Password"), L("Password"), pass, { pass = it }, secure = true, keyboard = androidx.compose.ui.text.input.KeyboardType.Password)
                error?.let { Text(it, style = dm(12.5f, W6), color = T.accent) }
                PillButton(Icons.AutoMirrored.Rounded.Login, L("Sign in to Soulseek"), true, enabled = name.isNotBlank() && pass.isNotEmpty()) {
                    error = Slsk.signIn(name, pass)
                    if (error == null) pass = ""
                }
            }
        }
    }
}
