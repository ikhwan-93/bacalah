package app.bacalah.core.format

import app.bacalah.core.network.MangaDexException
import kotlin.math.abs
import kotlin.math.round
import kotlin.time.Instant

/** Shared user-facing labels and error copy for both apps. */
object Labels {
    private val monthAbbreviations = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    private val languageNames = mapOf(
        "en" to "English",
        "id" to "Indonesian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "zh" to "Chinese",
        "es" to "Spanish",
        "pt-br" to "Portuguese (Brazil)",
        "fr" to "French",
        "de" to "German",
        "it" to "Italian",
        "ru" to "Russian",
        "ar" to "Arabic",
        "tr" to "Turkish",
        "pl" to "Polish",
        "vi" to "Vietnamese",
        "th" to "Thai",
    )

    fun relativeTime(instant: Instant, nowMillis: Long): String {
        val diffMs = nowMillis - instant.toEpochMilliseconds()
        return when {
            diffMs < 60_000L -> "just now"
            diffMs < 3_600_000L -> "${diffMs / 60_000L}m"
            diffMs < 86_400_000L -> "${diffMs / 3_600_000L}h"
            diffMs < 30 * 86_400_000L -> "${diffMs / 86_400_000L}d"
            else -> date(instant)
        }
    }

    /** UTC date formatted as "16 Feb 2025". */
    fun date(instant: Instant): String {
        val epochDays = instant.toEpochMilliseconds().floorDiv(86_400_000L)
        val (year, month, day) = civilFromDays(epochDays)
        return "$day ${monthAbbreviations[month - 1]} $year"
    }

    fun chapterShort(number: String?): String =
        number?.takeIf { it.isNotBlank() }?.let { "Ch. $it" } ?: "Oneshot"

    fun chapterHeading(volume: String?, number: String?, title: String?): String {
        val lead = if (!number.isNullOrBlank()) {
            val volPrefix = volume?.takeIf { it.isNotBlank() }?.let { "Vol. $it · " }.orEmpty()
            "$volPrefix${chapterShort(number)}"
        } else {
            "Oneshot"
        }
        return if (!title.isNullOrBlank()) "$lead — $title" else lead
    }

    fun continueProgress(chapterNumber: String?, page: Int): String =
        "${chapterShort(chapterNumber)} · p. ${page + 1}"

    fun pagesLabel(pages: Int): String = if (pages == 1) "1 page" else "$pages pages"

    /**
     * Summary of download counts. Paused and failed downloads are never hidden behind "No downloads yet"
     * (that copy is reserved for [total] == 0), and zero-count categories are omitted.
     */
    fun downloadSummary(downloading: Int, paused: Int, failed: Int, saved: Int, total: Int): String {
        if (total == 0) return "No downloads yet"
        val parts = buildList {
            if (downloading > 0) add("$downloading downloading")
            if (paused > 0) add("$paused paused")
            if (failed > 0) add("$failed failed")
            if (saved > 0) add("$saved saved")
        }
        return if (parts.isEmpty()) "$total" else parts.joinToString(" · ")
    }

    fun compactCount(value: Long): String = when {
        value < 1_000L -> value.toString()
        value < 1_000_000L -> formatTenths(divRoundHalfUp(value * 10L, 1_000L)) + "k"
        else -> formatTenths(divRoundHalfUp(value * 10L, 1_000_000L)) + "m"
    }

    /** Rating with exactly one decimal place ("8.0", "8.4"); unlike [compactCount] it keeps a trailing zero. */
    fun decimal(value: Double): String {
        val tenths = round(value * 10).toLong()
        return "${tenths / 10}.${abs(tenths % 10)}"
    }

    fun latestUpdateLine(
        chapterNumber: String?,
        chapterPublishAt: Instant?,
        mangaUpdatedAt: Instant,
        nowMillis: Long,
    ): String = when {
        !chapterNumber.isNullOrBlank() && chapterPublishAt != null ->
            "Ch. $chapterNumber · ${relativeTime(chapterPublishAt, nowMillis)}"
        chapterPublishAt != null ->
            "New chapter · ${relativeTime(chapterPublishAt, nowMillis)}"
        else -> "Updated ${relativeTime(mangaUpdatedAt, nowMillis)}"
    }

    fun languageName(code: String): String = languageNames[code] ?: code

    fun errorMessage(error: Throwable?): String = when (error) {
        is MangaDexException.Network -> "No connection. Check your network and try again."
        is MangaDexException.Throttled -> if (error.retryInSeconds != null) {
            "MangaDex asked to slow down. Try again in ${error.retryInSeconds}s."
        } else {
            "MangaDex asked to slow down. Try again in a moment."
        }
        is MangaDexException.NotFound -> "Not found on MangaDex."
        else -> "Something went wrong. Try again."
    }

    private fun formatTenths(tenths: Long): String =
        "${tenths / 10}.${abs(tenths % 10)}".removeSuffix(".0")

    private fun divRoundHalfUp(numerator: Long, denominator: Long): Long =
        if (numerator >= 0L) (numerator + denominator / 2L) / denominator
        else -((-numerator + denominator / 2L) / denominator)

    // Howard Hinnant's civil_from_days algorithm (proleptic Gregorian calendar).
    private fun civilFromDays(daysSinceEpoch: Long): Triple<Int, Int, Long> {
        val z = daysSinceEpoch + 719_468L
        val era = (if (z >= 0) z else z - 146_096L) / 146_097L
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = doy - (153L * mp + 2L) / 5L + 1L
        val m = mp + if (mp < 10L) 3L else -9L
        return Triple((y + if (m <= 2L) 1L else 0L).toInt(), m.toInt(), d)
    }
}
