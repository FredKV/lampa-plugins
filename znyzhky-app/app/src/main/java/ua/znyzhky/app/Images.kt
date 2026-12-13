package ua.znyzhky.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Невеликий завантажувач фото товарів: пам'ять + диск. */
object Images {
    private val mem = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val limit = Semaphore(8)
    /** Хости, що віддають не картинку (захист від ботів): більше не смикаємо їх у цій сесії. */
    private val badHosts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    var cacheDir: File? = null

    /** Фото, яке не вдалося взяти: пробуємо знову не раніше ніж за 5 хв. */
    private val failed = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun recentlyFailed(url: String) = (failed[url] ?: 0L) > System.currentTimeMillis() - 5 * 60_000

    private fun host(url: String) = runCatching { URL(url).host }.getOrDefault("")
    fun blocked(url: String) = (badHosts[host(url)] ?: 0) >= 3

    private fun key(url: String) = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    /** [done] отримує true, коли фото показано, і false, коли його нема. */
    fun load(view: ImageView, url: String, size: Int, done: (Boolean) -> Unit = {}) {
        view.tag = url
        view.setImageDrawable(null)
        if (url.isBlank() || blocked(url) || recentlyFailed(url)) { done(false); return }
        mem.get(url)?.let { view.setImageBitmap(it); done(true); return }
        scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                limit.withPermit {
                    // картка вже показує інший товар (швидке гортання) — не вантажимо даремно
                    if (view.tag != url) null else fetch(url, size)
                }
            }
            if (view.tag != url) return@launch
            if (bmp != null) { mem.put(url, bmp); view.setImageBitmap(bmp); done(true) } else done(false)
        }
    }

    private fun fetch(url: String, size: Int): Bitmap? {
        try {
        val dir = File(cacheDir ?: return null, "img").apply { mkdirs() }
        val f = File(dir, key(url))
        if (!f.exists()) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 10000; c.readTimeout = 15000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            try {
                val code = c.responseCode
                val type = c.contentType ?: "image"
                val h = host(url)
                if (code != 200 || !type.startsWith("image")) {
                    failed[url] = System.currentTimeMillis()
                    // хост блокуємо лише за сторінку захисту від ботів, а не за збій окремого фото
                    if (code == 403 || type.startsWith("text/html")) badHosts.merge(h, 1, Int::plus)
                    return null
                }
                badHosts.remove(h)
                val tmp = File(dir, f.name + ".tmp")
                c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                tmp.renameTo(f)
            } finally { c.disconnect() }
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / (s * 2) >= size && o.outHeight / (s * 2) >= size) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
        } catch (_: Exception) { return null }
    }

    /** Тримаємо дисковий кеш у межах ~60 МБ. */
    fun trim() {
        val dir = File(cacheDir ?: return, "img")
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) { if (total < 60L * 1024 * 1024) break; total -= f.length(); f.delete() }
    }
}
