package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import au.com.shiftyjelly.pocketcasts.images.R as IR

// The phone's missing artwork image, so Android Auto and Automotive don't fall back to the car's own icon.
internal object DefaultArtwork {
    private const val FILE_SIZE_PX = 480

    fun bitmap(context: Context, isDark: Boolean, sizePx: Int): Bitmap? {
        return ContextCompat.getDrawable(context, drawableId(isDark))
            ?.toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }

    fun file(context: Context, isDark: Boolean): File? {
        val name = if (isDark) "auto_default_artwork_dark" else "auto_default_artwork"
        val file = File(context.cacheDir, "$name.$artworkFileExtension")
        if (file.exists()) return file

        val bitmap = bitmap(context, isDark, FILE_SIZE_PX) ?: return null
        val tempFile = bitmap.writeToTempFile(context.cacheDir, prefix = "default_artwork_")
        if (!tempFile.renameTo(file)) {
            tempFile.delete()
        }
        return file.takeIf(File::exists)
    }

    @DrawableRes
    fun drawableId(isDark: Boolean): Int {
        return if (isDark) IR.drawable.defaultartwork_dark else IR.drawable.defaultartwork
    }
}

internal val Configuration.isNightMode: Boolean
    get() = (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
