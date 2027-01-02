package au.com.shiftyjelly.pocketcasts.models.entity

import androidx.annotation.ColorInt
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import au.com.shiftyjelly.pocketcasts.models.type.PodcastsSortType
import au.com.shiftyjelly.pocketcasts.utils.extensions.unidecode
import java.util.Date

@Entity(tableName = "folders")
data class Folder(
    @PrimaryKey(autoGenerate = false) @ColumnInfo(name = "uuid") var uuid: String,
    @ColumnInfo(name = "name") var name: String,
    @ColumnInfo(name = "color") var color: Int,
    @ColumnInfo(name = "added_date") var addedDate: Date,
    // position in the grid
    @ColumnInfo(name = "sort_position") var sortPosition: Int,
    // order of the podcasts in the folder. A to Z, episode release date, date added, drag and drop
    @ColumnInfo(name = "podcasts_sort_type") var podcastsSortType: PodcastsSortType,
    @ColumnInfo(name = "deleted") var deleted: Boolean,
    @ColumnInfo(name = "sync_modified") var syncModified: Long,
) {
    @ColumnInfo(name = "clean_name")
    var cleanName: String = ""
        get() = name.unidecode()
        internal set

    companion object {
        // server side, the home folder also needs a UUID, so again we have a predefined value for it all clients use
        const val HOME_FOLDER_UUID = "973df93c-e4dc-41fb-879e-0c7b532ebb70"
        const val SYNC_MODIFIED_FROM_SERVER = 0L
    }

    object Colors {
        private val light = intArrayOf(
            0xFFF43E37.toInt(),
            0xFFFF9D3B.toInt(),
            0xFFFEC635.toInt(),
            0xFF78D549.toInt(),
            0xFF03A9F4.toInt(),
            0xFF5D31C4.toInt(),
            0xFFE93673.toInt(),
            0xFFB8C3C9.toInt(),
            0xFFA177D9.toInt(),
            0xFF3DAD88.toInt(),
            0xFF2555CF.toInt(),
            0xFF945712.toInt(),
        )

        private val dark = intArrayOf(
            0xFFDF514C.toInt(),
            0xFFEB9D4F.toInt(),
            0xFFEABD49.toInt(),
            0xFF7FBF5F.toInt(),
            0xFF1BA0DC.toInt(),
            0xFF9D79F2.toInt(),
            0xFFD24D7A.toInt(),
            0xFFBDC2C4.toInt(),
            0xFFFAA5C1.toInt(),
            0xFF03CEA4.toInt(),
            0xFF5584FA.toInt(),
            0xFFA3863B.toInt(),
        )

        @ColorInt
        fun get(index: Int, isDark: Boolean): Int {
            val palette = if (isDark) dark else light
            return palette.getOrElse(index) { palette.first() }
        }
    }
}
