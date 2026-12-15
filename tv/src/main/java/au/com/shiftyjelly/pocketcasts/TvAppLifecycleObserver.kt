package au.com.shiftyjelly.pocketcasts

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import au.com.shiftyjelly.pocketcasts.analytics.AppLifecycleAnalytics
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.sync.SyncManager
import au.com.shiftyjelly.pocketcasts.utils.getVersionCode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes

class TvAppLifecycleObserver(
    private val appContext: Context,
    private val appLifecycleAnalytics: AppLifecycleAnalytics,
    private val settings: Settings,
    private val syncManager: SyncManager,
    private val podcastManager: PodcastManager,
    private val clock: Clock,
    private val appLifecycleOwner: LifecycleOwner,
) : DefaultLifecycleObserver {

    @Inject
    constructor(
        @ApplicationContext appContext: Context,
        appLifecycleAnalytics: AppLifecycleAnalytics,
        settings: Settings,
        syncManager: SyncManager,
        podcastManager: PodcastManager,
        clock: Clock,
    ) : this(
        appContext = appContext,
        appLifecycleAnalytics = appLifecycleAnalytics,
        settings = settings,
        syncManager = syncManager,
        podcastManager = podcastManager,
        clock = clock,
        appLifecycleOwner = ProcessLifecycleOwner.get(),
    )

    private var wasInBackground = false

    fun setup() {
        appLifecycleOwner.lifecycle.addObserver(this)
        handleNewInstallOrUpgrade()
    }

    override fun onResume(owner: LifecycleOwner) {
        super.onResume(owner)
        appLifecycleAnalytics.onApplicationEnterForeground()
        if (wasInBackground) {
            wasInBackground = false
            refreshPodcastsIfRequired()
        }
    }

    override fun onPause(owner: LifecycleOwner) {
        super.onPause(owner)
        appLifecycleAnalytics.onApplicationEnterBackground()
    }

    override fun onStop(owner: LifecycleOwner) {
        super.onStop(owner)
        wasInBackground = true
    }

    // The launch refresh is handled by TvOnboardingViewModel.refreshOnLaunch, so this only runs when
    // the app returns from the background. A TV app can stay in memory for days without being
    // relaunched, so without this the episode lists would never update.
    private fun refreshPodcastsIfRequired() {
        if (!syncManager.isLoggedIn() || settings.getFullySignedOut()) {
            return
        }
        val sinceLastRefresh = clock.millis() - settings.getLastRefreshTime()
        if (sinceLastRefresh > MIN_TIME_BETWEEN_REFRESHES.inWholeMilliseconds) {
            podcastManager.refreshPodcasts("tv - return to app")
        }
    }

    private fun handleNewInstallOrUpgrade() {
        val versionCode = appContext.getVersionCode()
        val previousVersionCode = settings.getMigratedVersionCode()
        if (previousVersionCode == 0) {
            appLifecycleAnalytics.onNewApplicationInstall()
        } else if (previousVersionCode < versionCode) {
            appLifecycleAnalytics.onApplicationUpgrade(previousVersionCode)
        }
        if (previousVersionCode != versionCode) {
            settings.setMigratedVersionCode(versionCode)
        }
    }

    private companion object {
        // Matches the tvOS app's foreground refresh throttle.
        val MIN_TIME_BETWEEN_REFRESHES = 1.minutes
    }
}
