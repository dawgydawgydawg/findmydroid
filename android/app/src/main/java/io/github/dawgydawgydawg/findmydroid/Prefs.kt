package io.github.dawgydawgydawg.findmydroid

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Everything the app remembers. Stored in the app's private storage (excluded from backups). */
class Prefs(context: Context) {
    private val p: SharedPreferences =
        context.applicationContext.getSharedPreferences("findmydroid", Context.MODE_PRIVATE)

    var api: String?
        get() = p.getString("api", null)
        set(v) = p.edit { putString("api", v) }

    /** written synchronously: a fresh token must be on disk before it is first used (that retires the old one) */
    var token: String?
        get() = p.getString("token", null)
        set(v) = p.edit(commit = true) { putString("token", v) }

    val paired: Boolean get() = !api.isNullOrEmpty() && !token.isNullOrEmpty()

    var deviceName: String
        get() = p.getString("deviceName", "") ?: ""
        set(v) = p.edit { putString("deviceName", v) }

    var ownerName: String
        get() = p.getString("ownerName", "") ?: ""
        set(v) = p.edit { putString("ownerName", v) }

    /** always-on connection: rings within a second or two, costs some battery */
    var instant: Boolean
        get() = p.getBoolean("instant", true)
        set(v) = p.edit { putBoolean("instant", v) }

    /** the battery log (see [PowerLog]); off unless the user turns it on */
    var powerLog: Boolean
        get() = p.getBoolean("powerLog", false)
        set(v) = p.edit { putBoolean("powerLog", v) }

    var lostMode: Boolean
        get() = p.getBoolean("lostMode", false)
        set(v) = p.edit { putBoolean("lostMode", v) }

    var lostMessage: String
        get() = p.getString("lostMessage", "") ?: ""
        set(v) = p.edit { putString("lostMessage", v) }

    /**
     * The answers to the last commands carried out, as a JSON array of {id, status, message}. Nextcloud hands a
     * command over again when it got no answer; with this the phone answers again without ringing twice.
     */
    var doneCommands: String
        get() = p.getString("doneCommands", "[]") ?: "[]"
        set(v) = p.edit { putString("doneCommands", v) }

    var lastContact: Long
        get() = p.getLong("lastContact", 0)
        set(v) = p.edit { putLong("lastContact", v) }

    var lastLocationSent: Long
        get() = p.getLong("lastLocationSent", 0)
        set(v) = p.edit { putLong("lastLocationSent", v) }

    var lastError: String?
        get() = p.getString("lastError", null)
        set(v) = p.edit { putString("lastError", v) }

    fun unpair() = p.edit {
        remove("api"); remove("token"); remove("deviceName"); remove("ownerName")
        remove("lostMode"); remove("lostMessage"); remove("lastContact"); remove("lastError"); remove("doneCommands")
    }

    val serverHost: String
        get() = api?.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() } ?: ""

    /** the server as people write it: host, plus the port if it isn't the default (no https://) */
    val serverName: String
        get() {
            val u = api?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() } ?: return ""
            val host = u.host ?: return ""
            return if (u.port > 0 && u.port != 443) "$host:${u.port}" else host
        }
}
