package com.alchemia.dbmusic.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// MARK: Made for today (4.3.0)

/** Today's lists, made again when the day or the library changes. */
@Composable
fun todayMixes(): List<Moods.Mix> {
    val day = Moods.dayKey(System.currentTimeMillis())
    val tracks = Library.tracks
    val favs = Library.favorites
    return remember(day, tracks, favs) { Moods.today(tracks, favs, { Library.stat(it) }) }
}

private fun colors(id: String): List<Color> = when (id) {
    "daily" -> listOf(Color(0xFFFF5B37), Color(0xFF8B4AF0))
    "chill" -> listOf(Color(0xFF19C0E6), Color(0xFF2F93D6))
    "energy" -> listOf(Color(0xFFFFB020), Color(0xFFFF5B37))
    "sad" -> listOf(Color(0xFF5D67EE), Color(0xFF1D2140))
    "love" -> listOf(Color(0xFFE254A8), Color(0xFFFF5B37))
    "night" -> listOf(Color(0xFF8B4AF0), Color(0xFF0E1030))
    "throwback" -> listOf(Color(0xFFC9A227), Color(0xFF6B4A1D))
    else -> listOf(Color(0xFF22C58B), Color(0xFF1A6B5A))
}

private fun icon(id: String): ImageVector = when (id) {
    "daily" -> Icons.Rounded.AutoAwesome
    "chill" -> Icons.Rounded.Spa
    "energy" -> Icons.Rounded.Bolt
    "sad" -> Icons.Rounded.Cloud
    "love" -> Icons.Rounded.Favorite
    "night" -> Icons.Rounded.NightsStay
    "throwback" -> Icons.Rounded.History
    else -> Icons.Rounded.NewReleases
}

/** Square gradient cover with the mood's symbol and name. */
@Composable
fun MoodArt(m: Moods.Mix, modifier: Modifier = Modifier) {
    Box(modifier.background(Brush.linearGradient(colors(m.id)))) {
        Icon(icon(m.id), null, Modifier.align(Alignment.TopEnd).padding(14.dp).size(54.dp), tint = Color.White.copy(alpha = 0.22f))
        Text(L(m.title), style = dm(19f, W8), color = Color.White, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp))
    }
}

@Composable
fun MoodCard(m: Moods.Mix) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        MoodArt(m, Modifier.fillMaxWidth().aspectRatio(1f).shadow(10.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)))
        Text(L(m.subtitle), style = dm(12.5f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(L("%d songs").format(m.tracks.size), style = dm(12f), color = T.muted)
    }
}

/** One mood list: plays like any other list, and can be kept as your own playlist. */
@Composable
fun MoodMixScreen(id: String) {
    val m = todayMixes().firstOrNull { it.id == id } ?: run { Gone(L("Nothing here yet")); return }
    val name = L(m.title) + " · " + SimpleDateFormat("d MMM", Locale.getDefault()).format(Date())
    var saved by remember(name) { mutableStateOf(Library.playlists.any { it.name == name }) }
    TrackPage(L("MADE FOR TODAY"), L(m.title), m.tracks, navActions = {
        IconBtn(if (saved) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.PlaylistAdd, tint = T.accent, enabled = !saved) {
            Library.upsertPlaylist(name, m.tracks.map { it.id })
            Haptics.success()
            saved = true
            Library.say(L("Saved to Playlists as “%s”").format(name))
        }
    }) { MoodArt(m, Modifier.fillMaxSize()) }
}
