package com.alchemia.dbmusic.core

import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import java.text.Normalizer

data class RemoteSong(
    val id: String, val title: String, val artist: String, val album: String, val duration: Double,
    val cover: String?, val file: String, val size: Long, val lrc: String?, val fav: Boolean, val playable: Boolean,
) {
    val key: String get() = ComputerLink.matchKey(title, artist)
}

data class RemotePlaylist(val id: String, val name: String, val tracks: List<String>)
data class RemoteNow(val title: String, val artist: String, val playing: Boolean, val position: Double, val duration: Double, val cover: String?)
data class RemoteTV(val id: String, val name: String, val active: Boolean, val playing: Boolean, val title: String)

sealed class LinkState {
    data object Off : LinkState()
    data object Connecting : LinkState()
    data object On : LinkState()
    data class Failed(val message: String) : LinkState()
}

data class Transfer(val label: String, val done: Int, val total: Int)

class LinkError(msg: String) : Exception(msg)

/**
 * Talks to DotBase on the computer over Wi-Fi (Settings → Phone access on the computer).
 * The phone signs in with the computer's own account (its profile name and password).
 */
object ComputerLink {
    var host by mutableStateOf(""); private set
    var account by mutableStateOf(""); private set
    var password by mutableStateOf(""); private set
    var state by mutableStateOf<LinkState>(LinkState.Off); private set
    var name by mutableStateOf("Computer"); private set
    var songs by mutableStateOf<List<RemoteSong>>(emptyList()); private set
    var tvs by mutableStateOf<List<RemoteTV>>(emptyList()); private set
    var playlists by mutableStateOf<List<RemotePlaylist>>(emptyList()); private set
    var now by mutableStateOf<RemoteNow?>(null); private set
    var transfer by mutableStateOf<Transfer?>(null); private set
    /** Set when the app is opened from the computer's QR code, so the Computer page shows up. */
    var openPage by mutableStateOf(false)

    /** Computer song id → phone song id, for songs this phone downloaded. */
    private var map = mutableMapOf<String, String>()
    private var songByID: Map<String, RemoteSong> = emptyMap()
    private var songByKey: Map<String, RemoteSong> = emptyMap()
    private var songsBySize: Map<Long, List<RemoteSong>> = emptyMap()
    private var cancelled = false
    private var syncJob: Job? = null
    /** Session from /api/login, sent as X-DBS. A cookie doesn't work here: Java's cookie store
     *  sends it as `dbs="…"` (with quotes), which DotBase 4.6.0 and older doesn't recognise. */
    @Volatile private var token = ""
    private var syncFailures = 0
    val remoteCovers = mutableMapOf<String, String>()

    fun init() {
        val p = Env.prefs
        host = p.getString("pc.host", "") ?: ""
        account = p.getString("pc.account", "") ?: ""
        password = p.getString("pc.password", "") ?: ""
        map = try { JSONObject(p.getString("pc.map", "{}")!!).let { o -> o.keys().asSequence().associateWith { o.getString(it) }.toMutableMap() } } catch (_: Exception) { mutableMapOf() }
    }

    fun updateHost(v: String) { host = v; Env.prefs.edit().putString("pc.host", v).apply() }
    fun updateAccount(v: String) { account = v; Env.prefs.edit().putString("pc.account", v).apply() }
    fun updatePassword(v: String) { password = v; Env.prefs.edit().putString("pc.password", v).apply() }
    private fun saveMap() = Env.prefs.edit().putString("pc.map", JSONObject(map as Map<*, *>).toString()).apply()

    val hasSaved: Boolean get() = host.isNotBlank() && account.isNotBlank() && password.isNotEmpty()

    fun matchKey(title: String, artist: String): String =
        Normalizer.normalize("$title\u0001$artist", Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase().trim()

    private fun applySongs(list: List<RemoteSong>) {
        songs = list
        songByID = list.associateBy { it.id }
        songByKey = list.associateBy { it.key }
        songsBySize = list.filter { it.size > 0 }.groupBy { it.size }
    }

    private fun sameFile(s: RemoteSong, t: Track): Boolean =
        s.size > 0 && s.size == t.size && s.file.substringAfterLast('.', "").lowercase() == t.id.substringAfterLast('.', "").lowercase() &&
            (s.duration <= 0 || t.duration <= 0 || Math.abs(s.duration - t.duration) < 3)

    private fun remoteSong(t: Track): RemoteSong? {
        map.entries.firstOrNull { it.value == t.id && songByID[it.key] != null }?.let { return songByID[it.key] }
        songByKey[matchKey(t.title, t.artist)]?.let { return it }
        return songsBySize[t.size]?.firstOrNull { sameFile(it, t) }
    }

    private val base: String?
        get() {
            var h = host.trim().removePrefix("http://")
            while (h.endsWith("/")) h = h.dropLast(1)
            if (h.isEmpty()) return null
            if (!h.contains(":")) h += ":8765"
            return "http://$h"
        }

    fun mediaURL(id: String): String? = base?.let { "$it/m/$id" }

    // MARK: Connect

    /** dbmusic://connect?h=192.168.1.5:8765&a=Name — from the QR code on the computer. */
    fun handle(uri: Uri) {
        if (uri.scheme?.lowercase() != "dbmusic") return
        uri.getQueryParameter("h")?.let { updateHost(it) }
        uri.getQueryParameter("a")?.takeIf { it.isNotEmpty() }?.let { a ->
            if (!a.equals(account, ignoreCase = true)) updatePassword("")
            updateAccount(a)
        }
        openPage = true
        if (hasSaved) Env.scope.launch { connect() } else state = LinkState.Off
    }

    suspend fun connectIfSaved() {
        if (!hasSaved || state == LinkState.On || state == LinkState.Connecting) return
        connect(quiet = true)
    }

    suspend fun connect(quiet: Boolean = false) {
        if (base == null) { state = LinkState.Failed(L("Type the address shown on the computer.")); return }
        if (account.isBlank() || password.isEmpty()) { state = LinkState.Failed(L("Sign in with the computer's account.")); return }
        state = LinkState.Connecting
        try {
            login()
            try {
                val j = JSONObject(String(get("/api/hello")))
                j.optString("name").takeIf { it.isNotEmpty() }?.let { name = it }
            } catch (_: Exception) {}
            loadLibrary()
            state = LinkState.On
            if (!quiet) Haptics.success()
            // The Profile page shows the computer profile's name and picture.
            Env.scope.launch { ProfileStore.refresh() }
            startSync()
            syncStats()
            syncSongs()
        } catch (e: Exception) {
            state = LinkState.Failed(describe(e))
        }
    }

    fun disconnect() {
        syncJob?.cancel(); syncJob = null
        Player.leaveRemote()
        state = LinkState.Off
        applySongs(emptyList()); playlists = emptyList(); tvs = emptyList(); now = null
        token = ""
    }

    fun signOut() { disconnect(); updatePassword(""); ProfileStore.clear() }

    /**
     * 4.3.0: on connecting, the phone and the computer swap the songs the other one lacks, both
     * ways, without asking (Settings → Sync songs with the computer). A song goes once each way:
     * one you delete on either side is not brought back. The phone keeps 1 GB free.
     */
    suspend fun syncSongs() {
        if (state != LinkState.On || transfer != null || !Env.prefs.getBoolean("autoSend", true)) return
        val p = Env.prefs
        // Phone → computer.
        val sent = p.getStringSet("pc.autoSent", emptySet())!!.toMutableSet()
        val missing = Library.tracks.filter { !it.id.startsWith("pc:") && it.id !in sent && remoteSong(it) == null }
        if (missing.isNotEmpty()) {
            send(missing)
            missing.filter { remoteSong(it) != null }.forEach { sent.add(it.id) }
            p.edit().putStringSet("pc.autoSent", sent).apply()
        }
        // Computer → phone.
        if (state != LinkState.On || transfer != null) return
        val got = p.getStringSet("pc.autoGot", emptySet())!!.toMutableSet()
        var room = Library.musicDir.usableSpace - 1_000_000_000L
        val want = mutableListOf<RemoteSong>()
        for (s in songs) {
            if (!s.playable || s.id in got || onPhone(s)) continue
            if (room - s.size <= 0) break
            room -= s.size
            want.add(s)
        }
        if (want.isEmpty()) return
        download(want)
        want.filter { onPhone(it) }.forEach { got.add(it.id) }
        p.edit().putStringSet("pc.autoGot", got).apply()
    }

    /** A signed-in GET for the Profile page (same re-login as the rest). */
    suspend fun fetch(path: String): ByteArray = get(path)

    private fun describe(e: Throwable): String = when (e) {
        is LinkError -> e.message ?: L("Couldn't connect")
        is SocketTimeoutException, is ConnectException, is UnknownHostException, is java.net.NoRouteToHostException ->
            L("Can't reach the computer. Same Wi-Fi? Phone access turned on? Firewall?")
        else -> e.message ?: L("Couldn't connect")
    }

    // MARK: HTTP

    private class Resp(val code: Int, val body: ByteArray)

    private suspend fun raw(method: String, path: String, json: Any? = null, timeout: Int = 20000, file: File? = null): Resp =
        withContext(Dispatchers.IO) {
            val b = base ?: throw LinkError(L("No address"))
            val c = URL(b + path).openConnection() as HttpURLConnection
            c.requestMethod = method
            c.connectTimeout = minOf(timeout, 8000)
            c.readTimeout = timeout
            if (token.isNotEmpty()) c.setRequestProperty("X-DBS", token)
            if (json != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(json.toString().toByteArray()) }
            } else if (file != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/octet-stream")
                c.setFixedLengthStreamingMode(file.length())
                c.outputStream.use { o -> file.inputStream().use { it.copyTo(o) } }
            }
            val code = c.responseCode
            val body = try { (if (code >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0) } catch (_: Exception) { ByteArray(0) }
            c.disconnect()
            Resp(code, body)
        }

    private suspend fun login() {
        token = ""
        val r = raw("POST", "/api/login", JSONObject().put("account", account.trim()).put("password", password).put("token", true))
        when (r.code) {
            200 -> {
                val t = try { JSONObject(String(r.body)).optString("token") } catch (_: Exception) { "" }
                token = if (t.isNotEmpty() && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) t else ""
                return
            }
            403 -> throw LinkError(L("Wrong account name or password. Use the same account as on the computer."))
            409 -> throw LinkError(L("Set a profile name and password in DotBase on the computer first."))
            429 -> throw LinkError(L("Too many wrong tries. Wait a minute."))
            else -> throw LinkError(L("This doesn't look like DotBase (or it needs the latest version)."))
        }
    }

    /** GET with one automatic re-login (the computer forgets sessions when it restarts). */
    private suspend fun get(path: String): ByteArray {
        for (attempt in 0..1) {
            val r = raw("GET", path)
            if (r.code == 401 && attempt == 0) { login(); continue }
            if (r.code != 200) throw LinkError(L("The computer said %d.").format(r.code))
            return r.body
        }
        throw LinkError(L("Not signed in"))
    }

    private suspend fun postJson(path: String, body: JSONObject, timeout: Int = 20000): Resp {
        var r = raw("POST", path, body, timeout)
        if (r.code == 401) { login(); r = raw("POST", path, body, timeout) }
        return r
    }

    private suspend fun post(path: String, body: JSONObject) { try { postJson(path, body) } catch (_: Exception) {} }

    // MARK: Downloads (SongFinder)

    suspend fun nicotine(request: JSONObject): Any? {
        if (state != LinkState.On || base == null) throw LinkError(L("Connect to the computer first."))
        val r = postJson("/api/nicotine", request, 60000)
        if (r.code == 404) throw LinkError(L("Update DotBase on the computer (4.4.0 or newer)."))
        if (r.code != 200) throw LinkError(L("The computer said %d.").format(r.code))
        val j = JSONObject(String(r.body))
        if (j.has("error") && !j.isNull("error")) throw LinkError(j.optString("error"))
        return if (j.isNull("ok")) null else j.opt("ok")
    }

    // MARK: TV

    suspend fun pairTV(rawCode: String): String? {
        val code = pairCode(rawCode)
        if (code.isEmpty()) return L("That isn't the TV's code. It looks like ABCD-EFGH.")
        if (state != LinkState.On) return L("Connect to the computer first.")
        return try {
            val r = postJson("/api/pair/offer", JSONObject().put("code", code))
            if (r.code == 200) { Haptics.success(); null }
            else try { JSONObject(String(r.body)).optString("message").takeIf { it.isNotEmpty() } } catch (_: Exception) { null }
                ?: if (r.code == 404) L("Update DotBase on the computer (3.7.1 or newer).") else L("The computer said %d.").format(r.code)
        } catch (_: Exception) { L("Can't reach the computer.") }
    }

    fun pairCode(s: String): String {
        var text = s
        try { Uri.parse(s).getQueryParameter("code")?.let { text = it } } catch (_: Exception) {}
        val allowed = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val chars = text.uppercase().filter { it in allowed }
        if (chars.length != 8) return ""
        return chars.take(4) + "-" + chars.takeLast(4)
    }

    // MARK: Library

    suspend fun loadLibrary() {
        val j = JSONObject(String(get("/api/lib")))
        val music = j.optJSONArray("music")?.objects() ?: emptyList()
        val list = music.mapNotNull { m ->
            val id = m.optStringOrNull("id") ?: return@mapNotNull null
            val title = m.optString("title")
            val file = m.optString("file")
            RemoteSong(
                id = id,
                title = title.ifEmpty { file.substringBeforeLast('.') },
                artist = m.optString("artist").ifEmpty { Library.unknownArtist },
                album = m.optString("album").ifEmpty { Library.unknownAlbum },
                duration = m.optDouble("duration", 0.0).takeIf { it.isFinite() } ?: 0.0,
                cover = m.optStringOrNull("cover"),
                file = file,
                size = m.optLong("size"),
                lrc = m.optStringOrNull("lrc"),
                fav = m.optBoolean("fav"),
                playable = file.substringAfterLast('.', "").lowercase() in Library.audioExts,
            )
        }.sortedWith(compareBy(Natural) { it.title })
        applySongs(list)
        playlists = (j.optJSONArray("playlists")?.objects() ?: emptyList()).map { p ->
            RemotePlaylist(p.opt("id")?.toString() ?: java.util.UUID.randomUUID().toString(), p.optString("name", "Playlist"),
                p.optJSONArray("tracks")?.strings() ?: emptyList())
        }
    }

    // MARK: Live sync (about once a second)

    private fun startSync() {
        syncJob?.cancel()
        syncFailures = 0
        syncJob = Env.scope.launch {
            var beats = 0
            while (isActive && state == LinkState.On) {
                syncOnce()
                // Play counts again every two minutes while connected (the first time is right after connecting).
                if (++beats % 120 == 0) syncStats()
                delay(1000)
            }
        }
    }

    // MARK: Play counts (phone + computer)

    /** This phone's own id for the computer, so it keeps one copy of our numbers and replaces it each time. */
    private val statsDevice: String
        get() = Env.prefs.getString("stats.device", null) ?: java.util.UUID.randomUUID().toString().also {
            Env.prefs.edit().putString("stats.device", it).apply()
        }

    /**
     * Sends this phone's own numbers and gets the computer's (its own, its TVs', other phones').
     * Each side keeps the other's last copy and adds it to its own, so nothing is counted twice.
     */
    suspend fun syncStats() {
        if (state != LinkState.On) return
        val mine = mutableMapOf<String, SongStat>()
        val map = mutableMapOf<String, String>()
        for (t in Library.tracks) {
            val rid = remoteID(t) ?: continue
            map[rid] = t.id
            Library.own[t.id]?.takeIf { !it.isEmpty }?.let { mine[rid] = (mine[rid] ?: SongStat()) + it }
        }
        val body = JSONObject().put("device", statsDevice).put("name", deviceName)
            .put("stats", JSONObject().apply { for ((k, v) in mine) put(k, v.toJson()) })
        val r = try { postJson("/api/stats", body) } catch (_: Exception) { return }
        // An older DotBase without /api/stats: keep the last numbers we had.
        if (r.code != 200) return
        val theirs = try { JSONObject(String(r.body)).optJSONObject("stats") } catch (_: Exception) { null } ?: return
        val out = mutableMapOf<String, PCStat>()
        for (rid in theirs.keys()) {
            val st = theirs.optJSONObject(rid)?.let { SongStat.fromJson(it) } ?: continue
            if (st.isEmpty) continue
            val song = songByID[rid]
            out[rid] = PCStat(song?.title ?: "Unknown", song?.artist ?: Library.unknownArtist, song?.album ?: Library.unknownAlbum, st)
        }
        Library.setComputerStats(out, map)
    }

    private val deviceName: String
        get() = try {
            android.provider.Settings.Global.getString(Env.ctx.contentResolver, "device_name")?.takeIf { it.isNotBlank() }
        } catch (_: Exception) { null } ?: Build.MODEL

    suspend fun syncOnce() {
        val p = Player
        val cur = p.current
        val body = JSONObject()
            .put("active", p.remoteDevice == null && cur != null)
            .put("device", deviceName)
            .put("playing", p.remoteDevice == null && p.isPlaying)
            .put("position", if (p.remoteDevice == null) p.currentPosition else 0.0)
            .put("duration", Clock.duration)
        if (cur != null) {
            body.put("title", cur.title).put("artist", cur.artist).put("album", cur.album)
            remoteID(cur)?.let { body.put("pcId", it) }
        }
        val r = try { raw("POST", "/api/sync", body, 4000) } catch (_: Exception) {
            syncFailures++
            if (syncFailures >= 5 && p.remoteDevice != null) { p.leaveRemote(); Library.say(L("Lost the computer")) }
            return
        }
        if (r.code == 401) { try { login() } catch (_: Exception) {}; return }
        if (r.code != 200) return
        val j = try { JSONObject(String(r.body)) } catch (_: Exception) { return }
        syncFailures = 0
        applyNow(j.optJSONObject("now"))
        val seen = (j.optJSONArray("tvs")?.objects() ?: emptyList()).mapNotNull { t ->
            val id = t.optStringOrNull("id") ?: return@mapNotNull null
            RemoteTV(id, t.optString("name", "TV"), t.optBoolean("active"), t.optBoolean("playing"), t.optString("title"))
        }
        if (seen != tvs) tvs = seen
        for (c in j.optJSONArray("cmds")?.strings() ?: emptyList()) run(c)
    }

    private suspend fun run(c: String) {
        val p = Player
        if (c == "handoff") { playOnComputer(); return }
        if (c.startsWith("takeover:")) {
            val parts = c.split(":")
            if (parts.size >= 3) takeOver(parts[1], parts[2].toDoubleOrNull() ?: 0.0)
            return
        }
        if (c == "follow") { p.enterRemote(name); now?.let { mirror(it) }; return }
        if (p.remoteDevice != null) return
        when (c) {
            "toggle" -> p.toggle()
            "play" -> p.play()
            "pause" -> p.pause()
            "next" -> p.next()
            "prev" -> p.previous()
            else -> if (c.startsWith("seek:")) c.drop(5).toDoubleOrNull()?.let { p.seek(it) }
        }
    }

    private fun applyNow(n: JSONObject?) {
        if (n == null) { if (now != null) now = null; return }
        val v = RemoteNow(n.optString("title"), n.optString("artist"), n.optBoolean("playing"),
            n.optDouble("position", 0.0), n.optDouble("duration", 0.0), n.optStringOrNull("cover"))
        if (v != now) now = v
        mirror(v)
    }

    private fun mirror(v: RemoteNow) {
        val p = Player
        if (p.remoteDevice == null || v.title.isEmpty()) return
        val k = matchKey(v.title, v.artist)
        val rs = songByKey[k]
        val track: Track = if (rs != null) {
            localID(rs)?.let { Library.track(it) } ?: run {
                val id = "pc:" + rs.id
                rs.cover?.let { remoteCovers[id] = it }
                Track(id, rs.title, rs.artist, rs.album, duration = rs.duration, hasArt = rs.cover != null, size = rs.size, mtime = 0.0, added = 0.0)
            }
        } else {
            val id = "pc:$k"
            v.cover?.let { remoteCovers[id] = it }
            Track(id, v.title, v.artist, "", duration = v.duration, hasArt = v.cover != null, size = 0, mtime = 0.0, added = 0.0)
        }
        p.applyRemote(track, v.playing, v.position, v.duration)
    }

    /** Cover for a computer-only song shown on the phone. */
    suspend fun coverImage(trackID: String): ImageBitmap? {
        val cid = remoteCovers[trackID] ?: return null
        return image(cid, 700)
    }

    suspend fun image(id: String, max: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            val r = raw("GET", "/m/$id")
            if (r.code != 200) return@withContext null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(r.body, 0, r.body.size, o)
            var s = 1
            while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= max) s *= 2
            BitmapFactory.decodeByteArray(r.body, 0, r.body.size, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
        } catch (_: Exception) { null }
    }

    fun command(c: String) {
        Haptics.medium()
        Env.scope.launch { post("/api/cmd", JSONObject().put("cmd", c)) }
    }

    // MARK: What is where

    fun localID(s: RemoteSong): String? {
        map[s.id]?.let { if (Library.track(it) != null) return it }
        Library.tracks.firstOrNull { sameFile(s, it) }?.let { return it.id }
        return Library.tracks.firstOrNull { matchKey(it.title, it.artist) == s.key }?.id
    }

    fun onPhone(s: RemoteSong) = localID(s) != null

    val missingOnPhone: List<RemoteSong>
        get() {
            val keys = Library.tracks.map { matchKey(it.title, it.artist) }.toSet()
            val bySize = Library.tracks.groupBy { it.size }
            return songs.filter { s ->
                s.playable && map[s.id]?.let { Library.track(it) } == null && s.key !in keys &&
                    (bySize[s.size] ?: emptyList()).none { sameFile(s, it) }
            }
        }

    val missingOnComputer: List<Track> get() = Library.tracks.filter { remoteSong(it) == null }

    fun cancel() { cancelled = true }

    // MARK: Computer → phone

    /** Downloads songs (and their .lrc lyrics) into Music/From Computer/Artist/Album/. */
    suspend fun download(list: List<RemoteSong>): String? {
        val todo = list.filter { it.playable && !onPhone(it) }
        if (todo.isEmpty() || transfer != null) {
            if (todo.isEmpty()) Library.say(L("Already on this phone"))
            return null
        }
        var why: String? = null
        cancelled = false
        transfer = Transfer(L("Copying to phone"), 0, todo.size)
        var failed = 0
        var done = 0
        for (s in todo) {
            if (cancelled) break
            val dir = File(File(File(Library.musicDir, "From Computer"), Library.safe(s.artist)), Library.safe(s.album))
            val dest = File(dir, Library.safe(s.file.ifEmpty { s.title + ".mp3" }))
            try {
                dir.mkdirs()
                if (!dest.exists()) fetch(s.id, dest)
                s.lrc?.let { l ->
                    val ld = File(dir, dest.nameWithoutExtension + ".lrc")
                    if (!ld.exists()) try { fetch(l, ld) } catch (_: Exception) {}
                }
                map[s.id] = dest.absolutePath
                saveMap()
            } catch (e: Exception) {
                failed++
                why = describe(e)
            }
            done++
            transfer = transfer?.copy(done = done)
        }
        Library.refresh()
        val got = done - failed
        transfer = null
        Haptics.success()
        Library.say(if (failed > 0) L("%d copied, %d failed").format(got, failed) else if (got == 1) L("1 song copied") else L("%d songs copied").format(got))
        return why
    }

    private suspend fun fetch(id: String, dest: File) = withContext(Dispatchers.IO) {
        val b = base ?: throw LinkError(L("No address"))
        for (attempt in 0..1) {
            val c = URL("$b/m/$id").openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 60000
            if (token.isNotEmpty()) c.setRequestProperty("X-DBS", token)
            val code = c.responseCode
            if (code == 401 && attempt == 0) { c.disconnect(); login(); continue }
            if (code != 200) { c.disconnect(); throw LinkError("HTTP $code") }
            val tmp = File(dest.path + ".part")
            c.inputStream.use { i -> FileOutputStream(tmp).use { i.copyTo(it) } }
            c.disconnect()
            if (!tmp.renameTo(dest)) throw LinkError(L("Couldn't save the file"))
            return@withContext
        }
    }

    suspend fun importPlaylist(p: RemotePlaylist) {
        val list = p.tracks.mapNotNull { songByID[it] }
        download(list)
        val ids = list.mapNotNull { localID(it) }
        Library.upsertPlaylist(p.name, ids)
        Library.say("“${p.name}” · " + L("%d songs").format(ids.size))
    }

    suspend fun importFavorites() {
        val favs = songs.filter { it.fav }
        download(favs)
        val ids = favs.mapNotNull { localID(it) }
        Library.addFavorites(ids)
        Library.say(L("%d favorites").format(ids.size))
    }

    // MARK: Hand playback over

    fun remoteID(t: Track): String? = remoteSong(t)?.id

    private suspend fun ensureOnComputer(t: Track): String? {
        remoteID(t)?.let { return it }
        try { loadLibrary() } catch (_: Exception) {}
        remoteID(t)?.let { return it }
        if (transfer != null) { Library.say(L("Still copying songs. Try again when it's done.")); return null }
        val why = send(listOf(t))
        remoteID(t)?.let { return it }
        Library.say(why ?: L("The computer didn't add the song to its library"))
        return null
    }

    suspend fun playOnTV(tv: RemoteTV) {
        val p = Player
        val cur = p.current ?: run { Library.say(L("Play a song first")); return }
        val id = if (cur.id.startsWith("pc:")) {
            songByKey[matchKey(cur.title, cur.artist)]?.id ?: run { Library.say(L("Couldn't find that song on the computer")); return }
        } else ensureOnComputer(cur) ?: return
        val pos = String.format(java.util.Locale.US, "%.1f", maxOf(0.0, p.currentPosition))
        if (!tvCommand(tv, "takeover:$id:$pos")) return
        if (p.remoteDevice != null) post("/api/cmd", JSONObject().put("cmd", "pause")) else p.pause()
        Haptics.success()
        Library.say(L("Playing on %s").format(tv.name))
    }

    suspend fun tvCommand(tv: RemoteTV, cmd: String): Boolean {
        try { if (postJson("/api/tv/cmd", JSONObject().put("id", tv.id).put("cmd", cmd)).code == 200) return true } catch (_: Exception) {}
        Library.say(L("%s doesn't answer").format(tv.name))
        return false
    }

    /** Plays the phone's song (and its Up Next) on the computer from the same second, then pauses here. */
    suspend fun playOnComputer(list: List<Track>? = null, position: Double? = null) {
        if (state != LinkState.On && hasSaved) connect()
        if (state != LinkState.On) { Library.say(L("Connect to the computer first")); return }
        val p = Player
        val tracks = list ?: (listOfNotNull(p.current) + p.upNext.map { it.track })
        val cur = tracks.firstOrNull() ?: return
        if (cur.id.startsWith("pc:")) return
        val pos = position ?: p.currentPosition
        val first = ensureOnComputer(cur) ?: return
        val ids = listOf(first) + tracks.drop(1).take(200).mapNotNull { remoteID(it) }
        val ok = try { postJson("/api/play", JSONObject().put("ids", JSONArray(ids)).put("position", pos)).code == 200 } catch (_: Exception) { false }
        if (ok) {
            p.enterRemote(name)
            Haptics.success()
            Library.say(L("Playing on %s").format(name))
            syncOnce()
        } else Library.say(L("The computer couldn't play it"))
    }

    private suspend fun takeOver(id: String, pos: Double) {
        if (songByID[id] == null) try { loadLibrary() } catch (_: Exception) {}
        val rs = songByID[id] ?: run {
            post("/api/cmd", JSONObject().put("cmd", "play"))
            Library.say(L("Couldn't find that song on the computer")); return
        }
        val t = ensureOnPhone(rs) ?: run { post("/api/cmd", JSONObject().put("cmd", "play")); return }
        val p = Player
        p.leaveRemote()
        p.play(listOf(t), 0, false)
        if (pos > 1) p.seek(pos)
        Haptics.success()
        Library.say(L("Playing on this phone"))
    }

    private suspend fun ensureOnPhone(s: RemoteSong): Track? {
        localID(s)?.let { Library.track(it) }?.let { return it }
        if (!s.playable) { Library.say(L("This phone can't play .%s files").format(s.file.substringAfterLast('.', "").lowercase())); return null }
        if (transfer != null) { Library.say(L("Still copying songs. Try again when it's done.")); return null }
        val why = download(listOf(s))
        localID(s)?.let { Library.track(it) }?.let { return it }
        Library.say(why ?: L("Couldn't copy the song to the phone"))
        return null
    }

    suspend fun playHere() {
        val n = now ?: return
        val k = matchKey(n.title, n.artist)
        if (songByKey[k] == null) try { loadLibrary() } catch (_: Exception) {}
        val rs = songByKey[k] ?: run { Library.say(L("Couldn't find that song on the computer")); return }
        val t = ensureOnPhone(rs) ?: return
        val pos = now?.position ?: n.position
        post("/api/cmd", JSONObject().put("cmd", "pause"))
        val p = Player
        p.leaveRemote()
        p.play(listOf(t), 0, false)
        if (pos > 1) p.seek(pos)
        Haptics.success()
        Library.say(L("Playing on this phone"))
        syncOnce()
    }

    // MARK: Phone → computer

    /** Copies a song to a temporary file when it isn't a plain file we can read. */
    private suspend fun readable(t: Track): File? = withContext(Dispatchers.IO) {
        val f = File(t.id)
        if (f.canRead()) return@withContext f
        val u = t.uri ?: return@withContext null
        try {
            val tmp = File(Env.ctx.cacheDir, "send-" + f.name)
            Env.ctx.contentResolver.openInputStream(Uri.parse(u))?.use { i -> FileOutputStream(tmp).use { i.copyTo(it) } }
            tmp
        } catch (_: Exception) { null }
    }

    /** Sends songs (and their .lrc lyrics) to the computer's Music/From iPhone/ folder. */
    suspend fun send(tracks: List<Track>): String? {
        if (tracks.isEmpty() || transfer != null) {
            if (tracks.isEmpty()) Library.say(L("The computer already has them"))
            return null
        }
        cancelled = false
        transfer = Transfer(L("Sending to %s").format(name), 0, tracks.size)
        var failed = 0
        var done = 0
        var why: String? = null
        try { get("/api/hello") } catch (_: Exception) {}
        for (t in tracks) {
            if (cancelled) break
            val dir = Library.safe(t.displayAlbumArtist) + "/" + Library.safe(t.album)
            try {
                val src = readable(t) ?: throw LinkError(L("Can't read the file"))
                upload(src, File(t.id).name, dir)?.let { map[it] = t.id; saveMap() }
                if (src.path.startsWith(Env.ctx.cacheDir.path)) src.delete()
                val lrc = File(File(t.id).parentFile, File(t.id).nameWithoutExtension + ".lrc")
                if (lrc.canRead()) try { upload(lrc, lrc.name, dir) } catch (_: Exception) {}
            } catch (e: Exception) {
                failed++
                why = describe(e)
            }
            done++
            transfer = transfer?.copy(done = done)
        }
        val sent = done - failed
        transfer = null
        try { loadLibrary() } catch (_: Exception) {}
        Haptics.success()
        Library.say(if (failed > 0) L("%d sent, %d failed").format(sent, failed) else if (sent == 1) L("1 song sent") else L("%d songs sent").format(sent))
        return why
    }

    private suspend fun upload(file: File, name: String, dir: String): String? {
        fun q(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        val path = "/api/upload?name=${q(name)}&dir=${q(dir)}"
        for (attempt in 0..1) {
            val r = raw("POST", path, null, 600000, file)
            if (r.code == 401 && attempt == 0) { login(); continue }
            if (r.code != 200) throw LinkError(if (r.code == 400) L("The computer doesn't take .%s files").format(file.extension.lowercase()) else L("The computer said %d.").format(r.code))
            return try { JSONObject(String(r.body)).optStringOrNull("id") } catch (_: Exception) { null }
        }
        throw LinkError(L("Not signed in"))
    }
}
