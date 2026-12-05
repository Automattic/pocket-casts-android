package au.com.shiftyjelly.pocketcasts.servers.di

import au.com.shiftyjelly.pocketcasts.servers.BuildConfig
import au.com.shiftyjelly.pocketcasts.utils.AppPlatform
import org.junit.Assert.assertEquals
import org.junit.Test

class UserAgentTest {
    private val version = BuildConfig.VERSION_NAME

    @Test
    fun `user agent includes the version, Android and the app platform`() {
        assertEquals("PocketCasts/$version (Android; Phone)", InterceptorModule.userAgent(AppPlatform.Phone))
        assertEquals("PocketCasts/$version (Android; Car)", InterceptorModule.userAgent(AppPlatform.Automotive))
        assertEquals("PocketCasts/$version (Android; Watch)", InterceptorModule.userAgent(AppPlatform.WearOs))
        assertEquals("PocketCasts/$version (Android; TV)", InterceptorModule.userAgent(AppPlatform.Tv))
    }
}
