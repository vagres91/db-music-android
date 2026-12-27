@file:OptIn(ExperimentalLayoutApi::class)

package com.alchemia.dbmusic.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alchemia.dbmusic.L
import com.alchemia.dbmusic.core.*

/** Home: "N songs are in your library twice" → Duplicates. */
@Composable
fun DupeBanner() {
    val n = Library.dupeExtra
    if (n <= 0) return
    Row(
        Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.accent.copy(alpha = 0.1f))
            .border(1.dp, T.accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .press(0.97f) { Haptics.tap(); Nav.push(Route.Duplicates) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(T.accent.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.FileCopy, null, Modifier.size(19.dp), tint = T.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (n == 1) L("1 song is in your library twice") else L("%d songs are in your library twice").format(n), style = dm(14.5f, W7), color = T.text)
            Text(L("DB Music found the better copy. Tap to review."), style = dm(12.5f), color = T.muted)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = T.muted)
    }
}

/** The same song stored more than once: the best copy stays, the rest can go after you say so. */
@Composable
fun DuplicatesScreen() {
    val choice = remember { mutableStateMapOf<String, Boolean>() }
    var asking by remember { mutableStateOf(false) }
    fun removing(g: DupeGroup, c: DupeCopy) = choice[c.id] ?: (c.id != g.copies[0].id)
    val dupes = Library.dupes
    val plan: Map<String, String> = buildMap {
        for (g in dupes) {
            val keep = g.copies.firstOrNull { !removing(g, it) } ?: continue
            for (c in g.copies) if (removing(g, c)) put(c.id, keep.id)
        }
    }
    val freed = dupes.flatMap { it.copies }.filter { it.id in plan }.sumOf { it.track.size }
    fun toggle(g: DupeGroup, c: DupeCopy) {
        if (removing(g, c)) { choice[c.id] = false; return }
        if (g.copies.count { !removing(g, it) } > 1) choice[c.id] = true else Library.say(L("One copy always stays"))
    }
    Box(Modifier.fillMaxSize()) {
        PageTint()
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = LocalBottomPad.current + 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { NavBar() }
            item {
                PageTitle(L("LIBRARY"), L("Duplicates"),
                    if (dupes.isEmpty()) L("Songs stored more than once")
                    else L("%d songs with more than one copy · %d to remove · %s").format(dupes.size, plan.size, fmtBytes(freed.toDouble())))
            }
            if (dupes.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(48.dp), tint = T.accent)
                    Text(L("No duplicates"), style = dm(18f, W7), color = T.text)
                    Text(L("Every song is in your library once. When the same song shows up twice, DB Music tells you."), style = dm(13.5f), color = T.muted, textAlign = TextAlign.Center)
                }
            } else {
                item {
                    Text(L("The best copy stays: lossless before MP3, then the one in an album or tagged as a single, with the artist spelled right. Tap a song's button to change it. Favorites, playlists and play counts move to the copy that stays."),
                        style = dm(12.5f), color = T.muted)
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().press(0.97f, enabled = plan.isNotEmpty()) { Haptics.tap(); asking = true }
                            .clip(CircleShape).background(if (plan.isEmpty()) T.dim else T.accent).padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text(if (plan.size == 1) L("Delete 1 duplicate") else L("Delete %d duplicates").format(plan.size), style = dm(15f, W7), color = Color.White)
                    }
                }
                items(dupes, key = { it.id }) { g ->
                    Column(
                        Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.panel)
                            .border(1.dp, T.line, RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(g.copies[0].track.title, style = dm(15f, W7), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(L("%d copies · keeping the best one because %s").format(g.copies.size, g.why), style = dm(12f), color = T.muted)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(L("Not duplicates"), style = dm(12f, W6), color = T.muted, modifier = Modifier.press {
                                Haptics.tap(); g.copies.forEach { choice.remove(it.id) }; Library.ignoreDupes(g)
                            }.padding(4.dp))
                        }
                        g.copies.forEachIndexed { i, c -> CopyRow(c, best = i == 0, rm = removing(g, c)) { Haptics.tap(); toggle(g, c) } }
                    }
                }
            }
        }
    }
    if (asking) Confirm(
        if (plan.size == 1) L("Delete 1 duplicate song?") else L("Delete %d duplicate songs?").format(plan.size),
        L("They are deleted from this phone. The better copy of each song stays."), L("Delete"), { asking = false },
    ) { Library.removeDuplicates(plan); choice.clear() }
}

@Composable
private fun CopyRow(c: DupeCopy, best: Boolean, rm: Boolean, onToggle: () -> Unit) {
    val t = c.track
    val col = if (rm) T.red else T.green
    Row(
        Modifier.fillMaxWidth().alpha(if (rm) 0.75f else 1f).border(1.5.dp, col.copy(alpha = if (rm) 0.45f else 0.55f), RoundedCornerShape(12.dp)).padding(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.size(52.dp).press(0.93f) { Haptics.tap(); Player.play(listOf(t), 0) }, contentAlignment = Alignment.Center) {
            Artwork(t, Modifier.fillMaxSize(), corner = 9.dp)
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(20.dp).shadow(3.dp, CircleShape, clip = false), tint = Color.White.copy(alpha = 0.9f))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, style = dm(13.5f, W6), color = T.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (best) {
                    Spacer(Modifier.width(6.dp))
                    Text(L("BEST"), style = dm(9.5f, W8, 0.5f), color = T.green, modifier = Modifier.clip(CircleShape).background(T.green.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            Text(listOf(t.artist, if (t.album == Library.unknownAlbum) "" else t.album, t.year ?: "").filter { it.isNotEmpty() }.joinToString(" · "),
                style = dm(11.5f), color = T.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                c.badges.forEach { b ->
                    val bc = when (b.good) { true -> T.green; false -> Color(0xFFF0767A); null -> T.muted }
                    Text(b.text, style = dm(10.5f, W7), color = bc, modifier = Modifier.clip(CircleShape).background(bc.copy(alpha = 0.13f)).padding(horizontal = 7.dp, vertical = 2.dp))
                }
            }
            Text(t.id, style = dm(10.5f), color = T.dim, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
        Spacer(Modifier.width(4.dp))
        Row(
            Modifier.press { onToggle() }.clip(CircleShape).background(col.copy(alpha = 0.13f)).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (rm) Icons.Rounded.Delete else Icons.Rounded.Check, null, Modifier.size(14.dp), tint = col)
            Spacer(Modifier.width(4.dp))
            Text(if (rm) L("Delete") else L("Keep"), style = dm(12f, W7), color = col)
        }
    }
}
