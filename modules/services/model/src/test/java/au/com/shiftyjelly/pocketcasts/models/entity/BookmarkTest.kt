package au.com.shiftyjelly.pocketcasts.models.entity

import au.com.shiftyjelly.pocketcasts.utils.extensions.toLocalizedFormatPattern
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class BookmarkTest {
    private lateinit var defaultLocale: Locale
    private lateinit var defaultTimeZone: TimeZone

    @Before
    fun setUp() {
        defaultLocale = Locale.getDefault()
        defaultTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
    }

    @After
    fun tearDown() {
        Locale.setDefault(defaultLocale)
        TimeZone.setDefault(defaultTimeZone)
    }

    @Test
    fun `bookmark from the last week of a past year shows its own year`() {
        val createdAt = Date.from(LocalDateTime.of(2025, 12, 29, 10, 0).atZone(ZoneId.systemDefault()).toInstant())
        val bookmark = Bookmark(uuid = "uuid", createdAt = createdAt)

        val text = bookmark.createdAt.toLocalizedFormatPattern(bookmark.createdAtDatePattern())

        assertEquals("Dec 29, 2025 10:00 AM", text)
    }
}
