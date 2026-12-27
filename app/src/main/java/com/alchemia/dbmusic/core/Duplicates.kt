package com.alchemia.dbmusic.core

import com.alchemia.dbmusic.L
import java.text.Normalizer

/** One copy of a song stored more than once. */
data class DupeCopy(
    val track: Track, val score: Double, val lossless: Boolean, val kbps: Int, val hasAlbum: Boolean,
    val single: Boolean, val artistOK: Boolean, val badges: List<Badge>,
) {
    val id: String get() = track.id
    data class Badge(val good: Boolean?, val text: String)
}

data class DupeGroup(val id: String, val copies: List<DupeCopy>) {
    val why: String
        get() {
            if (copies.size < 2) return ""
            val b = copies[0]; val o = copies[1]
            if (b.lossless && !o.lossless) return L("the %s is lossless").format(b.track.ext)
            if (!b.lossless && b.kbps > o.kbps * 1.25) return L("it sounds better")
            if (b.hasAlbum && !o.hasAlbum) return if (b.single) L("it is tagged as the single") else L("it is in the album “%s”").format(b.track.album)
            if (b.artistOK && !o.artistOK) return L("the artist is spelled right")
            return L("its tags are more complete")
        }
}

/** Same rules as Music → Duplicates in DotBase on the computer and on the iPhone. */
object Dupes {
    private val losslessExts = setOf("FLAC", "WAV", "AIF", "AIFF", "ALAC", "CAF")
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private val noise = re("\\b(official( music)? (video|audio)|official|lyrics?( video)?|visuali[sz]er|audio|hq|hd|4k|explicit|clean|dirty|remaster(ed)?( version)?( \\d{4})?|\\d{4} remaster(ed)?|album version|original mix|original version|single version|mono|stereo|bonus track|deluxe( edition)?)\\b")
    private val trackNo = re("^\\s*(?:[a-d]?\\d{1,3})\\s*(?:[-._)]|\\s-\\s)\\s*")
    private val featBracket = re("[(\\[]\\s*(?:feat|ft|featuring|with)\\b[^)\\]]*[)\\]]")
    private val featTail = re("\\s(?:feat|ft|featuring)\\.?\\s.*$")
    private val copyMark = re("(\\s*[(\\[](\\d{1,2}|copy)[)\\]]\\s*$|\\s+copy$)")
    private val emptyBrackets = re("[(\\[]\\s*[)\\]]")
    private val nonWord = re("[^a-z0-9]+")
    private val artistSplit = re("\\s*(?:,|;|/|&|\\+|\\bfeat\\.?|\\bft\\.?|\\bfeaturing\\b|\\bx\\b|\\bvs\\.?|\\bwith\\b)\\s*")
    private val messy = re("(\\(\\d{1,2}\\)|\\bcopy\\b|official|lyrics?|video|www\\.|\\.com|youtube|_)")
    private val singleRe = re("\\b(single|ep)\\b")
    private val marks = Regex("\\p{M}+")

    fun fold(s: String): String =
        Normalizer.normalize(s.replace("ı", "i").replace("İ", "i"), Normalizer.Form.NFKD).replace(marks, "").lowercase()

    fun words(s: String): String = nonWord.replace(s.replace("&", " and "), " ").trim()

    fun primaryArtist(a: String): String {
        if (a == Library.unknownArtist) return ""
        val first = artistSplit.replace(fold(a), "\u0001").split("\u0001").firstOrNull() ?: ""
        val w = words(first)
        return if (w == "unknown artist" || w == "various artists") "" else w
    }

    fun cleanTitle(t: Track): String {
        var s = fold(t.title)
        val a = fold(t.artist)
        if (a.isNotEmpty() && s.startsWith("$a - ")) s = s.substring(a.length + 3)
        s = trackNo.replace(s, "")
        s = featBracket.replace(s, " ")
        s = featTail.replace(s, " ")
        s = copyMark.replace(s, " ")
        s = noise.replace(s, " ")
        s = emptyBrackets.replace(s, " ")
        s = s.trim()
        if (s.endsWith("-")) s = s.dropLast(1)
        return words(s)
    }

    private fun lev(a: String, b: String): Int {
        if (Math.abs(a.length - b.length) > 3) return 9
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    private fun sameArtist(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty() || a == b) return true
        val x = a.removePrefix("the "); val y = b.removePrefix("the ")
        if (x == y || x.replace(" ", "") == y.replace(" ", "")) return true
        return lev(x, y) <= maxOf(1, minOf(x.length, y.length) / 6)
    }

    private fun sameLength(a: Track, b: Track) = !(a.duration > 0 && b.duration > 0) || Math.abs(a.duration - b.duration) <= 3

    private fun spellings(tracks: List<Track>): Map<String, String> {
        val counts = HashMap<String, HashMap<String, Int>>()
        for (t in tracks) {
            if (t.artist == Library.unknownArtist) continue
            val k = primaryArtist(t.artist); val raw = t.artist.trim()
            if (k.isEmpty() || raw.isEmpty()) continue
            val m = counts.getOrPut(k) { HashMap() }
            m[raw] = (m[raw] ?: 0) + 1
        }
        return counts.mapValues { (_, c) ->
            c.entries.maxWithOrNull { l, r ->
                if (l.value != r.value) l.value.compareTo(r.value)
                else if (l.key == l.key.lowercase() && r.key != r.key.lowercase()) -1 else 0
            }!!.key
        }
    }

    private fun info(t: Track, spell: Map<String, String>): DupeCopy {
        val ext = t.ext
        val kbps = if (t.duration > 0 && t.size > 0) Math.round(t.size * 8 / t.duration / 1000).toInt() else 0
        val lossless = ext in losslessExts || (ext == "M4A" && kbps > 500)
        val tier = if (lossless) 3 else if (kbps >= 256) 2 else if (kbps >= 160) 1 else 0
        val album = t.album.trim()
        val hasAlbum = album.isNotEmpty() && album != Library.unknownAlbum
        val single = hasAlbum && (words(fold(album)) == cleanTitle(t) || singleRe.containsMatchIn(album))
        val raw = if (t.artist == Library.unknownArtist) "" else t.artist.trim()
        val artistOK = raw.isNotEmpty() && spell[primaryArtist(raw)] == raw && raw != raw.lowercase()
        val isMessy = messy.containsMatchIn(t.title + " " + t.fileName)
        var score = tier * 100.0 + (if (hasAlbum) 20 else 0) + (if (t.trackNo != null) 8 else 0) + (if (t.year != null) 6 else 0)
        score += (if (t.hasArt) 6 else 0) + (if (artistOK) 12 else 0) - (if (isMessy) 20 else 0) + minOf(kbps, 1500) / 100.0
        val badges = mutableListOf(
            DupeCopy.Badge(if (lossless) true else if (tier >= 2) null else false,
                if (lossless) "$ext · lossless" else ext + if (kbps > 0) " · $kbps kbps" else ""),
            DupeCopy.Badge(hasAlbum, if (hasAlbum) (if (single) L("Single") else L("In album")) else L("No album")),
        )
        if (raw.isEmpty()) badges.add(DupeCopy.Badge(false, L("No artist")))
        else if (!artistOK) badges.add(DupeCopy.Badge(false, L("Artist spelled differently")))
        if (isMessy) badges.add(DupeCopy.Badge(false, L("Messy name")))
        return DupeCopy(t, score, lossless, kbps, hasAlbum, single, artistOK, badges)
    }

    fun find(all: List<Track>, ignore: Set<String>): List<DupeGroup> {
        val tracks = all.filter { !it.id.startsWith("pc:") }
        val spell = spellings(tracks)
        val buckets = HashMap<String, MutableList<Track>>()
        for (t in tracks) { val k = cleanTitle(t); if (k.isNotEmpty()) buckets.getOrPut(k) { mutableListOf() }.add(t) }
        val groups = mutableListOf<DupeGroup>()
        for (list in buckets.values) {
            if (list.size < 2) continue
            val parent = IntArray(list.size) { it }
            fun root(i0: Int): Int { var i = i0; while (parent[i] != i) { parent[i] = parent[parent[i]]; i = parent[i] }; return i }
            for (i in list.indices) for (j in i + 1 until list.size) {
                if (sameLength(list[i], list[j]) && sameArtist(primaryArtist(list[i].artist), primaryArtist(list[j].artist))) parent[root(i)] = root(j)
            }
            for (idx in list.indices.groupBy { root(it) }.values) {
                if (idx.size < 2) continue
                val g = idx.map { list[it] }
                val key = g.map { it.id }.sorted().joinToString("\n")
                if (key in ignore) continue
                val copies = g.map { info(it, spell) }.sortedWith { a, b ->
                    if (a.score != b.score) b.score.compareTo(a.score) else b.track.mtime.compareTo(a.track.mtime)
                }
                groups.add(DupeGroup(key, copies))
            }
        }
        return groups.sortedWith { a, b -> Natural.compare(a.copies[0].track.title, b.copies[0].track.title) }
    }
}
