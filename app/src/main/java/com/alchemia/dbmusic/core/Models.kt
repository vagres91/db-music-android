package com.alchemia.dbmusic.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Track(
    /** Full path of the file ("pc:…" for a song that only the computer has). */
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val trackNo: Int? = null,
    val duration: Double,
    val hasArt: Boolean,
    val size: Long,
    val mtime: Double,
    val added: Double,
    /** content:// address for songs that Android's media library knows (null for the app's own folder). */
    val uri: String? = null,
) {
    val ext: String get() = id.substringAfterLast('.', "").uppercase()
    val displayAlbumArtist: String get() = albumArtist ?: artist
    val fileName: String get() = id.substringAfterLast('/')

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("artist", artist); put("album", album)
        albumArtist?.let { put("albumArtist", it) }; genre?.let { put("genre", it) }; year?.let { put("year", it) }
        trackNo?.let { put("trackNo", it) }
        put("duration", duration); put("hasArt", hasArt); put("size", size); put("mtime", mtime); put("added", added)
        uri?.let { put("uri", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Track(
            id = o.getString("id"), title = o.optString("title"), artist = o.optString("artist"), album = o.optString("album"),
            albumArtist = o.optStringOrNull("albumArtist"), genre = o.optStringOrNull("genre"), year = o.optStringOrNull("year"),
            trackNo = if (o.has("trackNo")) o.optInt("trackNo") else null,
            duration = o.optDouble("duration", 0.0), hasArt = o.optBoolean("hasArt"), size = o.optLong("size"),
            mtime = o.optDouble("mtime", 0.0), added = o.optDouble("added", 0.0), uri = o.optStringOrNull("uri"),
        )
    }
}

data class Playlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val trackIDs: List<String> = emptyList(),
    /** Bumped when the user picks a new photo, so the image is reloaded. */
    val coverRev: Int? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("trackIDs", JSONArray(trackIDs)); coverRev?.let { put("coverRev", it) }
    }
    companion object {
        fun fromJson(o: JSONObject) = Playlist(
            id = o.getString("id"), name = o.optString("name"),
            trackIDs = o.optJSONArray("trackIDs")?.strings() ?: emptyList(),
            coverRev = if (o.has("coverRev")) o.optInt("coverRev") else null,
        )
    }
}

data class Album(val id: String, val title: String, val artist: String, val tracks: List<Track>) {
    val artTrack: Track? get() = tracks.firstOrNull { it.hasArt }
    val year: String? get() = tracks.firstNotNullOfOrNull { it.year }
}

data class Artist(val name: String, val tracks: List<Track>) {
    val id: String get() = name
    val artTrack: Track? get() = tracks.firstOrNull { it.hasArt }
}

/** One entry in the play queue. The same song can be queued twice, so entries get their own id. */
data class QItem(val track: Track, val id: String = UUID.randomUUID().toString())

fun JSONObject.optStringOrNull(k: String): String? = if (has(k) && !isNull(k)) optString(k).ifEmpty { null } else null
fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }
fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

/** "3:07" or "1:02:03". */
fun fmtTime(t: Double): String {
    if (!t.isFinite() || t < 0) return "0:00"
    val s = t.toLong()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

fun fmtBytes(n: Double): String = when {
    n >= 1e9 -> "%.1f GB".format(n / 1e9)
    n >= 1e6 -> "%.0f MB".format(n / 1e6)
    else -> "%.0f KB".format(n / 1e3)
}

/** Like iOS localizedStandardCompare: ignores case and accents, numbers in natural order. */
object Natural : Comparator<String> {
    private val collator = java.text.Collator.getInstance().apply { strength = java.text.Collator.SECONDARY }
    private val num = Regex("\\d+|\\D+")
    override fun compare(a: String, b: String): Int {
        val x = num.findAll(a).map { it.value }.toList()
        val y = num.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(x.size, y.size)) {
            val p = x[i]; val q = y[i]
            val r = if (p[0].isDigit() && q[0].isDigit()) {
                val c = p.trimStart('0').length.compareTo(q.trimStart('0').length)
                if (c != 0) c else p.trimStart('0').compareTo(q.trimStart('0'))
            } else collator.compare(p, q)
            if (r != 0) return r
        }
        return x.size.compareTo(y.size)
    }
}

fun String.containsCI(s: CharSequence): Boolean = contains(s, ignoreCase = true)
