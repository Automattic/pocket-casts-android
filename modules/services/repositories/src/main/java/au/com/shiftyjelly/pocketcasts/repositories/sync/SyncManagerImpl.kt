package au.com.shiftyjelly.pocketcasts.repositories.sync

import android.accounts.Account
import android.content.Context
import au.com.shiftyjelly.pocketcasts.analytics.AnalyticsTracker
import au.com.shiftyjelly.pocketcasts.models.entity.Bookmark
import au.com.shiftyjelly.pocketcasts.models.entity.PlaylistEntity
import au.com.shiftyjelly.pocketcasts.models.entity.UserEpisode
import au.com.shiftyjelly.pocketcasts.models.to.HistorySyncRequest
import au.com.shiftyjelly.pocketcasts.models.to.HistorySyncResponse
import au.com.shiftyjelly.pocketcasts.models.to.StatsBundle
import au.com.shiftyjelly.pocketcasts.preferences.AccessToken
import au.com.shiftyjelly.pocketcasts.preferences.AccountConstants
import au.com.shiftyjelly.pocketcasts.preferences.RefreshToken
import au.com.shiftyjelly.pocketcasts.preferences.Settings
import au.com.shiftyjelly.pocketcasts.repositories.notification.NotificationManager
import au.com.shiftyjelly.pocketcasts.repositories.notification.OnboardingNotificationType
import au.com.shiftyjelly.pocketcasts.repositories.podcast.UploadProgressManager
import au.com.shiftyjelly.pocketcasts.repositories.podcast.toUploadData
import au.com.shiftyjelly.pocketcasts.servers.model.AuthResultModel
import au.com.shiftyjelly.pocketcasts.servers.sync.EpisodeSyncRequest
import au.com.shiftyjelly.pocketcasts.servers.sync.FileAccount
import au.com.shiftyjelly.pocketcasts.servers.sync.FileImageUploadData
import au.com.shiftyjelly.pocketcasts.servers.sync.FilePost
import au.com.shiftyjelly.pocketcasts.servers.sync.FilesResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.LoginIdentity
import au.com.shiftyjelly.pocketcasts.servers.sync.NamedSettingsCaller
import au.com.shiftyjelly.pocketcasts.servers.sync.NamedSettingsRequest
import au.com.shiftyjelly.pocketcasts.servers.sync.NamedSettingsResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.PodcastEpisodesResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.PromoCodeResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.ServerFile
import au.com.shiftyjelly.pocketcasts.servers.sync.SubscriptionPurchaseRequest
import au.com.shiftyjelly.pocketcasts.servers.sync.SubscriptionStatusResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.SyncServiceManager
import au.com.shiftyjelly.pocketcasts.servers.sync.UpNextSyncRequest
import au.com.shiftyjelly.pocketcasts.servers.sync.UpNextSyncResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.UserChangeResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.bookmark.toBookmark
import au.com.shiftyjelly.pocketcasts.servers.sync.exception.RefreshTokenExpiredException
import au.com.shiftyjelly.pocketcasts.servers.sync.history.HistoryYearResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.login.DeviceAuthorizeResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.login.ExchangeSonosResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.login.LoginTokenResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.parseErrorResponse
import au.com.shiftyjelly.pocketcasts.servers.sync.parseTokenErrorResponse
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import com.automattic.eventhorizon.EventHorizon
import com.automattic.eventhorizon.LoginIdentityType
import com.automattic.eventhorizon.OnboardingFlowType
import com.automattic.eventhorizon.UserAccountCreatedEvent
import com.automattic.eventhorizon.UserAccountCreationFailedEvent
import com.automattic.eventhorizon.UserAccountDeletedEvent
import com.automattic.eventhorizon.UserEmailUpdatedEvent
import com.automattic.eventhorizon.UserPasswordResetEvent
import com.automattic.eventhorizon.UserPasswordUpdatedEvent
import com.automattic.eventhorizon.UserSignedInEvent
import com.automattic.eventhorizon.UserSignedInWatchFromPhoneEvent
import com.automattic.eventhorizon.UserSigninFailedEvent
import com.automattic.eventhorizon.UserSigninWatchFromPhoneFailedEvent
import com.jakewharton.rxrelay2.BehaviorRelay
import com.pocketcasts.service.api.BookmarksResponse
import com.pocketcasts.service.api.EpisodesResponse
import com.pocketcasts.service.api.Playback2026Archetype
import com.pocketcasts.service.api.PodcastRatingResponse
import com.pocketcasts.service.api.PodcastRatingsResponse
import com.pocketcasts.service.api.PodcastsEpisodesRequest
import com.pocketcasts.service.api.ReferralCodeResponse
import com.pocketcasts.service.api.ReferralRedemptionResponse
import com.pocketcasts.service.api.ReferralValidationResponse
import com.pocketcasts.service.api.StarredEpisodesResponse
import com.pocketcasts.service.api.SyncUpdateRequest
import com.pocketcasts.service.api.SyncUpdateResponse
import com.pocketcasts.service.api.UpNextResponse
import com.pocketcasts.service.api.UserPlaylistListResponse
import com.pocketcasts.service.api.UserPodcastListResponse
import com.pocketcasts.service.api.WebFeedCreateResponse
import com.pocketcasts.service.api.WinbackResponse
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import io.reactivex.Completable
import io.reactivex.Single
import java.io.File
import java.net.HttpURLConnection
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.rx2.rxSingle
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import retrofit2.Response
import timber.log.Timber
import au.com.shiftyjelly.pocketcasts.localization.R as LR
import com.pocketcasts.service.api.UpNextSyncRequest as UpNextSyncRequestProtobuf

@Singleton
class SyncManagerImpl @Inject constructor(
    private val eventHorizon: EventHorizon,
    @ApplicationContext private val context: Context,
    private val settings: Settings,
    private val syncAccountManager: SyncAccountManager,
    private val syncServiceManager: SyncServiceManager,
    private val moshi: Moshi,
    private val notificationManager: NotificationManager,
) : NamedSettingsCaller,
    SyncManager {

    private companion object {
        const val MAX_POLL_ATTEMPTS = 20
        const val NO_REDIRECT_PATH = "none"
    }

    override val isLoggedInObservable = BehaviorRelay.create<Boolean>().apply {
        accept(isLoggedIn())
    }

// Account

    override suspend fun emailChange(newEmail: String, password: String): UserChangeResponse {
        val result = getCacheTokenOrLogin { token ->
            syncServiceManager.emailChange(newEmail, password, token)
        }
        if (result.success == true) {
            syncAccountManager.setEmail(newEmail)
            eventHorizon.track(UserEmailUpdatedEvent)
        }
        return result
    }

    override suspend fun deleteAccount(): UserChangeResponse {
        val result = getCacheTokenOrLogin { token ->
            syncServiceManager.deleteAccount(token)
        }
        if (result.success == true) {
            eventHorizon.track(UserAccountDeletedEvent)
        }
        return result
    }

    override suspend fun updatePassword(newPassword: String, oldPassword: String) {
        val response = getCacheTokenOrLogin { token ->
            val response = syncServiceManager.updatePassword(newPassword, oldPassword, token)
            eventHorizon.track(UserPasswordUpdatedEvent)
            response
        }
        syncAccountManager.setRefreshToken(response.refreshToken)
        syncAccountManager.setAccessToken(response.accessToken)
    }

    override fun isLoggedIn(): Boolean = syncAccountManager.isLoggedIn()

    override fun isGoogleLogin(): Boolean = getLoginIdentity() == LoginIdentity.Google

    override fun getLoginIdentity(): LoginIdentity? = syncAccountManager.getLoginIdentity()

    override fun getEmail(): String? = syncAccountManager.getEmail()

    override fun emailFlow() = syncAccountManager.emailFlow().distinctUntilChanged()

    // AccountManager runs the authenticator once per getAuthToken caller, so concurrent callers
    // would each refresh the token. Let one refresh and hand its token to the rest.
    private val accessTokenRefreshLock = Mutex()

    override suspend fun getAccessToken(account: Account): AccessToken = syncAccountManager.peekAccessToken(account)
        ?: accessTokenRefreshLock.withLock {
            syncAccountManager.peekAccessToken(account) ?: fetchAccessToken(account)
        }

    override fun getRefreshToken(): RefreshToken? = syncAccountManager.getRefreshToken()

    private suspend fun fetchAccessToken(account: Account): AccessToken {
        val refreshToken = syncAccountManager.getRefreshToken(account) ?: throw RefreshTokenExpiredException()
        return try {
            val signInType = syncAccountManager.getSignInType(account)
            LogBuffer.i(LogBuffer.TAG_BACKGROUND_TASKS, "Fetching the access token, SignInType: $signInType")
            val tokenResponse = downloadTokens(
                email = account.name,
                refreshToken = refreshToken,
                signInType = signInType,
            )

            // update the refresh token as the expiry may have been increased
            // This must come before setAccessToken, because for legacy password accounts it deletes the auth tokens
            syncAccountManager.setRefreshToken(tokenResponse.refreshToken)

            syncAccountManager.setAccessToken(tokenResponse.accessToken)
            tokenResponse.accessToken
        } catch (ex: Exception) {
            LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, ex, "Unable to fetch access token.")
            if (isHttpClientError(ex)) {
                throw RefreshTokenExpiredException()
            } else {
                throw ex
            }
        }
    }

    override suspend fun signOut(action: suspend () -> Unit) {
        syncServiceManager.signOut()
        action()
        syncAccountManager.signOut()
        isLoggedInObservable.accept(false)
    }

    override suspend fun loginWithGoogle(
        idToken: String,
        signInSource: SignInSource,
        flow: OnboardingFlowType,
    ): LoginResult = handleLogin(signInSource, LoginIdentity.Google, flow) {
        syncServiceManager.loginGoogle(idToken)
    }

    override suspend fun loginWithToken(
        token: RefreshToken,
        loginIdentity: LoginIdentity,
        signInSource: SignInSource,
    ): LoginResult = handleLogin(signInSource, loginIdentity) {
        syncServiceManager.loginToken(token)
    }

    override suspend fun loginWithEmailAndPassword(
        email: String,
        password: String,
        signInSource: SignInSource,
    ): LoginResult = handleLogin(signInSource, LoginIdentity.PocketCasts) {
        syncServiceManager.login(email = email, password = password)
    }

    override suspend fun deviceAuthorize(): DeviceAuthorizeResponse {
        return syncServiceManager.deviceAuthorize()
    }

    override suspend fun deviceApprove(userCode: String, approve: Boolean) = getCacheTokenOrLogin { token ->
        syncServiceManager.deviceApprove(token, userCode, approve)
    }

    override suspend fun loginWithDeviceAuth(
        deviceCode: String,
        signInSource: SignInSource,
        isNewAccount: Boolean,
    ): LoginResult {
        return try {
            val response = syncServiceManager.deviceToken(deviceCode)
            val email = response.email.orEmpty()
            val uuid = response.uuid.orEmpty()
            syncAccountManager.addAccount(
                email = email,
                uuid = uuid,
                refreshToken = response.refreshToken,
                accessToken = response.accessToken,
                loginIdentity = LoginIdentity.QrCode,
            )
            isLoggedInObservable.accept(true)
            settings.setFullySignedOut(false)
            settings.setLastModified(null)
            val result = AuthResultModel(
                token = response.accessToken,
                uuid = uuid,
                isNewAccount = isNewAccount,
            )
            trackSignIn(LoginResult.Success(result), signInSource, LoginIdentity.QrCode)
            LoginResult.Success(result)
        } catch (ex: HttpException) {
            val tokenError = ex.parseTokenErrorResponse(moshi)
            val result = LoginResult.Failed(
                message = tokenError?.errorDescription ?: context.resources.getString(LR.string.error_login_failed),
                messageId = tokenError?.error,
            )
            if (tokenError?.error != "authorization_pending" && tokenError?.error != "expired_token") {
                trackSignIn(result, signInSource, LoginIdentity.QrCode, isNewAccount)
            }
            result
        } catch (ex: CancellationException) {
            throw ex
        } catch (ex: Exception) {
            Timber.e(ex, "Device auth failed")
            val result = exceptionToAuthResult(exception = ex, fallbackMessage = LR.string.error_login_failed)
            trackSignIn(result, signInSource, LoginIdentity.QrCode, isNewAccount)
            result
        }
    }

    private suspend fun handleLogin(
        signInSource: SignInSource,
        loginIdentity: LoginIdentity,
        flow: OnboardingFlowType = OnboardingFlowType.Unknown,
        loginFunction: suspend () -> LoginTokenResponse,
    ): LoginResult {
        val loginResult = try {
            val response = loginFunction()
            val result = handleTokenResponse(loginIdentity = loginIdentity, response = response)
            LoginResult.Success(result)
        } catch (ex: Exception) {
            Timber.e(ex, "Failed to sign in with Pocket Casts")
            exceptionToAuthResult(exception = ex, fallbackMessage = LR.string.error_login_failed)
        }

        trackSignIn(loginResult, signInSource, loginIdentity, flow = flow)

        return loginResult
    }

    override suspend fun createUserWithEmailAndPassword(
        email: String,
        password: String,
        signInSource: SignInSource.UserInitiated,
        flow: OnboardingFlowType,
    ): LoginResult {
        val loginResult = try {
            val response = syncServiceManager.register(email = email, password = password)
            val result = handleTokenResponse(loginIdentity = LoginIdentity.PocketCasts, response = response)
            LoginResult.Success(result)
        } catch (ex: Exception) {
            Timber.e(ex, "Failed to create a Pocket Casts account")
            exceptionToAuthResult(exception = ex, fallbackMessage = LR.string.server_login_unable_to_create_account)
        }
        trackRegister(loginResult, signInSource, flow)
        return loginResult
    }

    override suspend fun forgotPassword(email: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        try {
            val response = syncServiceManager.forgotPassword(email = email)
            if (response.success) {
                eventHorizon.track(UserPasswordResetEvent)
                onSuccess()
            } else {
                onError(response.message)
            }
        } catch (ex: Exception) {
            Timber.e(ex, "Failed to reset password.")
            onError(context.resources.getString(LR.string.profile_reset_password_failed))
        }
    }

// User Episodes / Files

    override suspend fun getFiles(): Response<FilesResponse> = getCacheTokenOrLogin { token ->
        syncServiceManager.getFiles(token)
    }

    override suspend fun getFileUsage(): FileAccount = getCacheTokenOrLogin { token ->
        syncServiceManager.getFileUsage(token)
    }

    override suspend fun postFiles(files: List<FilePost>): Response<Void> = getCacheTokenOrLogin { token ->
        syncServiceManager.postFiles(files, token)
    }

    override suspend fun getFileUploadStatus(episodeUuid: String): Boolean = getCacheTokenOrLogin { token ->
        syncServiceManager.getFileUploadStatus(episodeUuid, token)
    }

    override suspend fun uploadFileToServer(episode: UserEpisode) {
        val url = getCacheTokenOrLogin { token ->
            syncServiceManager.getFileUploadUrl(episode.toUploadData(), token)
        }
        syncServiceManager.uploadToServer(episode, url) { progress ->
            UploadProgressManager.pushProgress(episode.uuid, progress)
        }
    }

    override suspend fun uploadImageToServer(episode: UserEpisode, imageFile: File) {
        val uploadUrl = getCacheTokenOrLogin { token ->
            val imageData = FileImageUploadData(episode.uuid, imageFile.length(), "image/png")
            syncServiceManager.getFileImageUploadUrl(imageData, token)
        }
        syncServiceManager.uploadImageToServer(imageFile, uploadUrl)
    }

    override suspend fun deleteImageFromServer(episode: UserEpisode): Response<Void> = getCacheTokenOrLogin { token ->
        syncServiceManager.deleteImageFromServer(episode, token)
    }

    override suspend fun deleteFromServer(episode: UserEpisode): Response<Void> = getCacheTokenOrLogin { token ->
        syncServiceManager.deleteFromServer(episode, token)
    }

    override fun getPlaybackUrl(episode: UserEpisode): String = syncServiceManager.getPlaybackUrl(episode)

    override suspend fun getSignedPlaybackUrl(episode: UserEpisode): String = getCacheTokenOrLogin { token ->
        syncServiceManager.getSignedPlaybackUrl(episode, token)
    }

    override suspend fun getUserEpisode(uuid: String): ServerFile? {
        // If the user doesn't have an active subscription, do not bother grabbing the file
        if (settings.cachedMembership.value.subscription == null) {
            return null
        }
        val response = getCacheTokenOrLogin { token ->
            syncServiceManager.getUserEpisode(uuid, token)
        }
        return when {
            response.isSuccessful -> checkNotNull(response.body())
            response.code() == HttpURLConnection.HTTP_NOT_FOUND -> null
            else -> throw HttpException(response)
        }
    }

// History

    override suspend fun historySync(request: HistorySyncRequest): HistorySyncResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.historySync(request, token)
    }

    override suspend fun historyYear(year: Int, count: Boolean): HistoryYearResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.historyYear(year, count, token)
    }

// Subscription

    override suspend fun subscriptionStatus(): SubscriptionStatusResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.subscriptionStatus(token)
    }

    override suspend fun subscriptionPurchase(request: SubscriptionPurchaseRequest): SubscriptionStatusResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.subscriptionPurchase(request, token)
    }

    override fun redeemPromoCodeRxSingle(code: String): Single<PromoCodeResponse> = getCacheTokenOrLoginRxSingle { token ->
        syncServiceManager.redeemPromoCode(code, token)
    }

    override fun validatePromoCodeRxSingle(code: String): Single<PromoCodeResponse> = syncServiceManager.validatePromoCode(code)

// Sync

    override suspend fun syncUpdateOrThrow(request: SyncUpdateRequest): SyncUpdateResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.syncUpdateOrThrow(token, request)
    }

    override suspend fun getLastSyncAtOrThrow(): String = getCacheTokenOrLogin { token ->
        syncServiceManager.getLastSyncAtOrThrow(token)
    }

    override suspend fun getHomeFolderOrThrow(): UserPodcastListResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getHomeFolder(token)
    }

    override suspend fun getPlaylistsOrThrow(): UserPlaylistListResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getPlaylists(token)
    }

    override suspend fun getBookmarksOrThrow(): BookmarksResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getBookmarks(token)
    }

    override suspend fun getEpisodesOrThrow(request: PodcastsEpisodesRequest): EpisodesResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getEpisodes(request, token)
    }

    override suspend fun getPodcastEpisodes(podcastUuid: String): PodcastEpisodesResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getPodcastEpisodes(podcastUuid, token)
    }

    override fun episodeSyncRxCompletable(request: EpisodeSyncRequest): Completable = getCacheTokenOrLoginRxCompletable { token ->
        syncServiceManager.episodeSync(request, token)
    }

    override suspend fun getStarredEpisodesOrThrow(): StarredEpisodesResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getStarredEpisodes(token)
    }

    override suspend fun createWebFeedPodcast(url: String): WebFeedCreateResponse {
        var response = getCacheTokenOrLogin { token ->
            syncServiceManager.createWebFeedPodcast(token = token, url = url)
        }
        var pollCount = 0
        while (response.hasPollUuid() && pollCount < MAX_POLL_ATTEMPTS) {
            delay((pollCount + 1) * 1_000L)
            val pollUuid = response.pollUuid
            response = getCacheTokenOrLogin { token ->
                syncServiceManager.pollWebFeedPodcast(token = token, pollUuid = pollUuid, url = url)
            }
            pollCount++
        }
        return response
    }

    // What's New
    override suspend fun getWhatsNewReadMessageIds(messageIds: Collection<String>) = getCacheTokenOrLogin { token ->
        syncServiceManager.getWhatsNewReadMessageIds(messageIds, token)
    }

    override suspend fun markWhatsNewAsRead(messageIds: Collection<String>) = getCacheTokenOrLogin { token ->
        syncServiceManager.markWhatsNewAsRead(messageIds, token)
    }

    override suspend fun markWhatsNewAsUnread(messageIds: Collection<String>) = getCacheTokenOrLogin { token ->
        syncServiceManager.markWhatsNewAsUnread(messageIds, token)
    }

    // Playback
    override suspend fun getPlayback2026Archetype(): Playback2026Archetype = getCacheTokenOrLogin { token ->
        syncServiceManager.getPlayback2026Archetype(token)
    }

    // Rating

    override suspend fun addPodcastRating(podcastUuid: String, rate: Int): PodcastRatingResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.addPodcastRating(podcastUuid, rate, token)
    }

    override suspend fun getPodcastRating(podcastUuid: String): PodcastRatingResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.getPodcastRating(podcastUuid, token)
    }

    override suspend fun getPodcastRatings(): PodcastRatingsResponse? = getCacheTokenOrLogin { token ->
        syncServiceManager.getPodcastRatings(token)
    }

    // Other

    override suspend fun exchangeSonos(): ExchangeSonosResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.exchangeSonos(token)
    }

    override suspend fun getFilters(): List<PlaylistEntity> = getCacheTokenOrLogin { token ->
        syncServiceManager.getFilters(token)
    }

    override suspend fun getBookmarks(): List<Bookmark> {
        return getCacheTokenOrLogin { token ->
            syncServiceManager.getBookmarks(token).bookmarksList.map { it.toBookmark() }
        }
    }

    override suspend fun sendAnonymousFeedback(subject: String, inbox: String, message: String): Response<Void> {
        return syncServiceManager.sendAnonymousFeedback(subject, inbox, message)
    }

    override suspend fun sendFeedback(subject: String, inbox: String, message: String): Response<Void> = getCacheTokenOrLogin { token ->
        syncServiceManager.sendFeedback(subject, inbox, message, token)
    }

    override suspend fun loadStats(): StatsBundle = getCacheTokenOrLogin { token ->
        syncServiceManager.loadStats(token)
    }

    override suspend fun namedSettings(
        request: NamedSettingsRequest,
    ): NamedSettingsResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.namedSettings(request, token)
    }

    override suspend fun upNextSync(request: UpNextSyncRequest): UpNextSyncResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.upNextSync(request, token)
    }

    override suspend fun upNextSyncProtobuf(request: UpNextSyncRequestProtobuf): UpNextResponse = getCacheTokenOrLogin { token ->
        syncServiceManager.upNextSyncProtobuf(request, token)
    }

    // Referral
    override suspend fun getReferralCode(): Response<ReferralCodeResponse> {
        return getCacheTokenOrLogin { token ->
            syncServiceManager.getReferralCode(token)
        }
    }

    override suspend fun getWinbackOffer(): Response<WinbackResponse> {
        return getCacheTokenOrLogin { token ->
            syncServiceManager.getWinbackOffer(token)
        }
    }

    override suspend fun validateReferralCode(code: String): Response<ReferralValidationResponse> {
        return getCacheTokenOrLogin { token ->
            syncServiceManager.validateReferralCode(token, code)
        }
    }

    override suspend fun redeemReferralCode(code: String): Response<ReferralRedemptionResponse> {
        return getCacheTokenOrLogin { token ->
            syncServiceManager.redeemReferralCode(token, code)
        }
    }

// private methods

    private fun exceptionToAuthResult(exception: Exception, fallbackMessage: Int): LoginResult.Failed {
        val resources = context.resources
        var message: String? = null
        var messageId: String? = null
        if (exception is HttpException) {
            val errorResponse = exception.parseErrorResponse(moshi)
            message = errorResponse?.messageLocalized(resources)
            messageId = errorResponse?.messageId
        }
        message = message ?: resources.getString(fallbackMessage)
        return LoginResult.Failed(message = message, messageId = messageId)
    }

    private suspend fun trackSignIn(
        loginResult: LoginResult,
        signInSource: SignInSource,
        loginIdentity: LoginIdentity,
        isNewAccount: Boolean = false,
        flow: OnboardingFlowType = OnboardingFlowType.Unknown,
    ) {
        val event = when (loginResult) {
            is LoginResult.Success -> {
                when (signInSource) {
                    SignInSource.WatchPhoneSync -> {
                        UserSignedInWatchFromPhoneEvent
                    }

                    is SignInSource.UserInitiated -> {
                        if (loginResult.result.isNewAccount) {
                            notificationManager.updateUserFeatureInteraction(OnboardingNotificationType.Sync)
                            UserAccountCreatedEvent(
                                source = loginIdentity.analyticsValue,
                                sourceInCode = signInSource.analyticsValue,
                                redirectPath = NO_REDIRECT_PATH,
                                flow = flow,
                            )
                        } else {
                            UserSignedInEvent(
                                source = loginIdentity.analyticsValue,
                                sourceInCode = signInSource.analyticsValue,
                                redirectPath = NO_REDIRECT_PATH,
                            )
                        }
                    }
                }
            }

            is LoginResult.Failed -> {
                val errorCodeValue = loginResult.messageId ?: AnalyticsTracker.INVALID_OR_NULL_VALUE
                when (signInSource) {
                    SignInSource.WatchPhoneSync -> {
                        UserSigninWatchFromPhoneFailedEvent(
                            errorCode = errorCodeValue,
                        )
                    }

                    is SignInSource.UserInitiated -> {
                        if (isNewAccount) {
                            UserAccountCreationFailedEvent(
                                errorCode = errorCodeValue,
                            )
                        } else {
                            UserSigninFailedEvent(
                                source = loginIdentity.analyticsValue,
                                sourceInCode = signInSource.analyticsValue,
                                errorCode = errorCodeValue,
                            )
                        }
                    }
                }
            }
        }
        eventHorizon.track(event)
    }

    private suspend fun trackRegister(
        loginResult: LoginResult,
        signInSource: SignInSource.UserInitiated,
        flow: OnboardingFlowType,
    ) {
        val event = when (loginResult) {
            is LoginResult.Success -> {
                notificationManager.updateUserFeatureInteraction(OnboardingNotificationType.Sync)
                UserAccountCreatedEvent(
                    source = LoginIdentityType.Password,
                    sourceInCode = signInSource.analyticsValue,
                    redirectPath = NO_REDIRECT_PATH,
                    flow = flow,
                )
            }

            is LoginResult.Failed -> {
                val errorCodeValue = loginResult.messageId ?: AnalyticsTracker.INVALID_OR_NULL_VALUE
                UserAccountCreationFailedEvent(
                    errorCode = errorCodeValue,
                )
            }
        }
        eventHorizon.track(event)
    }

    private suspend fun downloadTokens(
        email: String,
        refreshToken: RefreshToken,
        signInType: AccountConstants.SignInType,
    ): LoginTokenResponse = when (signInType) {
        AccountConstants.SignInType.Password -> syncServiceManager.login(email = email, password = refreshToken.value)
        AccountConstants.SignInType.Tokens -> syncServiceManager.loginToken(refreshToken = refreshToken)
    }

    override suspend fun <T> getCacheTokenOrLogin(serverCall: suspend (token: AccessToken) -> T): T {
        if (isLoggedIn()) {
            return try {
                val token = syncAccountManager.getAccessToken() ?: refreshTokenSuspend()
                serverCall(token)
            } catch (ex: Exception) {
                // refresh invalid
                if (isHttpUnauthorized(ex)) {
                    val token = refreshTokenSuspend()
                    serverCall(token)
                } else {
                    throw ex
                }
            }
        } else {
            val token = refreshTokenSuspend()
            return serverCall(token)
        }
    }

    private fun <T : Any> getCacheTokenOrLoginRxSingle(serverCall: (token: AccessToken) -> Single<T>): Single<T> {
        if (isLoggedIn()) {
            return rxSingle {
                syncAccountManager.getAccessToken() ?: throw RuntimeException("Failed to get token")
            }
                .flatMap { token -> serverCall(token) }
                // refresh invalid
                .onErrorResumeNext { throwable ->
                    return@onErrorResumeNext if (isHttpUnauthorized(throwable)) {
                        refreshTokenRxSingle().flatMap { token -> serverCall(token) }
                    }
                    // re-throw this error because it's not recoverable from here
                    else {
                        Single.error(throwable)
                    }
                }
        } else {
            return refreshTokenRxSingle().flatMap { token -> serverCall(token) }
        }
    }

    private fun getCacheTokenOrLoginRxCompletable(serverCall: (token: AccessToken) -> Completable): Completable {
        return getCacheTokenOrLoginRxSingle { token ->
            serverCall(token).toSingleDefault(Unit)
        }.ignoreElement()
    }

    private fun refreshTokenRxSingle(): Single<AccessToken> {
        syncAccountManager.invalidateAccessToken()
        return rxSingle {
            syncAccountManager.getAccessToken() ?: throw RuntimeException("Failed to get token")
        }.doOnError {
            LogBuffer.e(LogBuffer.TAG_BACKGROUND_TASKS, it, "Refresh token threw an error.")
        }
    }

    private suspend fun refreshTokenSuspend(): AccessToken {
        syncAccountManager.invalidateAccessToken()
        return syncAccountManager.getAccessToken() ?: throw Exception("Failed to get access token")
    }

    private fun isHttpUnauthorized(throwable: Throwable?): Boolean {
        return throwable is HttpException && throwable.code() == 401
    }

    private fun isHttpClientError(throwable: Throwable?): Boolean {
        return throwable is HttpException && throwable.code() in 400..499
    }

    private fun handleTokenResponse(loginIdentity: LoginIdentity, response: LoginTokenResponse): AuthResultModel {
        LogBuffer.i(LogBuffer.TAG_BACKGROUND_TASKS, "Signed in successfully")
        // Store details in android account manager
        syncAccountManager.addAccount(
            email = response.email,
            uuid = response.uuid,
            refreshToken = response.refreshToken,
            accessToken = response.accessToken,
            loginIdentity = loginIdentity,
        )
        isLoggedInObservable.accept(true)

        settings.setFullySignedOut(false)
        settings.setLastModified(null)

        return AuthResultModel(
            token = response.accessToken,
            uuid = response.uuid,
            isNewAccount = response.isNew,
        )
    }
}
