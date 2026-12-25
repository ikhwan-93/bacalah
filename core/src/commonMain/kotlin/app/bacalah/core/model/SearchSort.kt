package app.bacalah.core.model

enum class SearchSort(val label: String, val orderKey: String, val orderDir: String) {
    MOST_FOLLOWED("Most followed", "followedCount", "desc"),
    LATEST_UPLOAD("Latest upload", "latestUploadedChapter", "desc"),
    RATING("Rating", "rating", "desc"),
    YEAR("Year", "year", "desc"),
    RELEVANCE("Relevance", "relevance", "desc"),
}
