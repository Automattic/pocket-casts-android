package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.graphics.createBitmap
import kotlin.math.abs
import org.junit.Assert.assertTrue

internal fun solidBitmap(color: Int): Bitmap = createBitmap(32, 32).apply { eraseColor(color) }

internal fun Bitmap.pixelAtCentre(slot: Int): Int {
    val bounds = FolderArtworkRenderer.slotBounds(slot)
    return getPixel(bounds.centerX().toInt(), bounds.centerY().toInt())
}

// Lossy WebP and anti-aliasing shift colours by a step or two.
internal fun assertColorNear(expected: Int, actual: Int) {
    val channels = listOf(Color::red, Color::green, Color::blue)
    assertTrue(
        "expected ${Integer.toHexString(expected)} but was ${Integer.toHexString(actual)}",
        channels.all { channel -> abs(channel(expected) - channel(actual)) <= 2 },
    )
}
