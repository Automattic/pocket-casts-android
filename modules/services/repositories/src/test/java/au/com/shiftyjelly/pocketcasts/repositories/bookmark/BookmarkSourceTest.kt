package au.com.shiftyjelly.pocketcasts.repositories.bookmark

import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import com.automattic.eventhorizon.BookmarkSourceType
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarkSourceTest {

    @Test
    fun `headphone presses keep the headphones source, even in the car`() {
        val source = bookmarkSource(fromMediaAction = false, isAutomotive = false, isAndroidAutoConnected = true)

        assertEquals(BookmarkSource(BookmarkSourceType.Headphones, SourceView.HEADPHONES), source)
    }

    @Test
    fun `media action in Android Auto`() {
        val source = bookmarkSource(fromMediaAction = true, isAutomotive = false, isAndroidAutoConnected = true)

        assertEquals(BookmarkSource(BookmarkSourceType.AndroidAuto, SourceView.ANDROID_AUTO), source)
    }

    @Test
    fun `media action in Automotive`() {
        val source = bookmarkSource(fromMediaAction = true, isAutomotive = true, isAndroidAutoConnected = false)

        assertEquals(BookmarkSource(BookmarkSourceType.Automotive, SourceView.AUTOMOTIVE), source)
    }

    @Test
    fun `media action from the phone notification`() {
        val source = bookmarkSource(fromMediaAction = true, isAutomotive = false, isAndroidAutoConnected = false)

        assertEquals(BookmarkSource(BookmarkSourceType.Unknown, SourceView.NOTIFICATION), source)
    }
}
