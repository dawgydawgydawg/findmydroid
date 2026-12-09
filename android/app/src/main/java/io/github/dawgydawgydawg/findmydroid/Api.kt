package io.github.dawgydawgydawg.findmydroid

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Talks to the Find My Droid app on Nextcloud. The token is the phone's only credential. */
class Api(private val base: String, private val token: String) {

    class AuthException : IOException("Nextcloud no longer knows this phone. Pair it again.")

    fun hello(info: JSONObject): JSONObject = call("POST", "hello", info, 20_000)

    fun report(body: JSONObject): JSONObject = call("POST", "report", body, 30_000)

    /** waits on the server up to [wait] seconds for something to do */
    fun poll(wait: Int, instant: Boolean): JSONObject =
        call("GET", "poll?wait=$wait&instant=${if (instant) 1 else 0}", null, (wait + 20) * 1000)

    private fun call(method: String, path: String, body: JSONObject?, readTimeout: Int): JSONObject {
        val url = URL(base.trimEnd('/') + "/" + path)
        if (url.protocol != "https") throw IOException("Only https servers are allowed")
        val c = url.openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = readTimeout
            c.useCaches = false
            c.instanceFollowRedirects = false
            c.setRequestProperty("X-FindMyDroid-Token", token)
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "FindMyDroid-Android/${BuildConfig.VERSION_NAME}")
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
                val raw = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull()
                // Nextcloud answers {"message": "..."}; show just that, or the start of a plain-text answer
                val msg = raw?.let { runCatching { JSONObject(it).optString("message") }.getOrNull() ?: it.take(120) }
                throw IOException("Server said HTTP $code" + (msg?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""))
            }
            val text = c.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(text)
        } finally {
            c.disconnect()
        }
    }

    companion object {
        fun from(prefs: Prefs): Api? {
            val api = prefs.api ?: return null
            val token = prefs.token ?: return null
            return Api(api, token)
        }
    }
}

