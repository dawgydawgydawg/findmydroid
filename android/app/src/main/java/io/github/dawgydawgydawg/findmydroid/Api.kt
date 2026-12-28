package io.github.dawgydawgydawg.findmydroid

import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Talks to the Find My Droid app on Nextcloud. The token is the phone's only credential. */
class Api(private val base: String, val token: String) {

    class AuthException : IOException("Nextcloud no longer knows this phone. Pair it again.")

    /** the server (or a proxy in front of it) answered, but not with success */
    class StatusException(val code: Int, message: String) : IOException(message)

    /**
     * Says hello and asks for a fresh token (servers from 1.3.0 send one as "token"; the current one keeps
     * working until the fresh one is first used). Older servers ignore the request.
     */
    fun hello(info: JSONObject): JSONObject = call("POST", "hello", info, 20_000, rotate = true)

    fun report(body: JSONObject): JSONObject = call("POST", "report", body, 30_000)

    /** waits on the server up to [wait] seconds for something to do */
    fun poll(wait: Int, instant: Boolean): JSONObject =
        call("GET", "poll?wait=$wait&instant=${if (instant) 1 else 0}", null, (wait + 20) * 1000, held = true)

    /** the waiting call in flight, if any */
    @Volatile private var waiting: HttpURLConnection? = null

    /** cuts off the waiting call (it fails with an IOException in its own thread). Not for the main thread. */
    fun abort() {
        waiting?.let { runCatching { it.disconnect() } }
    }

    private fun call(
        method: String, path: String, body: JSONObject?, readTimeout: Int, rotate: Boolean = false, held: Boolean = false,
    ): JSONObject {
        val url = URL(base.trimEnd('/') + "/" + path)
        if (url.protocol != "https") throw IOException("Only https servers are allowed")
        val c = url.openConnection() as HttpURLConnection
        val began = SystemClock.elapsedRealtime()
        var ok = false
        try {
            if (held) waiting = c
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = readTimeout
            c.useCaches = false
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-FindMyDroid-Token", token)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "FindMyDroid-Android/${BuildConfig.VERSION_NAME}")
            if (rotate) c.setRequestProperty("X-FindMyDroid-Rotate", "1")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val code = c.responseCode
            if (code == 401) throw AuthException()
            if (code !in 200..299) {
                val raw = runCatching { c.errorStream?.let { readLimited(it, 16 * 1024) } }.getOrNull()
                // Nextcloud answers {"message": "..."}; show just that, or the start of a plain-text answer
                val msg = raw?.let { runCatching { JSONObject(it).optString("message") }.getOrNull() ?: it.take(120) }
                throw StatusException(code, "Server said HTTP $code" + (msg?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
            }
            return JSONObject(readLimited(c.inputStream, MAX_RESPONSE)).also { ok = true }
        } finally {
            if (held) waiting = null
            PowerLog.request(path, SystemClock.elapsedRealtime() - began, ok)
            c.disconnect()
        }
    }

    /** reads at most [limit] bytes; a server that sends more is refused rather than trusted */
    private fun readLimited(input: InputStream, limit: Int): String = input.use { s ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > limit) throw IOException("The server's answer is too large")
        }
        out.toString(Charsets.UTF_8.name())
    }

    companion object {
        /** a real answer is a few KB */
        const val MAX_RESPONSE = 1024 * 1024
        val TOKEN = Regex("^(\\d+)\\.[A-Za-z0-9]{40}$")

        /** the fresh token in a hello answer, if the server sent a well-formed one for the same phone */
        fun freshToken(answer: JSONObject, current: String): String? {
            val t = answer.optString("token")
            val m = TOKEN.matchEntire(t) ?: return null
            return t.takeIf { m.groupValues[1] == current.substringBefore('.') && t != current }
        }

        fun from(prefs: Prefs): Api? {
            val api = prefs.api ?: return null
            val token = prefs.token ?: return null
            return Api(api, token)
        }
    }
}

