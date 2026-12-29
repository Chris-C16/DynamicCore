package com.bitchord.island

import android.graphics.Bitmap
import android.graphics.Color

/**
 * Pool thread-safe a capacità fissa con eviction LRU per [Bitmap] `ARGB_8888`.
 *
 * Invariante hard DynamicCore: questo pool non invoca mai la dismissione nativa delle bitmap;
 * l'eviction LRU e [clear] rilasciano esclusivamente i riferimenti in memoria lasciando il GC
 * raccogliere in sicurezza eventuali bitmap ancora referenziate da Binder / RemoteViews / RenderThread.
 *
 * Nota d'uso per `RemoteViews` e `ContentProvider`:
 * chiamare [release] **solo** per bitmap scratch temporanee non più referenziate da alcun
 * `RemoteViews` o `ContentProvider` attivo. Per bitmap consegnate direttamente a `RemoteViews` o
 * `ContentProvider`, usare [acquireFreshOrPooled] con `allowPoolReuse = false`.
 */
class LyricsBitmapPool(
    maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    companion object {
        const val DEFAULT_MAX_ENTRIES = 6

        val shared: LyricsBitmapPool = LyricsBitmapPool(DEFAULT_MAX_ENTRIES)
    }

    val maxEntries: Int = maxEntries.coerceAtLeast(1)

    private val lock = Any()
    private val entries = ArrayList<Bitmap>(this.maxEntries)

    /**
     * Acquisisce una [Bitmap] mutabile `ARGB_8888` di dimensioni [width] x [height] già pulita
     * con [Color.TRANSPARENT], riutilizzando dal pool una bitmap compatibile se disponibile.
     */
    fun acquire(width: Int, height: Int): Bitmap {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)

        val reused = synchronized(lock) {
            var found: Bitmap? = null
            for (i in entries.lastIndex downTo 0) {
                val candidate = entries[i]
                if (candidate.isRecycled || !candidate.isMutable || candidate.config != Bitmap.Config.ARGB_8888) {
                    entries.removeAt(i)
                    continue
                }
                if (candidate.width == safeW && candidate.height == safeH) {
                    found = entries.removeAt(i)
                    break
                }
            }
            found
        }

        if (reused != null) {
            reused.eraseColor(Color.TRANSPARENT)
            return reused
        }

        return Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    /**
     * Variante sicura per chiamanti che producono bitmap sia scratch (riutilizzabili) sia
     * destinate a `RemoteViews` / `ContentProvider` (`allowPoolReuse = false` alloca sempre
     * una nuova istanza `ARGB_8888` pulita evitando alias concorrenti).
     */
    fun acquireFreshOrPooled(
        width: Int,
        height: Int,
        allowPoolReuse: Boolean
    ): Bitmap {
        if (allowPoolReuse) return acquire(width, height)
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        return Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
        }
    }

    /**
     * Restituisce al pool una bitmap scratch `ARGB_8888` mutabile e integra.
     * Se il pool supera [maxEntries], rimuove il riferimento LRU più vecchio senza mai
     * invalidare manualmente la memoria nativa della bitmap.
     *
     * @return `true` se la bitmap è stata reinserita nel pool, `false` se scartata.
     */
    fun release(bitmap: Bitmap?): Boolean {
        if (bitmap == null || bitmap.isRecycled || !bitmap.isMutable) return false
        if (bitmap.config != Bitmap.Config.ARGB_8888) return false
        if (bitmap.width <= 0 || bitmap.height <= 0) return false

        synchronized(lock) {
            for (i in entries.indices) {
                if (entries[i] === bitmap) return false
            }
            while (entries.size >= maxEntries) {
                entries.removeAt(0)
            }
            entries.add(bitmap)
        }
        return true
    }

    /**
     * Svuota il pool rimuovendo tutti i riferimenti detenuti.
     */
    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    fun size(): Int = synchronized(lock) { entries.size }
}
