package app.bacalah.core.model

/**
 * [UNKNOWN] is for a rating word the app does not know. The app hides adult content by default,
 * so an unrecognised rating must not be treated as [SAFE]. It is only a decoded value and is never sent to MangaDex,
 * which rejects every rating word other than the other four.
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

/**
 * Which content ratings and languages the app requests from MangaDex.
 *
 * [ratings] only ever holds ratings that MangaDex accepts in a request, so it never contains [ContentRating.UNKNOWN].
 */
data class ContentPolicy(val ratings: List<ContentRating>, val languages: List<String>) {
    fun withAdultContent(enabled: Boolean): ContentPolicy =
        copy(ratings = if (enabled) ADULT_RATINGS else DEFAULT_RATINGS)

    companion object {
        private val DEFAULT_RATINGS = listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE)
        private val ADULT_RATINGS =
            listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA, ContentRating.PORNOGRAPHIC)
        val DEFAULT = ContentPolicy(DEFAULT_RATINGS, listOf("en"))
    }
}
