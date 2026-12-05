package au.com.shiftyjelly.pocketcasts.repositories.bookmark

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import au.com.shiftyjelly.pocketcasts.analytics.SourceView
import au.com.shiftyjelly.pocketcasts.deeplink.AddBookmarkDeepLink
import au.com.shiftyjelly.pocketcasts.deeplink.ChangeBookmarkTitleDeepLink
import au.com.shiftyjelly.pocketcasts.deeplink.DeleteBookmarkDeepLink
import au.com.shiftyjelly.pocketcasts.deeplink.ShowBookmarkDeepLink
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.R
import au.com.shiftyjelly.pocketcasts.repositories.notification.NotificationOpenReceiverActivity
import au.com.shiftyjelly.pocketcasts.repositories.playback.PlaybackManager
import au.com.shiftyjelly.pocketcasts.utils.AppPlatform
import au.com.shiftyjelly.pocketcasts.utils.Util
import au.com.shiftyjelly.pocketcasts.utils.extensions.isAppForeground
import au.com.shiftyjelly.pocketcasts.utils.featureflag.Feature
import au.com.shiftyjelly.pocketcasts.utils.featureflag.FeatureFlag
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.automattic.eventhorizon.BookmarkSourceType
import au.com.shiftyjelly.pocketcasts.images.R as IR
import au.com.shiftyjelly.pocketcasts.localization.R as LR

class BookmarkHelper(
    private val playbackManager: PlaybackManager,
    private val bookmarkManager: BookmarkManager,
    private val settings: Settings,
) {
    suspend fun handleAddBookmarkAction(
        context: Context,
        isAndroidAutoConnected: Boolean,
    ) {
        if (!shouldAllowAddBookmark()) return
        if (context.isAppForeground() &&
            Util.getAppPlatform(context) == AppPlatform.Phone &&
            !isAndroidAutoConnected
        ) {
            val bookmarkIntent = AddBookmarkDeepLink.toIntent(context)
            context.startActivity(bookmarkIntent)
        } else {
            if (playbackManager.getCurrentEpisode() == null) return

            val episode = playbackManager.getCurrentEpisode() ?: return
            val timeInSecs = playbackManager.getCurrentTimeMs(episode) / 1000

            // Load existing bookmark
            var bookmark = bookmarkManager.findByEpisodeTime(
                episode = episode,
                timeSecs = timeInSecs,
            )

            val isNew = bookmark == null
            if (bookmark == null) {
                bookmark = bookmarkManager.add(
                    episode = episode,
                    timeSecs = timeInSecs,
                    title = context.getString(LR.string.bookmark),
                    creationSource = BookmarkSourceType.Headphones,
                )
            }

            if (isNew && FeatureFlag.isEnabled(Feature.SMART_BOOKMARKS)) {
                bookmarkManager.enrichBookmark(bookmark, SourceView.HEADPHONES.analyticsValue)
            }
            if (settings.headphoneControlsPlayBookmarkConfirmationSound.value) {
                playbackManager.playBookmarkTone()
            }

            buildAndShowNotification(context, bookmark.uuid)
        }
    }

    /**
     * Adds a bookmark at the current position from an Android Auto or Automotive button.
     * Never opens the app or plays the confirmation tone. Returns true when a bookmark exists after the call.
     */
    suspend fun addBookmarkFromCar(
        context: Context,
        source: SourceView,
    ): Boolean {
        if (!shouldAllowAddBookmark()) return false
        val episode = playbackManager.getCurrentEpisode() ?: return false
        val timeInSecs = playbackManager.getCurrentTimeMs(episode) / 1000

        val existing = bookmarkManager.findByEpisodeTime(episode = episode, timeSecs = timeInSecs)
        val bookmark = existing ?: bookmarkManager.add(
            episode = episode,
            timeSecs = timeInSecs,
            title = context.getString(LR.string.bookmark),
            creationSource = carBookmarkSourceType(),
        )
        if (existing == null && FeatureFlag.isEnabled(Feature.SMART_BOOKMARKS)) {
            bookmarkManager.enrichBookmark(bookmark, source.analyticsValue)
        }
        buildAndShowNotification(context, bookmark.uuid)
        return true
    }

    fun shouldAllowAddBookmark() = settings.cachedSubscription.value != null
}

// TODO: Use an Android Auto / Automotive value once the Event Horizon bookmark source schema has one.
internal fun carBookmarkSourceType() = BookmarkSourceType.Unknown

private fun buildAndShowNotification(
    context: Context,
    bookmarkUuid: String,
) {
    val changeTitleAction = NotificationCompat.Action(
        IR.drawable.ic_notification_edit,
        context.getString(LR.string.bookmark_notification_action_change_title),
        buildPendingIntent(context, ChangeBookmarkTitleDeepLink(bookmarkUuid, sourceView = SourceView.NOTIFICATION_BOOKMARK.key).toIntent(context)),
    )

    val deleteAction = NotificationCompat.Action(
        R.drawable.ic_delete_black,
        context.getString(LR.string.bookmark_notification_action_delete_title),
        buildPendingIntent(context, DeleteBookmarkDeepLink(bookmarkUuid).toIntent(context)),
    )

    val originalContentIntent = ShowBookmarkDeepLink(bookmarkUuid).toIntent(context)
    val contentIntent = if (Util.getAppPlatform(context) == AppPlatform.Phone) {
        PendingIntent.getActivity(
            context,
            0,
            NotificationOpenReceiverActivity.toDeeplinkIntentRelay(context, originalContentIntent),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    } else {
        buildPendingIntent(context, originalContentIntent)
    }
    val notification = NotificationCompat.Builder(
        context,
        Settings.NotificationChannel.NOTIFICATION_CHANNEL_ID_BOOKMARK.id,
    )
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setContentTitle(context.getString(LR.string.bookmark_notification_title_added))
        .setContentText(context.getString(LR.string.bookmark_notification_content_tap_to_view))
        .setSmallIcon(IR.drawable.notification)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(contentIntent)
        .addAction(changeTitleAction)
        .addAction(deleteAction)
        .build()
    if (ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    ) {
        NotificationManagerCompat.from(context)
            .notify(Settings.NotificationId.BOOKMARK.value, notification)
    } else {
        LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, "Post notification permission not granted.")
    }
}

private fun buildPendingIntent(
    context: Context,
    intent: Intent?,
) = PendingIntent.getActivity(
    context,
    0,
    intent,
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)
