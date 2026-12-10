package au.com.shiftyjelly.pocketcasts.views.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class ShowNotesHelperTest {

    @Test
    fun convertTimesToLinks() {
        var actual = ShowNotesHelper.convertTimesToLinks("<p><strong>57:00</strong> - PDF Assets on iOS</p>")
        var expected = "<p><strong><a href=\"http://localhost/#playerJumpTo=57:00\">57:00</a></strong> - PDF Assets on iOS</p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p><strong>6:20</strong> - How do you see the trend of designers moving from small agencies to product companies?</p>")
        expected = "<p><strong><a href=\"http://localhost/#playerJumpTo=6:20\">6:20</a></strong> - How do you see the trend of designers moving from small agencies to product companies?</p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p><strong>10:00</strong> - Getting work and creating products as an agency</p>")
        expected = "<p><strong><a href=\"http://localhost/#playerJumpTo=10:00\">10:00</a></strong> - Getting work and creating products as an agency</p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("Grizzlies win over the Timberwolves (8:52), from Anthony Davis (25:32), and the Lakers' new life without Kobe (35:35).")
        expected = "Grizzlies win over the Timberwolves (<a href=\"http://localhost/#playerJumpTo=8:52\">8:52</a>), from Anthony Davis (<a href=\"http://localhost/#playerJumpTo=25:32\">25:32</a>), and the Lakers' new life without Kobe (<a href=\"http://localhost/#playerJumpTo=35:35\">35:35</a>)."
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("Grizzlies win over the Timberwolves (8:52, from Anthony Davis 25:32), and the Lakers' new life without Kobe (35:35).")
        expected = "Grizzlies win over the Timberwolves (<a href=\"http://localhost/#playerJumpTo=8:52\">8:52</a>, from Anthony Davis <a href=\"http://localhost/#playerJumpTo=25:32\">25:32</a>), and the Lakers' new life without Kobe (<a href=\"http://localhost/#playerJumpTo=35:35\">35:35</a>)."
        assertEquals(expected, actual)

        // Accidental Tech Podcast - https://nodeweb.pocketcasts.com/admin/podcasts/180561
        actual = ShowNotesHelper.convertTimesToLinks("<li><a href=\"https://overcast.fm/+BtuyYAAIQ/16:45\">Confirmation of John's prediction about face swipe timing</a></li>")
        expected = "<li><a href=\"https://overcast.fm/+BtuyYAAIQ/16:45\">Confirmation of John's prediction about face swipe timing</a></li>"
        assertEquals(expected, actual)

        // Do not replace timeskip when it is in an URL - https://github.com/Automattic/pocket-casts-android/issues/145
        actual = ShowNotesHelper.convertTimesToLinks("<li><a href=\"https://www.theverge.com/2021/12/21/22848957/lg-dualup-32-inch-4k-ultra-fine-monitors-announced-specs\">LG’s new 16:18 monitor looks like a multitasking powerhouse</a></li>")
        expected = "<li><a href=\"https://www.theverge.com/2021/12/21/22848957/lg-dualup-32-inch-4k-ultra-fine-monitors-announced-specs\">LG’s new 16:18 monitor looks like a multitasking powerhouse</a></li>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p>Example <a>10:30</a></p>")
        expected = "<p>Example <a>10:30</a></p>"
        assertEquals(expected, actual)

        // Replace the timestamp if it is outside the <a> tag - https://github.com/Automattic/pocket-casts-android/issues/814
        actual = ShowNotesHelper.convertTimesToLinks("<p>Example 00:00 <a href=\"https://example.com\">Link</a></p>")
        expected = "<p>Example <a href=\"http://localhost/#playerJumpTo=00:00\">00:00</a> <a href=\"https://example.com\">Link</a></p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p>Example 00:00 <a>Link</a></p>")
        expected = "<p>Example <a href=\"http://localhost/#playerJumpTo=00:00\">00:00</a> <a>Link</a></p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p>Example 00:00 <a href=\"https://example00:80.com\">Link</a></p>")
        expected = "<p>Example <a href=\"http://localhost/#playerJumpTo=00:00\">00:00</a> <a href=\"https://example00:80.com\">Link</a></p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p>Example 00:00 <a href=\"https://example.com\">10:30</a></p>")
        expected = "<p>Example <a href=\"http://localhost/#playerJumpTo=00:00\">00:00</a> <a href=\"https://example.com\">10:30</a></p>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<p>Example 00:00 <a>10:30</a></p>")
        expected = "<p>Example <a href=\"http://localhost/#playerJumpTo=00:00\">00:00</a> <a>10:30</a></p>"
        assertEquals(expected, actual)
    }

    // Syntax - https://feed.syntax.fm/rss
    @Test
    fun convertFragmentTimeLinksToPlayerLinks() {
        var actual = ShowNotesHelper.convertTimesToLinks("<li><a href=\"#t=14:33\">14:33</a> Sponsor: Hasura</li>")
        var expected = "<li><a href=\"http://localhost/#playerJumpTo=14:33\">14:33</a> Sponsor: Hasura</li>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<li><a href=\"#t=01:02:03\">01:02:03</a> Sick Picks</li>")
        expected = "<li><a href=\"http://localhost/#playerJumpTo=01:02:03\">01:02:03</a> Sick Picks</li>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<li><a href='#t=7:16'>7:16</a> Designers</li>")
        expected = "<li><a href='http://localhost/#playerJumpTo=7:16'>7:16</a> Designers</li>"
        assertEquals(expected, actual)

        // The show notes server escapes the "=" in the link
        actual = ShowNotesHelper.convertTimesToLinks("<li><strong><a href=\"#t&#61;07:16\">07:16</a></strong> Designers</li>")
        expected = "<li><strong><a href=\"http://localhost/#playerJumpTo=07:16\">07:16</a></strong> Designers</li>"
        assertEquals(expected, actual)

        actual = ShowNotesHelper.convertTimesToLinks("<li><a href=\"#t&#x3D;1:02:03\">1:02:03</a> Sick Picks</li>")
        expected = "<li><a href=\"http://localhost/#playerJumpTo=1:02:03\">1:02:03</a> Sick Picks</li>"
        assertEquals(expected, actual)
    }

    @Test
    fun keepNonTimeFragmentLinks() {
        val html = "<p><a href=\"#top\">Top</a> <a href=\"#t=intro\">Intro</a> <a href=\"https://syntax.fm/#t=14:33\">14:33</a></p>"

        assertEquals(html, ShowNotesHelper.convertTimesToLinks(html))
    }
}
