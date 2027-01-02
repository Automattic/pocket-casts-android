package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import au.com.shiftyjelly.pocketcasts.repositories.file.FileStorage
import au.com.shiftyjelly.pocketcasts.repositories.images.PocketCastsImageRequestFactory
import au.com.shiftyjelly.pocketcasts.repositories.images.PodcastImage
import au.com.shiftyjelly.pocketcasts.repositories.playback.EpisodeFileMetadata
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
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber

class AlbumArtContentProvider : ContentProvider() {

    companion object {
        private const val AUTHORITY = "%s.media.library.provider"
        private const val FOLDER_ARTWORK_DIRECTORY = "auto_folder_artwork"

        fun getAuthority(context: Context): String = String.format(AUTHORITY, context.packageName)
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

            val imageUrl = uri.toImageUrl()
            val artworkFile = if (imageUrl != null) {
                getEntryPoint(applicationContext).imageLoader()
                    .getArtworkFile(imageUrl, applicationContext)
                    ?.takeIf(File::exists)
                    ?: DefaultArtwork.file(applicationContext, FolderArtworkRequest.usesDarkArtwork(applicationContext))
            } else {
                uri.toArtworkFileInAppStorage(applicationContext)
            }

            artworkFile?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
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

    private fun Uri.toImageUrl() = lastPathSegment?.toHttpUrlOrNull()

    /** The provider is exported, so only resolve the uri to an artwork file the app writes, not other private files. */
    private fun Uri.toArtworkFileInAppStorage(context: Context): File? {
        val path = lastPathSegment ?: return null
        val canonicalFile = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        val isWithinAppStorage = appStorageRoots(context).any { root -> canonicalFile.isWithin(root) }
        return canonicalFile.takeIf { isWithinAppStorage && it.isFile && it.isArtworkFile(context) }
    }

    // Embedded episode artwork, the now playing sRGB copy, or a user file's custom artwork.
    private fun File.isArtworkFile(context: Context): Boolean {
        val parent = parentFile ?: return false
        val cacheDir = runCatching { context.cacheDir.canonicalFile }.getOrNull() ?: return false
        return when {
            name.endsWith(EpisodeFileMetadata.EMBEDDED_ARTWORK_FILE_SUFFIX) -> parent == cacheDir

            parent.name == NowPlayingArtworkStore.DIRECTORY -> parent.parentFile == cacheDir

            name.endsWith(FileStorage.CLOUD_FILE_IMAGE_SUFFIX) ->
                parent.name == FileStorage.DIR_CLOUD_FILES && parent.parentFile?.name == FileStorage.DIR_POCKET_CASTS

            else -> false
        }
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

    private fun ImageLoader.getArtworkFile(url: HttpUrl, context: Context): File? {
        val requestFactory = PocketCastsImageRequestFactory(context)
        val request = requestFactory.createForFileOrUrl(url.toString())
        return when (val result = runBlocking { execute(request) }) {
            is SuccessResult -> result.diskCacheKey?.let { key -> getCachedArtworkFile(key) }

            is ErrorResult -> {
                LogBuffer.e(LogBuffer.TAG_INVALID_STATE, result.throwable, "Failed to load artwork for url: $url")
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
    }
}
