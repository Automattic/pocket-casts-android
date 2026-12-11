package au.com.shiftyjelly.pocketcasts.repositories.playback

import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.preferences.Settings.MediaNotificationControls

/** The custom actions to show in the media session, or none when the user turned them off. */
internal fun Settings.visibleMediaControls(): List<MediaNotificationControls> {
    if (!customMediaActionsVisibility.value) return emptyList()
    return MediaNotificationControls.visibleItems(
        items = mediaControlItems.value,
        canAddBookmark = cachedSubscription.value != null,
    )
}
