package app.bacalah

import app.bacalah.navigation.DetailsRoute
import app.bacalah.navigation.LibraryRoute
import app.bacalah.navigation.ReaderRoute
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import org.junit.Test

class RoutesTest {
    @Test
    fun routesRoundTripThroughKotlinxSerialization() {
        val details = DetailsRoute(mangaId = "abc-123")
        val json = Json.encodeToString(DetailsRoute.serializer(), details)
        assertEquals(details, Json.decodeFromString(DetailsRoute.serializer(), json))

        val reader = ReaderRoute(mangaId = "abc-123", chapterId = "ch-1")
        assertEquals(-1, reader.page)
        assertEquals(false, LibraryRoute().showDownloads)
    }
}
