package com.alchemia.dbmusic

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.alchemia.dbmusic.core.*
import com.alchemia.dbmusic.ui.*
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var qrCallback: ((String) -> Unit)? = null
    private var photoFor: String? = null
    private var deleteDone: ((Boolean) -> Unit)? = null

    private val openFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) lifecycleScope.launch { Library.importUris(uris) }
    }
    private val openTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) lifecycleScope.launch { Library.importUris(listOf(uri), tree = true) }
    }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = photoFor
        if (uri != null && id != null) lifecycleScope.launch { Library.setCover(uri, id) }
    }
    private val scan = registerForActivityResult(ScanContract()) { r ->
        val v = r.contents
        val cb = qrCallback
        qrCallback = null
        if (v != null && cb != null) cb(v)
    }
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lifecycleScope.launch { Library.refresh() }
    }
    private val deleteLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        deleteDone?.invoke(r.resultCode == RESULT_OK)
        deleteDone = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Pickers.importFiles = { openFiles.launch(arrayOf("audio/*")) }
        Pickers.importFolder = { openTree.launch(null) }
        Pickers.pickPhoto = { id -> photoFor = id; pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        Pickers.scanQR = { cb ->
            qrCallback = cb
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setBeepEnabled(false).setOrientationLocked(true).setPrompt(""))
        }
        Pickers.askAudio = { askPermissions.launch(permissionsToAsk(includeNotifications = false)) }

        val first = permissionsToAsk(includeNotifications = true).filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (first.isNotEmpty() && savedInstanceState == null) askPermissions.launch(first.toTypedArray())
        handleIntent(intent)

        setContent { Root() }
    }

    private fun permissionsToAsk(includeNotifications: Boolean): Array<String> = buildList {
        add(if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE)
        if (includeNotifications && Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        i ?: return
        val data: Uri? = when (i.action) {
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> i.data
            else -> null
        }
        data ?: return
        if (data.scheme.equals("dbmusic", true)) ComputerLink.handle(data)
        else lifecycleScope.launch { Library.importUris(listOf(data)) }
        i.action = null
    }

    override fun onPause() {
        super.onPause()
        com.alchemia.dbmusic.core.Library.flushStats()
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { Library.refresh() }
        lifecycleScope.launch { ComputerLink.connectIfSaved() }
        com.alchemia.dbmusic.core.Recap.checkDue()   // Home's "Your summary is ready" button
        lifecycleScope.launch { Updater.check() }
        Slsk.start()
    }

    override fun onStop() {
        super.onStop()
        Player.saveState()
    }

    @Composable
    private fun Root() {
        val systemDark = isSystemInDarkTheme()
        T.dark = when (Prefs.theme) { "light" -> false; "system" -> systemDark; else -> true }
        LaunchedEffect(T.dark) {
            val style = if (T.dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
            enableEdgeToEdge(style, style)
        }
        // The screen stays on while the app is open, except when the sleep timer is running.
        val hold = Prefs.keepAwake && Player.sleep == null
        LaunchedEffect(hold) {
            if (hold) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Android asks before a song in the phone's shared music is deleted.
        val del = Library.deleteRequest
        LaunchedEffect(del) {
            if (del != null) {
                Library.deleteRequest = null
                deleteDone = del.onDone
                try { deleteLauncher.launch(IntentSenderRequest.Builder(del.sender).build()) } catch (_: Exception) { del.onDone(false) }
            }
        }
        val toast = Library.toast
        LaunchedEffect(toast) { if (toast != null) { delay(1600); if (Library.toast == toast) Library.toast = null } }
        LaunchedEffect(ComputerLink.openPage) {
            if (ComputerLink.openPage) {
                ComputerLink.openPage = false
                Player.showFull = false
                if (Nav.stack.lastOrNull() != Route.Computer) Nav.push(Route.Computer)
            }
        }
        // Lang.choice is read so the whole app redraws when the language changes.
        key(Lang.choice) {
            MaterialTheme(colorScheme = if (T.dark) darkColorScheme(primary = T.accent, surface = T.panel2, background = T.bg)
                else lightColorScheme(primary = T.accent, surface = T.panel2, background = T.bg)) {
                var splash by rememberSaveable { mutableStateOf(true) }
                Box(Modifier.fillMaxSize().background(T.bg)) {
                    Tabs()
                    AnimatedVisibility(
                        Player.showFull && Player.current != null,
                        enter = slideInVertically(spring(dampingRatio = 0.88f, stiffness = 380f)) { it },
                        exit = slideOutVertically(spring(dampingRatio = 1f, stiffness = 420f)) { it },
                    ) { FullPlayer() }
                    AnimatedVisibility(
                        toast != null, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
                        enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
                    ) {
                        var last by remember { mutableStateOf("") }
                        if (toast != null) last = toast
                        ToastView(last)
                    }
                    if (splash) Splash { splash = false }
                }
            }
        }
    }

    @Composable
    private fun Tabs() {
        val holder = rememberSaveableStateHolder()
        val density = LocalDensity.current
        var barH by remember { mutableStateOf(0.dp) }
        BackHandler(enabled = Nav.stack.isNotEmpty() || Nav.tab != 0) {
            if (!Nav.pop()) Nav.tab = 0
        }
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomPad provides barH) {
                val tab = Nav.tab
                val stack = Nav.stack
                val top: Route? = stack.lastOrNull()
                AnimatedContent(
                    Triple(tab, stack.size, top), Modifier.fillMaxSize(),
                    transitionSpec = {
                        val (t0, n0, _) = initialState
                        val (t1, n1, _) = targetState
                        when {
                            t0 != t1 -> fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                            n1 > n0 -> (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } + fadeIn()) togetherWith
                                (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut())
                            else -> (slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { -it / 4 } + fadeIn()) togetherWith
                                (slideOutHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } + fadeOut())
                        }
                    },
                    label = "nav",
                ) { (t, n, r) ->
                    holder.SaveableStateProvider("$t/$n/$r") {
                        Box(Modifier.fillMaxSize().background(T.bg)) {
                            if (r == null) TabRoot(t) else Page(r)
                        }
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { barH = with(density) { it.height.toDp() } }) {
                AnimatedVisibility(Player.current != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    MiniPlayer()
                }
                BottomBar()
            }
            RecapOverlay()   // monthly summary / year story, over everything
        }
    }

    @Composable
    private fun TabRoot(t: Int) {
        when (t) {
            0 -> HomeScreen()
            1 -> SongsScreen()
            2 -> AlbumsScreen(back = false)
            3 -> PlaylistsScreen()
            else -> FavoritesScreen()
        }
    }

    @Composable
    private fun Page(r: Route) {
        when (r) {
            Route.Albums -> AlbumsScreen(back = true)
            Route.Artists -> ArtistsScreen()
            is Route.AlbumDetail -> AlbumDetailScreen(r.id)
            is Route.ArtistDetail -> ArtistDetailScreen(r.name)
            is Route.Smart -> SmartScreen(r.kind)
            Route.Top -> TopScreen()
            Route.Summaries -> SummariesScreen()
            is Route.PlaylistDetail -> PlaylistDetailScreen(r.id)
            Route.Computer -> ComputerScreen()
            Route.Downloads -> DownloadsScreen()
            Route.WebSearch -> WebSearchScreen()
            Route.Duplicates -> DuplicatesScreen()
            Route.Profile -> ProfileScreen()
            is Route.MoodMix -> MoodMixScreen(r.id)
            Route.Settings -> SettingsScreen()
            Route.Sound -> SoundScreen()
            Route.Sleep -> SleepScreen()
        }
    }

    @Composable
    private fun BottomBar() {
        Column(Modifier.fillMaxWidth().background(T.bg.copy(alpha = 0.97f))) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(T.line.copy(alpha = 0.7f)))
            Row(Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                TabItem(0, Icons.Rounded.Home, L("Home"))
                TabItem(1, Icons.Rounded.MusicNote, L("Songs"))
                TabItem(2, Icons.Rounded.Album, L("Albums"))
                TabItem(3, Icons.AutoMirrored.Rounded.QueueMusic, L("Playlists"))
                TabItem(4, null, L("Favorites"))
            }
        }
    }

    @Composable
    private fun RowScope.TabItem(i: Int, icon: ImageVector?, title: String) {
        val on = Nav.tab == i
        val c by animateColorAsState(if (on) T.accent else T.muted, label = "tab")
        Column(
            Modifier.weight(1f).fillMaxHeight().press(0.9f) { Haptics.tap(); Nav.select(i) },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(25.dp), tint = c)
            else StarAz(Modifier.size(23.dp), color = c)   // the 8-point star, never a normal star
            Spacer(Modifier.height(3.dp))
            Text(title, style = dm(10.5f, W5), color = c, maxLines = 1)
        }
    }
}
