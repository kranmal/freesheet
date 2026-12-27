package app.freesheet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.http.HttpResponseCache
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Loads the pictures named in the feeds, a few at a time, and remembers recent ones. */
object Pictures {
    private val recent = object : LruCache<String, Bitmap>(48_000_000) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val gate = Semaphore(4)

    fun keepOnDisk(context: Context) {
        folder = context.filesDir.resolve("pictures").apply { mkdirs() }
        runCatching { HttpResponseCache.install(File(context.cacheDir, "pictures"), 40_000_000) }
    }

    private var folder: File? = null
    private val keeping = Mutex()

    private fun fileFor(url: String) = folder?.resolve(
        MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(16).joinToString("") { "%02x".format(it) },
    )

    /** Keeps these pictures on the phone until they are no longer in [all]. Only those in [fetch] are downloaded now. */
    suspend fun keepOnly(all: Set<String>, fetch: Set<String>) = withContext(Dispatchers.IO) {
        keeping.withLock {
            val names = all.mapNotNull { fileFor(it)?.name }.toSet()
            folder?.listFiles()?.filter { it.name !in names }?.forEach { it.delete() }
            fetch.map { url ->
                async {
                    gate.withPermit {
                        val file = fileFor(url) ?: return@withPermit
                        if (!file.exists()) runCatching {
                            val part = File(file.path + ".part")
                            download(url)?.let { part.writeBytes(it); part.renameTo(file) }
                        }
                    }
                }
            }.awaitAll()
        }
        Unit
    }

    private fun download(url: String): ByteArray? {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", AGENT)
        }
        return try {
            if (c.responseCode != 200) null else c.inputStream.use { readLimited(it, 10_000_000) }
        } finally {
            c.disconnect()
        }
    }

    fun held(url: String, width: Int): Bitmap? = recent.get("$width $url")

    suspend fun load(url: String, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        gate.withPermit {
            held(url, width) ?: runCatching {
                val data = fileFor(url)?.takeIf { it.exists() }?.readBytes() ?: download(url) ?: return@runCatching null
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { d, info, _ ->
                    d.setTargetSampleSize((info.size.width / width).coerceAtLeast(1))
                }.also { recent.put("$width $url", it) }
            }.getOrNull()
        }
    }
}

/** A picture cropped to fill its space; a quiet tint shows until it arrives or if it cannot load. */
@Composable
fun FeedPicture(url: String, width: Int, modifier: Modifier = Modifier) {
    val bitmap by produceState(Pictures.held(url, width), url, width) {
        if (value == null) value = Pictures.load(url, width)
    }
    Box(modifier.background(Tint)) {
        // Decorative: feeds rarely describe their pictures, and the headline beside it says what the story is.
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
