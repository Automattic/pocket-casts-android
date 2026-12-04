package au.com.shiftyjelly.pocketcasts.repositories.playback

import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls

internal const val APP_ACTION_ADD_BOOKMARK = "addBookmark"

internal const val CAR_BOOKMARK_CONFIRMATION_MS = 2000L

internal fun shouldShowCarBookmarkAction(
    isFeatureEnabled: Boolean,
    isCarConnected: Boolean,
    canAddBookmark: Boolean,
    hasEpisode: Boolean,
    customActionsVisible: Boolean,
): Boolean = isFeatureEnabled && isCarConnected && canAddBookmark && hasEpisode && customActionsVisible

/**
 * Builds the custom actions for [controls], inserting [bookmarkButton] right after the speed action,
 * or at the end when speed isn't shown. The bookmark is added on top of the user's visible actions,
 * so none of them is pushed out.
 */
internal fun <T : Any> buildActionsWithBookmark(
    controls: List<MediaNotificationControls>,
    bookmarkButton: T?,
    buildButton: (MediaNotificationControls) -> T?,
): List<T> {
    val buttons = mutableListOf<T>()
    var pendingBookmark = bookmarkButton
    controls.forEach { control ->
        val button = buildButton(control) ?: return@forEach
        buttons.add(button)
        if (control == MediaNotificationControls.PlaybackSpeed && pendingBookmark != null) {
            buttons.add(pendingBookmark)
            pendingBookmark = null
        }
    }
    pendingBookmark?.let(buttons::add)
    return buttons
}
