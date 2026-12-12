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
    private val limit = Semaphore(6)
    var cacheDir: File? = null

    private fun key(url: String) = MessageDigest.getInstance("MD5").digest(url.toByteArray()).joinToString("") { "%02x".format(it) }

    fun load(view: ImageView, url: String, size: Int) {
        view.tag = url
        view.setImageDrawable(null)
        if (url.isBlank()) return
        mem.get(url)?.let { view.setImageBitmap(it); return }
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { limit.withPermit { fetch(url, size) } }
            if (bmp != null) { mem.put(url, bmp); if (view.tag == url) view.setImageBitmap(bmp) }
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
                if (c.responseCode != 200) return null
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
