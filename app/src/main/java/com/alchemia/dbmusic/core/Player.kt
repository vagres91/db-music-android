package com.alchemia.dbmusic.core

import android.content.ComponentName
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.alchemia.dbmusic.Env
import com.alchemia.dbmusic.L
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import androidx.media3.common.Player as MPlayer

/** Equalizer settings — same 10 bands and presets as desktop DotBase. */
data class EQState(val on: Boolean = false, val preset: String = "Flat", val gains: List<Float> = List(10) { 0f }) {
    companion object {
        val bands = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val presets: List<Pair<String, List<Float>>> = listOf(
            "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Bass boost" to listOf(6f, 5f, 4f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Treble boost" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 2f, 4f, 5f, 6f),
            "Vocal" to listOf(-2f, -2f, -1f, 1f, 3f, 4f, 3f, 1f, 0f, -1f),
            "Rock" to listOf(5f, 4f, 2f, -1f, -2f, -1f, 2f, 4f, 5f, 5f),
            "Pop" to listOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
            "Electronic" to listOf(5f, 4f, 1f, 0f, -2f, 2f, 1f, 2f, 4f, 5f),
            "Hip-Hop" to listOf(5f, 4f, 2f, 3f, -1f, -1f, 1f, -1f, 2f, 3f),
            "Acoustic" to listOf(4f, 4f, 3f, 1f, 1f, 1f, 3f, 3f, 3f, 2f),
            "Loudness" to listOf(6f, 4f, 0f, 0f, -1f, 0f, -1f, 0f, 4f, 2f),
        )
    }
}

/** Sleep timer: a time, or the end of the current song. */
sealed class SleepMode {
    data class At(val endMs: Long) : SleepMode()
    data object EndOfSong : SleepMode()
}

/** Playback position lives in its own object so lists don't redraw four times a second. */
object Clock {
    var time by mutableDoubleStateOf(0.0)
    var duration by mutableDoubleStateOf(0.0)
    /** "12m", "40s", "Song" or "" — shown next to the moon button. */
    var sleepLabel by mutableStateOf("")
}

enum class RepeatMode { OFF, ALL, ONE }

/** The notification, lock screen and headphone buttons go through here, into our own queue. */
class SessionPlayer(p: ExoPlayer) : ForwardingPlayer(p) {
    override fun getAvailableCommands(): MPlayer.Commands = super.getAvailableCommands().buildUpon()
        .add(MPlayer.COMMAND_SEEK_TO_NEXT).add(MPlayer.COMMAND_SEEK_TO_PREVIOUS)
        .add(MPlayer.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).add(MPlayer.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM).build()
    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)
    override fun seekToNext() = Player.next()
    override fun seekToNextMediaItem() = Player.next()
    override fun seekToPrevious() = Player.previous()
    override fun seekToPreviousMediaItem() = Player.previous(force = true)
    override fun play() = Player.play()
    override fun pause() = Player.pause()
    override fun setPlayWhenReady(playWhenReady: Boolean) { if (playWhenReady) Player.play() else Player.pause() }
    override fun seekTo(positionMs: Long) = Player.seek(positionMs / 1000.0)
}

object Player {
    var queue by mutableStateOf<List<QItem>>(emptyList()); private set
    var index by mutableIntStateOf(0); private set
    var isPlaying by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeatMode by mutableStateOf(RepeatMode.OFF); private set
    var lyrics by mutableStateOf<List<LyricLine>?>(null); private set
    var eq by mutableStateOf(EQState()); private set
    var sleep by mutableStateOf<SleepMode?>(null); private set
    var outputName by mutableStateOf("Phone"); private set
    /** "phone", "bluetooth", "headphones", "speaker" */
    var outputKind by mutableStateOf("phone"); private set
    /** Set while the music plays on the computer: this phone only shows it and sends the buttons there. */
    var remoteDevice by mutableStateOf<String?>(null); private set
    var showFull by mutableStateOf(false)

    val current: Track? get() = queue.getOrNull(index)?.track

    /** A song was renamed (4.3.0): the queue shows the new name. */
    fun renamed(t: Track) { queue = queue.map { if (it.track.id == t.id) it.copy(track = t) else it } }
    val upNext: List<QItem> get() = if (index in queue.indices) queue.subList(index + 1, queue.size) else emptyList()

    lateinit var exo: ExoPlayer; private set
    private var original = listOf<Track>()
    /** The list was the whole library: shuffle then also takes in songs imported since (4.3.1). */
    private var allSongs = false
    /** Goes up each time shuffle changes the order, so Up Next is drawn again from the top (4.3.1). */
    var order by mutableIntStateOf(0); private set
    private var loadedId: String? = null
    private var remoteSongID: String? = null
    private var counted = false
    private var lastSave = 0L
    private var equalizer: Equalizer? = null
    private var controller: ListenableFuture<MediaController>? = null
    private var lyricsJob: Job? = null

    fun init(ctx: Context) {
        exo = ExoPlayer.Builder(ctx)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        exo.addListener(object : MPlayer.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == MPlayer.STATE_ENDED && remoteDevice == null && loadedId != null && exo.playWhenReady) ended()
                if (state == MPlayer.STATE_READY && exo.duration > 0) Clock.duration = exo.duration / 1000.0
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // Headphones unplugged, a call, another app took the sound…
                if (remoteDevice == null && loadedId != null && isPlaying != playWhenReady) {
                    if (!playWhenReady) Clock.time = exo.currentPosition / 1000.0
                    isPlaying = playWhenReady
                    saveState()
                }
            }
            override fun onAudioSessionIdChanged(audioSessionId: Int) { setupEQ(audioSessionId) }
            override fun onPlayerError(error: PlaybackException) {
                current?.let { Library.say(L("Can't play “%s”").format(it.title)) }
                isPlaying = false
                loadedId = null
            }
        })
        eq = loadEQ()
        setupEQ(exo.audioSessionId)
        watchOutput(ctx)
        Env.scope.launch {
            while (true) { tick(); delay(250) }
        }
        restore()
        // Binding the service keeps the music going with the app in the background.
        controller = MediaController.Builder(ctx, SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))).buildAsync()
    }

    val currentPosition: Double
        get() = if (loadedId != null && loadedId == current?.id) exo.currentPosition / 1000.0 else Clock.time

    // MARK: Start playing

    /** shuffled: null keeps the current shuffle setting. */
    fun play(list: List<Track>, start: Int = 0, shuffled: Boolean? = null) {
        if (list.isEmpty()) return
        val s = start.coerceIn(0, list.size - 1)
        if (remoteDevice != null) {
            // Like Spotify Connect: picking a song while the computer is playing plays it there.
            val order = list.drop(s) + list.take(s)
            // 4.3.4: Up Next shows the list the computer now plays.
            original = list
            queue = order.map { QItem(it) }
            index = 0
            Env.scope.launch { ComputerLink.playOnComputer(order, 0.0) }
            return
        }
        original = list
        allSongs = list.map { it.id }.toSet() == Library.tracks.map { it.id }.toSet()
        shuffle = shuffled ?: shuffle
        if (shuffle) {
            val rest = list.map { QItem(it) }.toMutableList()
            val first = rest.removeAt(s)
            rest.shuffle()
            queue = listOf(first) + rest
            index = 0
        } else {
            queue = list.map { QItem(it) }
            index = s
        }
        load(autoplay = true)
    }

    fun shuffleAll(list: List<Track>) {
        if (list.isEmpty()) return
        play(list, list.indices.random(), shuffled = true)
    }

    private fun load(autoplay: Boolean, start: Double = 0.0) {
        val t = current
        if (t == null || t.id.startsWith("pc:")) {
            exo.stop(); exo.clearMediaItems()
            loadedId = null
            isPlaying = false
            Clock.time = 0.0; Clock.duration = t?.duration ?: 0.0
            lyrics = null
            saveState()
            return
        }
        val md = MediaMetadata.Builder().setTitle(t.title).setArtist(t.artist).setAlbumTitle(t.album).setAlbumArtist(t.displayAlbumArtist)
        try { Library.artFile(t)?.takeIf { it.exists() }?.let { md.setArtworkData(it.readBytes(), MediaMetadata.PICTURE_TYPE_FRONT_COVER) } } catch (_: Exception) {}
        val item = MediaItem.Builder().setUri(Library.uri(t)).setMediaId(t.id).setMediaMetadata(md.build()).build()
        exo.setMediaItem(item, (start * 1000).toLong())
        exo.prepare()
        loadedId = t.id
        Clock.duration = t.duration
        Clock.time = start
        counted = false
        isPlaying = autoplay
        exo.volume = 1f
        exo.playWhenReady = autoplay
        lyrics = null
        lyricsJob?.cancel()
        lyricsJob = Env.scope.launch {
            val l = Lyrics.load(t)
            if (current?.id == t.id) lyrics = l
        }
        saveState()
    }

    // MARK: Transport

    fun play() {
        if (remoteDevice != null) { remoteCmd("play"); isPlaying = true; return }
        val t = current ?: return
        if (loadedId != t.id || exo.playbackState == MPlayer.STATE_IDLE) { load(true, Clock.time); return }
        if (Clock.duration > 0 && Clock.time >= Clock.duration - 0.2) seekQuiet(0.0)
        isPlaying = true
        exo.play()
    }

    fun pause() {
        if (remoteDevice != null) { remoteCmd("pause"); isPlaying = false; return }
        if (loadedId != null) Clock.time = exo.currentPosition / 1000.0
        isPlaying = false
        exo.pause()
        saveState()
    }

    fun toggle() = if (isPlaying) pause() else play()

    private fun remoteCmd(c: String) = ComputerLink.command(c)

    fun next() {
        if (remoteDevice != null) { remoteCmd("next"); return }
        advance(user = true)
    }

    private fun advance(user: Boolean) {
        if (queue.isEmpty()) return
        if (index + 1 < queue.size) {
            index += 1
            load(autoplay = isPlaying || !user)
        } else {
            index = 0
            load(autoplay = if (repeatMode == RepeatMode.ALL) isPlaying else (user && isPlaying))
        }
    }

    /** force: always go to the previous song (swipe), instead of restarting after 3 s. */
    fun previous(force: Boolean = false) {
        if (remoteDevice != null) { remoteCmd("prev"); return }
        if (!force && Clock.time > 3) { seek(0.0); return }
        when {
            index > 0 -> { index -= 1; load(autoplay = isPlaying) }
            repeatMode == RepeatMode.ALL && queue.size > 1 -> { index = queue.size - 1; load(autoplay = isPlaying) }
            else -> seek(0.0)
        }
    }

    private fun ended() {
        if (sleep == SleepMode.EndOfSong) {
            sleepOff()
            isPlaying = false
            exo.pause()
            seekQuiet(0.0)
            Library.say(L("Music stopped. Good night!"))
            return
        }
        if (repeatMode == RepeatMode.ONE) {
            counted = false
            Clock.time = 0.0
            exo.seekTo(0); exo.play()
        } else advance(user = false)
    }

    fun seek(s: Double) {
        if (remoteDevice != null) {
            val v = s.coerceIn(0.0, maxOf(Clock.duration - 0.5, 0.0))
            remoteCmd("seek:" + String.format(java.util.Locale.US, "%.1f", v))
            Clock.time = v
            return
        }
        seekQuiet(s)
    }

    private fun seekQuiet(s: Double) {
        val d = Clock.duration
        val v = maxOf(0.0, if (d > 0) minOf(s, d - 0.2) else s)
        Clock.time = v
        if (loadedId != null) exo.seekTo((v * 1000).toLong())
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        if (index in queue.indices) {
            if (shuffle) {
                // Songs imported while playing the whole library join the mix too.
                if (allSongs) {
                    val have = original.map { it.id }.toSet()
                    val fresh = Library.tracks.filter { it.id !in have }
                    original = original + fresh
                    queue = queue + fresh.map { QItem(it) }
                }
                val rest = queue.toMutableList()
                val cur = rest.removeAt(index)
                rest.shuffle()
                queue = listOf(cur) + rest
                index = 0
            } else if (original.isNotEmpty()) {
                val cur = current
                val items = original.map { QItem(it) }
                val i = items.indexOfFirst { it.track.id == cur?.id }
                if (i >= 0) { queue = items; index = i }
            }
        }
        order++
        saveState()
    }

    fun cycleRepeat() {
        repeatMode = RepeatMode.entries[(repeatMode.ordinal + 1) % 3]
        saveState()
    }

    // MARK: Queue

    fun jump(i: Int) {
        if (i !in queue.indices || remoteDevice != null) return
        index = i
        load(autoplay = true)
    }

    fun playNext(tracks: List<Track>) {
        if (current == null) { play(tracks, 0, false); return }
        queue = queue.toMutableList().apply { addAll(index + 1, tracks.map { QItem(it) }) }
        // 4.3.1: also part of the list, so shuffle mixes them in and shuffle off keeps them.
        val at = original.indexOfFirst { it.id == current?.id }
        original = if (at >= 0) original.toMutableList().apply { addAll(at + 1, tracks) } else original + tracks
        saveState()
    }

    fun addToQueue(tracks: List<Track>) {
        if (current == null) { play(tracks, 0, false); return }
        queue = queue + tracks.map { QItem(it) }
        original = original + tracks
        saveState()
    }

    fun moveUpNext(from: Int, to: Int) {
        if (index !in queue.indices) return
        val up = upNext.toMutableList()
        if (from !in up.indices || to !in up.indices) return
        up.add(to, up.removeAt(from))
        queue = queue.subList(0, index + 1) + up
        saveState()
    }

    fun removeUpNext(at: Int) {
        if (index !in queue.indices) return
        val up = upNext.toMutableList()
        if (at in up.indices) up.removeAt(at)
        queue = queue.subList(0, index + 1) + up
        saveState()
    }

    fun clearUpNext() {
        if (index !in queue.indices) return
        queue = queue.subList(0, index + 1)
        saveState()
    }

    fun removeEverywhere(id: String) {
        val wasCurrent = current?.id == id
        val before = queue.take(index).count { it.track.id == id }
        queue = queue.filter { it.track.id != id }
        original = original.filter { it.id != id }
        index = maxOf(0, index - before)
        if (wasCurrent) {
            if (index >= queue.size) index = maxOf(0, queue.size - 1)
            load(autoplay = false)
        } else saveState()
    }

    // MARK: Clock

    private fun tick() {
        sleepTick()
        if (remoteDevice != null) {
            if (isPlaying && Clock.duration > 0) Clock.time = minOf(Clock.time + 0.25, Clock.duration)
            return
        }
        if (loadedId == null || !isPlaying) return
        val t = exo.currentPosition / 1000.0
        Clock.time = t
        if (exo.duration > 0 && Math.abs(Clock.duration - exo.duration / 1000.0) > 0.5) Clock.duration = exo.duration / 1000.0
        val c = current
        if (c != null) Library.addListen(c.id, 0.25)
        if (!counted && c != null && t > minOf(30.0, maxOf(Clock.duration, 2.0) * 0.5)) {
            counted = true
            Library.countPlay(c.id)
        }
        if (System.currentTimeMillis() - lastSave > 5000) saveState()
    }

    // MARK: Playing on the computer

    fun enterRemote(name: String) {
        if (remoteDevice == null) {
            if (isPlaying) { Clock.time = exo.currentPosition / 1000.0 }
            exo.pause()
        }
        remoteDevice = name
    }

    fun leaveRemote() {
        if (remoteDevice == null) return
        remoteDevice = null
        remoteSongID = null
        isPlaying = false
        if (current?.id?.startsWith("pc:") == true) {
            queue = emptyList(); index = 0; loadedId = null
            Clock.time = 0.0; Clock.duration = 0.0; lyrics = null
        }
    }

    /** What the computer is playing, about once a second. */
    fun applyRemote(track: Track, playing: Boolean, position: Double, duration: Double) {
        if (remoteDevice == null) return
        if (remoteSongID != track.id) {
            remoteSongID = track.id
            exo.stop()
            loadedId = null
            // 4.3.4: keep the list that went to the computer; just move to the song it plays now.
            // Only a song that isn't in it starts a list of its own.
            fun key(t: Track) = t.title.lowercase() + "\u0001" + t.artist.lowercase()
            val i = queue.indexOfFirst { it.track.id == track.id }.takeIf { it >= 0 }
                ?: queue.indexOfFirst { key(it.track) == key(track) }.takeIf { it >= 0 }
            if (i != null) {
                index = i
            } else {
                queue = listOf(QItem(track))
                index = 0
            }
            lyrics = null
            val id = track.id
            lyricsJob?.cancel()
            lyricsJob = Env.scope.launch {
                val l = if (id.startsWith("pc:")) Lyrics.online(track.title, track.artist, track.album, track.duration) else Lyrics.load(track)
                if (remoteSongID == id) lyrics = l
            }
        }
        if (isPlaying != playing) isPlaying = playing
        val d = if (duration > 0) duration else track.duration
        if (Math.abs(Clock.duration - d) > 0.5) Clock.duration = d
        if (Math.abs(Clock.time - position) > 1.5 || !playing) Clock.time = position
    }

    // MARK: Equalizer

    private fun setupEQ(session: Int) {
        try { equalizer?.release() } catch (_: Exception) {}
        equalizer = null
        if (session == C.AUDIO_SESSION_ID_UNSET || session == 0) return
        equalizer = try { Equalizer(0, session) } catch (_: Throwable) { null }
        applyEQ()
    }

    /** The phone has its own bands (usually 5): each gets the desktop curve at its own frequency. */
    private fun applyEQ() {
        val e = equalizer ?: return
        try {
            e.enabled = eq.on
            if (!eq.on) return
            val range = e.bandLevelRange
            val logs = EQState.bands.map { Math.log10(it.toDouble()) }
            for (b in 0 until e.numberOfBands) {
                val f = Math.log10(e.getCenterFreq(b.toShort()) / 1000.0)
                val g: Double = when {
                    f <= logs.first() -> eq.gains.first().toDouble()
                    f >= logs.last() -> eq.gains.last().toDouble()
                    else -> {
                        val i = logs.indexOfLast { it <= f }.coerceIn(0, logs.size - 2)
                        val k = (f - logs[i]) / (logs[i + 1] - logs[i])
                        eq.gains[i] + (eq.gains[i + 1] - eq.gains[i]) * k
                    }
                }
                val mb = (g * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                e.setBandLevel(b.toShort(), mb.toShort())
            }
        } catch (_: Throwable) {}
    }

    fun setEQ(on: Boolean) { eq = eq.copy(on = on); eqChanged() }

    fun setEQPreset(name: String) {
        val p = EQState.presets.firstOrNull { it.first == name } ?: return
        eq = eq.copy(preset = name, gains = p.second)
        eqChanged()
    }

    fun setEQBand(i: Int, v: Float) {
        if (i !in eq.gains.indices) return
        eq = eq.copy(gains = eq.gains.toMutableList().apply { this[i] = v }, preset = "Custom")
        eqChanged()
    }

    private fun eqChanged() {
        applyEQ()
        Env.prefs.edit().putString("eq", JSONObject().put("on", eq.on).put("preset", eq.preset).put("gains", JSONArray(eq.gains.map { it.toDouble() })).toString()).apply()
    }

    private fun loadEQ(): EQState = try {
        val o = JSONObject(Env.prefs.getString("eq", null) ?: "")
        val g = o.getJSONArray("gains").let { a -> (0 until a.length()).map { a.getDouble(it).toFloat() } }
        if (g.size == 10) EQState(o.optBoolean("on"), o.optString("preset", "Flat"), g) else EQState()
    } catch (_: Exception) { EQState() }

    // MARK: Sleep timer

    fun setSleep(minutes: Int) {
        sleep = SleepMode.At(System.currentTimeMillis() + minutes * 60_000L)
        sleepTick()
        Library.say(L("Music stops in %d min").format(minutes))
    }

    fun setSleepEndOfSong() {
        sleep = SleepMode.EndOfSong
        sleepTick()
        Library.say(L("Music stops when this song ends"))
    }

    fun sleepOff() {
        sleep = null
        exo.volume = 1f
        Clock.sleepLabel = ""
    }

    private fun sleepTick() {
        val s = sleep ?: return
        val rem: Double
        when (s) {
            is SleepMode.At -> {
                rem = (s.endMs - System.currentTimeMillis()) / 1000.0
                if (rem <= 0) {
                    val was = isPlaying
                    sleepOff()
                    pause()
                    if (was) Library.say(L("Music paused. Good night!"))
                    return
                }
                val sec = Math.ceil(rem).toInt()
                val label = if (sec > 60) "${Math.ceil(sec / 60.0).toInt()}m" else "${sec}s"
                if (Clock.sleepLabel != label) Clock.sleepLabel = label
            }
            SleepMode.EndOfSong -> {
                rem = maxOf(0.0, Clock.duration - Clock.time)
                val label = L("Song")
                if (Clock.sleepLabel != label) Clock.sleepLabel = label
            }
        }
        // Fade out over the last 10 seconds.
        exo.volume = if (rem in 0.0..10.0 && rem > 0) maxOf(0.02, rem / 10).toFloat() else 1f
    }

    // MARK: Output (speaker / Bluetooth / headphones)

    private fun watchOutput(ctx: Context) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        fun update() {
            val outs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val bt = outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || (android.os.Build.VERSION.SDK_INT >= 31 && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET) }
            val wired = outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            when {
                bt != null -> { outputName = bt.productName?.toString()?.ifBlank { null } ?: "Bluetooth"; outputKind = "bluetooth" }
                wired != null -> { outputName = L("Headphones"); outputKind = "headphones" }
                else -> { outputName = L("Phone"); outputKind = "phone" }
            }
        }
        am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = update()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = update()
        }, Handler(Looper.getMainLooper()))
        update()
    }

    // MARK: Remember where we were

    fun saveState() {
        lastSave = System.currentTimeMillis()
        Env.prefs.edit()
            .putString("q.ids", JSONArray(queue.map { it.track.id }).toString())
            .putString("q.orig", JSONArray(original.map { it.id }).toString())
            .putString("q.cur", current?.id)
            .putInt("q.index", index)
            .putFloat("q.time", Clock.time.toFloat())
            .putBoolean("q.shuffle", shuffle)
            .putBoolean("q.all", allSongs)
            .putInt("q.repeat", repeatMode.ordinal)
            .apply()
    }

    private fun restore() {
        val p = Env.prefs
        fun ids(k: String) = try { JSONArray(p.getString(k, "[]")).strings() } catch (_: Exception) { emptyList() }
        val cur = p.getString("q.cur", null)
        shuffle = p.getBoolean("q.shuffle", false)
        repeatMode = RepeatMode.entries.getOrElse(p.getInt("q.repeat", 0)) { RepeatMode.OFF }
        queue = ids("q.ids").mapNotNull { Library.track(it) }.map { QItem(it) }
        original = ids("q.orig").mapNotNull { Library.track(it) }
        allSongs = p.getBoolean("q.all", false)
        if (queue.isEmpty()) return
        index = queue.indexOfFirst { it.track.id == cur }.takeIf { it >= 0 } ?: p.getInt("q.index", 0).coerceIn(0, queue.size - 1)
        load(autoplay = false, start = if (current?.id == cur) p.getFloat("q.time", 0f).toDouble() else 0.0)
    }
}
