package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.Context
import android.os.Bundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@Config(manifest = Config.NONE)
@RunWith(RobolectricTestRunner::class)
class FolderArtworkRequestTest {

    private val context: Context = RuntimeEnvironment.getApplication()

    private val request = FolderArtworkRequest.create(
        folderUuid = "0f6c4b0e-8d1a-4d8e-9e57-1c2f5d1f7a10",
        colorIndex = 9,
        isDark = true,
        podcastUuids = listOf(
            "a0b1c2d3-0000-0000-0000-000000000001",
            "a0b1c2d3-0000-0000-0000-000000000002",
            "a0b1c2d3-0000-0000-0000-000000000003",
        ),
    )

    @Test
    fun `round trips through the provider content uri`() {
        val contentUri = request.toContentUri(context)

        assertEquals(request, FolderArtworkRequest.fromPath(contentUri.lastPathSegment!!))
    }

    @Test
    fun `round trips a folder with no podcasts`() {
        val emptyRequest = request.copy(podcastUuids = emptyList())

        assertEquals(emptyRequest, FolderArtworkRequest.fromPath(emptyRequest.toContentUri(context).lastPathSegment!!))
    }

    @Test
    fun `keeps only the first four podcasts`() {
        val uuids = (1..6).map { index -> "podcast-$index" }

        val created = FolderArtworkRequest.create(folderUuid = "folder", colorIndex = 0, isDark = true, podcastUuids = uuids)

        assertEquals(uuids.take(4), created.podcastUuids)
    }

    @Test
    fun `cache file name changes when the covers change`() {
        val reordered = request.copy(podcastUuids = request.podcastUuids.reversed())

        assertNotEquals(request.cacheFileName, reordered.cacheFileName)
    }

    @Test
    fun `cache file name changes when the colour changes`() {
        assertNotEquals(request.cacheFileName, request.copy(colorIndex = 2).cacheFileName)
    }

    @Test
    fun `cache file name changes when the palette changes`() {
        assertNotEquals(request.cacheFileName, request.copy(isDark = false).cacheFileName)
    }

    @Test
    fun `round trips the light palette`() {
        val lightRequest = request.copy(isDark = false)

        assertEquals(lightRequest, FolderArtworkRequest.fromPath(lightRequest.toContentUri(context).lastPathSegment!!))
    }

    @Test
    fun `cache file name starts with the folder prefix`() {
        assertTrue(request.cacheFileName.startsWith(request.cacheFilePrefix))
    }

    @Test
    fun `rejects other schemes`() {
        assertNull(FolderArtworkRequest.fromPath("https://example.com/image.png"))
        assertNull(FolderArtworkRequest.fromPath("/data/user/0/cache/artwork.png"))
    }

    @Test
    fun `rejects a folder uuid that could escape the cache directory`() {
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://..%2F..?color=0&dark=true&podcasts="))
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://a_b?color=0&dark=true&podcasts="))
    }

    @Test
    fun `rejects invalid podcast uuids`() {
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://folder?color=0&dark=true&podcasts=a,..%2Fb"))
    }

    @Test
    fun `rejects more than four podcasts`() {
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://folder?color=0&dark=true&podcasts=a,b,c,d,e"))
    }

    @Test
    fun `rejects a missing colour`() {
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://folder?dark=true&podcasts=a"))
    }

    @Test
    fun `rejects a missing or invalid palette`() {
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://folder?color=0&podcasts=a"))
        assertNull(FolderArtworkRequest.fromPath("pocketcasts-folder-artwork://folder?color=0&dark=1&podcasts=a"))
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `uses dark artwork for Android Auto even when the phone is light`() {
        assertTrue(FolderArtworkRequest.usesDarkArtwork(context))
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `uses light artwork for Automotive in day mode`() {
        setAutomotive()

        assertFalse(FolderArtworkRequest.usesDarkArtwork(context))
    }

    @Test
    @Config(qualifiers = "night")
    fun `uses dark artwork for Automotive in night mode`() {
        setAutomotive()

        assertTrue(FolderArtworkRequest.usesDarkArtwork(context))
    }

    private fun setAutomotive() {
        val packageInfo = shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName)
        packageInfo.applicationInfo!!.metaData = Bundle().apply { putBoolean("pocketcasts_automotive", true) }
    }
}
