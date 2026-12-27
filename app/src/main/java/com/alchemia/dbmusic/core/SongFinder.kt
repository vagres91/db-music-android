package com.alchemia.dbmusic.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class FoundSong(val id: String, val name: String, val detail: String, val place: String)
data class FoundAlbum(val id: String, val name: String, val detail: String, val place: String)

enum class FindKind(val raw: String) {
    ALL("all"), SONGS("songs"), ALBUMS("albums");
    val title: String get() = L(when (this) { ALL -> "All"; SONGS -> "Songs"; ALBUMS -> "Albums" })
}

data class RemoteDownload(
    val id: String, val origin: String, val name: String, val status: String, val size: Double, val done: Double,
    val speed: Double, val queue: Int, val others: Int, val album: String, val song: String?,
) {
    val finished get() = status == "Finished"
    val loading get() = status == "Transferring"
    val problem get() = !finished && !loading && status != "Queued" && status != "Getting status"
    val progress: Double get() = if (size > 0) minOf(1.0, done / size) else 0.0

    val text: String
        get() = when (status) {
            "Finished" -> if (song == "phone") L("On this phone") else if (song == null) L("Downloaded, then moved or deleted") else L("On the computer")
            "Transferring" -> {
                val rate = if (speed > 0) " · " + fmtBytes(speed) + "/s" else ""
                L("%d%% of %s").format((progress * 100).toInt(), fmtBytes(size)) + rate
            }
            "Getting status" -> L("Starting…")
            "Queued" -> if (queue > 0) L("Waiting, number %d in the sender's line").format(queue) else L("Waiting for the sender")
            else -> (problems[status]?.let { L(it) } ?: (L("The sender said: ") + status)) + if (others > 0) L(". Trying another person…") else ""
        }

    companion object {
        val problems = mapOf(
            "User logged off" to "The sender went offline",
            "Connection timeout" to "Can't reach the sender",
            "Connection closed" to "The connection to the sender was lost",
            "Banned" to "The sender refused",
            "Cancelled" to "The sender stopped it",
            "File not shared." to "The sender doesn't have this file any more",
            "File read error." to "The sender can't read this file",
            "Pending shutdown." to "The sender is closing their app",
            "Download folder error" to "The computer can't save it. Is the disk full?",
            "Local file error" to "The computer can't save it. Is the disk full?",
        )
    }
}

/** Songs that aren't on the phone: DotBase on the computer finds lossless copies and downloads them. */
object SongFinder {
    var query by mutableStateOf(""); private set
    var found by mutableStateOf<List<FoundSong>>(emptyList()); private set
    var albums by mutableStateOf<List<FoundAlbum>>(emptyList()); private set
    /** For a search like "ferdi tayfur": each of the artist's songs once, most shared first (DotBase 4.6.2+). */
    var artistSongs by mutableStateOf<List<FoundSong>>(emptyList()); private set
    var albumFirst by mutableStateOf(false); private set
    var listing by mutableStateOf<Set<String>>(emptySet()); private set
    var partial by mutableStateOf<Set<String>>(emptySet()); private set
    var picked by mutableStateOf(""); private set
    var kind by mutableStateOf(FindKind.entries.firstOrNull { it.raw == Env.prefs.getString("find.kind", "") } ?: FindKind.ALL); private set
    var everything by mutableStateOf(Env.prefs.getBoolean("find.everything", false)); private set
    var lossy by mutableStateOf(0); private set
    var searched by mutableStateOf(false); private set
    var downloads by mutableStateOf<List<RemoteDownload>>(emptyList()); private set
    /** signed_out, refused, connecting, online, offline, elsewhere ("" = not known yet) */
    var account by mutableStateOf(""); private set
    var error by mutableStateOf(""); private set

    private var search: Int? = null
    private var fresh = false
    private val wanted = mutableMapOf<String, Int>()
    private val wantedAlbums = mutableMapOf<String, Int>()
    private var loop: Job? = null
    private var viewers = 0

    fun chooseKind(k: FindKind) { kind = k; Env.prefs.edit().putString("find.kind", k.raw).apply() }
    fun chooseEverything(v: Boolean) {
        everything = v
        Env.prefs.edit().putBoolean("find.everything", v).apply()
        fresh = true
        start()
    }

    val current: RemoteDownload? get() = downloads.lastOrNull { d -> d.album.isEmpty() && (found.any { it.id == d.origin || it.id == d.id } || artistSongs.any { it.id == d.origin || it.id == d.id }) }

    /** The download of a found song, if it was started. */
    fun downloadOf(f: FoundSong): RemoteDownload? = downloads.lastOrNull { it.origin == f.id || it.id == f.id }
    val currentAlbum: List<RemoteDownload> get() = if (picked.isEmpty()) emptyList() else downloads.filter { it.album == picked }

    val groups: List<List<RemoteDownload>>
        get() {
            val order = mutableListOf<String>()
            val by = LinkedHashMap<String, MutableList<RemoteDownload>>()
            for (d in downloads) {
                val k = if (d.album.isEmpty()) "s:" + d.id else "a:" + d.album
                if (k !in by) order.add(k)
                by.getOrPut(k) { mutableListOf() }.add(d)
            }
            return order.reversed().mapNotNull { by[it] }
        }

    /** The phone downloads by itself (Soulseek account in Settings), or through DotBase on the computer. */
    val local: Boolean get() = Slsk.enabled
    val ready: Boolean get() = local || ComputerLink.state == LinkState.On

    private suspend fun ask(request: JSONObject): Any? = if (local) Slsk.handle(request) else ComputerLink.nicotine(request)

    fun appear() { viewers++; start() }
    fun disappear() { viewers = maxOf(0, viewers - 1) }

    fun find(text: String) {
        query = text; found = emptyList(); albums = emptyList(); artistSongs = emptyList(); picked = ""; lossy = 0; searched = false; search = null; error = ""
        start()
    }

    fun download(f: FoundSong) { val s = search ?: return; wanted[f.id] = 0; run(JSONObject().put("op", "download").put("search", s).put("id", f.id)) }
    fun downloadWhole(f: FoundSong) { val s = search ?: return; run(JSONObject().put("op", "download").put("search", s).put("id", f.id).put("whole", true), album = true) }
    fun download(a: FoundAlbum) { val s = search ?: return; run(JSONObject().put("op", "download").put("search", s).put("album", a.id), album = true) }
    fun retryAlbum(album: String) = run(JSONObject().put("op", "retry").put("album", album))
    fun removeAlbum(album: String) { wantedAlbums.remove(album); run(JSONObject().put("op", "remove").put("album", album)) }
    fun retry(d: RemoteDownload) { wanted[d.origin] = 0; run(JSONObject().put("op", "retry").put("id", d.id)) }
    fun remove(d: RemoteDownload) { wanted.remove(d.origin); run(JSONObject().put("op", "remove").put("id", d.id)) }
    fun reconnect() = run(JSONObject().put("op", "connect"))

    private fun run(request: JSONObject, album: Boolean = false) {
        Haptics.medium()
        Env.scope.launch {
            try {
                val answer = ask(request)
                if (album && answer is String && answer.isNotEmpty()) { picked = answer; wantedAlbums[answer] = 0 }
            } catch (e: Exception) { Library.say(e.message ?: "") }
            start()
        }
    }

    private fun start() {
        if (loop?.isActive == true) return
        loop = Env.scope.launch {
            while (viewers > 0 || wanted.isNotEmpty() || wantedAlbums.isNotEmpty()) {
                if (!ready) break
                step()
                delay(1000)
            }
        }
    }

    private suspend fun step() {
        try {
            val s = ask(JSONObject().put("op", "state")) as? JSONObject ?: return
            account = s.optString("state")
            downloads = (s.optJSONArray("downloads")?.objects() ?: emptyList()).mapNotNull { parseDownload(it) }
            listing = s.optJSONArray("listing")?.strings()?.toSet() ?: emptySet()
            partial = s.optJSONArray("partial")?.strings()?.toSet() ?: emptySet()
            if (account == "online" && query.isNotEmpty() && (!searched || fresh)) look()
            error = ""
        } catch (e: Exception) { error = e.message ?: "" }
        copyFinished()
    }

    private suspend fun look() {
        val q = query
        val s = search
        if (s == null) {
            val id = (ask(JSONObject().put("op", "search").put("text", q)) as? Number)?.toInt()
            if (q == query) search = id
            return
        }
        val all = everything
        fresh = false
        val r = ask(JSONObject().put("op", "results").put("search", s).put("everything", all)) as? JSONObject ?: return
        if (q != query || all != everything) return
        found = (r.optJSONArray("found")?.objects() ?: emptyList()).mapNotNull { parseSong(it) }
        albums = (r.optJSONArray("albums")?.objects() ?: emptyList()).mapNotNull { parseAlbum(it) }
        artistSongs = (r.optJSONArray("songs")?.objects() ?: emptyList()).mapNotNull { parseSong(it) }
        albumFirst = r.optString("first") == "album"
        lossy = r.optInt("lossy")
        searched = r.optBoolean("done")
    }

    private suspend fun copyFinished() {
        if (local) {
            // The songs are already on the phone.
            val listed = downloads.map { it.origin }.toSet()
            for (id in wanted.keys.toList()) if (id !in listed || downloads.any { it.origin == id && it.finished }) wanted.remove(id)
            for (n in wantedAlbums.keys.toList()) if (downloads.none { it.album == n && !it.finished } && n !in listing) wantedAlbums.remove(n)
            return
        }
        val link = ComputerLink
        val listed = downloads.map { it.origin }.toSet()
        for ((id, missed) in wanted.toMap()) { if (id in listed) wanted[id] = 0 else if (missed < 5) wanted[id] = missed + 1 else wanted.remove(id) }
        val albumsHere = downloads.map { it.album }.toSet()
        for ((n, missed) in wantedAlbums.toMap()) {
            if (n in albumsHere || n in listing) wantedAlbums[n] = 0 else if (missed < 5) wantedAlbums[n] = missed + 1 else wantedAlbums.remove(n)
        }
        val albumSongs = downloads.filter { it.finished && it.album.isNotEmpty() && wantedAlbums.containsKey(it.album) }
        val ready = downloads.filter { it.finished && wanted.containsKey(it.origin) }
        if ((ready.isEmpty() && albumSongs.isEmpty()) || link.transfer != null) return
        try { link.loadLibrary() } catch (_: Exception) {}
        for (d in ready) {
            val id = d.song ?: run { wanted.remove(d.origin); null } ?: continue
            val s = link.songs.firstOrNull { it.id == id } ?: continue
            wanted.remove(d.origin)
            link.download(listOf(s))
        }
        val songs = albumSongs.mapNotNull { d -> link.songs.firstOrNull { it.id == d.song } }.filter { !link.onPhone(it) }
        if (songs.isNotEmpty()) link.download(songs)
        for (n in albumSongs.map { it.album }.toSet()) {
            val all = downloads.filter { it.album == n }
            val here = all.all { d -> d.finished && link.songs.firstOrNull { it.id == d.song }?.let { link.onPhone(it) } == true }
            if (here && n !in listing) wantedAlbums.remove(n)
        }
    }

    private fun clean(s: String): String {
        val t = s.replace(Regex("^\\d{1,3}\\s*[-._ ]\\s*"), "")
        return t.ifEmpty { s }
    }

    private fun quality(j: JSONObject): List<String> {
        val detail = mutableListOf(j.optString("ext").uppercase())
        val bits = j.optInt("bits"); val rate = j.optDouble("rate", 0.0) / 1000; val kbps = j.optInt("bitrate")
        if (j.has("lossless") && !j.optBoolean("lossless", true)) {
            if (kbps > 0) detail.add("$kbps kbps")
        } else if (rate > 0) {
            val r = Math.round(rate * 10) / 10.0
            val khz = (if (r == Math.floor(r)) r.toInt().toString() else r.toString()) + " kHz"
            detail.add(if (bits > 0) "$bits-bit / $khz" else khz)
        }
        return detail
    }

    private fun wait(j: JSONObject): String {
        val q = j.optInt("queue")
        return if (j.optBoolean("free")) L("Ready to send") else if (q > 0) L("%d waiting").format(q) else L("Busy")
    }

    private fun parseAlbum(j: JSONObject): FoundAlbum? {
        val id = j.optStringOrNull("id") ?: return null
        val name = j.optStringOrNull("name") ?: return null
        val detail = mutableListOf(L("%d songs").format(j.optInt("songs"))) + quality(j) + fmtBytes(j.optDouble("size", 0.0))
        val d = if (j.optDouble("duration", 0.0) > 0) detail + fmtTime(j.optDouble("duration")) else detail
        val folder = j.optString("folder")
        return FoundAlbum(id, name, d.joinToString(" · "), if (folder.isEmpty()) wait(j) else wait(j) + " · " + folder)
    }

    private fun parseSong(j: JSONObject): FoundSong? {
        val id = j.optStringOrNull("id") ?: return null
        val name = j.optStringOrNull("name") ?: return null
        var detail = quality(j) + fmtBytes(j.optDouble("size", 0.0))
        if (j.optDouble("duration", 0.0) > 0) detail = detail + fmtTime(j.optDouble("duration"))
        val folder = j.optString("folder")
        return FoundSong(id, clean(name), detail.joinToString(" · "), if (folder.isEmpty()) wait(j) else wait(j) + " · " + folder)
    }

    private fun parseDownload(j: JSONObject): RemoteDownload? {
        val id = j.optStringOrNull("id") ?: return null
        val name = j.optStringOrNull("name") ?: return null
        return RemoteDownload(id, j.optStringOrNull("origin") ?: id, clean(name.substringBeforeLast('.')),
            j.optStringOrNull("status") ?: "Queued", j.optDouble("size", 0.0), j.optDouble("done", 0.0), j.optDouble("speed", 0.0),
            j.optInt("queue"), j.optInt("others"), j.optString("album"), j.optStringOrNull("song"))
    }

    @Suppress("unused") private fun unused(a: JSONArray) = a
}
