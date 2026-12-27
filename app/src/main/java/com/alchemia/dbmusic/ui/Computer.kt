@file:OptIn(ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch

/**
 * "Computer" page: connect to DotBase on the computer over Wi-Fi, use the phone as a remote,
 * and copy songs, lyrics, playlists and favorites both ways.
 */
@Composable
fun ComputerScreen() {
    var query by remember { mutableStateOf("") }
    var pairTV by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val on = ComputerLink.state == LinkState.On
    LaunchedEffect(Unit) { if (ComputerLink.state == LinkState.Off && ComputerLink.hasSaved) ComputerLink.connect() }
    val filtered = if (query.isEmpty()) ComputerLink.songs else ComputerLink.songs.filter {
        it.title.containsCI(query) || it.artist.containsCI(query) || it.album.containsCI(query)
    }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 24.dp)) {
            item {
                NavBar {
                    if (on) Box {
                        IconBtn(Icons.Rounded.MoreHoriz, tint = T.accent) { menu = true }
                        DropdownMenu(menu, { menu = false }, containerColor = T.panel2) {
                            MenuItem(Icons.Rounded.Tv, L("Connect a TV")) { menu = false; pairTV = true }
                            MenuItem(Icons.Rounded.Refresh, L("Refresh")) { menu = false; Env.scope.launch { try { ComputerLink.loadLibrary() } catch (_: Exception) {} } }
                            MenuItem(Icons.Rounded.Cancel, L("Disconnect")) { menu = false; ComputerLink.disconnect() }
                            MenuItem(Icons.Rounded.PersonOff, L("Sign out (%s)").format(ComputerLink.account), T.red) { menu = false; ComputerLink.signOut() }
                        }
                    }
                }
            }
            item { Header() }
            if (!on) item { Form { focus.clearFocus() } }
            else {
                ComputerLink.now?.let { now -> item { Box(Modifier.padding(top = 18.dp)) { RemoteCard(now) } } }
                item { Handoff(Modifier.padding(top = 10.dp)) }
                ComputerLink.transfer?.let { t -> item { Box(Modifier.padding(top = 18.dp)) { TransferCard(t) } } }
                item {
                    val missing = ComputerLink.missingOnPhone
                    val toSend = ComputerLink.missingOnComputer
                    val free = ComputerLink.transfer == null
                    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BigButton(Icons.Rounded.Search, L("Find and download songs"), true, false) { Nav.push(Route.Downloads) }
                        BigButton(Icons.Rounded.Download,
                            if (missing.isEmpty()) L("All computer songs are here") else if (missing.size == 1) L("Copy 1 new song to the phone") else L("Copy %d new songs to the phone").format(missing.size),
                            missing.isNotEmpty() && free, true) { Env.scope.launch { ComputerLink.download(missing) } }
                        BigButton(Icons.Rounded.Upload,
                            if (toSend.isEmpty()) L("The computer has all your songs") else if (toSend.size == 1) L("Send 1 song to the computer") else L("Send %d songs to the computer").format(toSend.size),
                            toSend.isNotEmpty() && free, false) { Env.scope.launch { ComputerLink.send(toSend) } }
                        if (ComputerLink.songs.any { it.fav }) BigButton(null, L("Copy favorites"), free, false, star = true) { Env.scope.launch { ComputerLink.importFavorites() } }
                    }
                }
                if (ComputerLink.playlists.isNotEmpty()) {
                    item { SectionTitle(L("Playlists on the computer")) }
                    items(ComputerLink.playlists, key = { "pl-" + it.id }) { p ->
                        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).clip(RoundedCornerShape(9.dp)).background(T.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(20.dp), tint = T.accent)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(p.name, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(L("%d songs").format(p.tracks.size), style = dm(12.5f), color = T.muted)
                            }
                            SmallPill(L("Get"), enabled = ComputerLink.transfer == null) { Env.scope.launch { ComputerLink.importPlaylist(p) } }
                        }
                    }
                }
                item { SectionTitle(L("Songs on the computer")) }
                item {
                    Box(Modifier.padding(bottom = 6.dp)) { SearchField(query, { query = it }, L("Search…")) }
                }
                items(filtered, key = { "s-" + it.id }) { s -> RemoteSongRow(s) }
            }
        }
    }
    if (pairTV) TVPairSheet { pairTV = false }
}

@Composable
private fun MenuItem(icon: ImageVector, title: String, color: Color = T.text, onClick: () -> Unit) {
    DropdownMenuItem({ Text(title, style = dm(15f), color = color) }, onClick, leadingIcon = { Icon(icon, null, tint = color) })
}

@Composable
private fun Header() {
    val on = ComputerLink.state == LinkState.On
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(96.dp).shadow(18.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                .background(Brush.linearGradient(listOf(T.accent, T.accent.mix(Color.Black, 0.45f)))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Laptop, null, Modifier.size(44.dp), tint = Color.White) }
        Spacer(Modifier.width(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(L("COMPUTER"), style = dm(11f, W7, 1.4f), color = T.accent)
            Text(if (on) ComputerLink.name else "DotBase", style = dm(27f, W8, -0.8f), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when (ComputerLink.state) {
                    LinkState.On -> L("%d songs · %d playlists").format(ComputerLink.songs.size, ComputerLink.playlists.size)
                    LinkState.Connecting -> L("Connecting…")
                    else -> L("Same Wi-Fi, same account")
                },
                style = dm(13f), color = T.muted, maxLines = 2,
            )
        }
    }
}

@Composable
private fun Form(clearFocus: () -> Unit) {
    val st = ComputerLink.state
    Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Step("1", L("On the computer open DotBase → Settings → Phone access and turn it on."))
            Step("2", L("Scan the QR code on the computer with the button below — that's it."))
            Step("3", L("Or sign in with the same account as DotBase on the computer (its profile name and password):"))
        }
        PillButton(Icons.Rounded.QrCodeScanner, L("Scan the QR code"), false) {
            Pickers.scanQR { v -> ComputerLink.handle(android.net.Uri.parse(v)) }
        }
        Field(L("Address"), "192.168.1.34:8765", ComputerLink.host, { ComputerLink.updateHost(it.trim()) }, keyboard = KeyboardType.Uri)
        Field(L("Account"), L("Profile name on the computer"), ComputerLink.account, { ComputerLink.updateAccount(it) })
        Field(L("Password"), L("Password"), ComputerLink.password, { ComputerLink.updatePassword(it) }, secure = true, keyboard = KeyboardType.Password)
        AnimatedVisibility(st is LinkState.Failed) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, null, Modifier.size(16.dp), tint = T.accent)
                Spacer(Modifier.width(6.dp))
                Text((st as? LinkState.Failed)?.message ?: "", style = dm(13f, W6), color = T.accent)
            }
        }
        val can = st != LinkState.Connecting && ComputerLink.hasSaved
        Row(
            Modifier.fillMaxWidth().height(46.dp).alpha(if (ComputerLink.hasSaved) 1f else 0.5f)
                .press(0.97f, enabled = can) { clearFocus(); Haptics.medium(); Env.scope.launch { ComputerLink.connect() } }
                .clip(RoundedCornerShape(12.dp)).background(T.accent),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            if (st == LinkState.Connecting) {
                CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (st == LinkState.Connecting) L("Connecting…") else L("Connect"), style = dm(15f, W7), color = Color.White)
        }
        Text(L("The phone and the computer must be on the same Wi-Fi."), style = dm(12f), color = T.dim)
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(T.accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Text(n, style = dm(12f, W7), color = T.accent)
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = dm(14f), color = T.text)
    }
}

@Composable
private fun SectionTitle(t: String) {
    Text(t, style = dm(18f, W7), color = T.text, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
}

@Composable
private fun Handoff(modifier: Modifier) {
    val now = ComputerLink.now
    val free = ComputerLink.transfer == null
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (now != null && (Player.remoteDevice != null || now.playing))
            HandoffButton(Icons.Rounded.PhoneAndroid, L("Play on phone"), free, Modifier.weight(1f)) { Env.scope.launch { ComputerLink.playHere() } }
        if (Player.current != null && Player.remoteDevice == null)
            HandoffButton(Icons.Rounded.Laptop, L("Play phone song here"), free, Modifier.weight(1f)) { Env.scope.launch { ComputerLink.playOnComputer() } }
    }
}

@Composable
private fun HandoffButton(icon: ImageVector, title: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(40.dp).press(0.96f, enabled = enabled) { Haptics.medium(); onClick() }
            .clip(RoundedCornerShape(11.dp)).background(T.accent.copy(alpha = 0.13f)),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = T.accent)
        Spacer(Modifier.width(7.dp))
        Text(title, style = dm(13f, W7), color = T.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RemoteCard(now: RemoteNow) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.panel).border(1.dp, T.line, RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteCover(now.cover, Modifier.size(54.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(L("PLAYING ON %s").format(ComputerLink.name.uppercase()), style = dm(10f, W7, 1f), color = T.accent, maxLines = 1)
            Text(now.title, style = dm(15f, W7), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(now.artist, style = dm(12.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconBtn(Icons.Rounded.FastRewind, size = 22.dp, box = 38.dp) { ComputerLink.command("prev") }
        Box(Modifier.size(40.dp).press { Haptics.tap(); ComputerLink.command("toggle") }.clip(CircleShape).background(T.text), contentAlignment = Alignment.Center) {
            Icon(if (now.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = T.bg)
        }
        IconBtn(Icons.Rounded.FastForward, size = 22.dp, box = 38.dp) { ComputerLink.command("next") }
    }
}

@Composable
private fun TransferCard(t: Transfer) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.label, style = dm(14f, W7), color = T.text, modifier = Modifier.weight(1f))
            Text("${t.done} / ${t.total}", style = dm(13f, mono = true), color = T.muted)
            Text(L("Stop"), style = dm(13f, W7), color = T.accent, modifier = Modifier.padding(start = 8.dp).press { ComputerLink.cancel() }.padding(4.dp))
        }
        LinearProgressIndicator(progress = { t.done / maxOf(t.total, 1).toFloat() }, Modifier.fillMaxWidth(), color = T.accent, trackColor = T.line)
        Text(L("Keep DB Music open until it finishes."), style = dm(11.5f), color = T.dim)
    }
}

@Composable
private fun BigButton(icon: ImageVector?, title: String, enabled: Boolean, primary: Boolean, star: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).alpha(if (enabled) 1f else 0.5f)
            .press(0.97f, enabled = enabled) { Haptics.medium(); onClick() }
            .clip(RoundedCornerShape(12.dp)).background(if (primary) T.accent else T.panel)
            .border(1.dp, if (primary) Color.Transparent else T.line2, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (primary) Color.White else T.text
        if (star) StarAz(Modifier.size(18.dp), color = T.accent) else if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = c)
        Spacer(Modifier.width(10.dp))
        Text(title, style = dm(14.5f, W7), color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RemoteSongRow(s: RemoteSong) {
    val here = ComputerLink.onPhone(s)
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RemoteCover(s.cover, Modifier.size(40.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.title, style = dm(15f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.artist, style = dm(13f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(6.dp))
        if (s.fav) { StarAz(Modifier.size(14.dp)); Spacer(Modifier.width(8.dp)) }
        when {
            here -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(22.dp), tint = T.dim)
            !s.playable -> Text(s.file.substringAfterLast('.', "").uppercase(), style = dm(11f, W7), color = T.dim)
            else -> IconBtn(Icons.Rounded.Download, tint = T.accent, size = 22.dp, box = 36.dp, enabled = ComputerLink.transfer == null) {
                Env.scope.launch { ComputerLink.download(listOf(s)) }
            }
        }
    }
}

/** A cover from the computer. */
@Composable
private fun RemoteCover(id: String?, modifier: Modifier) {
    var img by remember(id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(id) { img = id?.let { ComputerLink.image(it, 160) } }
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(T.panel2), contentAlignment = Alignment.Center) {
        val i = img
        if (i != null) androidx.compose.foundation.Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp), tint = T.dim)
    }
}

// MARK: Connect a TV

/**
 * DB Music on a Samsung TV shows a code and a QR code. Scanning it here tells the computer to
 * accept that code for 3 minutes; the TV then signs in by itself with the same DotBase profile.
 */
@Composable
fun TVPairSheet(onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var ok by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit(raw: String) {
        if (busy || raw.isBlank()) return
        busy = true
        scope.launch {
            val err = ComputerLink.pairTV(raw)
            ok = err == null
            message = err
            busy = false
        }
    }
    ModalBottomSheet(onDismiss, containerColor = T.bg) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(L("Connect a TV"), style = dm(20f, W7), color = T.text)
            if (ok) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(44.dp), tint = T.green)
                Spacer(Modifier.width(14.dp))
                Text(L("The TV connects to %s in a few seconds.").format(ComputerLink.name), style = dm(17f, W7), color = T.text)
            } else PillButton(Icons.Rounded.QrCodeScanner, L("Scan the code on the TV"), true) {
                Pickers.scanQR { v -> if (ComputerLink.pairCode(v).isNotEmpty()) { code = ComputerLink.pairCode(v); submit(v) } else message = L("That isn't a TV code.") }
            }
            Text(L("Point the camera at the code on the TV, or type it."), style = dm(15f, W5), color = T.muted)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp)).background(T.fg.copy(alpha = 0.08f)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                    val style = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    if (code.isEmpty()) Text("ABCD-EFGH", style = style, color = T.dim)
                    BasicTextField(code, { code = it.uppercase() }, singleLine = true, textStyle = style.copy(color = T.text), cursorBrush = SolidColor(T.accent),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.height(52.dp).press(enabled = !busy && code.isNotEmpty()) { submit(code) }.clip(RoundedCornerShape(14.dp)).background(T.accent).padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (busy) "…" else L("Connect"), style = dm(16f, W7), color = Color.White) }
            }
            val m = message
            if (m != null && !ok) Text(m, style = dm(14f, W5), color = T.red)
            Text(L("The TV gets the same DotBase profile as this phone (%s). Nothing is copied to the TV: music and photos keep coming from %s.").format(ComputerLink.account, ComputerLink.name),
                style = dm(13f), color = T.muted)
        }
    }
}
