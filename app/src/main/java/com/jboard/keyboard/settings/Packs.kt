package com.jboard.keyboard.settings

import android.content.Context
import android.util.Log
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Optional data packs (word lists for extra languages, CJK converters, emoji font).
 *
 * Jboard is 100% offline (no INTERNET permission), so packs are never downloaded: a pack is
 * available only if it is bundled in the APK assets or already present in the app's private
 * `files/packs` folder. [download] therefore completes with `false` for anything missing.
 * The SHA-256 index (packs_index.json) is still used to validate any pack supplied through
 * [fetchForTest] (unit tests / a future local sideload path).
 *
 * Paths look like "dictionaries/de_words.txt" or "fonts/AppleColorEmoji.ttf".
 */
object Packs {
    private const val TAG = "Packs"
    const val EMOJI_FONT = "fonts/AppleColorEmoji.ttf"

    data class Entry(val size: Long, val sha256: String)

    @Volatile private var index: Map<String, Entry>? = null
    private val running = ConcurrentHashMap<String, Boolean>()
    private val listeners = ConcurrentHashMap<String, MutableList<(Boolean) -> Unit>>()
    private val pool = Executors.newSingleThreadExecutor { r -> Thread(r, "packs").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }

    /** Local pack source (tests): path → bytes, or null when not available. No network is ever used. */
    @Volatile var fetchForTest: ((String) -> ByteArray?)? = null

    fun index(context: Context): Map<String, Entry> {
        index?.let { return it }
        val map = HashMap<String, Entry>()
        try {
            val json = org.json.JSONObject(context.assets.open("packs_index.json").bufferedReader().use { it.readText() })
            for (k in json.keys()) json.getJSONObject(k).let { map[k] = Entry(it.getLong("size"), it.getString("sha256")) }
        } catch (e: Exception) { Log.w(TAG, "no pack index", e) }
        return map.also { index = it }
    }

    fun isPack(context: Context, path: String) = path in index(context)

    private fun dir(context: Context) = File(context.filesDir, "packs")
    private fun local(context: Context, path: String) = File(dir(context), path)

    /** Unit tests read packs straight from the repository (gradle sets packs.dir). */
    private fun devFile(path: String): File? =
        System.getProperty("packs.dir")?.let { File(it, path) }?.takeIf { it.isFile }

    /** The file on this phone, or null while it isn't downloaded. */
    fun file(context: Context, path: String): File? =
        local(context, path).takeIf { it.isFile && it.length() > 0 } ?: devFile(path)

    fun isAvailable(context: Context, path: String): Boolean =
        file(context, path) != null || try { context.assets.open(path).close(); true } catch (_: Exception) { false }

    /** Opens a pack (or a file still bundled in the APK); null when it needs downloading. */
    fun open(context: Context, path: String): InputStream? {
        file(context, path)?.let { return it.inputStream() }
        return try { context.assets.open(path) } catch (_: Exception) { null }
    }

    fun sizeMb(context: Context, path: String): Int = ((index(context)[path]?.size ?: 0L) / 1_000_000L).toInt().coerceAtLeast(1)

    fun isDownloading(path: String) = running[path] == true

    /**
     * Makes [path] available in the background (once at a time) and calls [done] on the main
     * thread with the result. Already on the phone: [done](true) straight away. Offline build:
     * a pack that is not bundled can only come from [fetchForTest], otherwise [done](false).
     */
    fun download(context: Context, path: String, done: (Boolean) -> Unit = {}) {
        val app = context.applicationContext
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        if (file(app, path) != null) { main.post { done(true) }; return }
        listeners.getOrPut(path) { java.util.Collections.synchronizedList(ArrayList()) }.add(done)
        if (running.putIfAbsent(path, true) != null) return
        pool.execute {
            val ok = try { fetch(app, path) } catch (e: Exception) { Log.w(TAG, "download $path failed", e); false }
            running.remove(path)
            val ls = listeners.remove(path).orEmpty().toList()
            main.post { ls.forEach { it(ok) } }
        }
    }

    /** Runs the download on this thread (tests, workers). */
    fun downloadNow(context: Context, path: String): Boolean = file(context, path) != null || fetch(context.applicationContext, path)

    private fun fetch(context: Context, path: String): Boolean {
        val entry = index(context)[path] ?: return false
        val target = local(context, path)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".part")
        val source = fetchForTest ?: return false // offline build: nothing to fetch from
        val bytes = source(path) ?: return false
        if (sha256(bytes) != entry.sha256) return false
        tmp.writeBytes(bytes)
        return tmp.renameTo(target)
    }

    fun delete(context: Context, path: String) { local(context, path).delete(); File(dir(context), "$path.part").delete() }

    /** Size of the downloaded copy on this phone (0 when not downloaded; bundled files don't count). */
    fun localBytes(context: Context, path: String): Long = local(context, path).takeIf { it.isFile }?.length() ?: 0L

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
}
