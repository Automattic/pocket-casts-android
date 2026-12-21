package au.com.shiftyjelly.pocketcasts.repositories.sync

import android.content.Context
import android.content.res.Resources
import au.com.shiftyjelly.pocketcasts.analytics.testing.TestEventSink
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.preferences.AccessToken
import au.com.shiftyjelly.pocketcasts.preferences.RefreshToken
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.notification.NotificationManager
import au.com.shiftyjelly.pocketcasts.repositories.notification.OnboardingNotificationType
import au.com.shiftyjelly.pocketcasts.servers.sync.FileAccount
import au.com.shiftyjelly.pocketcasts.servers.sync.FilePost
import au.com.shiftyjelly.pocketcasts.servers.sync.PodcastEpisodesResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.SyncServiceManager
import au.com.shiftyjelly.pocketcasts.servers.sync.UserChangeResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.forgotpassword.ForgotPasswordResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.login.DeviceTokenResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.login.LoginTokenResponse
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.LoginIdentityType
import com.automattic.eventhorizon.OnboardingFlowType
import com.automattic.eventhorizon.SignInSourceType
import com.automattic.eventhorizon.UserAccountCreatedEvent
import com.automattic.eventhorizon.UserAccountCreationFailedEvent
import com.automattic.eventhorizon.UserAccountDeletedEvent
import com.automattic.eventhorizon.UserSignedInEvent
import com.automattic.eventhorizon.UserSigninFailedEvent
import com.squareup.moshi.Moshi
import java.util.Date
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mock
import org.mockito.MockitoAnnotations
import org.mockito.junit.MockitoJUnitRunner
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import retrofit2.HttpException
import retrofit2.Response
import au.com.shiftyjelly.pocketcasts.localization.R as LR

@RunWith(MockitoJUnitRunner::class)
class SyncManagerImplTest {

    @Mock
    private lateinit var context: Context

    @Mock
    private lateinit var settings: Settings

    @Mock
    private lateinit var syncAccountManager: SyncAccountManager

    @Mock
    private lateinit var syncServiceManager: SyncServiceManager

    @Mock
    private lateinit var moshi: Moshi

    @Mock
    private lateinit var notificationManager: NotificationManager

    private lateinit var syncManager: SyncManagerImpl
    private val eventSink = TestEventSink()

    @Before
    fun setUp() {
        MockitoAnnotations.openMocks(this)

        syncManager = SyncManagerImpl(
            eventHorizon = EventHorizon(eventSink),
            context = context,
            settings = settings,
            syncAccountManager = syncAccountManager,
            syncServiceManager = syncServiceManager,
            moshi = moshi,
            notificationManager = notificationManager,
        )
    }

    @Test
    fun `should update user interaction with sync feature on user registration with password`() = runTest {
        val response = createMockLoginResponse(isNew = true)
        whenever(syncServiceManager.register(any(), any())).thenReturn(response)
        syncManager.createUserWithEmailAndPassword("test@example.com", "password123", SignInSource.UserInitiated.Onboarding)
        verifyNotificationCalled()
    }

    @Test
    fun `should update user interaction with sync feature on user registration with google account`() = runTest {
        val response = createMockLoginResponse(isNew = true)
        whenever(syncServiceManager.loginGoogle(any())).thenReturn(response)
        syncManager.loginWithGoogle("google_token", SignInSource.UserInitiated.Onboarding)
        verifyNotificationCalled()
    }

    @Test
    fun `account created with password reports the onboarding flow`() = runTest {
        whenever(syncServiceManager.register(any(), any())).thenReturn(createMockLoginResponse(isNew = true))

        syncManager.createUserWithEmailAndPassword(
            email = "test@example.com",
            password = "password123",
            signInSource = SignInSource.UserInitiated.Onboarding,
            flow = OnboardingFlowType.AccountEncouragement,
        )

        assertEquals(
            UserAccountCreatedEvent(
                source = LoginIdentityType.Password,
                sourceInCode = SignInSourceType.Onboarding,
                redirectPath = "none",
                flow = OnboardingFlowType.AccountEncouragement,
            ),
            eventSink.pollEvent(),
        )
    }

    @Test
    fun `account created with google reports the onboarding flow`() = runTest {
        whenever(syncServiceManager.loginGoogle(any())).thenReturn(createMockLoginResponse(isNew = true))

        syncManager.loginWithGoogle(
            idToken = "google_token",
            signInSource = SignInSource.UserInitiated.Onboarding,
            flow = OnboardingFlowType.AccountEncouragement,
        )

        assertEquals(
            UserAccountCreatedEvent(
                source = LoginIdentityType.Google,
                sourceInCode = SignInSourceType.Onboarding,
                redirectPath = "none",
                flow = OnboardingFlowType.AccountEncouragement,
            ),
            eventSink.pollEvent(),
        )
    }

    @Test
    fun `should not update user interaction when is not user registration`() = runTest {
        val response = createMockLoginResponse(isNew = false)
        whenever(syncServiceManager.loginGoogle(any())).thenReturn(response)
        syncManager.loginWithGoogle("google_token", SignInSource.UserInitiated.Onboarding)
        verifyNotificationNotCalled()
    }

    @Test
    fun `device auth login as new account fires account created event`() = runTest {
        whenever(syncServiceManager.deviceToken(any())).thenReturn(createDeviceTokenResponse())
        syncManager.loginWithDeviceAuth("device-code", SignInSource.UserInitiated.Onboarding, isNewAccount = true)
        assertEquals(
            UserAccountCreatedEvent(
                source = LoginIdentityType.QrCode,
                sourceInCode = SignInSourceType.Onboarding,
                redirectPath = "none",
                flow = OnboardingFlowType.Unknown,
            ),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        verifyNotificationCalled()
    }

    @Test
    fun `device auth login as existing account fires signed in event`() = runTest {
        whenever(syncServiceManager.deviceToken(any())).thenReturn(createDeviceTokenResponse())
        syncManager.loginWithDeviceAuth("device-code", SignInSource.UserInitiated.Onboarding, isNewAccount = false)
        assertEquals(
            UserSignedInEvent(
                source = LoginIdentityType.QrCode,
                sourceInCode = SignInSourceType.Onboarding,
                redirectPath = "none",
            ),
            eventSink.pollEvent(),
        )
        assertTrue(eventSink.isEmpty())
        verifyNotificationNotCalled()
    }

    @Test
    fun `device auth failure as new account fires account creation failed event`() = runTest {
        stubResources()
        whenever(syncServiceManager.deviceToken(any())).thenThrow(RuntimeException("boom"))
        syncManager.loginWithDeviceAuth("device-code", SignInSource.UserInitiated.Onboarding, isNewAccount = true)
        assertTrue(eventSink.pollEvent() is UserAccountCreationFailedEvent)
    }

    @Test
    fun `device auth failure as existing account fires signin failed event`() = runTest {
        stubResources()
        whenever(syncServiceManager.deviceToken(any())).thenThrow(RuntimeException("boom"))
        syncManager.loginWithDeviceAuth("device-code", SignInSource.UserInitiated.Onboarding, isNewAccount = false)
        assertTrue(eventSink.pollEvent() is UserSigninFailedEvent)
    }

    @Test
    fun `deleting the account fires account deleted event when the server reports success`() = runTest {
        val response = UserChangeResponse(success = true, message = null)
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.deleteAccount(AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.deleteAccount())
        assertEquals(UserAccountDeletedEvent, eventSink.pollEvent())
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `deleting the account fires no event when the server reports failure`() = runTest {
        val response = UserChangeResponse(success = false, message = "error")
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.deleteAccount(AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.deleteAccount())
        assertTrue(eventSink.isEmpty())
    }

    @Test
    fun `signed playback url is fetched with the cached token`() = runTest {
        val episode = UserEpisode(uuid = "episode-uuid", publishedDate = Date())
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.getSignedPlaybackUrl(episode, AccessToken("access-token"))).thenReturn("https://files.example.com/signed")

        assertEquals("https://files.example.com/signed", syncManager.getSignedPlaybackUrl(episode))
    }

    @Test
    fun `signed playback url is retried with a refreshed token when unauthorized`() = runTest {
        val episode = UserEpisode(uuid = "episode-uuid", publishedDate = Date())
        val expiredToken = AccessToken("expired-access-token")
        val freshToken = AccessToken("fresh-access-token")
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(expiredToken, freshToken)
        whenever(syncServiceManager.getSignedPlaybackUrl(episode, expiredToken))
            .thenThrow(HttpException(Response.error<String>(401, "".toResponseBody())))
        whenever(syncServiceManager.getSignedPlaybackUrl(episode, freshToken)).thenReturn("https://files.example.com/signed")

        assertEquals("https://files.example.com/signed", syncManager.getSignedPlaybackUrl(episode))
        verify(syncAccountManager).invalidateAccessToken()
    }

    @Test
    fun `file is deleted from the server with the cached token`() = runTest {
        val episode = UserEpisode(uuid = "episode-uuid", publishedDate = Date())
        val response = Response.success<Void>(null)
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.deleteFromServer(episode, AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.deleteFromServer(episode))
    }

    @Test
    fun `file image is deleted from the server with the cached token`() = runTest {
        val episode = UserEpisode(uuid = "episode-uuid", publishedDate = Date())
        val response = Response.success<Void>(null)
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.deleteImageFromServer(episode, AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.deleteImageFromServer(episode))
    }

    @Test
    fun `unauthorized file delete response is returned without refreshing the token`() = runTest {
        val episode = UserEpisode(uuid = "episode-uuid", publishedDate = Date())
        val response = Response.error<Void>(401, "".toResponseBody())
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.deleteFromServer(episode, AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.deleteFromServer(episode))
        verify(syncAccountManager, never()).invalidateAccessToken()
    }

    @Test
    fun `files are posted with the cached token`() = runTest {
        val files = listOf(FilePost(uuid = "episode-uuid", title = "title", colour = 0, playedUpTo = 0, playingStatus = 1, duration = 60, hasCustomImage = false))
        val response = Response.success<Void>(null)
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.postFiles(files, AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.postFiles(files))
        verify(syncAccountManager, never()).invalidateAccessToken()
    }

    @Test
    fun `podcast episodes are fetched with the cached token`() = runTest {
        val response = PodcastEpisodesResponse(episodesSortOrder = 1, autoStartFrom = 0, subscribed = true, episodes = emptyList())
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.getPodcastEpisodes("podcast-uuid", AccessToken("access-token"))).thenReturn(response)

        assertEquals(response, syncManager.getPodcastEpisodes("podcast-uuid"))
        verify(syncAccountManager, never()).invalidateAccessToken()
    }

    @Test
    fun `file usage is fetched with the cached token`() = runTest {
        val usage = FileAccount(totalFiles = 2, totalSize = 1024, usedSize = 512)
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(AccessToken("access-token"))
        whenever(syncServiceManager.getFileUsage(AccessToken("access-token"))).thenReturn(usage)

        assertEquals(usage, syncManager.getFileUsage())
        verify(syncAccountManager, never()).invalidateAccessToken()
    }

    @Test
    fun `file usage is fetched with a refreshed token when nothing is cached`() = runTest {
        val usage = FileAccount(totalFiles = 2, totalSize = 1024, usedSize = 512)
        val freshToken = AccessToken("fresh-access-token")
        whenever(syncAccountManager.isLoggedIn()).thenReturn(true)
        whenever(syncAccountManager.getAccessToken()).thenReturn(null, freshToken)
        whenever(syncServiceManager.getFileUsage(freshToken)).thenReturn(usage)

        assertEquals(usage, syncManager.getFileUsage())
        verify(syncAccountManager).invalidateAccessToken()
    }

    @Test
    fun `forgot password failure shows the translated message for a known message id`() = runTest {
        val resources = mock<Resources>()
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getString(LR.string.server_login_email_invalid)).thenReturn("유효하지 않은 이메일")
        whenever(syncServiceManager.forgotPassword(any())).thenReturn(
            ForgotPasswordResponse(success = false, message = "Invalid email", messageId = "login_email_invalid"),
        )

        val errors = mutableListOf<String>()
        syncManager.forgotPassword("someone@example.com", onSuccess = {}, onError = { errors += it })

        assertEquals(listOf("유효하지 않은 이메일"), errors)
    }

    @Test
    fun `forgot password failure falls back to the server message for an unknown message id`() = runTest {
        whenever(context.resources).thenReturn(mock<Resources>())
        whenever(syncServiceManager.forgotPassword(any())).thenReturn(
            ForgotPasswordResponse(success = false, message = "Something new", messageId = "not_a_known_id"),
        )

        val errors = mutableListOf<String>()
        syncManager.forgotPassword("someone@example.com", onSuccess = {}, onError = { errors += it })

        assertEquals(listOf("Something new"), errors)
    }

    @Test
    fun `forgot password failure falls back to the server message without a message id`() = runTest {
        whenever(context.resources).thenReturn(mock<Resources>())
        whenever(syncServiceManager.forgotPassword(any())).thenReturn(
            ForgotPasswordResponse(success = false, message = "Invalid email"),
        )

        val errors = mutableListOf<String>()
        syncManager.forgotPassword("someone@example.com", onSuccess = {}, onError = { errors += it })

        assertEquals(listOf("Invalid email"), errors)
    }

    private fun stubResources() {
        val resources = mock<Resources>()
        whenever(context.resources).thenReturn(resources)
        whenever(resources.getString(any())).thenReturn("error")
    }

    private fun createDeviceTokenResponse() = DeviceTokenResponse(
        accessToken = AccessToken("value"),
        refreshToken = RefreshToken("value"),
        email = "test@example.com",
        uuid = "uuid",
    )

    private fun createMockLoginResponse(isNew: Boolean): LoginTokenResponse {
        return LoginTokenResponse(
            email = "test@example.com",
            uuid = "uuid",
            isNew = isNew,
            accessToken = AccessToken("value"),
            refreshToken = RefreshToken("value"),
            tokenType = "token_type",
            expiresIn = 0,
        )
    }

    private suspend fun verifyNotificationCalled() {
        verify(notificationManager).updateUserFeatureInteraction(OnboardingNotificationType.Sync)
    }

    private suspend fun verifyNotificationNotCalled() {
        verify(notificationManager, never()).updateUserFeatureInteraction(OnboardingNotificationType.Sync)
    }
}
