package app.bacalah.core.model

/**
 * [UNKNOWN] is for a rating word the app does not know. The app hides adult content by default,
 * so an unrecognised rating must not be treated as [SAFE].
 */
enum class ContentRating {
    SAFE,
    SUGGESTIVE,
    EROTICA,
    PORNOGRAPHIC,
    UNKNOWN,
    ;

    val wire: String = name.lowercase()
}

/** Which content ratings and languages the app requests from MangaDex. */
data class ContentPolicy(val ratings: List<ContentRating>, val languages: List<String>) {
    fun withAdultContent(enabled: Boolean): ContentPolicy =
        copy(ratings = if (enabled) ContentRating.entries else DEFAULT_RATINGS)

    companion object {
        private val DEFAULT_RATINGS = listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE)
        val DEFAULT = ContentPolicy(DEFAULT_RATINGS, listOf("en"))
    }
}
