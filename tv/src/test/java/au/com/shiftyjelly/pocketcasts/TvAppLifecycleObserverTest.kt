package au.com.shiftyjelly.pocketcasts

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import au.com.shiftyjelly.pocketcasts.analytics.AppLifecycleAnalytics
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.podcast.PodcastManager
import au.com.shiftyjelly.pocketcasts.repositories.sync.SyncManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

private const val PACKAGE_NAME = "au.com.shiftyjelly.pocketcasts.tv"
private const val VERSION_CODE_FRESH_INSTALL = 0
private const val VERSION_CODE_PREVIOUS = 1
private const val VERSION_CODE_CURRENT = 2

private val NOW = Instant.parse("2026-12-15T12:00:00Z")
private val TWO_MINUTES_AGO = NOW.minusSeconds(120).toEpochMilli()
private val THIRTY_SECONDS_AGO = NOW.minusSeconds(30).toEpochMilli()

@RunWith(MockitoJUnitRunner::class)
class TvAppLifecycleObserverTest {

    @Mock private lateinit var context: Context

    @Mock private lateinit var packageManager: PackageManager

    @Mock private lateinit var appLifecycleAnalytics: AppLifecycleAnalytics

    @Mock private lateinit var settings: Settings

    @Mock private lateinit var syncManager: SyncManager

    @Mock private lateinit var podcastManager: PodcastManager

    @Mock private lateinit var appLifecycleOwner: LifecycleOwner

    @Mock private lateinit var appLifecycle: Lifecycle

    private lateinit var observer: TvAppLifecycleObserver

    @Before
    fun setUp() {
        observer = TvAppLifecycleObserver(
            appContext = context,
            appLifecycleAnalytics = appLifecycleAnalytics,
            settings = settings,
            syncManager = syncManager,
            podcastManager = podcastManager,
            clock = Clock.fixed(NOW, ZoneOffset.UTC),
            appLifecycleOwner = appLifecycleOwner,
        )
    }

    @Test
    fun handlesNewInstall() {
        stubInstalledVersion()
        whenever(settings.getMigratedVersionCode()).thenReturn(VERSION_CODE_FRESH_INSTALL)

        observer.setup()

        verify(appLifecycleAnalytics).onNewApplicationInstall()
        verify(appLifecycleAnalytics, never()).onApplicationUpgrade(any())
        verify(settings).setMigratedVersionCode(VERSION_CODE_CURRENT)
    }

    @Test
    fun handlesUpgrade() {
        stubInstalledVersion()
        whenever(settings.getMigratedVersionCode()).thenReturn(VERSION_CODE_PREVIOUS)

        observer.setup()

        verify(appLifecycleAnalytics).onApplicationUpgrade(VERSION_CODE_PREVIOUS)
        verify(appLifecycleAnalytics, never()).onNewApplicationInstall()
        verify(settings).setMigratedVersionCode(VERSION_CODE_CURRENT)
    }

    @Test
    fun sameVersionDoesNotTrackOrRewriteMigratedVersion() {
        stubInstalledVersion()
        whenever(settings.getMigratedVersionCode()).thenReturn(VERSION_CODE_CURRENT)

        observer.setup()

        verify(appLifecycleAnalytics, never()).onNewApplicationInstall()
        verify(appLifecycleAnalytics, never()).onApplicationUpgrade(any())
        verify(settings, never()).setMigratedVersionCode(any())
    }

    @Test
    fun firstResumeAfterLaunchDoesNotRefresh() {
        observer.onResume(appLifecycleOwner)

        verify(podcastManager, never()).refreshPodcasts(any())
    }

    @Test
    fun returningFromBackgroundRefreshesWhenSignedIn() {
        stubSignedIn()
        whenever(settings.getLastRefreshTime()).thenReturn(TWO_MINUTES_AGO)

        returnFromBackground()

        verify(podcastManager).refreshPodcasts(any())
    }

    @Test
    fun returningFromBackgroundSkipsRefreshWhenLastRefreshWasRecent() {
        stubSignedIn()
        whenever(settings.getLastRefreshTime()).thenReturn(THIRTY_SECONDS_AGO)

        returnFromBackground()

        verify(podcastManager, never()).refreshPodcasts(any())
    }

    @Test
    fun returningFromBackgroundSkipsRefreshWhenSignedOut() {
        whenever(syncManager.isLoggedIn()).thenReturn(false)

        returnFromBackground()

        verify(podcastManager, never()).refreshPodcasts(any())
    }

    @Test
    fun returningFromBackgroundSkipsRefreshWhenFullySignedOut() {
        whenever(syncManager.isLoggedIn()).thenReturn(true)
        whenever(settings.getFullySignedOut()).thenReturn(true)

        returnFromBackground()

        verify(podcastManager, never()).refreshPodcasts(any())
    }

    @Test
    fun resumeWithoutGoingToBackgroundDoesNotRefresh() {
        stubSignedIn()
        whenever(settings.getLastRefreshTime()).thenReturn(TWO_MINUTES_AGO)
        returnFromBackground()

        observer.onPause(appLifecycleOwner)
        observer.onResume(appLifecycleOwner)

        verify(podcastManager).refreshPodcasts(any())
    }

    private fun returnFromBackground() {
        observer.onResume(appLifecycleOwner)
        observer.onPause(appLifecycleOwner)
        observer.onStop(appLifecycleOwner)
        observer.onStart(appLifecycleOwner)
        observer.onResume(appLifecycleOwner)
    }

    private fun stubSignedIn() {
        whenever(syncManager.isLoggedIn()).thenReturn(true)
        whenever(settings.getFullySignedOut()).thenReturn(false)
    }

    @Suppress("DEPRECATION")
    private fun stubInstalledVersion() {
        whenever(context.packageName).thenReturn(PACKAGE_NAME)
        whenever(context.packageManager).thenReturn(packageManager)
        whenever(packageManager.getPackageInfo(PACKAGE_NAME, 0)).thenReturn(
            PackageInfo().apply { versionCode = VERSION_CODE_CURRENT },
        )
        whenever(appLifecycleOwner.lifecycle).thenReturn(appLifecycle)
    }
}
