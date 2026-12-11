package au.com.shiftyjelly.pocketcasts.views.helper

object ShowNotesHelper {

    private const val PLAYER_JUMP_TO_URL = "http://localhost/#playerJumpTo="

    // Matches same-page timestamp links such as <a href="#t=14:33">, used by feeds like Syntax.
    // The show notes WebView handles fragment links itself without calling shouldOverrideUrlLoading,
    // so they have to point at the player jump URL to seek. The server escapes the "=" as "&#61;".
    private val fragmentTimeLinkRegex = "href=([\"'])#t(?:=|&#61;|&#x3[dD];|&equals;)(\\d{1,2}(?::\\d{1,2}){1,2})\\1".toRegex()

    fun convertTimesToLinks(html: String): String {
        val htmlWithFragmentLinks = html.replace(fragmentTimeLinkRegex) { match ->
            val (quote, timeskip) = match.destructured
            "href=$quote$PLAYER_JUMP_TO_URL$timeskip$quote"
        }
        return htmlWithFragmentLinks.replace("(\\A|\\s|>|[^a-zsA-Z_0-9/])(\\d{0,2}:?\\d{1,2}:\\d{2})(<|\\s|\\z|[^a-zsA-Z_0-9\"])".toRegex()) { match ->
            return@replace if (matchIsInUrl(match, htmlWithFragmentLinks)) {
                match.value
            } else {
                val (prefix, timeskip, suffix) = match.destructured
                "$prefix<a href=\"$PLAYER_JUMP_TO_URL$timeskip\">$timeskip</a>$suffix"
            }
        }
    }

    // searches for the first closing tag that comes after a potential timeskip and compares it to url closing tag (</a>)
    private fun matchIsInUrl(match: MatchResult, html: String): Boolean {
        // try to find by the <a> tag first (either <a href=...> or <a>)
        val tagRegex = "<a(?:\\s|>)|</a>".toRegex()
        return tagRegex.find(html.substring(match.range.first))?.value == "</a>"
    }
}
