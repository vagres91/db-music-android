package com.alchemia.dbmusic.core

import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L

/** The order the user picked for a page. Each page remembers its own choice ("sort.<page>" = "key:asc"). */
enum class SortPage(val raw: String) {
    SONGS("songs"), FAVORITES("favorites"), ALBUM("album"), ARTIST("artist"), PLAYLIST("playlist"), ALBUMS("albums"), PLAYLISTS("playlists");

    val keys: List<SortKey>
        get() {
            val track = listOf(SortKey.ADDED, SortKey.TITLE, SortKey.ARTIST, SortKey.ALBUM, SortKey.DURATION, SortKey.PLAYS)
            return when (this) {
                SONGS, FAVORITES -> track
                ALBUM, ARTIST, PLAYLIST -> listOf(SortKey.STANDARD) + track
                ALBUMS -> listOf(SortKey.TITLE, SortKey.ADDED, SortKey.ARTIST, SortKey.YEAR, SortKey.COUNT, SortKey.PLAYS)
                PLAYLISTS -> listOf(SortKey.STANDARD, SortKey.ADDED, SortKey.TITLE, SortKey.COUNT, SortKey.PLAYS)
            }
        }
    val fallback: SortKey get() = if (this == SONGS || this == FAVORITES || this == ALBUMS) SortKey.TITLE else SortKey.STANDARD
    val storageKey: String get() = "sort.$raw"
}

enum class SortKey(val raw: String) {
    STANDARD("standard"), ADDED("added"), TITLE("title"), ARTIST("artist"), ALBUM("album"), DURATION("duration"),
    PLAYS("plays"), YEAR("year"), COUNT("count");

    fun label(page: SortPage): String = L(when (this) {
        STANDARD -> when (page) { SortPage.ALBUM -> "Track Number"; SortPage.PLAYLIST -> "Playlist Order"; SortPage.PLAYLISTS -> "Your Order"; else -> "Default" }
        ADDED -> if (page == SortPage.PLAYLISTS) "Recently Created" else "Recently Added"
        TITLE -> if (page == SortPage.ALBUMS || page == SortPage.PLAYLISTS) "Name" else "Title"
        ARTIST -> "Artist"; ALBUM -> "Album"; DURATION -> "Duration"; PLAYS -> "Most Played"; YEAR -> "Year"; COUNT -> "Most Songs"
    })

    fun short(page: SortPage): String = L(when (this) {
        STANDARD -> if (page == SortPage.ALBUM) "Track #" else "Default"
        ADDED -> if (page == SortPage.PLAYLISTS) "Created" else "Added"
        TITLE -> if (page == SortPage.ALBUMS || page == SortPage.PLAYLISTS) "Name" else "Title"
        ARTIST -> "Artist"; ALBUM -> "Album"; DURATION -> "Length"; PLAYS -> "Plays"; YEAR -> "Year"; COUNT -> "Songs"
    })

    val startsAscending: Boolean get() = this == STANDARD || this == TITLE || this == ARTIST || this == ALBUM

    fun directions(): Pair<String, String> = when (this) {
        TITLE, ARTIST, ALBUM -> L("A to Z") to L("Z to A")
        ADDED, YEAR -> L("Oldest First") to L("Newest First")
        DURATION -> L("Shortest First") to L("Longest First")
        PLAYS, COUNT -> L("Fewest First") to L("Most First")
        STANDARD -> L("Normal") to L("Reversed")
    }
}

data class SortChoice(val key: SortKey, val ascending: Boolean) {
    val raw: String get() = key.raw + ":" + (if (ascending) "asc" else "desc")

    companion object {
        fun of(raw: String, page: SortPage): SortChoice {
            val parts = raw.split(":")
            val k = SortKey.entries.firstOrNull { it.raw == parts.firstOrNull() }
            return if (k != null && k in page.keys) SortChoice(k, if (parts.size > 1) parts[1] == "asc" else k.startsAscending)
            else SortChoice(page.fallback, page.fallback.startsAscending)
        }
        fun load(page: SortPage) = of(Env.prefs.getString(page.storageKey, "") ?: "", page)
    }
}

object Sorter {
    private fun text(a: String, b: String) = Natural.compare(a, b)

    /** Positions of `list` in the chosen order (the playlist page needs them to remove the right row). */
    fun order(list: List<Track>, c: SortChoice, plays: Map<String, Int>): List<Int> {
        val idx = list.indices.toList()
        if (c.key == SortKey.STANDARD) return if (c.ascending) idx else idx.reversed()
        fun num(x: Double, y: Double): Int? = if (x == y) null else if (c.ascending) x.compareTo(y) else y.compareTo(x)
        fun str(x: String, y: String): Int? {
            if (x.isEmpty() != y.isEmpty()) return if (x.isEmpty()) 1 else -1
            val r = text(x, y)
            return if (r == 0) null else if (c.ascending) r else -r
        }
        return idx.sortedWith { i, j ->
            val a = list[i]; val b = list[j]
            val first: Int? = when (c.key) {
                SortKey.ADDED -> num(a.added, b.added)
                SortKey.DURATION -> num(a.duration, b.duration)
                SortKey.PLAYS -> num((plays[a.id] ?: 0).toDouble(), (plays[b.id] ?: 0).toDouble())
                SortKey.TITLE -> str(a.title, b.title)
                SortKey.ARTIST -> str(a.artist, b.artist)
                SortKey.ALBUM -> str(a.album, b.album) ?: (a.trackNo ?: 999).compareTo(b.trackNo ?: 999).takeIf { it != 0 }
                else -> null
            }
            first ?: text(a.title, b.title).takeIf { it != 0 } ?: i.compareTo(j)
        }
    }

    fun tracks(list: List<Track>, c: SortChoice, plays: Map<String, Int>): List<Track> = order(list, c, plays).map { list[it] }

    fun albums(list: List<Album>, c: SortChoice, plays: Map<String, Int>): List<Album> {
        fun value(a: Album): Double = when (c.key) {
            SortKey.ADDED -> a.tracks.maxOfOrNull { it.added } ?: 0.0
            SortKey.YEAR -> a.year?.take(4)?.toDoubleOrNull() ?: 0.0
            SortKey.COUNT -> a.tracks.size.toDouble()
            SortKey.PLAYS -> a.tracks.sumOf { plays[it.id] ?: 0 }.toDouble()
            else -> 0.0
        }
        return list.sortedWith { a, b ->
            when (c.key) {
                SortKey.TITLE, SortKey.STANDARD -> text(a.title, b.title).let { if (c.ascending) it else -it }
                SortKey.ARTIST -> {
                    if (a.artist.isEmpty() != b.artist.isEmpty()) (if (a.artist.isEmpty()) 1 else -1)
                    else text(a.artist, b.artist).let { r -> if (r != 0) (if (c.ascending) r else -r) else text(a.title, b.title) }
                }
                else -> {
                    val x = value(a); val y = value(b)
                    if (x != y) (if (c.ascending) x.compareTo(y) else y.compareTo(x)) else text(a.title, b.title)
                }
            }
        }
    }

    fun playlists(list: List<Playlist>, c: SortChoice, plays: Map<String, Int>, exists: (String) -> Boolean): List<Playlist> {
        val pos = list.mapIndexed { i, p -> p.id to i }.toMap()
        fun value(p: Playlist): Double = when (c.key) {
            SortKey.ADDED -> (pos[p.id] ?: 0).toDouble()
            SortKey.COUNT -> p.trackIDs.count(exists).toDouble()
            SortKey.PLAYS -> p.trackIDs.sumOf { plays[it] ?: 0 }.toDouble()
            else -> 0.0
        }
        return when (c.key) {
            SortKey.STANDARD -> if (c.ascending) list else list.reversed()
            SortKey.TITLE -> list.sortedWith { a, b -> text(a.name, b.name).let { if (c.ascending) it else -it } }
            else -> list.sortedWith { a, b ->
                val x = value(a); val y = value(b)
                if (x != y) (if (c.ascending) x.compareTo(y) else y.compareTo(x)) else text(a.name, b.name)
            }
        }
    }
}
