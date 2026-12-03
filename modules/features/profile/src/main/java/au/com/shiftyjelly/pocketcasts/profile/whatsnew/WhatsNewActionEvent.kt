package au.com.shiftyjelly.pocketcasts.profile.whatsnew

import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag

internal enum class WhatsNewActionEvent(val key: String) {
    OpenPodcasts("open_podcasts"),
    OpenDiscover("open_discover"),
    OpenUpNext("open_up_next"),
    OpenPlaylists("open_playlists"),
    OpenProfile("open_profile"),
    OpenSettings("open_settings"),
    OpenUpsell("open_upsell"),
    CreatePlaylist("create_playlist"),
    OpenLink("open_link"),
    OpenNetworks("open_networks"),
    OpenFiles("open_files"),
    OpenPlayback("open_playback"),
    ;

    companion object {
        fun fromKey(key: String) = entries.firstOrNull { it.key == key }?.takeIf { it.isAvailable }

        private val WhatsNewActionEvent.isAvailable
            get() = this != OpenPlayback || FeatureFlag.isEnabled(Feature.PLAYBACK_2026)
    }
}
