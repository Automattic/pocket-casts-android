package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.os.Build
import java.io.File

// Lossy WebP is far smaller than PNG for cover art but needs API 30, so older devices keep PNG.
private val artworkFormat = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
    Bitmap.CompressFormat.WEBP_LOSSY
} else {
    Bitmap.CompressFormat.PNG
}

internal val artworkFileExtension = if (artworkFormat == Bitmap.CompressFormat.PNG) "png" else "webp"

// PNG ignores the quality.
private const val ARTWORK_QUALITY = 90

// Recycles the bitmap once it is written.
internal fun Bitmap.writeToTempFile(directory: File, prefix: String): File {
    val file = File.createTempFile(prefix, ".$artworkFileExtension", directory)
    try {
        file.outputStream().use { output ->
            check(compress(artworkFormat, ARTWORK_QUALITY, output)) { "Failed to encode artwork" }
        }
    } catch (exception: Exception) {
        file.delete()
        throw exception
    } finally {
        recycle()
    }
    return file
}
