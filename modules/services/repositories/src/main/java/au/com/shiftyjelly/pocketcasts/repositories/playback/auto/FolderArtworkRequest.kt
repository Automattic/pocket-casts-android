package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import au.com.shiftyjelly.pocketcasts.utils.Util
import au.com.shiftyjelly.pocketcasts.utils.extensions.sha256

// The folder artwork shown in Android Auto and Automotive, encoded in the album art provider's content uri.
internal data class FolderArtworkRequest(
    val folderUuid: String,
    val colorIndex: Int,
    val isDark: Boolean,
    val podcastUuids: List<String>,
) {
    // The palette is in the prefix so a day render doesn't delete the night render as stale, and vice versa.
    val cacheFilePrefix: String get() = "${folderUuid}_${if (isDark) "dark" else "light"}_"

    // Any change to the colour, palette or podcasts gives a new file name.
    val cacheFileName: String get() = "$cacheFilePrefix${contentHash()}.$artworkFileExtension"

    fun toContentUri(context: Context): Uri = Uri.Builder()
        .scheme(SCHEME)
        .authority(folderUuid)
        .appendQueryParameter(PARAM_COLOR, colorIndex.toString())
        .appendQueryParameter(PARAM_DARK, isDark.toString())
        .appendQueryParameter(PARAM_PODCASTS, podcastUuids.joinToString(PODCAST_SEPARATOR))
        .build()
        .asAlbumArtContentUri(context)

    private fun contentHash(): String {
        val content = "$colorIndex:$isDark:${podcastUuids.joinToString(PODCAST_SEPARATOR)}"
        return content.sha256()?.take(HASH_LENGTH) ?: content.hashCode().toString(16)
    }

    companion object {
        const val MAX_PODCASTS = 4

        private const val SCHEME = "pocketcasts-folder-artwork"
        private const val PARAM_COLOR = "color"
        private const val PARAM_DARK = "dark"
        private const val PARAM_PODCASTS = "podcasts"
        private const val PODCAST_SEPARATOR = ","
        private const val HASH_LENGTH = 16
        private val UUID_PATTERN = Regex("^[A-Za-z0-9-]{1,64}$")

        // Android Auto is always dark, while Automotive follows the car's day and night mode.
        fun usesDarkArtwork(context: Context): Boolean {
            return !Util.isAutomotive(context) || context.resources.configuration.isNightMode
        }

        fun create(
            folderUuid: String,
            colorIndex: Int,
            isDark: Boolean,
            podcastUuids: List<String>,
        ) = FolderArtworkRequest(
            folderUuid = folderUuid,
            colorIndex = colorIndex,
            isDark = isDark,
            podcastUuids = podcastUuids.take(MAX_PODCASTS),
        )

        // The provider is exported, so anything malformed is rejected, which also keeps file names safe.
        fun fromPath(path: String): FolderArtworkRequest? {
            val uri = path.toUri()
            if (uri.scheme != SCHEME) return null

            val folderUuid = uri.authority?.takeIf(UUID_PATTERN::matches) ?: return null
            val colorIndex = uri.getQueryParameter(PARAM_COLOR)?.toIntOrNull() ?: return null
            val isDark = uri.getQueryParameter(PARAM_DARK)?.toBooleanStrictOrNull() ?: return null
            val podcastUuids = uri.getQueryParameter(PARAM_PODCASTS)
                .orEmpty()
                .split(PODCAST_SEPARATOR)
                .filter(String::isNotEmpty)
            if (podcastUuids.size > MAX_PODCASTS || !podcastUuids.all(UUID_PATTERN::matches)) return null

            return FolderArtworkRequest(folderUuid, colorIndex, isDark, podcastUuids)
        }
    }
}
