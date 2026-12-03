package au.com.shiftyjelly.pocketcasts.servers.di

import au.com.shiftyjelly.pocketcasts.servers.BuildConfig
import au.com.shiftyjelly.pocketcasts.utils.AppPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    private val version = BuildConfig.VERSION_NAME

    @Test
    fun `public user agent includes the version and Android`() {
        assertEquals("Pocket Casts/$version (Android)", InterceptorModule.PC_PUBLIC_USER_AGENT)
    }

    @Test
    fun `internal user agent includes the version, Android and the app platform`() {
        assertEquals("Pocket Casts/$version (Android; Phone)", InterceptorModule.internalUserAgent(AppPlatform.Phone))
        assertEquals("Pocket Casts/$version (Android; Wear OS)", InterceptorModule.internalUserAgent(AppPlatform.WearOs))
        assertEquals("Pocket Casts/$version (Android; Automotive)", InterceptorModule.internalUserAgent(AppPlatform.Automotive))
        assertEquals("Pocket Casts/$version (Android; TV)", InterceptorModule.internalUserAgent(AppPlatform.Tv))
    }
}
