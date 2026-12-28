package au.com.shiftyjelly.pocketcasts.repositories.playback.auto

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

internal class FolderArtworkStore(
    private val directory: File,
    private val loadCover: (podcastUuid: String) -> Bitmap?,
    private val loadMissingCover: () -> Bitmap?,
) {
    // Files are opened before anything can delete them, because an open descriptor survives a rename or delete.
    fun openArtwork(request: FolderArtworkRequest): ParcelFileDescriptor {
        val cachedFile = File(directory, request.cacheFileName)
        val cachedDescriptor = try {
            ParcelFileDescriptor.open(cachedFile, ParcelFileDescriptor.MODE_READ_ONLY)
        } catch (exception: FileNotFoundException) {
            null
        }
        if (cachedDescriptor != null) return cachedDescriptor

        val covers = request.podcastUuids.map(loadCover)
        val hasMissingCover = covers.any { it == null }
        val missingCover = if (hasMissingCover) loadMissingCover() else null
        directory.mkdirs()
        // Folder uuids can't start with "_", so stale cleanup never matches a render in progress.
        val renderedFile = FolderArtworkRenderer
            .render(request.colorIndex, request.isDark, covers.map { cover -> cover ?: missingCover })
            .writeToTempFile(directory, prefix = "_render_")
        missingCover?.recycle()
        val descriptor = ParcelFileDescriptor.open(renderedFile, ParcelFileDescriptor.MODE_READ_ONLY)

        // A render with a missing cover isn't kept, so it's rendered again next time, for example once back online.
        // Renaming within one directory is atomic, so a concurrent request never reads a half written file.
        if (hasMissingCover || !renderedFile.renameTo(cachedFile)) {
            renderedFile.delete()
        } else {
            deleteStaleArtwork(request, keep = cachedFile)
        }
        return descriptor
    }

    private fun deleteStaleArtwork(request: FolderArtworkRequest, keep: File) {
        directory.listFiles { file -> file.name.startsWith(request.cacheFilePrefix) && file != keep }
            ?.forEach(File::delete)
    }
}
