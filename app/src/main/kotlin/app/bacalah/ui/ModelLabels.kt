package app.bacalah.ui

import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.PublicationStatus
import app.bacalah.core.model.ReadingStatus

fun ReadingStatus.displayName(): String = when (this) {
    ReadingStatus.READING -> "Reading"
    ReadingStatus.COMPLETED -> "Completed"
    ReadingStatus.ON_HOLD -> "On Hold"
    ReadingStatus.PLAN_TO_READ -> "Plan to Read"
    ReadingStatus.DROPPED -> "Dropped"
}

fun PublicationStatus.displayName(): String = when (this) {
    PublicationStatus.ONGOING -> "Ongoing"
    PublicationStatus.HIATUS -> "On hiatus"
    PublicationStatus.COMPLETED -> "Completed"
    PublicationStatus.CANCELLED -> "Cancelled"
    PublicationStatus.UNKNOWN -> "Unknown"
}

fun ContentRating.displayName(): String = when (this) {
    ContentRating.SAFE -> "Safe"
    ContentRating.SUGGESTIVE -> "Suggestive"
    ContentRating.EROTICA -> "Erotica"
    ContentRating.PORNOGRAPHIC -> "Pornographic"
    ContentRating.UNKNOWN -> "Unknown"
}
