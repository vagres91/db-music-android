@file:OptIn(ExperimentalMaterial3Api::class)

package com.alchemia.dbmusic.ui

import android.content.Intent
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.outlined.DarkMode as OutlinedDarkMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.BuildConfig
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.Lang
import com.alchemia.dbmusic.core.*
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Saved look-and-feel choices. */
object Prefs {
    var theme by mutableStateOf(Env.prefs.getString("theme", "dark") ?: "dark"); private set
    var keepAwake by mutableStateOf(Env.prefs.getBoolean("keepAwake", true)); private set
    fun chooseTheme(v: String) { theme = v; Env.prefs.edit().putString("theme", v).apply() }
    fun chooseKeepAwake(v: Boolean) { keepAwake = v; Env.prefs.edit().putBoolean("keepAwake", v).apply() }
    var autoSend by mutableStateOf(Env.prefs.getBoolean("autoSend", true)); private set
    fun chooseAutoSend(v: Boolean) { autoSend = v; Env.prefs.edit().putBoolean("autoSend", v).apply() }
}

// MARK: Profile page (the round picture on Home)

/** Round profile picture; the initials (or a person) when there is no picture. */
@Composable
fun ProfileAvatar(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val img = ProfileStore.picture
    val initials = ProfileStore.shownName.split(" ").filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1) }.uppercase()
    Box(modifier.size(size).clip(CircleShape).background(T.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        when {
            img != null -> Image(img, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            initials.isEmpty() -> Icon(Icons.Rounded.Person, null, Modifier.size(size * 0.5f), tint = T.accent)
            else -> Text(initials, style = dm(size.value * 0.38f, W8), color = T.accent)
        }
    }
}

/**
 * Who you are in DotBase: signed in to the same profile as the computer, the page shows that
 * profile's picture, name and email. Below it the Account, the computer, and at the very
 * bottom the Settings button (appearance, language, playback, library, updates).
 */
@Composable
fun ProfileScreen() {
    val signedIn = ComputerLink.password.isNotEmpty()
    val on = ComputerLink.state == LinkState.On
    // A picture changed on the computer shows up the next time the page opens.
    LaunchedEffect(Unit) { if (on) ProfileStore.refresh() }
    Column(Modifier.fillMaxSize().background(T.bg).verticalScroll(rememberScrollState()).padding(bottom = LocalBottomPad.current + 24.dp)) {
        NavBar()
        Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileAvatar(96.dp, Modifier.shadow(14.dp, CircleShape).border(1.dp, T.line, CircleShape))
            Text(if (signedIn) ProfileStore.shownName else L("Not signed in"), style = dm(24f, W8), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (signedIn && ProfileStore.email.isNotEmpty()) Text(ProfileStore.email, style = dm(14f), color = T.muted)
            Row(Modifier.clip(CircleShape).background(T.panel).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) Color(0xFF34C759) else T.muted))
                Spacer(Modifier.width(6.dp))
                Text(
                    when { on -> L("Same profile as %s").format(ComputerLink.name); signedIn -> L("Computer not connected"); else -> L("Not connected") },
                    style = dm(12.5f, W6), color = T.muted,
                )
            }
        }

        SectionHead(L("Account"))
        Card {
            if (signedIn) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AccountCircle, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
                    Spacer(Modifier.width(12.dp))
                    Text(L("Account"), style = dm(15.5f), color = T.text)
                    Spacer(Modifier.width(8.dp))
                    Text(ComputerLink.account, style = dm(15f), color = T.muted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(L("Sign out"), style = dm(14f, W6), color = T.red, modifier = Modifier.press { Haptics.tap(); ComputerLink.signOut() }.padding(6.dp))
                }
            } else {
                SetRow(Icons.Rounded.AccountCircle, L("Sign in"), "") { Nav.push(Route.Computer) }
            }
        }
        if (!signedIn) Text(L("Sign in with the same profile as DotBase on your computer, and its picture and name show here."),
            style = dm(12.5f), color = T.muted, modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 7.dp))

        SectionHead(L("Computer"))
        Card {
            SetRow(Icons.Rounded.Laptop, L("DotBase on your computer"), if (on) L("Connected") else "") { Nav.push(Route.Computer) }
        }

        Spacer(Modifier.height(22.dp))
        Card {
            SetRow(Icons.Rounded.Settings, L("Settings"), "") { Nav.push(Route.Settings) }
        }
    }
}

// MARK: Settings page (the Settings button at the bottom of the Profile page)

@Composable
fun SettingsScreen() {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(T.bg).verticalScroll(rememberScrollState()).padding(bottom = LocalBottomPad.current + 24.dp)) {
        NavBar()
        Text(L("Settings"), style = dm(32f, W8, -0.8f), color = T.text, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))

        SectionHead(L("Appearance"))
        Card {
            Segmented(listOf("dark" to L("Dark"), "light" to L("Light"), "system" to L("System")), Prefs.theme, Modifier.padding(12.dp)) { Haptics.tap(); Prefs.chooseTheme(it) }
        }
        SectionHead(L("Language"))
        Card {
            Segmented(listOf("tr" to "Türkçe", "en" to "English", "system" to L("System")), Lang.choice, Modifier.padding(12.dp)) { Haptics.tap(); Lang.set(it) }
        }
        SectionHead(L("Playback"))
        Card {
            SetRow(Icons.Rounded.Tune, L("Equalizer"), if (Player.eq.on) L(Player.eq.preset) else L("Off")) { Nav.push(Route.Sound) }
            Divider()
            SetRow(Icons.Rounded.DarkMode, L("Sleep timer"), if (Player.sleep == null) L("Off") else L("On")) { Nav.push(Route.Sleep) }
            Divider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.LightMode, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
                Spacer(Modifier.width(12.dp))
                Text(L("Keep screen on"), style = dm(15.5f), color = T.text, modifier = Modifier.weight(1f))
                Switch(Prefs.keepAwake, { Haptics.tap(); Prefs.chooseKeepAwake(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = Color.White))
            }
        }
        SectionHead(L("Library"))
        Card {
            SetRow(Icons.Rounded.FileCopy, L("Duplicates"), if (Library.dupeExtra > 0) "${Library.dupeExtra}" else L("None")) { Nav.push(Route.Duplicates) }
            Divider()
            SetRow(Icons.Rounded.Download, L("Downloads"), if (Slsk.enabled) "Soulseek · " + Slsk.user else "") { Nav.push(Route.Downloads) }
            Divider()
            // 4.3.0: on connecting, the phone and the computer swap the songs the other lacks.
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Sync, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
                Spacer(Modifier.width(12.dp))
                Text(L("Sync songs with the computer"), style = dm(15.5f), color = T.text, modifier = Modifier.weight(1f))
                Switch(Prefs.autoSend, { Haptics.tap(); Prefs.chooseAutoSend(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = Color.White))
            }
            Divider()
            SetRow(Icons.Rounded.Refresh, L("Scan for new songs"), if (Library.scanning) L("Scanning…") else "") {
                scope.launch { Library.refresh(); Library.say(L("%d songs").format(Library.tracks.size)) }
            }
        }
        // Computer and Account moved to the Profile page (4.2.7).
        SectionHead(L("About"))
        Card {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DB Music", style = dm(15.5f), color = T.text, modifier = Modifier.weight(1f))
                Text(BuildConfig.BASE_VERSION, style = dm(15f), color = T.muted)
            }
            Divider()
            val r = Updater.latest
            val p = Updater.progress
            SetRow(Icons.Rounded.SystemUpdate, L("Check for updates"),
                when {
                    p != null -> "$p%"
                    Updater.checking -> L("Checking…")
                    Updater.available && r != null -> L("%s is ready").format(r.name)
                    else -> ""
                },
            ) {
                scope.launch {
                    if (Updater.available) Updater.install(ctx) else {
                        Updater.check(quiet = false)
                        if (Updater.available) Updater.install(ctx)
                    }
                }
            }
            Divider()
            SetRow(Icons.Rounded.Code, "GitHub", Updater.REPO) {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://github.com/${Updater.REPO}/releases")))
            }
        }
    }
}

@Composable
private fun SectionHead(s: String) {
    Text(s.uppercase(), style = dm(12f, W6, 0.6f), color = T.muted, modifier = Modifier.padding(start = 32.dp, top = 22.dp, bottom = 7.dp))
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.panel), content = content)
}

@Composable
private fun Divider() { Box(Modifier.padding(start = 54.dp).fillMaxWidth().height(1.dp).background(T.line)) }

@Composable
private fun SetRow(icon: ImageVector, title: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowPress { Haptics.tap(); onClick() }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
        Spacer(Modifier.width(12.dp))
        Text(title, style = dm(15.5f), color = T.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = dm(15f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = T.dim)
    }
}

// MARK: Equalizer

@Composable
fun SoundScreen() {
    Column(Modifier.fillMaxSize().background(T.bg)) {
        NavBar()
        SoundPanel(Modifier.weight(1f))
    }
}

@Composable
fun SoundSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = T.bg, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SoundPanel(Modifier.navigationBarsPadding())
    }
}

/** Same 10 bands and presets as the desktop "Sound" window. */
@Composable
fun SoundPanel(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(L("Equalizer"), style = dm(20f, W7), color = T.text)
                Text(if (Player.remoteDevice != null) L("Not applied while playing on another device.") else L("Applies to all your music."), style = dm(13f), color = T.muted)
            }
            Switch(Player.eq.on, { Haptics.tap(); Player.setEQ(it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accent, checkedThumbColor = Color.White))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            EQState.presets.forEach { (name, _) ->
                val on = Player.eq.preset == name
                Box(
                    Modifier.press(0.94f) { Haptics.tick(); Player.setEQPreset(name); if (!Player.eq.on) Player.setEQ(true) }
                        .height(34.dp).clip(CircleShape).background(if (on) T.accent else T.panel2)
                        .border(if (on) 0.dp else 1.dp, T.line2, CircleShape).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(L(name), style = dm(13.5f, W6), color = if (on) Color.White else T.text) }
            }
        }
        val a by animateFloatAsState(if (Player.eq.on) 1f else 0.45f, tween(200), label = "eqa")
        Row(
            Modifier.fillMaxWidth().height(274.dp).alpha(a).clip(RoundedCornerShape(16.dp)).background(T.panel)
                .border(1.dp, T.line, RoundedCornerShape(16.dp)).padding(vertical = 12.dp, horizontal = 6.dp),
        ) {
            for (i in 0 until 10) EQBand(i, Modifier.weight(1f))
        }
        Box(
            Modifier.fillMaxWidth().height(42.dp).press(0.97f) { Haptics.tap(); Player.setEQPreset("Flat") }
                .clip(RoundedCornerShape(12.dp)).background(T.panel2),
            contentAlignment = Alignment.Center,
        ) { Text(L("Reset"), style = dm(14f, W7), color = T.text) }
    }
}

@Composable
private fun EQBand(index: Int, modifier: Modifier) {
    val g = Player.eq.gains.getOrElse(index) { 0f }
    val f = EQState.bands[index]
    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (g == 0f) "0" else "%+.0f".format(g), style = dm(10.5f, W6, mono = true), color = if (g == 0f) T.dim else T.text)
        EQSlider(g, Modifier.weight(1f).fillMaxWidth()) { Player.setEQBand(index, it) }
        Text(if (f >= 1000) "${(f / 1000).toInt()}k" else "${f.toInt()}", style = dm(10.5f, W5), color = T.muted)
    }
}

/** Vertical −12…+12 dB slider. */
@Composable
private fun EQSlider(value: Float, modifier: Modifier, onChange: (Float) -> Unit) {
    var dragging by remember { mutableStateOf(false) }
    val cur by rememberUpdatedState(value)
    val knob by animateDpAsState(if (dragging) 22.dp else 18.dp, spring(dampingRatio = 0.7f, stiffness = 700f), label = "knob")
    BoxWithConstraints(
        modifier.pointerInput(Unit) {
            fun db(y: Float): Float {
                val mid = size.height / 2f
                val r = (mid - y.coerceIn(0f, size.height.toFloat())) / mid
                return (r * 12 * 2).roundToInt() / 2f
            }
            fun move(y: Float) {
                val d = db(y)
                if (d != cur) { if (d == 0f) Haptics.tick(); onChange(d) }
            }
            awaitEachGesture {
                val down = awaitFirstDown()
                dragging = true; Haptics.tick()
                move(down.position.y)
                do {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (!c.pressed) break
                    c.consume()
                    move(c.position.y)
                } while (true)
                dragging = false
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        val h = maxHeight
        val mid = h / 2
        val y = mid - mid * (value / 12f)
        Box(Modifier.width(4.dp).fillMaxHeight().clip(CircleShape).background(T.line2))
        Box(Modifier.offset(y = mid).size(10.dp, 1.dp).background(T.dim))
        Box(Modifier.offset(y = minOf(y, mid)).size(4.dp, if (y > mid) y - mid else mid - y).clip(CircleShape).background(T.accent))
        Box(Modifier.offset(y = y - knob / 2).size(knob).shadow(4.dp, CircleShape).clip(CircleShape).background(T.text))
    }
}

// MARK: Sleep timer

@Composable
fun SleepScreen() {
    Column(Modifier.fillMaxSize().background(T.bg)) {
        NavBar()
        SleepPanel(null)
    }
}

@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, containerColor = T.bg) {
        SleepPanel(onDismiss, Modifier.navigationBarsPadding())
    }
}

@Composable
fun SleepPanel(onPick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val minutes = listOf(15, 30, 45, 60, 90)
    val labels = listOf(L("15 minutes"), L("30 minutes"), L("45 minutes"), L("1 hour"), L("1.5 hours"))
    val s = Player.sleep
    val status = when (s) {
        null -> L("Off")
        is SleepMode.At -> L("Active · %s left").format(Clock.sleepLabel)
        else -> L("Active · stops at the end of this song")
    }
    Column(modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(L("Sleep timer"), style = dm(20f, W7), color = T.text, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
        SectionHead(status)
        Card {
            minutes.forEachIndexed { i, m ->
                SleepRow(Icons.Rounded.DarkMode, labels[i]) { Player.setSleep(m); onPick?.invoke() }
                Divider()
            }
            SleepRow(Icons.Rounded.MusicNote, L("End of this song")) { Player.setSleepEndOfSong(); onPick?.invoke() }
        }
        Text(L("The music fades out and pauses."), style = dm(12.5f), color = T.muted, modifier = Modifier.padding(start = 32.dp, top = 8.dp))
        if (s != null) {
            Spacer(Modifier.height(18.dp))
            Card {
                Text(L("Turn off"), style = dm(15.5f, W6), color = T.red, modifier = Modifier.fillMaxWidth()
                    .rowPress { Haptics.tap(); Player.sleepOff(); Library.say(L("Sleep timer off")); onPick?.invoke() }.padding(16.dp))
            }
        }
    }
}

@Composable
private fun SleepRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowPress { Haptics.tap(); onClick() }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
        Spacer(Modifier.width(12.dp))
        Text(title, style = dm(15.5f), color = T.text)
    }
}

/** Moon in the full player's top bar, with the time left next to it. */
@Composable
fun SleepButton(onClick: () -> Unit) {
    val on = Player.sleep != null
    Row(Modifier.heightIn(min = 44.dp).widthIn(min = 36.dp).press { Haptics.tap(); onClick() }, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (on) Icons.Rounded.DarkMode else Icons.Outlined.OutlinedDarkMode, null, Modifier.size(19.dp), tint = if (on) T.accent else T.fg)
        if (on && Clock.sleepLabel.isNotEmpty()) {
            Spacer(Modifier.width(4.dp))
            Text(Clock.sleepLabel, style = dm(11.5f, W7, mono = true), color = T.accent)
        }
    }
}

// MARK: Devices (this phone / the computer / TVs)

fun outputIcon(): ImageVector = when (Player.outputKind) {
    "bluetooth" -> Icons.Rounded.Bluetooth
    "headphones" -> Icons.Rounded.Headphones
    else -> Icons.Rounded.PhoneAndroid
}

/** Opens Android's own "play on" picker (speakers, Bluetooth, Cast). */
fun openSystemOutput(ctx: android.content.Context) {
    try {
        if (Build.VERSION.SDK_INT >= 34) {
            if (MediaRouter2.getInstance(ctx).showSystemOutputSwitcher()) return
        }
        val i = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG")
            .setPackage("com.android.systemui").putExtra("package_name", ctx.packageName)
        ctx.sendBroadcast(i)
    } catch (_: Exception) {
        try { ctx.startActivity(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }
}

@Composable
fun DevicePill() {
    var sheet by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val d = Player.remoteDevice
    val (icon, name, accent) = when {
        d != null -> Triple(Icons.Rounded.Laptop, d, true)
        else -> Triple(outputIcon(), Player.outputName, Player.outputKind != "phone")
    }
    Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier.press(0.95f) { Haptics.tap(); if (ComputerLink.hasSaved || d != null) sheet = true else openSystemOutput(ctx) }
                .widthIn(max = 170.dp).height(32.dp).clip(CircleShape).background(T.fg.copy(alpha = 0.1f)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val c = if (accent) T.accent else T.fg.copy(alpha = 0.8f)
            Icon(icon, null, Modifier.size(15.dp), tint = c)
            Spacer(Modifier.width(6.dp))
            Text(name, style = dm(12.5f, W6), color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    if (sheet) DevicesSheet { sheet = false }
}

@Composable
fun DevicesSheet(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ComputerLink.connectIfSaved() }
    ModalBottomSheet(onDismiss, containerColor = T.bg) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
            Text(L("Devices"), style = dm(20f, W7), color = T.text, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            SectionHead(L("Play on"))
            Card {
                val here = Player.remoteDevice == null
                DeviceRow(Icons.Rounded.PhoneAndroid, L("This phone"), if (here) Player.outputName else "", here) {
                    if (!here) Env.scope.launch { ComputerLink.playHere() }
                    onDismiss()
                }
                Divider()
                DeviceRow(Icons.Rounded.Laptop, ComputerLink.name, if (ComputerLink.state == LinkState.On) L("DotBase · same Wi-Fi") else L("Tap to connect"), !here) {
                    if (here) Env.scope.launch { ComputerLink.playOnComputer() }
                    onDismiss()
                }
                ComputerLink.tvs.forEach { tv ->
                    Divider()
                    DeviceRow(Icons.Rounded.Tv, tv.name,
                        if (tv.active) "${if (tv.playing) L("Playing") else L("Paused")} · ${tv.title}" else L("DB Music · ready"), tv.playing) {
                        Env.scope.launch { ComputerLink.playOnTV(tv) }
                        onDismiss()
                    }
                }
            }
            Text(L("The music moves from the same second. Both show the song and the progress bar. A TV shows up here while DB Music is open on it."),
                style = dm(12.5f), color = T.muted, modifier = Modifier.padding(start = 32.dp, end = 24.dp, top = 8.dp))
            Spacer(Modifier.height(16.dp))
            Card {
                Row(Modifier.fillMaxWidth().rowPress { Haptics.tap(); openSystemOutput(ctx) }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Speaker, null, Modifier.width(28.dp).size(19.dp), tint = T.accent)
                    Spacer(Modifier.width(12.dp))
                    Text(L("Bluetooth & speakers"), style = dm(15.5f), color = T.text, modifier = Modifier.weight(1f))
                    Text(Player.outputName, style = dm(15f), color = T.muted)
                }
            }
            Text(L("Speakers, TVs and headphones for this phone."), style = dm(12.5f), color = T.muted, modifier = Modifier.padding(start = 32.dp, top = 8.dp))
        }
    }
}

@Composable
private fun DeviceRow(icon: ImageVector, title: String, sub: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowPress { Haptics.medium(); onClick() }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.width(30.dp).size(21.dp), tint = if (on) T.accent else T.text)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = dm(15.5f, W6), color = if (on) T.accent else T.text)
            if (sub.isNotEmpty()) Text(sub, style = dm(12.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (on) NowBars(Player.isPlaying)
    }
}
