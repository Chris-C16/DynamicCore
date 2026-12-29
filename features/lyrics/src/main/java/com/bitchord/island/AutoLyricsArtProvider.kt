package com.bitchord.island

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Read-only ContentProvider serving the latest rendered square lyrics artwork as PNG
 * for Android Auto 18.3+ MediaMetadata *_URI fields, avoiding Binder bitmap limits
 * and AA inline bitmap caching conflicts.
 */
class AutoLyricsArtProvider : ContentProvider() {

    companion object {
        private const val MAX_RETAINED_VERSIONS = 6L
        private val artVersion = AtomicLong(0L)
        private val versionedPngCache = ConcurrentHashMap<Long, ByteArray>()

        @Volatile
        private var latestPngBytes: ByteArray? = null

        fun updateArtwork(authority: String, bitmap: Bitmap): Uri {
            val out = ByteArrayOutputStream(32 * 1024)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            val pngBytes = out.toByteArray()
            val version = artVersion.incrementAndGet()
            latestPngBytes = pngBytes
            versionedPngCache[version] = pngBytes
            val minKeep = version - MAX_RETAINED_VERSIONS
            if (minKeep > 0L) {
                versionedPngCache.keys.removeIf { it <= minKeep }
            }
            return Uri.parse(AutoLyricsAutoPolicy.buildArtUriString(authority, version))
        }

        fun currentVersion(): Long = artVersion.get()

        fun currentUriOrNull(authority: String): Uri? {
            val version = artVersion.get()
            if (version <= 0L || latestPngBytes == null) return null
            return Uri.parse(AutoLyricsAutoPolicy.buildArtUriString(authority, version))
        }

        private fun resolveBytesForUri(uri: Uri): ByteArray? {
            val requestedVersion = uri.lastPathSegment?.toLongOrNull()
            if (requestedVersion != null) {
                versionedPngCache[requestedVersion]?.let { return it }
            }
            return latestPngBytes
        }
    }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = "image/png"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!mode.startsWith("r")) {
            throw SecurityException("AutoLyricsArtProvider is read-only")
        }
        val bytes = resolveBytesForUri(uri)
            ?: throw FileNotFoundException("No artwork available for $uri")
        return openPipeHelper(uri, "image/png", null, bytes) { output, _, _, _, data ->
            try {
                FileOutputStream(output.fileDescriptor).use { fos ->
                    if (data != null) {
                        fos.write(data)
                        fos.flush()
                    }
                }
            } catch (_: Throwable) {
                // Client disconnected before finishing read; ignore cleanly.
            }
        }
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        val pfd = openFile(uri, mode)
        return AssetFileDescriptor(pfd, 0L, AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException("AutoLyricsArtProvider is read-only")
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        throw UnsupportedOperationException("AutoLyricsArtProvider is read-only")
    }

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int {
        throw UnsupportedOperationException("AutoLyricsArtProvider is read-only")
    }
}
