package au.com.shiftyjelly.pocketcasts.models.type

import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter

enum class EpisodePlayingStatus {
    NOT_PLAYED,
    IN_PROGRESS,
    COMPLETED,
    ;

    fun toInt(): Int = when (this) {
        NOT_PLAYED -> 1
        IN_PROGRESS -> 2
        COMPLETED -> 3
    }

    companion object {
        fun fromInt(n: Int) = fromIntOrNull(n) ?: NOT_PLAYED

        /**
         * Returns null for a value that isn't a known status, such as the 0 sync can send,
         * so callers can keep the status they already have.
         */
        fun fromIntOrNull(n: Int) = when (n) {
            1 -> NOT_PLAYED
            2 -> IN_PROGRESS
            3 -> COMPLETED
            else -> null
        }
    }
}

class EpisodePlayingStatusMoshiAdapter : JsonAdapter<EpisodePlayingStatus>() {
    override fun toJson(writer: JsonWriter, value: EpisodePlayingStatus?) {}

    override fun fromJson(reader: JsonReader): EpisodePlayingStatus? {
        val value = reader.nextInt()
        return EpisodePlayingStatus.fromInt(value)
    }
}
