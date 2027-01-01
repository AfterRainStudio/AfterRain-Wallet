package app.afterrain.wallet.preview

import android.graphics.Bitmap
import android.util.LruCache
import app.afterrain.wallet.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max

/** The pixels a card face covers in the stack, including the slight enlargement while dragged. */
data class FaceSize(val w: Int, val h: Int)

fun DeckMetrics.faceSize() = FaceSize(ceil(cardW * 1.012f).toInt(), ceil(cardH * 1.012f).toInt())

/**
 * Card faces as the stack draws them: no larger than they appear on screen and already in GPU
 * memory (hardware bitmaps), so that no frame of an animation has to decode or upload one.
 * Only the stack may use these. A hardware bitmap cannot be drawn into a software canvas, so
 * editing and cropping keep using the ordinary bitmaps in [MainActivity.pictures].
 */
class DeckFaces(private val host: MainActivity) {
    private data class Key(val src: String, val size: FaceSize)

    private val cache = object : LruCache<Key, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 4).coerceAtMost(64_000_000L).toInt()
    ) {
        // Never recycled on eviction: a card on screen may still be drawing it.
        override fun sizeOf(key: Key, value: Bitmap) = value.width * value.height * 4
    }

    /** One face is built at a time, which also keeps two callers from building the same one. */
    private val lock = Mutex()

    fun peek(src: String, size: FaceSize): Bitmap? = cache.get(Key(src, size))

    suspend fun load(src: String, size: FaceSize): Bitmap? {
        val key = Key(src, size)
        cache.get(key)?.let { return it }
        return lock.withLock {
            cache.get(key)
                ?: withContext(Dispatchers.IO) { runCatching { build(src, size) }.getOrNull() }
                    ?.also { cache.put(key, it) }
        }
    }

    /**
     * Readies the faces in stack order. The first [visible] come at once; the others wait until
     * the entrance is over and stop at the budget, so that they never push out the visible ones.
     */
    suspend fun preload(srcs: List<String>, visible: Int, size: FaceSize) {
        val current = srcs.toHashSet()
        cache.snapshot().keys.filter { it.src !in current || it.size != size }.forEach { cache.remove(it) }
        srcs.take(visible).forEach { load(it, size) }
        delay(800)
        for (src in srcs.drop(visible)) {
            if (cache.size() + size.w * size.h * 4 > cache.maxSize()) break
            load(src, size)
        }
    }

    private fun build(src: String, size: FaceSize): Bitmap {
        val full = host.pictures.get(src) ?: host.decode(src).also { host.pictures.put(src, it) }
        // Covers the card the same way ContentScale.Crop does, and never scales a picture up.
        val scale = max(size.w.toFloat() / full.width, size.h.toFloat() / full.height)
        val fitted = if (scale < 1f) Bitmap.createScaledBitmap(
            full, ceil(full.width * scale).toInt(), ceil(full.height * scale).toInt(), true
        ) else full
        val uploaded = runCatching { fitted.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (uploaded == null) return fitted.also { it.prepareToDraw() }
        if (fitted !== full) fitted.recycle()
        return uploaded
    }
}
