package app.bacalah.core.backup

import app.bacalah.core.util.InstantSerializer
import kotlin.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * One manga row of the backup. Its columns are the plain values the `manga` table stores: the content rating
 * and reading direction are the stored names, absent ones stay null, and [addedAt] is epoch milliseconds.
 */
@Serializable
data class MangaRecord(
    val id: String,
    val title: String,
    val coverFileName: String?,
    val contentRating: String,
    val readingDirection: String?,
    val addedAt: Long,
)

/** One saved manga: [status] is the stored enum name and [updatedAt] is epoch milliseconds. */
@Serializable
data class LibraryRecord(
    val mangaId: String,
    val status: String,
    val updatedAt: Long,
)

/** One chapter's progress: [completed] is the boolean the `readingProgress.completed` column stores, [updatedAt] epoch milliseconds. */
@Serializable
data class ProgressRecord(
    val chapterId: String,
    val mangaId: String,
    val page: Int,
    val completed: Boolean,
    val updatedAt: Long,
)

/** One continue-reading entry: the chapter and [page] last opened, stamped with epoch milliseconds. */
@Serializable
data class HistoryRecord(
    val mangaId: String,
    val chapterId: String,
    val page: Int,
    val updatedAt: Long,
)

/**
 * The user's five settings. [readingDirection] is the stored name and may be null or unknown, in which case the
 * local direction is left alone; [preferredGroups] are the stored group ids in their saved order, and
 * [preferredGroupNames] maps group id to display name so names survive a round-trip. [preferredGroupNames] has a
 * default so backups written before it was added still decode, and unknown keys are ignored on older builds.
 */
@Serializable
data class SettingsRecord(
    val language: String,
    val showAdultContent: Boolean,
    val dataSaver: Boolean,
    val readingDirection: String?,
    val preferredGroups: List<String>,
    val preferredGroupNames: Map<String, String> = emptyMap(),
)

/**
 * The whole backup file. [manga] carries every stored manga row because the library, progress and history tables
 * hold only manga ids and their queries join `manga`; a restore without those rows would insert records nothing can
 * display. The list sections default to empty so a partial file still decodes; [exportedAt] has no default, so a
 * file that lacks it is rejected.
 */
@Serializable
data class BackupData(
    val version: Int = 1,
    @Serializable(with = InstantSerializer::class) val exportedAt: Instant,
    val manga: List<MangaRecord> = emptyList(),
    val library: List<LibraryRecord> = emptyList(),
    val progress: List<ProgressRecord> = emptyList(),
    val history: List<HistoryRecord> = emptyList(),
    val settings: SettingsRecord? = null,
)

/** What an import changed. [updatedRecords] counts every replaced library, progress or history record. */
data class ImportReport(
    val addedLibraryEntries: Int,
    val updatedRecords: Int,
    val settingsApplied: Boolean,
)

/**
 * The backup file's text format. It owns its own [Json] instead of reusing the API's: unknown keys are ignored so a
 * file written by a newer build still opens, defaults are written so `version` is always in the file, and the text
 * is pretty printed because a person may keep it.
 */
object BackupCodec {
    /** The only format version this build writes and reads. */
    const val SUPPORTED_VERSION: Int = 1

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun encode(data: BackupData): String = json.encodeToString(BackupData.serializer(), data)

    /**
     * Parses [text]. Malformed text throws [SerializationException]. A version newer than this build understands
     * throws [IllegalArgumentException], and the version is read from the raw JSON before the full decode so a file
     * from a newer format whose shape changed still reports the version instead of a decode failure. A version
     * below 1 throws [IllegalArgumentException] too.
     */
    fun decode(text: String): BackupData {
        rejectNewerVersion(text)
        val data = json.decodeFromString(BackupData.serializer(), text)
        if (data.version < 1) {
            throw IllegalArgumentException("Backup version ${data.version} is not a valid version")
        }
        return data
    }

    /**
     * Reads the `version` of the raw JSON before decoding the rest. Text that is not valid JSON, or is not an object,
     * or carries no numeric `version`, returns quietly and lets the full decode report the problem. A numeric
     * `version` above [SUPPORTED_VERSION] throws here, naming the version, whatever the rest of the file looks like.
     */
    private fun rejectNewerVersion(text: String) {
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return
        val version = (root["version"] as? JsonPrimitive)
            ?.takeUnless { it.isString }
            ?.intOrNull
            ?: return
        if (version > SUPPORTED_VERSION) {
            throw IllegalArgumentException(
                "Backup version $version is newer than the supported version $SUPPORTED_VERSION",
            )
        }
    }
}
