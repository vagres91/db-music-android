package com.alchemia.dbmusic.core

import com.alchemia.dbmusic.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class LyricLine(val id: Int, val time: Double?, val text: String)

/** Same order as desktop DotBase: sidecar .lrc → sidecar .txt → LRCLIB online (cached). */
object Lyrics {
    suspend fun load(t: Track): List<LyricLine>? = withContext(Dispatchers.IO) {
        local(t) ?: online(t.title, t.artist, t.album, t.duration)
    }

    private fun local(t: Track): List<LyricLine>? {
        if (t.id.startsWith("pc:")) return null
        val f = File(t.id)
        val dir = f.parentFile ?: return null
        val base = f.nameWithoutExtension
        for (ext in listOf("lrc", "LRC", "Lrc", "txt", "TXT")) {
            val s = readText(File(dir, "$base.$ext")) ?: continue
            val l = parse(s)
            if (l.isNotEmpty()) return l
        }
        return null
    }

    private val cacheDir: File get() = File(Env.ctx.cacheDir, "lyrics").apply { mkdirs() }

    suspend fun online(title: String, artist: String, album: String, duration: Double): List<LyricLine>? = withContext(Dispatchers.IO) {
        val t = title.trim()
        val a = artist.trim()
        if (t.isEmpty()) return@withContext null
        val key = URLEncoder.encode("$a|$t".lowercase(), "UTF-8").take(180)
        val file = File(cacheDir, "$key.lrc")
        readText(file)?.let { s ->
            if (s == "#none") return@withContext null
            val l = parse(s); if (l.isNotEmpty()) return@withContext l
        }
        fun q(s: String) = URLEncoder.encode(s, "UTF-8")
        var text: String? = null
        var u = "https://lrclib.net/api/get?track_name=${q(t)}&artist_name=${q(a)}"
        if (album.isNotEmpty() && album != Library.unknownAlbum) u += "&album_name=${q(album)}"
        if (duration > 0) u += "&duration=${Math.round(duration)}"
        (fetch(u) as? JSONObject)?.let { text = pick(it) }
        if (text == null) {
            (fetch("https://lrclib.net/api/search?track_name=${q(t)}&artist_name=${q(a)}") as? JSONArray)?.let { arr ->
                val sorted = arr.objects().sortedBy { Math.abs(it.optDouble("duration", 0.0) - duration) }
                text = sorted.firstOrNull { it.optString("syncedLyrics").isNotEmpty() && !it.isNull("syncedLyrics") }?.let { pick(it) }
                    ?: sorted.firstNotNullOfOrNull { pick(it) }
            }
        }
        val lrc = text
        if (lrc == null) {
            try { file.writeText("#none") } catch (_: Exception) {}
            return@withContext null
        }
        try { file.writeText(lrc) } catch (_: Exception) {}
        parse(lrc).ifEmpty { null }
    }

    private fun pick(o: JSONObject): String? {
        if (!o.isNull("syncedLyrics")) o.optString("syncedLyrics").takeIf { it.isNotEmpty() }?.let { return it }
        if (!o.isNull("plainLyrics")) o.optString("plainLyrics").takeIf { it.isNotEmpty() }?.let { return it }
        return null
    }

    private fun fetch(u: String): Any? = try {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "DB Music Android (github.com/vagres91)")
        if (c.responseCode != 200) null else {
            val s = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.trim()
            if (s.startsWith("[")) JSONArray(s) else JSONObject(s)
        }
    } catch (_: Exception) { null }

    fun readText(f: File): String? {
        if (!f.isFile || !f.canRead()) return null
        val d = try { f.readBytes() } catch (_: Exception) { return null }
        if (d.isEmpty()) return null
        // Turkish files are often Windows-1254.
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(d)).toString().removePrefix("\uFEFF")
        } catch (_: Exception) {
            try { String(d, Charset.forName("windows-1254")) } catch (_: Exception) { String(d, Charsets.ISO_8859_1) }
        }
    }

    private val stamp = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")

    fun parse(s: String): List<LyricLine> {
        val timed = mutableListOf<Pair<Double, String>>()
        val plain = mutableListOf<String>()
        for (raw in s.lines()) {
            val ms = stamp.findAll(raw).toList()
            if (ms.isEmpty()) {
                val t = raw.trim()
                if (t.startsWith("[") && t.endsWith("]")) continue
                plain.add(t)
                continue
            }
            val text = raw.substring(ms.last().range.last + 1).trim()
            for (m in ms) {
                val mi = m.groupValues[1].toDouble()
                val se = m.groupValues[2].toDouble()
                val f = m.groupValues[3]
                val fr = if (f.isNotEmpty()) f.toDouble() / Math.pow(10.0, f.length.toDouble()) else 0.0
                timed.add(mi * 60 + se + fr to text)
            }
        }
        if (timed.isNotEmpty()) return timed.sortedBy { it.first }.mapIndexed { i, p -> LyricLine(i, p.first, p.second) }
        while (plain.firstOrNull()?.isEmpty() == true) plain.removeAt(0)
        while (plain.lastOrNull()?.isEmpty() == true) plain.removeAt(plain.size - 1)
        return plain.mapIndexed { i, s2 -> LyricLine(i, null, s2) }
    }

    /** Index of the line being sung at time t, or -1. */
    fun current(lines: List<LyricLine>, t: Double): Int {
        var found = -1
        for (l in lines) {
            val lt = l.time ?: return -1
            if (lt <= t + 0.25) found = l.id else break
        }
        return found
    }
}
