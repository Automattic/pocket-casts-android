package au.com.shiftyjelly.pocketcasts.models.entity

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkTest {
    @Test
    fun `created at pattern uses the calendar year at the end of December`() {
        // The week of December 29, 2025 belongs to 2026.
        val createdAt = LocalDateTime.of(2025, 12, 29, 15, 30)
        val bookmark = Bookmark(createdAt = Date.from(createdAt.atZone(ZoneId.systemDefault()).toInstant()), uuid = "uuid")

        val formatter = DateTimeFormatter.ofPattern(bookmark.createdAtDatePattern(), Locale.US)

        assertEquals("Dec 29, 2025 3:30 PM", createdAt.format(formatter))
    }
}
