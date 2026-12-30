package com.alchemia.dbmusic.core

import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.alchemia.dbmusic.Env
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * The DotBase profile on the computer this phone is signed in to: its name, email and picture,
 * shown on the Profile page and in Home's top bar. Kept on the phone, so they show offline too.
 * Only the same account can read them (the computer checks it, like profile sync).
 */
object ProfileStore {
    var name by mutableStateOf(""); private set
    var email by mutableStateOf(""); private set
    var picture by mutableStateOf<ImageBitmap?>(null); private set
    private var pictureId = ""
    private val file get() = File(Env.ctx.filesDir, "profile-avatar")

    fun init() {
        name = Env.prefs.getString("profile.name", "") ?: ""
        email = Env.prefs.getString("profile.email", "") ?: ""
        pictureId = Env.prefs.getString("profile.avatar", "") ?: ""
        if (pictureId.isNotEmpty()) picture = decode(file.takeIf { it.exists() }?.readBytes())
    }

    /** The name to show: the computer profile's, else the account the phone signed in with. */
    val shownName: String get() = if (ComputerLink.password.isEmpty()) "" else name.trim().ifEmpty { ComputerLink.account }

    /** Asks the computer for the profile. An older DotBase has no such page: keep what we had. */
    suspend fun refresh() {
        val j = try { JSONObject(String(ComputerLink.fetch("/api/profile/me"))) } catch (_: Exception) { return }
        name = j.optString("name")
        email = j.optString("email")
        val id = j.optString("avatar")
        if (id.isEmpty()) {
            picture = null
            withContext(Dispatchers.IO) { file.delete() }
        } else if (id != pictureId || picture == null) {
            // The file name changes with every new picture, so this downloads only a new one.
            val bytes = try { ComputerLink.fetch("/api/profile/avatar") } catch (_: Exception) { return }
            val img = withContext(Dispatchers.Default) { decode(bytes) } ?: return
            picture = img
            withContext(Dispatchers.IO) { file.writeBytes(bytes) }
        }
        pictureId = id
        save()
    }

    /** Signed out: the phone forgets the profile. */
    fun clear() {
        name = ""; email = ""; picture = null; pictureId = ""
        file.delete()
        save()
    }

    private fun save() = Env.prefs.edit().putString("profile.name", name).putString("profile.email", email)
        .putString("profile.avatar", pictureId).apply()

    private fun decode(b: ByteArray?): ImageBitmap? =
        b?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
}
