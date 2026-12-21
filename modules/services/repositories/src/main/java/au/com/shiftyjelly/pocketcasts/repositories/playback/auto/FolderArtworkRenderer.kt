package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.createBitmap
import au.com.shiftyjelly.pocketcasts.models.entity.Folder
import kotlin.math.max

// Like the phone's folder tile but without the name, because Android Auto and Automotive show it under the artwork.
internal object FolderArtworkRenderer {
    const val SIZE_PX = 960
    const val SLOT_SIZE_PX = 380

    private const val PADDING_PX = 80f
    private const val GAP_PX = 40f
    private const val SLOT_CORNER_PX = 24f
    private const val EMPTY_SLOT_COLOR = 0x1F000000
    private const val SHADE_BOTTOM_COLOR = 0x33000000

    fun slotBounds(index: Int): RectF {
        val column = index % 2
        val row = index / 2
        val left = PADDING_PX + column * (SLOT_SIZE_PX + GAP_PX)
        val top = PADDING_PX + row * (SLOT_SIZE_PX + GAP_PX)
        return RectF(left, top, left + SLOT_SIZE_PX, top + SLOT_SIZE_PX)
    }

    fun render(colorIndex: Int, isDark: Boolean, artwork: List<Bitmap?>): Bitmap {
        val bitmap = createBitmap(SIZE_PX, SIZE_PX)
        val canvas = Canvas(bitmap)
        val size = SIZE_PX.toFloat()

        canvas.drawColor(Folder.Colors.get(colorIndex, isDark))
        val shadePaint = Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, size, Color.TRANSPARENT, SHADE_BOTTOM_COLOR, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size, size, shadePaint)

        val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMPTY_SLOT_COLOR }
        repeat(FolderArtworkRequest.MAX_PODCASTS) { index ->
            val bounds = slotBounds(index)
            val cover = artwork.getOrNull(index)
            val paint = if (cover == null) emptyPaint else coverPaint(cover, bounds)
            canvas.drawRoundRect(bounds, SLOT_CORNER_PX, SLOT_CORNER_PX, paint)
        }
        return bitmap
    }

    // A shader rather than a clip path gives anti-aliased rounded corners.
    private fun coverPaint(cover: Bitmap, bounds: RectF): Paint {
        val scale = max(bounds.width() / cover.width, bounds.height() / cover.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(
                bounds.left + (bounds.width() - cover.width * scale) / 2,
                bounds.top + (bounds.height() - cover.height * scale) / 2,
            )
        }
        val shader = BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        return Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
    }
}
