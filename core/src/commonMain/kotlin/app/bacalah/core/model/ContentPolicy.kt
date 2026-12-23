package app.bacalah.core.model

enum class ContentRating {
    SAFE,
    SUGGESTIVE,
    EROTICA,
    PORNOGRAPHIC,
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
