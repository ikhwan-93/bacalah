package app.bacalah.core.network

import kotlinx.serialization.json.Json

/** JSON format matching the MangaDex API: unknown keys are ignored, absent optional fields decode as null. */
val MangaDexJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}
