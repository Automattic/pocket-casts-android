package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.os.Build
import androidx.core.graphics.createBitmap
import au.com.shiftyjelly.pocketcasts.utils.extensions.sha256
import java.io.File

/** Keeps one sRGB copy of the now playing artwork, as Android 17 SystemUI crash loops on some ICC profiles. */
internal class NowPlayingArtworkStore(
    private val directory: File,
) {
    companion object {
        internal const val DIRECTORY = "now_playing_artwork"
    }

    /** Returns the sRGB copy for [sourceKey], writing it from [loadBitmap] (never recycled) if missing, or null. */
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
