package io.github.dawgydawgydawg.findmydroid

import android.content.Context
import java.io.File

/**
 * A short connection and usage log for the app screen: connected, connection lost, rings, locations sent.
 * Kept on the phone only (app-private file, excluded from backups), newest last in the file, at most [MAX] entries.
 * A repeat of the newest entry (same kind and text) bumps its count instead of adding a line.
 * No coordinates or messages from Nextcloud are stored.
 */
object History {
    enum class Kind { OK, INFO, ACTION, WARN, ERROR }

    data class Entry(val first: Long, val last: Long, val count: Int, val kind: Kind, val text: String)

    private const val FILE = "history.tsv"
    private const val MAX = 150

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    @Synchronized
    fun add(ctx: Context, kind: Kind, text: String) {
        val now = System.currentTimeMillis()
        val clean = text.replace(Regex("[\\t\\r\\n]+"), " ").trim().take(200)
        val all = read(ctx).toMutableList()
        val top = all.lastOrNull()
        if (top != null && top.kind == kind && top.text == clean) {
            all[all.size - 1] = top.copy(last = now, count = top.count + 1)
        } else {
            all.add(Entry(now, now, 1, kind, clean))
        }
        val keep = all.takeLast(MAX)
        runCatching {
            val f = file(ctx)
            val tmp = File(f.parentFile, "$FILE.tmp")
            tmp.writeText(keep.joinToString("") { "${it.first}\t${it.last}\t${it.count}\t${it.kind}\t${it.text}\n" })
            tmp.renameTo(f)
        }
        GuardService.onChange?.invoke()
    }

    /** oldest first */
    @Synchronized
    fun read(ctx: Context): List<Entry> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val p = line.split('\t', limit = 5)
                if (p.size < 5) return@mapNotNull null
                val kind = runCatching { Kind.valueOf(p[3]) }.getOrNull() ?: return@mapNotNull null
                Entry(p[0].toLongOrNull() ?: 0, p[1].toLongOrNull() ?: 0, p[2].toIntOrNull() ?: 1, kind, p[4])
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
