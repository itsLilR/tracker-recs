package eu.kanade.tachiyomi.animesource.model

data class Video(
    var videoUrl: String = "",
    val videoTitle: String = "",
    val resolution: Int? = null,
    val bitrate: Int? = null,
    val headers: okhttp3.Headers? = null,
    val preferred: Boolean = false,
)
