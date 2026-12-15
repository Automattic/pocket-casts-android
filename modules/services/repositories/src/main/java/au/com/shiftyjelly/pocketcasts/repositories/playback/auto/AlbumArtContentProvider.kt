package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import au.com.shiftyjelly.pocketcasts.coroutines.di.ApplicationScope
import au.com.shiftyjelly.pocketcasts.repositories.images.PodcastImage
import au.com.shiftyjelly.pocketcasts.utils.log.LogBuffer
import coil3.ImageLoader
import coil3.annotation.ExperimentalCoilApi
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.io.File
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber

class AlbumArtContentProvider : ContentProvider() {

    companion object {
        private const val AUTHORITY = "%s.media.library.provider"
        private const val FOLDER_ARTWORK_DIRECTORY = "auto_folder_artwork"

        // The provider serves the cached file, not the bitmap, so a thumbnail decode is enough to finish the request.
        internal const val ARTWORK_DECODE_SIZE_PX = 64

        // Each lookup holds one of the car's binder threads, so stop waiting for a slow image host after this long.
        internal val ARTWORK_TIMEOUT = 10.seconds

        // With podcast artwork to fall back on, give up on a slow episode image sooner.
        internal val ARTWORK_WITH_FALLBACK_TIMEOUT = 5.seconds

        fun getAuthority(context: Context): String = String.format(AUTHORITY, context.packageName)

        internal fun artworkFileRequest(context: Context, url: String): ImageRequest = ImageRequest.Builder(context)
            .data(url)
            // Keyed by the URL alone, so AlbumArtCache can tell whether an image is downloaded before the car asks.
            .diskCacheKey(url)
            .size(ARTWORK_DECODE_SIZE_PX)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .build()

        /**
         * Finds the file for [artwork], or for [fallback] when the artwork is missing, fails to load or misses
         * its time limit. [findFile] is given the time limit for each lookup, and whether to download the image
         * again later if it fails. Only an [isPending] artwork is retried: the car keeps the fallback it gets
         * for a pending link until the link changes, and the link only changes once the image is downloaded.
         */
        internal fun findArtworkOrFallback(
            artwork: String?,
            fallback: String?,
            isPending: Boolean,
            findFile: (urlOrPath: String, timeout: Duration, retryOnFailure: Boolean) -> File?,
        ): File? {
            val artworkTimeout = if (fallback.isNullOrBlank()) ARTWORK_TIMEOUT else ARTWORK_WITH_FALLBACK_TIMEOUT
            return findFileOrNull(artwork, artworkTimeout, retryOnFailure = isPending, findFile)
                ?: findFileOrNull(fallback, ARTWORK_TIMEOUT, retryOnFailure = false, findFile)
        }

        private fun findFileOrNull(
            urlOrPath: String?,
            timeout: Duration,
            retryOnFailure: Boolean,
            findFile: (urlOrPath: String, timeout: Duration, retryOnFailure: Boolean) -> File?,
        ): File? {
            if (urlOrPath.isNullOrBlank()) return null
            // Caught for each lookup, so a failed artwork lookup still leaves the fallback to try.
            return runCatching { findFile(urlOrPath, timeout, retryOnFailure) }
                .onFailure { exception ->
                    LogBuffer.e("AlbumArtProvider", exception, "Failed to find artwork for $urlOrPath")
                }
                .getOrNull()
        }

        /**
         * Runs [load] in [scope] and waits up to [timeout] for its result, returning null when it misses the limit.
         * The load isn't cancelled then, so a slow download still reaches the disk cache, and its result is passed
         * to [onLateResult] when it arrives.
         */
        internal suspend fun <T : Any> awaitWithTimeout(
            scope: CoroutineScope,
            timeout: Duration,
            onLateResult: (T) -> Unit = {},
            load: suspend () -> T,
        ): T? {
            val result = scope.async { load() }
            val onTimeResult = withTimeoutOrNull(timeout) { result.await() }
            if (onTimeResult == null) {
                scope.launch { runCatching { result.await() }.onSuccess(onLateResult) }
            }
            return onTimeResult
        }

        /**
         * Whether an image that gave no file gets the default artwork, so the car doesn't fall back to its own icon.
         * Not after a lookup [timedOut]: that download carries on and the car reloads once it arrives, but the car
         * would keep default artwork for a link that doesn't change.
         */
        internal fun servesDefaultArtwork(artwork: String?, fallback: String?, timedOut: Boolean): Boolean {
            return !timedOut && listOfNotNull(artwork, fallback).any { it.toHttpUrlOrNull() != null }
        }
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val result = runCatching {
            Timber.tag("AlbumArtProvider").d("Content uri received ${uri.lastPathSegment}")

            val applicationContext = context?.applicationContext ?: return@runCatching null

            val folderArtworkRequest = uri.lastPathSegment?.let(FolderArtworkRequest::fromPath)
            if (folderArtworkRequest != null) {
                return@runCatching openFolderArtwork(folderArtworkRequest, applicationContext)
            }

            val artwork = uri.lastPathSegment
            val fallback = uri.getQueryParameter(ALBUM_ART_FALLBACK_PARAM)
            var timedOut = false
            val artworkFile = findArtworkOrFallback(
                artwork = artwork,
                fallback = fallback,
                isPending = uri.getBooleanQueryParameter(ALBUM_ART_PENDING_PARAM, false),
                findFile = { urlOrPath, timeout, retryOnFailure ->
                    findArtworkFile(
                        urlOrPath = urlOrPath,
                        context = applicationContext,
                        timeout = timeout,
                        retryOnFailure = retryOnFailure,
                        onTimeout = { timedOut = true },
                    )
                },
            )
            val servedFile = artworkFile ?: if (servesDefaultArtwork(artwork, fallback, timedOut)) {
                DefaultArtwork.file(applicationContext, FolderArtworkRequest.usesDarkArtwork(applicationContext))
            } else {
                null
            }

            servedFile?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
        }
        return result
            .onFailure { exception ->
                val message = "Failed to provide artwork file descriptor for $uri"
                Timber.tag("AlbumArtProvider").e(exception, message)
                LogBuffer.e("AlbumArtProvider", exception, message)
            }
            .getOrNull()
    }

    private fun openFolderArtwork(request: FolderArtworkRequest, context: Context): ParcelFileDescriptor {
        val imageLoader by lazy { getEntryPoint(context).imageLoader() }
        val store = FolderArtworkStore(
            directory = File(context.cacheDir, FOLDER_ARTWORK_DIRECTORY),
            loadCover = { podcastUuid -> imageLoader.loadFolderCover(podcastUuid, context) },
            loadMissingCover = { DefaultArtwork.bitmap(context, request.isDark, FolderArtworkRenderer.SLOT_SIZE_PX) },
        )
        return store.openArtwork(request)
    }

    // The Auto podcast tiles use the same medium artwork, so it's usually in the disk cache already.
    private fun ImageLoader.loadFolderCover(podcastUuid: String, context: Context): Bitmap? {
        val request = ImageRequest.Builder(context)
            .data(PodcastImage.getMediumArtworkUrl(podcastUuid))
            .size(FolderArtworkRenderer.SLOT_SIZE_PX)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.READ_ONLY)
            .build()
        val result = runBlocking { execute(request) } as? SuccessResult ?: return null
        return result.image.toBitmap()
    }

    private fun getEntryPoint(context: Context): AlbumArtEntryPoint {
        return EntryPointAccessors.fromApplication(context, AlbumArtEntryPoint::class.java)
    }

    private fun findArtworkFile(
        urlOrPath: String,
        context: Context,
        timeout: Duration,
        retryOnFailure: Boolean,
        onTimeout: () -> Unit,
    ): File? {
        val imageUrl = urlOrPath.toHttpUrlOrNull()
        return if (imageUrl != null) {
            getEntryPoint(context)
                .getArtworkFile(imageUrl, context, timeout, retryOnFailure, onTimeout)
                ?.takeIf(File::exists)
        } else {
            // The provider is exported, so only serve local files from our own private storage
            // to stop a crafted uri from traversing to and leaking other files owned by our uid.
            urlOrPath.toArtworkFileInAppStorage(context)
        }
    }

    /**
     * Resolves the path to a local artwork file only if it stays within the app's private storage.
     * Canonicalising first collapses `..` and symlinks, so paths that escape our storage are rejected.
     */
    private fun String.toArtworkFileInAppStorage(context: Context): File? {
        val canonicalFile = runCatching { File(this).canonicalFile }.getOrNull() ?: return null
        val isWithinAppStorage = appStorageRoots(context).any { root -> canonicalFile.isWithin(root) }
        return canonicalFile.takeIf { isWithinAppStorage && it.isFile }
    }

    private fun appStorageRoots(context: Context): List<File> = listOfNotNull(
        context.cacheDir,
        context.filesDir,
        context.externalCacheDir,
        context.getExternalFilesDir(null),
    )

    private fun File.isWithin(directory: File): Boolean {
        val canonicalDir = runCatching { directory.canonicalPath }.getOrNull() ?: return false
        return path == canonicalDir || path.startsWith(canonicalDir + File.separator)
    }

    private fun AlbumArtEntryPoint.getArtworkFile(
        url: HttpUrl,
        context: Context,
        timeout: Duration,
        retryOnFailure: Boolean,
        onTimeout: () -> Unit,
    ): File? {
        val imageLoader = imageLoader()
        val albumArtCache = albumArtCache()
        val request = artworkFileRequest(context, url.toString())
        val onFailure = { failure: ErrorResult -> if (retryOnFailure) albumArtCache.retryFailedDownload(failure) }
        val result = runBlocking {
            awaitWithTimeout(
                scope = applicationScope() + Dispatchers.IO,
                timeout = timeout,
                onLateResult = { lateResult ->
                    when (lateResult) {
                        // The car got other artwork, or none, for this link, so have it reload now the image is here.
                        is SuccessResult -> albumArtCache.onLateDownload()

                        is ErrorResult -> onFailure(lateResult)
                    }
                },
                load = { imageLoader.execute(request) },
            )
        }
        return when (result) {
            null -> {
                Timber.tag("AlbumArtProvider").w("Timed out loading artwork for url: $url")
                onTimeout()
                null
            }

            is SuccessResult -> result.diskCacheKey?.let { key -> imageLoader.getCachedArtworkFile(key) }

            is ErrorResult -> {
                LogBuffer.e(LogBuffer.TAG_INVALID_STATE, result.throwable, "Failed to load artwork for url: $url")
                onFailure(result)
                null
            }
        }
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun ImageLoader.getCachedArtworkFile(key: String): File? {
        return diskCache?.openSnapshot(key)?.use { snapshot -> snapshot.data.toFile() }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<String>?,
    ) = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0

    override fun getType(uri: Uri): String? = null

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface AlbumArtEntryPoint {
        fun imageLoader(): ImageLoader

        fun albumArtCache(): AlbumArtCache

        @ApplicationScope
        fun applicationScope(): CoroutineScope
    }
}
