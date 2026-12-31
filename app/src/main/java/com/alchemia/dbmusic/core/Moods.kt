package com.alchemia.dbmusic.core

import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

/**
 * Home's "Made for today" (4.3.0): mood lists made on the phone from your own songs, new every
 * day. There is no internet service and no listening of the audio: a song's mood is guessed from
 * what the library knows about it.
 *
 * 1. Its genre tag (lo-fi, jazz → Chill; rock, rap, dance → Energy …).
 * 2. Words in its name and album, English and Turkish ("rain", "gece", "aşk" …).
 * 3. Its artist: when many of an artist's songs fit a mood, their other songs lean that way too.
 * 4. Your listening: Daily Mix leans on favourites and songs you play, Throwback on songs not played
 *    for a month, Fresh Finds on songs you've never played.
 * A small random nudge seeded by the date changes the picks every day and keeps them all day.
 * At most 3 songs per artist. The same rules as DB Music on the iPhone and DotBase on the computer.
 */
object Moods {
    data class Mix(val id: String, val title: String, val subtitle: String, val tracks: List<Track>)

    private class Rule(val id: String, val title: String, val subtitle: String, val genres: List<String>, val words: List<String>)

    private val rules = listOf(
        Rule("chill", "Chill", "Slow down",
            listOf("lo-fi", "lofi", "chill", "ambient", "jazz", "soul", "r&b", "rnb", "acoustic", "folk", "bossa", "downtempo", "neo soul", "indie", "dream pop", "bedroom"),
            listOf("chill", "slow", "calm", "easy", "sunday", "coffee", "lazy", "breeze", "ocean", "sea", "summer", "dream", "float", "sakin", "huzur", "deniz", "rüya", "yavaş")),
        Rule("energy", "Energy", "Turn it up",
            listOf("rock", "metal", "punk", "edm", "dance", "house", "techno", "trap", "drill", "phonk", "hip hop", "hip-hop", "rap", "electronic", "drum and bass", "dnb", "hardstyle", "grime"),
            listOf("fire", "run", "power", "wild", "money", "boss", "fight", "rage", "hype", "loud", "jump", "crazy", "ateş", "güç", "koş", "deli", "savaş")),
        Rule("sad", "Melancholy", "For the heavy days",
            listOf("sad", "emo", "blues", "slowcore", "arabesk", "ballad", "piano"),
            listOf("sad", "cry", "tears", "alone", "lonely", "rain", "goodbye", "hurt", "broken", "lost", "miss", "sorry", "pain", "empty", "cold", "hüzün", "ağla", "gözyaşı", "yalnız", "ayrılık", "acı", "veda", "kırık", "hasret", "özledim", "yağmur", "keder")),
        Rule("love", "Love", "Soft and close",
            listOf("romance", "love", "r&b", "rnb", "soul"),
            listOf("love", "heart", "baby", "kiss", "darling", "honey", "girl", "boy", "forever", "aşk", "sevgi", "kalp", "sevgilim", "bebeğim", "canım", "gül")),
        Rule("night", "Late Night", "After midnight",
            listOf("synthwave", "darkwave", "trip hop", "trip-hop", "night", "phonk", "city pop", "vaporwave"),
            listOf("night", "midnight", "moon", "dark", "star", "city", "neon", "late", "3am", "2am", "dusk", "shadow", "gece", "karanlık", "yıldız", "şehir", "gölge")),
    )

    private const val PER_MIX = 25
    private const val MINIMUM = 8
    private const val PER_ARTIST = 3

    /** Today's lists for this library. Same answer all day for the same songs. */
    fun today(tracks: List<Track>, favorites: Set<String>, stat: (String) -> SongStat, now: Long = System.currentTimeMillis()): List<Mix> {
        val songs = tracks.filter { !it.id.startsWith("pc:") }
        if (songs.size < MINIMUM) return emptyList()
        val day = dayKey(now)
        val stats = songs.associate { it.id to stat(it.id) }
        val mostPlays = max(1, stats.values.maxOfOrNull { it.n } ?: 1).toDouble()
        val out = mutableListOf<Mix>()

        val daily = pick(songs, day + "daily") { t ->
            val s = stats[t.id] ?: SongStat()
            val liked = (if (t.id in favorites) 1.5 else 0.0) + s.n / mostPlays * 2
            if (liked > 0) liked + 0.5 else 0.6
        }
        out.add(Mix("daily", "Daily Mix", "Yours, with a few surprises", daily))

        for (r in rules) {
            val direct = songs.associate { it.id to match(r, it) }
            val byArtist = songs.groupBy { artistKey(it) }.mapValues { (_, list) ->
                val hit = list.count { (direct[it.id] ?: 0.0) > 0 }
                if (hit >= 2) hit.toDouble() / list.size else 0.0
            }
            val list = pick(songs, day + r.id) { t ->
                val d = direct[t.id] ?: 0.0
                val a = byArtist[artistKey(t)] ?: 0.0
                if (d > 0 || a >= 0.34) d + a * 1.5 else 0.0
            }
            if (list.size >= MINIMUM) out.add(Mix(r.id, r.title, r.subtitle, list))
        }

        val month = 30.0 * 24 * 3600 * 1000
        val back = pick(songs, day + "back") { t ->
            val s = stats[t.id] ?: return@pick 0.0
            val l = s.l ?: return@pick 0.0
            if (s.n > 0 && now - l > month) 1 + s.n / mostPlays else 0.0
        }
        if (back.size >= MINIMUM) out.add(Mix("throwback", "Throwback", "You used to love these", back))

        val newest = songs.maxOf { it.added }
        val fresh = pick(songs, day + "fresh") { t ->
            if ((stats[t.id]?.n ?: 0) != 0) 0.0 else 1 + max(0.0, 1 - (newest - t.added) / (90 * 24 * 3600))
        }
        if (fresh.size >= MINIMUM) out.add(Mix("fresh", "Fresh Finds", "Songs you haven't played yet", fresh))

        return listOf(out[0]) + out.drop(1).sortedBy { rand(day + it.id) }
    }

    private fun match(r: Rule, t: Track): Double {
        var score = 0.0
        val genre = (t.genre ?: "").lowercase()
        if (genre.isNotEmpty() && r.genres.any { genre.contains(it) }) score += 3
        val words = tokens(t.title + " " + t.album).toSet()
        score += min(r.words.count { it in words }, 2) * 2
        return score
    }

    private fun pick(tracks: List<Track>, day: String, score: (Track) -> Double): List<Track> {
        val scored = tracks.mapNotNull { t -> val s = score(t); if (s > 0) t to s + rand(day + t.id) * 1.2 else null }.sortedByDescending { it.second }
        val count = HashMap<String, Int>()
        val out = mutableListOf<Track>()
        for ((t, _) in scored) {
            if (out.size >= PER_MIX) break
            val k = artistKey(t)
            if ((count[k] ?: 0) >= PER_ARTIST) continue
            count[k] = (count[k] ?: 0) + 1
            out.add(t)
        }
        return out.sortedBy { rand(day + "o" + it.id) }
    }

    fun dayKey(now: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    private fun artistKey(t: Track) = t.artist.lowercase().trim()

    private fun tokens(s: String): List<String> = Regex("[\\p{L}\\p{N}]+").findAll(s.lowercase()).map { it.value }.toList()

    /** 0…1 from a string (FNV-1a over UTF-8), the same number as on the iPhone. */
    fun rand(s: String): Double {
        var h = 2166136261L
        for (b in s.toByteArray(Charsets.UTF_8)) { h = h xor (b.toLong() and 0xff); h = (h * 16777619L) and 0xffffffffL }
        return h.toDouble() / 0xffffffffL.toDouble()
    }
}
