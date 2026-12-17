package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.os.Build
import androidx.core.graphics.createBitmap
import au.com.shiftyjelly.pocketcasts.utils.extensions.sha256
import java.io.File

/**
 * Keeps an sRGB copy of the now playing artwork for the media session's album art uri.
 *
 * On the December 2026 Android 17 update, SystemUI decodes the album art uri with ImageDecoder, which returns a bitmap
 * without a colour space for some ICC profiles, such as Apple's Wide Color Sharing Profile. SystemUI then crashes in
 * WallpaperColors.fromBitmap, restarts, reads the uri again and crashes again until the device reboots. Serving a copy
 * that was redrawn into sRGB avoids the crash.
 *
 * Only the current artwork is kept, so the directory never holds more than one file.
 */
internal class NowPlayingArtworkStore(
    private val directory: File,
) {
    /**
     * Returns the sRGB copy for [sourceKey], writing it from [loadBitmap] when it doesn't exist yet.
     * Returns null when the artwork can't be loaded or written, so the caller can fall back to the original uri.
     * [loadBitmap] isn't recycled, because it can belong to the image loader's memory cache.
     */
    @Synchronized
    fun artworkFile(sourceKey: String, loadBitmap: () -> Bitmap?): File? {
        val fileName = sourceKey.sha256() ?: return null
        val cachedFile = File(directory, "$fileName.$artworkFileExtension")
        if (cachedFile.isFile) return cachedFile

        val bitmap = loadBitmap() ?: return null
        directory.mkdirs()
        // Hashes never start with "_", so the cleanup below can't match the cached file's name.
        val writtenFile = runCatching { bitmap.toSrgbCopy().writeToTempFile(directory, prefix = "_render_") }.getOrNull() ?: return null
        // Renaming within one directory is atomic, so SystemUI never reads a half written file.
        if (!writtenFile.renameTo(cachedFile)) {
            writtenFile.delete()
            return null
        }
        deleteAllExcept(cachedFile)
        return cachedFile
    }

    @Synchronized
    fun clear() {
        directory.listFiles()?.forEach(File::delete)
    }

    private fun deleteAllExcept(keep: File) {
        directory.listFiles { file -> file != keep }?.forEach(File::delete)
    }

    private fun Bitmap.toSrgbCopy(): Bitmap {
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && config == Bitmap.Config.HARDWARE
        val source = if (isHardware) copy(Bitmap.Config.ARGB_8888, false) else this
        val copy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888, source.hasAlpha(), ColorSpace.get(ColorSpace.Named.SRGB))
        } else {
            createBitmap(source.width, source.height)
        }
        Canvas(copy).drawBitmap(source, 0f, 0f, null)
        if (source !== this) source.recycle()
        return copy
    }
}
