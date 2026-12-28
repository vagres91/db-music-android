package com.alchemia.dbmusic.core

import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale

/**
 * Listening numbers for one song, the same shape the desktop keeps in settings.playStats:
 * n finished plays, s seconds listened, l last play (ms), m per month "YYYY-MM" → [plays, seconds].
 */
data class SongStat(
    val n: Int = 0,
    val s: Double = 0.0,
    val l: Double? = null,
    val m: Map<String, DoubleArray> = emptyMap(),
) {
    val isEmpty: Boolean get() = n == 0 && s < 1

    operator fun plus(o: SongStat?): SongStat {
        if (o == null) return this
        val mm = m.mapValues { it.value.copyOf() }.toMutableMap()
        for ((k, v) in o.m) {
            val c = mm[k] ?: doubleArrayOf(0.0, 0.0)
            mm[k] = doubleArrayOf(c[0] + v.getOrElse(0) { 0.0 }, c[1] + v.getOrElse(1) { 0.0 })
        }
        val last = listOfNotNull(l, o.l).maxOrNull()
        return SongStat(n + o.n, s + o.s, last, mm)
    }

    /** Plays and seconds inside a period: "all", "YYYY" or "YYYY-MM". */
    fun value(per: String): Pair<Int, Double> = when {
        per == "all" -> n to s
        per.length == 7 -> m[per]?.let { it.getOrElse(0) { 0.0 }.toInt() to it.getOrElse(1) { 0.0 } } ?: (0 to 0.0)
        else -> {
            var a = 0.0; var b = 0.0
            for ((k, v) in m) if (k.startsWith("$per-")) { a += v.getOrElse(0) { 0.0 }; b += v.getOrElse(1) { 0.0 } }
            a.toInt() to b
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("n", n); put("s", Math.round(s))
        l?.let { put("l", Math.round(it)) }
        put("m", JSONObject().apply { for ((k, v) in m) put(k, JSONArray().put(Math.round(v.getOrElse(0) { 0.0 })).put(Math.round(v.getOrElse(1) { 0.0 }))) })
    }

    companion object {
        fun fromJson(o: JSONObject): SongStat {
            val mm = mutableMapOf<String, DoubleArray>()
            o.optJSONObject("m")?.let { mo ->
                for (k in mo.keys()) mo.optJSONArray(k)?.let { a -> mm[k] = doubleArrayOf(a.optDouble(0, 0.0), a.optDouble(1, 0.0)) }
            }
            return SongStat(o.optInt("n"), o.optDouble("s", 0.0), if (o.has("l")) o.optDouble("l") else null, mm)
        }
    }
}

/** A computer song's numbers (its own, its TVs', other phones'), with enough to count it in summaries. */
data class PCStat(val title: String, val artist: String, val album: String, val stat: SongStat) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("artist", artist).put("album", album).put("stat", stat.toJson())
    companion object {
        fun fromJson(o: JSONObject) = PCStat(o.optString("title"), o.optString("artist"), o.optString("album"),
            o.optJSONObject("stat")?.let { SongStat.fromJson(it) } ?: SongStat())
    }
}

object Period {
    fun monthKey(c: Calendar = Calendar.getInstance()): String = "%04d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
    fun lastMonthKey(): String = monthKey(Calendar.getInstance().apply { add(Calendar.MONTH, -1) })
    val thisYear: String get() = Calendar.getInstance().get(Calendar.YEAR).toString()
    private fun names(): Array<String> = DateFormatSymbols(if (com.alchemia.dbmusic.Lang.tr) Locale("tr") else Locale.ENGLISH).months
    fun monthName(key: String, withYear: Boolean = false): String {
        val p = key.split("-")
        val mo = p.getOrNull(1)?.toIntOrNull() ?: return key
        val n = names()[mo - 1].replaceFirstChar { it.uppercase() }
        return if (withYear) "$n ${p[0]}" else n
    }
    fun monthOf(i: Int): String = names()[i].replaceFirstChar { it.uppercase() }
}

data class StatItem(val id: String, val title: String, val artist: String, val album: String, val track: Track?, val stat: SongStat)

data class Ranked(val name: String, val sub: String, var n: Int, var s: Double, var track: Track?)

/** Everything a Top page, a monthly summary or the year story shows. */
class Summary(
    val plays: Int, val secs: Double,
    val songs: List<Ranked>, val artists: List<Ranked>, val albums: List<Ranked>,
    /** Year only: the 12 months, plays to seconds. */
    val months: List<Pair<Int, Double>>,
) {
    val isEmpty: Boolean get() = plays == 0 && secs < 60
    val minutes: Int get() = Math.round(secs / 60).toInt()

    companion object {
        fun make(items: List<StatItem>, per: String): Summary {
            var plays = 0; var secs = 0.0
            val songs = mutableListOf<Ranked>()
            val art = linkedMapOf<String, Ranked>(); val alb = linkedMapOf<String, Ranked>()
            for (it in items) {
                val (n, s) = it.stat.value(per)
                if (n <= 0 && s < 1) continue
                plays += n; secs += s
                songs.add(Ranked(it.title, it.artist, n, s, it.track))
                val a = art.getOrPut(it.artist) { Ranked(it.artist, "", 0, 0.0, null) }
                a.n += n; a.s += s
                if (a.track == null || (a.track?.hasArt != true && it.track?.hasArt == true)) a.track = it.track ?: a.track
                if (it.album != Library.unknownAlbum && it.album.isNotBlank()) {
                    val b = alb.getOrPut(it.album + "\u0001" + it.artist) { Ranked(it.album, it.artist, 0, 0.0, null) }
                    b.n += n; b.s += s
                    if (b.track == null || (b.track?.hasArt != true && it.track?.hasArt == true)) b.track = it.track ?: b.track
                }
            }
            val ord = compareByDescending<Ranked> { it.n }.thenByDescending { it.s }
            val months = if (per.length == 4) (1..12).map { mo ->
                val k = "%s-%02d".format(per, mo)
                var n = 0; var s = 0.0
                for (it in items) { val v = it.stat.value(k); n += v.first; s += v.second }
                n to s
            } else emptyList()
            return Summary(plays, secs, songs.sortedWith(ord), art.values.filter { it.name != Library.unknownArtist }.sortedWith(ord),
                alb.values.sortedWith(ord), months)
        }
    }
}

fun fmtListen(secs: Double): String {
    val m = Math.round(secs / 60).toInt()
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}
