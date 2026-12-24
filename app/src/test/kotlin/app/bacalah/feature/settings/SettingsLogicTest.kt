package app.bacalah.feature.settings

import app.bacalah.core.data.PreferredGroup
import app.bacalah.core.format.Labels
import app.bacalah.core.model.GroupId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class SettingsLogicTest {
    private val a = PreferredGroup(GroupId("aaa111"), "Alpha")
    private val b = PreferredGroup(GroupId("bbb222"), "Beta")
    private val c = PreferredGroup(GroupId("ccc333"), null)
    private val groups = listOf(a, b, c)

    @Test
    fun move_up_swaps_with_previous_item() {
        assertEquals(listOf(b, a, c), movePreferredGroup(groups, b.id, up = true))
    }

    @Test
    fun move_down_swaps_with_next_item() {
        assertEquals(listOf(a, c, b), movePreferredGroup(groups, b.id, up = false))
    }

    @Test
    fun move_out_of_bounds_leaves_order_unchanged() {
        assertEquals(groups, movePreferredGroup(groups, a.id, up = true))
        assertEquals(groups, movePreferredGroup(groups, c.id, up = false))
        assertEquals(groups, movePreferredGroup(groups, GroupId("missing"), up = true))
    }

    @Test
    fun curated_language_list_has_16_distinct_labeled_codes() {
        assertEquals(
            listOf("en", "id", "ja", "ko", "zh", "es", "pt-br", "fr", "de", "it", "ru", "ar", "tr", "pl", "vi", "th"),
            CuratedLanguageCodes,
        )
        assertEquals(16, CuratedLanguageCodes.toSet().size)
        CuratedLanguageCodes.forEach { code ->
            assertNotEquals(code, Labels.languageName(code))
        }
    }

    @Test
    fun storage_size_formats_kb_and_mb() {
        assertEquals("0 KB", formatStorageSize(0L))
        assertEquals("512 KB", formatStorageSize(512L * 1024L))
        assertEquals("1.5 MB", formatStorageSize(1536L * 1024L))
        assertEquals("12.0 MB", formatStorageSize(12L * 1024L * 1024L))
    }
}
