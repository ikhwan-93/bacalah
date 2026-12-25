package app.bacalah.core.data

import app.bacalah.core.model.ContentPolicy
import app.bacalah.core.model.ContentRating
import app.bacalah.core.model.GroupId
import app.bacalah.core.model.ReadingDirection
import app.bacalah.core.model.ScanlationGroup
import com.russhwolf.settings.MapSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest

class SettingsRepositoryTest {
    @Test fun defaults_are_english_no_adult_content_no_data_saver_right_to_left() = runTest {
        val repository = SettingsRepository(MapSettings())

        assertEquals("en", repository.language.first())
        assertFalse(repository.showAdultContent.first())
        assertFalse(repository.dataSaver.first())
        assertEquals(ReadingDirection.RIGHT_TO_LEFT, repository.readingDirection.first())
        assertFalse(repository.chapterNewestFirst.first())
        assertEquals(emptyList(), repository.preferredGroups.first())
        assertEquals(ContentPolicy.DEFAULT, repository.contentPolicy.first())
    }

    @Test fun chapter_newest_first_persists_across_instances_and_updates_flow_collectors() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)
        val emissions = async(start = CoroutineStart.UNDISPATCHED) {
            repository.chapterNewestFirst.take(2).toList()
        }

        repository.setChapterNewestFirst(true)

        assertEquals(listOf(false, true), emissions.await())
        assertTrue(repository.chapterNewestFirst.first())
        assertTrue(SettingsRepository(settings).chapterNewestFirst.first())

        repository.setChapterNewestFirst(false)
        assertFalse(SettingsRepository(settings).chapterNewestFirst.first())
    }

    @Test fun manga_meta_cache_keeps_100_most_recent_ids_and_evicts_oldest_entries() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)

        repeat(105) { index ->
            repository.putCachedMangaMetaJson("manga-$index", """{"index":$index}""")
        }

        assertEquals("""{"index":104}""", repository.cachedMangaMetaJson("manga-104"))
        assertEquals("""{"index":5}""", repository.cachedMangaMetaJson("manga-5"))
        assertEquals(null, repository.cachedMangaMetaJson("manga-4"))
        assertEquals(null, repository.cachedMangaMetaJson("manga-0"))

        val ids = settings.getStringOrNull("manga_meta_ids").orEmpty().split(',')
        assertEquals(100, ids.size)
        assertEquals("manga-104", ids.first())
        assertEquals("manga-5", ids.last())

        // Refreshing an existing entry moves it to the front without evicting another entry.
        repository.putCachedMangaMetaJson("manga-5", """{"index":"updated"}""")
        val refreshedIds = settings.getStringOrNull("manga_meta_ids").orEmpty().split(',')
        assertEquals(100, refreshedIds.size)
        assertEquals("manga-5", refreshedIds.first())
        assertEquals("manga-104", refreshedIds[1])
        assertEquals(null, repository.cachedMangaMetaJson("manga-4"))
    }

    @Test fun adult_content_adds_all_ratings_to_policy() = runTest {
        val repository = SettingsRepository(MapSettings())
        repository.setShowAdultContent(true)

        assertTrue(repository.showAdultContent.first())
        val policy = repository.contentPolicy.first()
        assertEquals(
            listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA, ContentRating.PORNOGRAPHIC),
            policy.ratings,
        )
        assertFalse(ContentRating.UNKNOWN in policy.ratings)
        assertEquals(listOf("en"), policy.languages)
    }

    @Test fun changing_language_changes_policy_language() = runTest {
        val repository = SettingsRepository(MapSettings())
        repository.setLanguage("fr")

        assertEquals("fr", repository.language.first())
        assertEquals(listOf("fr"), repository.contentPolicy.first().languages)
        assertEquals(ContentPolicy.DEFAULT.ratings, repository.contentPolicy.first().ratings)
    }

    @Test fun preferred_groups_keep_order_and_allow_empty() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)
        val groups = listOf(GroupId("group-b"), GroupId("group-a"), GroupId("group-c"))
        repository.setPreferredGroups(groups)

        assertEquals(groups, repository.preferredGroups.first())
        assertEquals(listOf("group-b,group-a,group-c"), settings.keys.map { settings.getStringOrNull(it) })

        repository.setPreferredGroups(emptyList())

        assertEquals(emptyList(), repository.preferredGroups.first())
        assertEquals(emptyList(), SettingsRepository(settings).preferredGroups.first())
    }

    @Test fun settings_are_written_through_and_read_by_a_fresh_repository() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)
        repository.setLanguage("ja")
        repository.setShowAdultContent(true)
        repository.setDataSaver(true)
        repository.setReadingDirection(ReadingDirection.LEFT_TO_RIGHT)
        repository.setPreferredGroups(listOf(GroupId("g1"), GroupId("g2")))

        assertEquals("ja", repository.language.first())
        assertTrue(repository.showAdultContent.first())
        assertTrue(repository.dataSaver.first())
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, repository.readingDirection.first())
        assertEquals(listOf(GroupId("g1"), GroupId("g2")), repository.preferredGroups.first())

        val fresh = SettingsRepository(settings)
        assertEquals("ja", fresh.language.first())
        assertTrue(fresh.showAdultContent.first())
        assertTrue(fresh.dataSaver.first())
        assertEquals(ReadingDirection.LEFT_TO_RIGHT, fresh.readingDirection.first())
        assertEquals(listOf(GroupId("g1"), GroupId("g2")), fresh.preferredGroups.first())
        assertEquals(
            ContentPolicy(
                listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE, ContentRating.EROTICA, ContentRating.PORNOGRAPHIC),
                listOf("ja"),
            ),
            fresh.contentPolicy.first(),
        )
    }

    @Test fun unknown_reading_direction_falls_back_to_right_to_left() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)
        repository.setReadingDirection(ReadingDirection.VERTICAL)
        val storedKey = settings.keys.single { settings.getStringOrNull(it) == "VERTICAL" }
        settings.putString(storedKey, "DIAGONAL")

        val fresh = SettingsRepository(settings)

        assertEquals(ReadingDirection.RIGHT_TO_LEFT, fresh.readingDirection.first())
    }

    @Test fun prefer_group_prepends_renames_and_survives_reopen() = runTest {
        val settings = MapSettings()
        val repository = SettingsRepository(settings)
        repository.preferGroup(ScanlationGroup(GroupId("g-b"), "Group B"))
        repository.preferGroup(ScanlationGroup(GroupId("g-a"), "Group A"))

        assertEquals(
            listOf(PreferredGroup(GroupId("g-a"), "Group A"), PreferredGroup(GroupId("g-b"), "Group B")),
            repository.preferredGroupsWithNames.first(),
        )

        repository.preferGroup(ScanlationGroup(GroupId("g-b"), "Group B Renamed"))
        val reopened = SettingsRepository(settings)
        assertEquals(
            listOf(PreferredGroup(GroupId("g-b"), "Group B Renamed"), PreferredGroup(GroupId("g-a"), "Group A")),
            reopened.preferredGroupsWithNames.first(),
        )
    }

    @Test fun group_order_keeps_names_and_unknown_ids_have_null_names() = runTest {
        val repository = SettingsRepository(MapSettings())
        repository.setPreferredGroups(listOf(GroupId("g-old"), GroupId("g-new")))
        assertEquals(
            listOf(PreferredGroup(GroupId("g-old"), null), PreferredGroup(GroupId("g-new"), null)),
            repository.preferredGroupsWithNames.first(),
        )

        repository.setPreferredGroupOrder(listOf(PreferredGroup(GroupId("g-new"), "New Group"), PreferredGroup(GroupId("g-old"), null)))

        assertEquals(
            listOf(PreferredGroup(GroupId("g-new"), "New Group"), PreferredGroup(GroupId("g-old"), null)),
            repository.preferredGroupsWithNames.first(),
        )
        assertEquals(listOf(GroupId("g-new"), GroupId("g-old")), repository.preferredGroups.first())
    }

    @Test fun corrupt_preferred_group_names_fall_back_to_null_names() = runTest {
        val settings = MapSettings()
        settings.putString("preferred_group_names", "{not json")
        settings.putString("preferred_groups", "g-a")

        assertEquals(
            listOf(PreferredGroup(GroupId("g-a"), null)),
            SettingsRepository(settings).preferredGroupsWithNames.first(),
        )
    }
}
