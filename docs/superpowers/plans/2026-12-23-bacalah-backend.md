# Bacalah backend Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the shared Kotlin backend that both Bacalah apps will use: MangaDex access, local storage, library, progress, reader page loading, downloads and backup.

**Architecture:** One Kotlin Multiplatform library module, `core`, with four layers: remote (MangaDex client behind a request queue), storage (SQLDelight database plus a file store for page images), repositories, and use cases that screens will call. All behavior is tested as ordinary Kotlin tests on this Windows machine with a fake web server, fake file system and virtual time.

**Tech Stack:** Kotlin 2.5.0, Gradle 9.8.1, AGP 9.5.3 (KMP Android library), Ktor client 3.6.3 (OkHttp on JVM and Android, Darwin on iOS), kotlinx.serialization 1.13.0, kotlinx.coroutines 1.11.0, SQLDelight 2.4.1, multiplatform-settings 1.3.0, okio 3.19.0, kotlin.test with JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-23-manga-app-design.md`

## Global Constraints

- Every request to `api.mangadex.org` sends `User-Agent: Bacalah/0.1.0 (<platform>)`, for example `Bacalah/0.1.0 (Android)`.
- All calls to `api.mangadex.org` go through one queue: at most 30 requests a minute, with a burst of 4. There is exactly one queue: the `RequestScheduler` that `KtorMangaDexApi` is constructed with wraps every HTTP request. Repositories, the reader and downloads never take a `RequestScheduler` and never wrap API calls in `RequestScheduler.run`; a second scheduler would spend two permits per request and stack retries.
- Page images and covers do not use the API queue. They are downloaded by a separate downloader, 3 at a time.
- Never show or store a number that MangaDex does not provide (no chapter view counts).
- Adult content is hidden by default: content rating `safe` and `suggestive` only.
- One reading language at a time, English by default.
- Chapters are listed in reading order from volume 1, chapter 1.
- Right to left is the default reading direction.
- Minimum Android version 28.
- Dates use `kotlin.time.Instant` from the Kotlin standard library. Do not add `kotlinx-datetime`; this Kotlin version rejects its `Instant` as an error.
- JSON decoding uses `ignoreUnknownKeys = true`; MangaDex responses contain fields this app does not model.
- Use `android {}` for the Android target in `core/build.gradle.kts`. `androidLibrary {}` is deprecated in this Kotlin version.
- Commands run in PowerShell from the repository root, `C:\Users\Ikhwan\Downloads\Projects\manga`. Gradle is run as `.\gradlew.bat`.
- Test functions live inside a `class` that ends in `Test`. JUnit 5 does not discover a top-level test function, and the build then fails with "did not discover any tests".
- Value classes are written `inline value class Name(val value: String)`. `@JvmInline` fails on iOS and a plain `value class` fails on the JVM and Android in this Kotlin version.
- Database tests use the in-memory JDBC driver, which exists only on the JVM, so any test that touches `BacalahDb` lives in `core/src/jvmTest/`. `fun testDb(): BacalahDb` is defined in `core/src/jvmTest/kotlin/app/bacalah/core/TestDb.kt`. Test helpers that need no JDBC (`FakeMangaDexApi`, `FakeImageFetcher`, `testSettings`) stay in `core/src/commonTest/kotlin/app/bacalah/core/Fakes.kt`.
- Every query parameter that takes several values is sent once per value. That includes `includes[]`: MangaDex answers a comma-joined `includes[]=cover_art,author,artist` with relationships that have no attributes at all.
- The batch statistics endpoint is `/statistics/manga` with the parameter `manga[]`. `ids[]` there is rejected with a 400 error. Batch statistics carry no vote distribution, so `MangaStatistics.votes` is nullable.
- Do not design or build any screen. Before any screen work starts, prompt the owner to switch AI provider.

## Review Focus

1. A manga with no title in the chosen language would show a blank title. Task 2 pins the fallback to the English title, then any title.
2. Chapter numbers such as `12.5` or an empty number must not crash ordering or search. Task 7 tests decimal numbers and chapters without a number.
3. Being offline with nothing cached must end in a typed network error, not hang or retry forever. Task 3 pins the retry count; Task 8 pins that the error reaches the caller.
4. A download interrupted by the app being killed must not stay stuck. Task 13 pins that such downloads show as paused on the next start.
5. A page that cannot be saved because the disk is full must fail for that page only. Task 12 pins that the reader returns an error for that page.

---

### Task 1: Project skeleton, build files and iOS cloud compile

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, `core/build.gradle.kts`, `.gitignore`, `README.md`
- Create: `.github/workflows/build.yml`
- Create: `core/src/commonMain/kotlin/app/bacalah/core/AppInfo.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/AppInfoTest.kt`
- Generated: `gradlew.bat`, `gradlew`, `gradle/wrapper/*`

**Interfaces:**
- Produces: `app.bacalah.core.AppInfo` with `const val NAME = "Bacalah"`, `const val VERSION = "0.1.0"`, and `fun userAgent(platform: String): String` returning `"Bacalah/0.1.0 (<platform>)"`.

- [ ] **Step 1: Create the Gradle files**

`gradle/libs.versions.toml` pins these versions; library and plugin aliases follow the names used in `core/build.gradle.kts` below.

```toml
[versions]
agp = "9.5.3"
kotlin = "2.5.0"
coroutines = "1.11.0"
serialization = "1.13.0"
ktor = "3.6.3"
sqldelight = "2.4.1"
okio = "3.19.0"
settings = "1.3.0"

[libraries]
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core", version.ref = "coroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "coroutines" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "serialization" }
ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-content-negotiation = { module = "io.ktor:ktor-client-content-negotiation", version.ref = "ktor" }
ktor-serialization-kotlinx-json = { module = "io.ktor:ktor-serialization-kotlinx-json", version.ref = "ktor" }
ktor-client-mock = { module = "io.ktor:ktor-client-mock", version.ref = "ktor" }
ktor-client-okhttp = { module = "io.ktor:ktor-client-okhttp", version.ref = "ktor" }
ktor-client-darwin = { module = "io.ktor:ktor-client-darwin", version.ref = "ktor" }
sqldelight-android-driver = { module = "app.cash.sqldelight:android-driver", version.ref = "sqldelight" }
sqldelight-native-driver = { module = "app.cash.sqldelight:native-driver", version.ref = "sqldelight" }
sqldelight-sqlite-driver = { module = "app.cash.sqldelight:sqlite-driver", version.ref = "sqldelight" }
sqldelight-coroutines = { module = "app.cash.sqldelight:coroutines-extensions", version.ref = "sqldelight" }
multiplatform-settings = { module = "com.russhwolf:multiplatform-settings", version.ref = "settings" }
okio = { module = "com.squareup.okio:okio", version.ref = "okio" }
okio-fakefilesystem = { module = "com.squareup.okio:okio-fakefilesystem", version.ref = "okio" }
kotlin-test = { module = "org.jetbrains.kotlin:kotlin-test", version.ref = "kotlin" }

[plugins]
kotlin-multiplatform = { id = "org.jetbrains.kotlin.multiplatform", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
android-kmp-library = { id = "com.android.kotlin.multiplatform.library", version.ref = "agp" }
sqldelight = { id = "app.cash.sqldelight", version.ref = "sqldelight" }
```

`settings.gradle.kts`:

```kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "bacalah"
include(":core")
```

`build.gradle.kts` (root, empty plugins block) and `gradle.properties` with `org.gradle.jvmargs=-Xmx2g` and `kotlin.code.style=official`.

`core/build.gradle.kts` (verified to build and test with these exact versions):

```kotlin
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.sqldelight)
}

kotlin {
    jvm()
    android { namespace = "app.bacalah.core"; compileSdk = 36; minSdk = 28 }
    iosArm64()
    iosSimulatorArm64()
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.ktor.client.core)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
            implementation(libs.sqldelight.coroutines)
            implementation(libs.multiplatform.settings)
            implementation(libs.okio)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.okio.fakefilesystem)
        }
        jvmMain.dependencies { implementation(libs.ktor.client.okhttp); implementation(libs.sqldelight.sqlite.driver) }
        androidMain.dependencies { implementation(libs.ktor.client.okhttp); implementation(libs.sqldelight.android.driver) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin); implementation(libs.sqldelight.native.driver) }
    }
}

sqldelight {
    databases { create("BacalahDatabase") { packageName = "app.bacalah.core.db" } }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    systemProperty("bacalah.smoke", (project.findProperty("smoke") as String?) ?: "false")
}
```

- [ ] **Step 2: Write the failing test** in `AppInfoTest.kt`

```kotlin
@Test fun user_agent_names_app_version_and_platform() {
    assertEquals("Bacalah/0.1.0 (Android)", AppInfo.userAgent("Android"))
}
```

- [ ] **Step 3: Run it and confirm the project fails to build for lack of `AppInfo`**

No Gradle wrapper exists yet. Generate it once from the Gradle copy already on this machine:

```powershell
& "$env:USERPROFILE\.gradle\wrapper\dists\gradle-9.8.1-bin\a2l6ltp3k1vth6lwipzm5p2jp\gradle-9.8.1\bin\gradle.bat" wrapper --gradle-version 9.8.1 --distribution-type bin
.\gradlew.bat :core:jvmTest --console=plain
```

Expected: FAIL, unresolved reference `AppInfo`.

- [ ] **Step 4: Add `AppInfo.kt`** with the signature above and nothing else.

- [ ] **Step 5: Run the test and the Android compile**

Run: `.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain`
Expected: `BUILD SUCCESSFUL`, 1 test passed.

- [ ] **Step 6: Add `.gitignore`, `README.md` and the cloud build**

`.gitignore`: `.gradle/`, `build/`, `.kotlin/`, `local.properties`, `.idea/`, `*.iml`, `.DS_Store`, `sample.jpeg`. The sample image stays on this machine and is not committed.

`README.md`: one paragraph saying this is the Bacalah backend, and the commands `.\gradlew.bat :core:jvmTest` and `.\gradlew.bat :core:compileAndroidMain`.

`.github/workflows/build.yml`:

```yaml
name: build
on:
  push:
  pull_request:
jobs:
  tests:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 21 }
      - run: chmod +x gradlew
      - run: ./gradlew :core:jvmTest --console=plain
  ios-compile:
    runs-on: macos-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 21 }
      - run: chmod +x gradlew
      - run: ./gradlew :core:linkIosSimulatorArm64 :core:linkIosArm64 --console=plain
```

- [ ] **Step 7: Commit and push**

The repository `https://github.com/ikhwan-93/bacalah` is empty and private, and this machine already has access to it. Use a repository-local identity, because none is configured globally.

```powershell
git init -b main
git config user.name "ikhwan-93"
git config user.email "ikhwan-93@users.noreply.github.com"
git add -A
git commit -m "chore: project skeleton with verified toolchain"
git remote add origin https://github.com/ikhwan-93/bacalah.git
git push -u origin main
```

Expected: push succeeds. The owner confirms that both jobs in the Actions tab are green, since the repository is private and its status cannot be read from this machine.

---

### Task 2: Models and MangaDex decoding

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/model/Ids.kt`, `model/Manga.kt`, `model/Chapter.kt`, `model/Reading.kt`, `model/ContentPolicy.kt`
- Create: `core/src/commonMain/kotlin/app/bacalah/core/util/InstantSerializer.kt`
- Create: `core/src/commonMain/kotlin/app/bacalah/core/network/MangaDexJson.kt`, `network/dto/MangaDexDto.kt`, `network/dto/Mappers.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/network/DecodingTest.kt`

**Interfaces:**
- Produces, package `app.bacalah.core.model`:
  - `inline value class MangaId(val value: String)`, `ChapterId`, `GroupId`
  - `enum class PublicationStatus { ONGOING, HIATUS, COMPLETED, CANCELLED, UNKNOWN }` with `val wire: String` (lowercase name)
  - `enum class ContentRating { SAFE, SUGGESTIVE, EROTICA, PORNOGRAPHIC }` with `val wire: String`
  - `enum class ReadingDirection { RIGHT_TO_LEFT, LEFT_TO_RIGHT, VERTICAL }`
  - `enum class ReadingStatus { READING, COMPLETED, ON_HOLD, PLAN_TO_READ, DROPPED }`
  - `data class Tag(val id: String, val name: String, val group: String)`
  - `data class Manga(id: MangaId, title: String, altTitles: List<String>, description: String?, coverFileName: String?, authors: List<String>, artists: List<String>, tags: List<Tag>, status: PublicationStatus, year: Int?, contentRating: ContentRating, originalLanguage: String, availableLanguages: List<String>, lastVolume: String?, lastChapter: String?, updatedAt: Instant)` with `val coverUrl: String?` equal to `https://uploads.mangadex.org/covers/{mangaId}/{fileName}.256.jpg`
  - `data class MangaStatistics(val mangaId: MangaId, val rating: Double?, val votes: Int?, val follows: Long)`. `votes` is the sum of the distribution when the response has one, and null when it does not.
  - `data class ScanlationGroup(val id: GroupId, val name: String)`
  - `data class Chapter(id: ChapterId, mangaId: MangaId, volume: String?, number: String?, title: String?, language: String, pages: Int, publishAt: Instant, externalUrl: String?, unavailable: Boolean, groups: List<ScanlationGroup>)` with `val readable: Boolean` = no external URL and not unavailable
  - `data class ChapterRow(val volume: String?, val number: String?, val title: String?, val chapters: List<Chapter>)`
  - `data class ContentPolicy(val ratings: List<ContentRating>, val languages: List<String>)` with `companion object { val DEFAULT = ContentPolicy(listOf(SAFE, SUGGESTIVE), listOf("en")) }` and `fun withAdultContent(enabled: Boolean): ContentPolicy`
  - `fun Map<String, String>.resolve(language: String): String?` returns the value for the language, else `en`, else the first value.
- Produces, package `app.bacalah.core.network`: `val MangaDexJson: Json` with `ignoreUnknownKeys = true`, `explicitNulls = false`, `coerceInputValues = true`.
- Produces, package `app.bacalah.core.util`: `object InstantSerializer : KSerializer<Instant>` using `Instant.parse` and throwing `SerializationException` on bad input.
- Produces: DTO classes mirroring the JSON API, marked `internal`, and `internal fun MangaDto.toModel(language: String): Manga`, `ChapterDto.toModel(mangaId: MangaId): Chapter`, where scanlation groups come from the chapter's `relationships`.

- [ ] **Step 1: Write the failing tests** in `DecodingTest.kt`

Tests use short JSON written by hand, shaped like real responses.

```kotlin
@Test fun manga_maps_title_cover_authors_status_and_rating() {
    val manga = MangaDexJson.decodeFromString<ApiEnvelope<MangaDto>>(MANGA_JSON).data.toModel("en")
    assertEquals("I Met the Male Lead in Prison", manga.title)
    assertEquals(PublicationStatus.ONGOING, manga.status)
    assertEquals(ContentRating.SAFE, manga.contentRating)
    assertEquals(listOf("Some Author"), manga.authors)
    assertEquals("https://uploads.mangadex.org/covers/dc07afaa-643a-4bf4-a9d0-b21ecc101736/cover.png.256.jpg", manga.coverUrl)
    assertEquals(Instant.parse("2025-02-16T14:35:54+00:00"), manga.updatedAt)
}
@Test fun title_falls_back_to_english_then_any_title() {
    assertEquals("English Title", mapOf("ja" to "A", "en" to "English Title").resolve("id"))
    assertEquals("A", mapOf("ja" to "A").resolve("en"))
    assertNull(emptyMap<String, String>().resolve("en"))
}
@Test fun chapter_takes_groups_from_relationships_and_marks_external_as_unreadable()
@Test fun statistics_decode_rating_votes_and_follows()   // votes = sum of distribution values
@Test fun error_envelope_decodes()                       // 400 body: title "validation_exception", detail text present
@Test fun unknown_fields_are_ignored()
@Test fun bad_timestamp_throws_serialization_exception()
@Test fun default_policy_hides_adult_content() {
    assertEquals(listOf(ContentRating.SAFE, ContentRating.SUGGESTIVE), ContentPolicy.DEFAULT.ratings)
    assertTrue(ContentPolicy.DEFAULT.withAdultContent(true).ratings.contains(ContentRating.PORNOGRAPHIC))
}
```

Each test ends by decoding one live response too, to prove the real shape still fits. Save each file first in `core/src/commonTest/resources/mangadex/`, and read and assert on it from a second test class in `core/src/jvmTest/` (for example `LiveFixtureDecodingTest`), because reading a resource with `javaClass.classLoader.getResourceAsStream("mangadex/<name>.json")` works only on the JVM and `commonTest` is compiled for iOS as well:

```powershell
$ua = "Bacalah/0.1 (Windows; personal project)"; $r = "core/src/commonTest/resources/mangadex"; New-Item -ItemType Directory -Force $r | Out-Null
$m = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"
curl.exe -g -s -A $ua -o "$r/manga.json" "https://api.mangadex.org/manga/$m`?includes[]=cover_art&includes[]=author&includes[]=artist"
curl.exe -g -s -A $ua -o "$r/feed.json" "https://api.mangadex.org/manga/$m/feed?limit=500&translatedLanguage[]=en&includes[]=scanlation_group&order[volume]=asc&order[chapter]=asc"
curl.exe -g -s -A $ua -o "$r/statistics.json" "https://api.mangadex.org/statistics/manga/$m"
```

Assert on those only that `result == "ok"` and that the decoded list is not empty. Their counts change over time.

- [ ] **Step 2: Run** `.\gradlew.bat :core:jvmTest --console=plain`. Expected: FAIL with unresolved references.

- [ ] **Step 3: Implement the files** listed under Interfaces. MangaDex sends both current and legacy status words; map `releasing` to `ONGOING`, `on_hiatus` to `HIATUS`, `discontinued` to `CANCELLED`, and anything unknown to `UNKNOWN`.

- [ ] **Step 4: Run** the tests. Expected: `BUILD SUCCESSFUL`, all tests pass.

- [ ] **Step 5: Commit**

```powershell
git add -A
git commit -m "feat: models and MangaDex decoding"
```

---

### Task 3: Request queue and error types

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/network/MangaDexException.kt`, `network/RequestScheduler.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/network/RequestSchedulerTest.kt`

**Interfaces:**
- Produces:
  - `sealed class MangaDexException(message: String?, cause: Throwable? = null) : Exception` with `class Network(cause: Throwable?)`, `class Throttled(val retryInSeconds: Long?)`, `class NotFound(detail: String)`, `class Client(val status: Int, detail: String)`, `class Server(val status: Int, detail: String)`, `class Unexpected(detail: String, cause: Throwable?)`.
  - `class RequestScheduler(permitsPerMinute: Int = 30, burst: Int = 4, maxRetries: Int = 2, maxThrottleRetries: Int = 3)`
  - `suspend fun <T> RequestScheduler.run(key: String? = null, block: suspend (attempt: Int) -> T): T`

`run` takes one permit before calling `block`. When no permit is left, it waits `60_000 / permitsPerMinute` milliseconds for one. If `block` throws `Throttled`, it waits the given `retryInSeconds` (or one permit interval when absent) and calls it again, up to `maxThrottleRetries` times. If `block` throws `Network` or `Server`, it waits `1000 * 2^attempt` milliseconds and retries, up to `maxRetries` times. Any other exception is rethrown at once. When `key` is not null and a call with the same key is running, the caller waits for that result instead of starting another.

- [ ] **Step 1: Write the failing tests**, each in `runTest` and using `launch` with `runCurrent()` and `advanceTimeBy`

```kotlin
@Test fun allows_burst_then_one_request_every_two_seconds() {
    // launch 5 jobs that each call scheduler.run { }; 4 complete after runCurrent()
    advanceTimeBy(1999); runCurrent()   // still 4 completed
    advanceTimeBy(1);    runCurrent()   // 5 completed
}
@Test fun throttled_request_waits_for_retry_in_then_succeeds()   // throws Throttled(5) on attempt 0, returns on attempt 1; virtual time is 5000
@Test fun network_error_is_retried_twice_with_backoff_then_rethrown()   // delays 1000 and 2000; throws MangaDexException.Network
@Test fun server_error_is_retried_but_client_error_is_not()
@Test fun same_key_shares_one_in_flight_request()   // two callers, block runs once, both get the result
```

- [ ] **Step 2: Run** `.\gradlew.bat :core:jvmTest --console=plain`. Expected: FAIL, unresolved reference `RequestScheduler`.

- [ ] **Step 3: Implement** both files. Do not read a clock. Use `delay` and a `Mutex`, so that virtual time in tests works.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: request queue and error types`.

---

### Task 4: MangaDex client

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/network/MangaDexApi.kt`, `network/KtorMangaDexApi.kt`, `network/HttpClientFactory.kt`
- Create: `core/src/jvmMain/kotlin/app/bacalah/core/network/Engine.jvm.kt`, `core/src/androidMain/kotlin/app/bacalah/core/network/Engine.android.kt`, `core/src/iosMain/kotlin/app/bacalah/core/network/Engine.ios.kt`
- Modify: `core/src/commonMain/kotlin/app/bacalah/core/model/Manga.kt` (add `MangaPage`)
- Create: `core/src/commonTest/kotlin/app/bacalah/core/network/KtorMangaDexApiTest.kt`

**Interfaces:**
- Produces:
  - `data class MangaPage(val items: List<Manga>, val offset: Int, val total: Int)` and `data class ChapterPage(val items: List<Chapter>, val offset: Int, val total: Int)`, each with `val hasMore: Boolean`
  - `data class AtHomeServer(val baseUrl: String, val hash: String, val fullQuality: List<String>, val dataSaver: List<String>)`
  - `data class MangaSearchFilters(val title: String = "", val status: List<PublicationStatus> = emptyList(), val includedTags: List<String> = emptyList(), val excludedTags: List<String> = emptyList(), val year: Int? = null, val demographics: List<String> = emptyList())`
  - `interface MangaDexApi`:
    - `suspend fun popular(policy: ContentPolicy, offset: Int, limit: Int): MangaPage`
    - `suspend fun latestUpdates(policy: ContentPolicy, offset: Int, limit: Int): MangaPage`
    - `suspend fun search(filters: MangaSearchFilters, policy: ContentPolicy, offset: Int, limit: Int): MangaPage`
    - `suspend fun manga(ids: List<MangaId>, language: String): List<Manga>`
    - `suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics>` (batch, 100 ids per request, `votes` null)
    - `suspend fun statistics(mangaId: MangaId): MangaStatistics` (single manga, includes `votes`)
    - `suspend fun chapters(mangaId: MangaId, policy: ContentPolicy, offset: Int, limit: Int): ChapterPage`
    - `suspend fun chapter(chapterId: ChapterId): Chapter?` (`NotFound` becomes null)
    - `suspend fun atHomeServer(chapterId: ChapterId): AtHomeServer`
    - `suspend fun tags(): List<Tag>`
  - `class KtorMangaDexApi(client: HttpClient, scheduler: RequestScheduler) : MangaDexApi`
  - `object HttpClientFactory { fun create(engine: HttpClientEngineFactory<*>, platform: String): HttpClient }`
  - `expect fun platformEngine(): HttpClientEngineFactory<*>` with `OkHttp` in the JVM and Android files and `Darwin` in the iOS file.

- [ ] **Step 1: Write the failing tests** using `HttpClient(MockEngine) { engine { addHandler { request -> respond(...) } } }` and `RequestScheduler()`

MangaDex rejects two shortcut forms, so the tests pin the correct ones.

```kotlin
@Test fun array_parameters_are_repeated_not_comma_joined()   // query contains "contentRating[]=safe&contentRating[]=suggestive", "availableTranslatedLanguage[]=en", "includes[]=cover_art&includes[]=author" and "includes[]=artist"; contains "status[]=ongoing"
@Test fun every_request_sends_user_agent_and_json_accept()
@Test fun popular_is_ordered_by_followed_count_desc()
@Test fun latest_updates_is_ordered_by_latest_uploaded_chapter_desc()
@Test fun search_sends_title_and_filters()   // title=prison, includedTags[], excludedTags[], year=2023, publicationDemographic[]
@Test fun manga_ids_are_sent_in_batches_of_100()   // 250 ids -> 3 requests
@Test fun chapter_feed_filters_language_and_includes_groups()
@Test fun chapter_by_id_includes_its_group()
@Test fun response_429_maps_to_throttled_with_retry_in()          // header "x-ratelimit-retry-in: 7" -> Throttled(7)
@Test fun response_404_maps_to_not_found()
@Test fun response_500_maps_to_server_error()
@Test fun response_400_maps_to_client_error_with_detail()         // detail contains the server's "detail" text
@Test fun connection_failure_maps_to_network_error()              // handler throws ConnectTimeoutException or IOException
```

- [ ] **Step 2: Run** the tests. Expected: FAIL, unresolved reference `KtorMangaDexApi`.

- [ ] **Step 3: Implement**

Query rules for `/manga` requests: `contentRating[]` once per rating, `availableTranslatedLanguage[]` once per language, `hasAvailableChapters=true`, `includes[]` once per each of `cover_art`, `author`, `artist`, `limit`, `offset`. Popular adds `order[followedCount]=desc` and `status[]=ongoing`. Latest adds `order[latestUploadedChapter]=desc`. Search adds `title` only when not blank, plus `status[]`, `includedTags[]`, `excludedTags[]`, `year`, `publicationDemographic[]`.

Other paths: `/manga/{id}/feed` with `translatedLanguage[]`, `includes[]=scanlation_group`, `order[volume]=asc`, `order[chapter]=asc`, `contentRating[]`, `limit`, `offset`; `/chapter/{chapterId}` with `includes[]=scanlation_group`; `/statistics/manga` with `manga[]`; `/statistics/manga/{mangaId}`; `/at-home/server/{chapterId}`; `/manga/tag`.

Every call goes through `scheduler.run(key = requestUrl) { ... }`, so identical requests that are in flight are shared.

`HttpClientFactory.create` sets `url("https://api.mangadex.org/")`, the `User-Agent` header, `accept(Application.Json)`, `expectSuccess = true` and content negotiation with `MangaDexJson`. Retries belong to the scheduler, not to Ktor. In `KtorMangaDexApi`, catch the exception Ktor throws for a failed status, read the body as an error envelope, and convert by status: 429 to `Throttled` using `x-ratelimit-retry-in`, 404 to `NotFound`, 5xx to `Server`, anything else to `Client`. Catch request and timeout exceptions and convert them to `Network`.

- [ ] **Step 4: Run** `.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain`. Expected: all pass, Android compile succeeds.

- [ ] **Step 5: Commit** with message `feat: MangaDex client`.

---

### Task 5: Local database

**Files:**
- Create: `core/src/commonMain/sqldelight/app/bacalah/core/db/Bacalah.sq`
- Create: `core/src/commonMain/kotlin/app/bacalah/core/db/BacalahDb.kt`
- Create: `core/src/jvmMain/kotlin/app/bacalah/core/db/Driver.jvm.kt`, `core/src/androidMain/kotlin/app/bacalah/core/db/Driver.android.kt`, `core/src/iosMain/kotlin/app/bacalah/core/db/Driver.ios.kt`
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/db/BacalahDbTest.kt`

**Interfaces:**
- Produces `class BacalahDb(val driver: SqlDriver)` exposing the generated query classes (`mangaQueries`, `libraryQueries`, `chapterQueries`, `progressQueries`, `historyQueries`, `downloadQueries`) and `fun <T> transaction(block: () -> T): T`.
- Produces driver factories: JVM `fun createDriver(path: String): SqlDriver` (creates the schema when the file does not exist), Android `fun createDriver(context: Context, name: String = "bacalah.db"): SqlDriver`, iOS `fun createDriver(name: String = "bacalah.db"): SqlDriver` under the app's home directory.

Tables. All times are epoch milliseconds.

```sql
manga(id TEXT PRIMARY KEY, title TEXT NOT NULL, coverFileName TEXT, contentRating TEXT NOT NULL,
      readingDirection TEXT, addedAt INTEGER NOT NULL);        -- readingDirection null means "use the default"
libraryEntry(mangaId TEXT PRIMARY KEY, status TEXT NOT NULL, updatedAt INTEGER NOT NULL);
chapter(id TEXT PRIMARY KEY, mangaId TEXT NOT NULL, volume TEXT, number TEXT, title TEXT, language TEXT NOT NULL,
        pages INTEGER NOT NULL, publishAt INTEGER NOT NULL, externalUrl TEXT, unavailable INTEGER NOT NULL,
        groups TEXT NOT NULL, chapterIndex INTEGER NOT NULL);   -- groups is a JSON array of {"id","name"}
readingProgress(chapterId TEXT PRIMARY KEY, mangaId TEXT NOT NULL, page INTEGER NOT NULL, completed INTEGER NOT NULL, updatedAt INTEGER NOT NULL);
history(mangaId TEXT PRIMARY KEY, chapterId TEXT NOT NULL, page INTEGER NOT NULL, updatedAt INTEGER NOT NULL);
download(chapterId TEXT PRIMARY KEY, mangaId TEXT NOT NULL, state TEXT NOT NULL, pagesTotal INTEGER NOT NULL,
         pagesDone INTEGER NOT NULL, pageFiles TEXT, updatedAt INTEGER NOT NULL);   -- pageFiles: JSON array of page file names, written when the download finishes
```

`preferredGroup` has no table. Preferred groups live in settings (Task 6).

- [ ] **Step 1: Write the failing tests** with `JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)`, `BacalahDatabase.Schema.create(driver)`, and `BacalahDb(driver)`

```kotlin
@Test fun library_entries_join_manga_and_order_by_most_recently_changed()
@Test fun library_status_change_updates_timestamp()
@Test fun progress_upsert_overwrites_page_and_completion()
@Test fun history_keeps_one_row_per_manga()          // second record for same manga overwrites the first
@Test fun transaction_rolls_back_when_block_throws()
@Test fun download_row_stores_its_page_file_names()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL, unresolved reference `BacalahDb`.

- [ ] **Step 3: Implement** the `.sq` file with a named statement for every operation the tests need, then `BacalahDb` and the three driver files.

- [ ] **Step 4: Run** `.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain`. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: local database`.

---

### Task 6: Settings

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/SettingsRepository.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/data/SettingsRepositoryTest.kt`

**Interfaces:**
- Produces `class SettingsRepository(settings: Settings)`:
  - `val language: Flow<String>`, `suspend fun setLanguage(value: String)` (default `en`)
  - `val showAdultContent: Flow<Boolean>`, `suspend fun setShowAdultContent(value: Boolean)` (default false)
  - `val dataSaver: Flow<Boolean>`, `suspend fun setDataSaver(value: Boolean)` (default false)
  - `val readingDirection: Flow<ReadingDirection>`, `suspend fun setReadingDirection(value: ReadingDirection)` (default `RIGHT_TO_LEFT`)
  - `val preferredGroups: Flow<List<GroupId>>`, `suspend fun setPreferredGroups(value: List<GroupId>)` (stored as a comma-separated list, rank order preserved)
  - `val contentPolicy: Flow<ContentPolicy>` derived from `language` and `showAdultContent`

- [ ] **Step 1: Write the failing tests** with `MapSettings()`

```kotlin
@Test fun defaults_are_english_no_adult_content_no_data_saver_right_to_left()
@Test fun adult_content_adds_all_ratings_to_policy()      // contentPolicy first().ratings has 4 entries
@Test fun changing_language_changes_policy_language()
@Test fun preferred_groups_keep_order_and_allow_empty()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement** the repository.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: settings`.

---

### Task 7: Chapter merging, ordering and search

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/ChapterMerger.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/data/ChapterMergerTest.kt`

**Interfaces:**
- Produces `object ChapterMerger`:
  - `fun merge(chapters: List<Chapter>): List<ChapterRow>`: one row per volume and chapter number. Reading order: rows with a volume number come first in numeric order, then rows without a volume. Inside a volume, numbered chapters come first in numeric order, then chapters without a number by publish date.
  - `fun pick(row: ChapterRow, preferredGroups: List<GroupId>): Chapter?`: the readable chapter from the earliest ranked preferred group, else the first readable chapter, else null.
  - `fun search(rows: List<ChapterRow>, query: String): List<ChapterRow>`: keeps rows whose number starts with the query, or whose volume equals it, or whose title contains it, ignoring case. A blank query returns all rows.
  - `fun next(rows: List<ChapterRow>, current: ChapterId): ChapterRow?`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun same_chapter_from_two_groups_becomes_one_row()        // 2 chapters "1" -> 1 row with 2 chapters
@Test fun chapter_2_comes_before_chapter_10()                    // input given in reverse
@Test fun decimal_chapter_12_5_comes_between_12_and_13()
@Test fun chapters_without_a_number_come_last_within_their_volume()
@Test fun rows_without_a_volume_come_after_numbered_volumes()
@Test fun pick_prefers_the_earliest_ranked_group()
@Test fun pick_falls_back_to_first_readable_chapter()
@Test fun pick_skips_unreadable_chapters()                       // row with only an external chapter -> null
@Test fun search_matches_number_volume_and_title()               // "12" matches "12" and "12.5"; "2" matches volume 2 rows; "extra" matches a title
@Test fun blank_search_returns_every_row()
@Test fun next_returns_the_following_row_and_null_at_the_end()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement** `ChapterMerger`. Parse numbers with `toDoubleOrNull`; treat null as unnumbered.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: chapter merging and search`.

---

### Task 8: Manga details and chapter list

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/MangaRepository.kt`
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/data/MangaRepositoryTest.kt` and `core/src/jvmTest/kotlin/app/bacalah/core/TestDb.kt`, and a test helper `core/src/commonTest/kotlin/app/bacalah/core/Fakes.kt`

**Interfaces:**
- Consumes: `MangaDexApi`, `BacalahDb`, `SettingsRepository`, `ChapterMerger`.
- Produces:
  - `data class MangaDetails(val manga: Manga, val statistics: MangaStatistics)`
  - `class MangaRepository(api: MangaDexApi, db: BacalahDb, settings: SettingsRepository)`:
    - `suspend fun details(id: MangaId): MangaDetails`: refreshed from the API, saved, then returned with statistics from the single-manga statistics call. Saving never resets a stored reading direction or added time: updating an existing `manga` row keeps its `readingDirection` and `addedAt`; a new row is inserted with `readingDirection = null`. (`upsertManga` uses `INSERT OR REPLACE`, which replaces the whole row, so this needs a plain insert-if-absent plus an update of title, cover and content rating, or a read-then-merge.)
    - `fun chapters(mangaId: MangaId): Flow<List<ChapterRow>>`: emits the stored chapters at once, then fetches every chapter page from the API (500 per request), merges, stores each chapter with its reading-order index, and emits again.
    - `suspend fun searchChapters(mangaId: MangaId, query: String): List<ChapterRow>`
    - `suspend fun chapter(chapterId: ChapterId): Chapter?`: from storage, else from the API by id.
  - `Fakes.kt` in `commonTest`: `class FakeMangaDexApi : MangaDexApi` recording calls, with settable results and exceptions; `fun testSettings(): SettingsRepository`. `TestDb.kt` in `jvmTest`: `fun testDb(): BacalahDb` using the in-memory JDBC driver.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun details_saves_the_manga_and_combines_statistics()
@Test fun chapters_emits_stored_rows_then_refreshed_rows()
@Test fun chapters_fetches_every_page_of_a_long_feed()          // fake returns total 1200 with limit 500 -> 3 feed calls
@Test fun chapters_stores_reading_order_index()                   // stored chapterIndex matches row position
@Test fun search_chapters_filters_stored_rows()                   // FakeMangaDexApi.chaptersCalls does not grow
@Test fun offline_with_empty_cache_ends_in_network_error()      // fake throws Network; details throws MangaDexException.Network unchanged to the caller
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** Every API call is a plain call to `MangaDexApi`; the queue and its retries live inside `KtorMangaDexApi`, so `offline_with_empty_cache_ends_in_network_error` checks that the API's typed network error reaches the caller unchanged.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: manga details and chapter list`.

---

### Task 9: Browse and search

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/HomeRepository.kt`, `data/SearchRepository.kt`, `data/TtlCache.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/data/BrowseTest.kt`

**Interfaces:**
- Produces:
  - `class TtlCache<K, V>(ttlMillis: Long = 15_000)` with `suspend fun getOrLoad(key: K, load: suspend () -> V): V`. It does not cache a failed load. It reads the clock through `suspend fun now(): Long`, which tests override through a constructor parameter `clock: suspend () -> Long`.
  - `data class SearchFilters(val status: List<PublicationStatus> = emptyList(), val genres: List<String> = emptyList(), val excludedGenres: List<String> = emptyList(), val year: Int? = null, val demographics: List<String> = emptyList())`
  - `class HomeRepository(api: MangaDexApi, settings: SettingsRepository)` with `suspend fun popular(offset: Int = 0): MangaPage` and `suspend fun latestUpdates(offset: Int = 0): MangaPage`
  - `class SearchRepository(api: MangaDexApi, settings: SettingsRepository)` with `suspend fun search(query: String, filters: SearchFilters, offset: Int = 0): MangaPage` and `suspend fun tags(): List<Tag>` (cached for one hour)

- [ ] **Step 1: Write the failing tests** in `runTest`

```kotlin
@Test fun popular_passes_default_content_policy()                 // fake records policy.ratings == [SAFE, SUGGESTIVE], languages == ["en"]
@Test fun popular_uses_cached_result_within_ttl()                  // 2 calls, 1 API call
@Test fun popular_refetches_after_ttl()                            // advanceTimeBy(15_001)
@Test fun failed_load_is_not_cached()                              // first call throws Network, second call succeeds
@Test fun latest_updates_and_popular_are_cached_separately()
@Test fun search_passes_query_filters_and_policy()
@Test fun adult_content_setting_reaches_the_api()
@Test fun tags_are_cached()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** `TtlCache` expires entries with the injected `clock` and uses no `delay`. The default clock returns the real milliseconds elapsed since one `TimeSource.Monotonic.markNow()` captured at construction; tests inject a clock that reads virtual time (`TestScope.currentTime`), so `advanceTimeBy` drives expiry. Neither repository takes a scheduler. A home-page cache key includes the offset and the content policy (ratings and languages), so a settings change is never served a stale page; `popular`, `latestUpdates` and `tags` each have their own cache.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: browse and search`.

---

### Task 10: Library, reading progress and history

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/LibraryRepository.kt`, `data/ProgressRepository.kt`, `data/HistoryRepository.kt`
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/data/LibraryTest.kt`

**Interfaces:**
- Produces:
  - `data class LibraryEntry(val manga: Manga, val status: ReadingStatus, val updatedAt: Instant, val lastReadChapterId: ChapterId?)`
  - `class LibraryRepository(db: BacalahDb)` with `fun entries(): Flow<List<LibraryEntry>>`, `fun contains(mangaId: MangaId): Flow<Boolean>`, `suspend fun add(manga: Manga)`, `suspend fun remove(mangaId: MangaId)`, `suspend fun setStatus(mangaId: MangaId, status: ReadingStatus)`, `suspend fun setChaptersRead(mangaId: MangaId, chapterIds: List<ChapterId>, read: Boolean)`. `add` inserts the manga row when absent and refreshes its details when present, without resetting a stored `readingDirection` or `addedAt`.
  - `data class ReadingProgress(val chapterId: ChapterId, val mangaId: MangaId, val page: Int, val completed: Boolean, val updatedAt: Instant)`
  - `class ProgressRepository(db: BacalahDb)` with `fun progress(chapterId: ChapterId): Flow<ReadingProgress?>`, `suspend fun save(progress: ReadingProgress)`, `suspend fun lastRead(mangaId: MangaId): ReadingProgress?`, `suspend fun setChapterRead(chapterId: ChapterId, mangaId: MangaId, read: Boolean)`, and the reading direction remembered for one series: `fun readingDirection(mangaId: MangaId): Flow<ReadingDirection?>` and `suspend fun setReadingDirection(mangaId: MangaId, direction: ReadingDirection)`.
  - `data class ContinueReading(val manga: Manga, val chapterId: ChapterId, val chapterNumber: String?, val page: Int, val updatedAt: Instant)`
  - `class HistoryRepository(db: BacalahDb)` with `suspend fun record(mangaId: MangaId, chapterId: ChapterId, page: Int)` and `fun continueReading(limit: Int = 12): Flow<List<ContinueReading>>`. Final-review ruling: `record` first calls `insertMangaIfAbsent` for the manga with a placeholder row (empty title, null cover, SAFE rating, null reading direction, `addedAt = now()`), because `history` stores only ids and the continue-reading query `JOIN manga` — a reader entered from a search result or deep link would otherwise write a history row the shelf can never show. Insert-if-absent never modifies an existing manga row, so a stored reading direction and added time survive.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun add_then_entries_emits_the_manga_with_status_reading()
@Test fun remove_takes_the_manga_out_of_the_library()
@Test fun set_status_changes_status_and_timestamp()
@Test fun set_chapters_read_marks_progress_completed_or_not()
@Test fun library_entries_show_the_last_read_chapter()
@Test fun continue_reading_is_ordered_by_most_recent_and_limited()
@Test fun reading_direction_is_remembered_for_one_series_only()
@Test fun manga_removed_from_history_disappears_from_continue_reading()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement** the three repositories. `setReadingDirection` saves the manga row if it is missing first, because the direction is a column of `manga`.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: library, progress and history`.

---

### Task 11: Page store

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/reader/PageStore.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/reader/PageStoreTest.kt`

**Interfaces:**
- Produces:
  - `inline value class PageKey(val value: String)`
  - `class PageStore(fileSystem: FileSystem, root: Path, maxBytes: Long)`:
    - `suspend fun file(key: PageKey): Path?` (records this access)
    - `suspend fun put(key: PageKey, bytes: ByteArray)`
    - `suspend fun remove(key: PageKey)`
    - `suspend fun totalBytes(): Long`
    - `suspend fun trim()` (deletes least recently used files until the total is at or under `maxBytes`)
  - Companion helpers `fun PageKey.online(chapterId: ChapterId, fileName: String): PageKey` giving `online/{chapterId}/{fileName}` and `fun PageKey.downloaded(chapterId: ChapterId, fileName: String): PageKey` giving `downloaded/{chapterId}/{fileName}`.
  - Two stores are created by the caller: the online store with `maxBytes = 500L * 1024 * 1024`, and the downloaded store, whose `trim` does nothing because the limit is `Long.MAX_VALUE`.
  - **The bound is enforced at write time.** `trim()` is called after each page is written to the online store (see `ImageDownloader.page`/`prefetch` below), so the online cache never exceeds `maxBytes` and the oldest pages go first; a store with `maxBytes == Long.MAX_VALUE` is never trimmed, so a downloaded page is never evicted. Nothing trims on read.

- [ ] **Step 1: Write the failing tests** with `FakeFileSystem()`

```kotlin
@Test fun put_then_file_returns_the_path()
@Test fun file_returns_null_for_a_missing_page()
@Test fun trim_removes_the_least_recently_used_page_first()
@Test fun getting_a_file_protects_it_from_the_next_trim()
@Test fun remove_deletes_the_file()
@Test fun keys_for_online_and_downloaded_pages_do_not_collide()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** Keep last-access times in a map in memory. For files not in the map, use the file's last-modified time. Hold a `Mutex` around mutations.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: page store`.

---

### Task 12: Image downloader and reader

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/reader/ImageDownloader.kt`, `reader/ReaderRepository.kt`, `core/src/commonMain/kotlin/app/bacalah/core/data/StoredChapterCodec.kt`
- Modify: `core/src/commonMain/kotlin/app/bacalah/core/data/MangaRepository.kt` (use the shared codec), `core/src/commonTest/kotlin/app/bacalah/core/Fakes.kt` (add `FakeImageFetcher`)
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/reader/ReaderTest.kt`

**Interfaces:**
- Produces:
  - `fun interface ImageFetcher { suspend fun fetch(url: String): ByteArray }`. The default implementation downloads with an `HttpClient` without content negotiation.
  - `class ImageDownloader(fetcher: ImageFetcher, store: PageStore, concurrency: Int = 3)` with `suspend fun page(url: String, key: PageKey): Path` (returns the stored file when it exists; otherwise downloads through a `Semaphore(concurrency)` and stores it) and `suspend fun prefetch(url: String, key: PageKey)` launching the same work in a `CoroutineScope` without waiting.
  - `data class LoadedChapter(val chapter: Chapter, val pages: List<PageSource>)` and `data class PageSource(val url: String, val key: PageKey)`; a downloaded page has no URL.
  - `class ReaderRepository(api: MangaDexApi, downloader: ImageDownloader, onlineStore: PageStore, downloadStore: PageStore, db: BacalahDb, settings: SettingsRepository, progress: ProgressRepository, history: HistoryRepository)`:
    - `suspend fun load(mangaId: MangaId, chapterId: ChapterId, recordHistory: Boolean = true): LoadedChapter`. When the chapter's download row is completed and every page file is present, it builds pages from the download store with no network call (using the stored chapter row when there is one, otherwise a `Chapter` built from the download row). Otherwise it asks the API for the page server and builds URLs: `{baseUrl}/data/{hash}/{file}` normally and `{baseUrl}/data-saver/{hash}/{file}` with data saver on. On both paths it records history (chapter, page 0) unless `recordHistory` is false — history is a local write, so a downloaded chapter moves the continue-reading shelf exactly like an online one.
    - `suspend fun page(chapter: LoadedChapter, index: Int): Path`
    - `suspend fun recordProgress(chapter: LoadedChapter, index: Int)`: saves progress, marks the chapter completed when `index` is the last page, and records history.
    - `suspend fun nextChapterId(chapterId: ChapterId, chapters: List<ChapterRow>): ChapterId?`: the chapter that reading should open next — the chapter `ChapterMerger.pick` chooses for the following row using `settings.preferredGroups.first()`, or null when there is no following row. It is suspending because the preferred group comes from settings. Final-review ruling: the `mangaId` parameter was dropped — the caller already holds the rows for that manga (from `MangaRepository.chapters(mangaId)`), and the unused parameter made a public signature the screens will wire to look like it re-read the database.
    - `suspend fun prefetchNextChapter(mangaId: MangaId, next: ChapterId)`: loads the page list with `recordHistory = false` and prefetches the first 3 pages, so prefetching never moves the continue-reading shelf.

- [ ] **Step 1: Write the failing tests** in `runTest` with `FakeMangaDexApi`, `FakeImageFetcher` (counts calls, can throw) and `PageStore` on `FakeFileSystem`

```kotlin
@Test fun load_builds_full_quality_urls_from_the_page_server()
@Test fun data_saver_switches_to_data_saver_urls()
@Test fun page_downloads_once_and_then_reads_the_stored_file()       // fetcher called 1 time for 2 calls
@Test fun page_of_a_downloaded_chapter_never_calls_the_network()     // history recorded at page 0 with default recordHistory; absent with recordHistory = false
@Test fun page_fails_with_network_error_when_offline_and_not_stored()
@Test fun page_on_a_full_disk_fails_for_that_page_only()             // a PageStore whose file system throws IOException on write; next page still loads
@Test fun record_progress_saves_page_and_history_and_completes_last_page()
@Test fun loading_a_chapter_records_history_but_prefetching_it_does_not()   // load moves the shelf; prefetchNextChapter leaves the history row untouched
@Test fun prefetch_next_chapter_loads_pages_and_fetches_the_first_three()
@Test fun next_chapter_id_uses_the_preferred_group_and_is_null_at_the_end()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** `load` records history on both the downloaded and the online path unless `recordHistory` is false; `prefetchNextChapter` loads with `recordHistory = false` so it never touches history. `nextChapterId` reads the preferred groups from `settings` and returns the chapter `ChapterMerger.pick` selects for the row after the one containing `chapterId`. The stored-chapter row mapping and the chapter `groups` JSON are one internal helper shared with `MangaRepository` (add the file the plan allows for it) so the two repositories cannot drift apart.

- [ ] **Step 4: Run** `.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain`. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: image downloader and reader`.

---

### Task 13: Downloads

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/download/DownloadRepository.kt`
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/download/DownloadTest.kt`
- Modify: `core/src/commonMain/kotlin/app/bacalah/core/reader/PageStore.kt` and `core/src/commonTest/kotlin/app/bacalah/core/reader/PageStoreTest.kt` (a chapter-wide delete for cancelling a partial download)
- Modify: `core/src/commonMain/sqldelight/app/bacalah/core/db/Download.sq` (progress and completion updates that are plain `UPDATE`s)

**Interfaces:**
- Consumes: `MangaDexApi.atHomeServer`, `ImageDownloader.page`, `PageStore`, `BacalahDb.downloadQueries`.
- Produces:
  - `enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }`
  - `data class Download(val chapterId: ChapterId, val mangaId: MangaId, val state: DownloadState, val pagesDone: Int, val pagesTotal: Int)`
  - `class DownloadRepository(api: MangaDexApi, downloader: ImageDownloader, downloadStore: PageStore, db: BacalahDb, scope: CoroutineScope, now: () -> Long = <real clock>)`:
    - `fun downloads(): Flow<List<Download>>`
    - `suspend fun enqueue(mangaId: MangaId, chapterIds: List<ChapterId>)`
    - `suspend fun pause(chapterId: ChapterId)`, `suspend fun resume(chapterId: ChapterId)`
    - `suspend fun cancel(chapterId: ChapterId)` (deletes stored pages and the row; this is also how a finished download is deleted)
    - `suspend fun isDownloaded(chapterId: ChapterId): Boolean`
  - `PageStore.removeAll(key: PageKey)`: deletes the file at `key`, and when `key` names a directory deletes every file under it. It goes through the same key guard as the other methods and is what `cancel` uses for a download that never reached `COMPLETED` (its page file names were never written to the row). `PageKey.downloadedChapter(chapterId)` gives `downloaded/{chapterId}` so nothing builds that key by hand.
  - The state machine belongs to the SQL: `pauseDownload` only moves a row from `QUEUED`, `DOWNLOADING` or `FAILED`, and `resumeDownload` only from `QUEUED`, `PAUSED` or `FAILED`, so neither can touch a `COMPLETED` chapter (pausing a finished download would silently break offline reading of an intact chapter). `startDownload`, `recordDownloadFailed` and `completeDownload` require `DOWNLOADING`. `cancel` deletes the row even when page deletion throws, and the worker's catch sweeps any `DOWNLOADING` row back to `PAUSED` so an escaping error cannot leave a row the queue never picks up. `selectDownloads` orders by `updatedAt ASC, chapterId ASC` (stable for a batch sharing one timestamp). One repository per process; the caller's `scope` should run on `Dispatchers.Default`.
  - Updates never clear stored `pageFiles`: progress is written with plain `UPDATE`s (`updateDownloadProgress`, `completeDownload`), not `upsertDownload`, whose `INSERT OR REPLACE` would replace the whole row. Progress updates change `state`, `pagesDone` and `updatedAt` only; the page file names are written once, when the last page is stored and the state becomes `COMPLETED`. A test in `DownloadTest` pins that a progress update after completion keeps the file names.
  - Downloads always fetch full-quality pages (`{baseUrl}/data/{hash}/{file}` from `atHomeServer`), whatever the data-saver setting says: saving data is for reading online, not for the copy kept on the device.
  - The `downloader` handed to the repository is built over the download store, so downloaded pages land in the download store (`PageKey.downloaded`), not the online cache.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun enqueue_downloads_every_page_and_ends_completed()
@Test fun downloads_work_one_chapter_at_a_time()
@Test fun pause_stops_and_resume_continues_from_the_next_page()   // fetcher call count grows after resume, not before
@Test fun cancel_deletes_stored_pages_and_the_row()               // also for a download paused before its last page
@Test fun a_failed_page_marks_the_chapter_failed_and_resume_retries_it()
@Test fun downloads_left_running_by_a_killed_app_show_as_paused_on_start()
@Test fun downloads_take_page_urls_from_the_api()                  // the queue lives in KtorMangaDexApi (Tasks 3 and 4); this pins that the worker asks the API for the chapter's page list and downloads the returned URLs
@Test fun progress_updates_keep_the_stored_page_files()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** One worker loop lives in `scope`. Its first action, inside the launched coroutine, is to mark every row left `DOWNLOADING` as `PAUSED` (a killed app cannot be still downloading) - on the worker's dispatcher, never on the thread that constructs the repository, since that would be a main-thread SQLite write at app start on Android - and then it takes queued chapters one at a time and processes their pages in windows of three, re-reading the row's state between windows so a pause takes effect inside a chapter and a cancel stops the work. Each window writes `state`/`pagesDone` with a plain `UPDATE` that leaves `pageFiles` alone. When the last page is stored it writes the page file names into the row and marks the chapter `COMPLETED`. `resume` sets the row back to `QUEUED` and wakes the worker; `cancel` deletes the chapter's page directory through `PageStore.removeAll` plus the row.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: downloads`.

---

### Task 14: Backup and restore

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/backup/Backup.kt`, `backup/BackupManager.kt`
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/backup/BackupTest.kt`

**Interfaces:**
- Consumes: `LibraryRepository`, `ProgressRepository`, `HistoryRepository`, `SettingsRepository`, `BacalahDb`.
- Produces:
  - `@Serializable data class BackupData(val version: Int = 1, @Serializable(with = InstantSerializer::class) val exportedAt: Instant, val manga: List<MangaRecord>, val library: List<LibraryRecord>, val progress: List<ProgressRecord>, val history: List<HistoryRecord>, val settings: SettingsRecord?)`. `kotlin.time.Instant` has no built-in serializer, so `exportedAt` names `app.bacalah.core.util.InstantSerializer` (`core/src/commonMain/kotlin/app/bacalah/core/util/InstantSerializer.kt`). The records hold plain values with epoch milliseconds, never `Instant`: `MangaRecord(id: String, title: String, coverFileName: String?, contentRating: String, readingDirection: String?, addedAt: Long)`, `LibraryRecord(mangaId: String, status: String, updatedAt: Long)`, `ProgressRecord(chapterId: String, mangaId: String, page: Int, completed: Boolean, updatedAt: Long)` and `HistoryRecord(mangaId: String, chapterId: String, page: Int, updatedAt: Long)`, plus `SettingsRecord(language: String, showAdultContent: Boolean, dataSaver: Boolean, readingDirection: String?, preferredGroups: List<String>)`. All are `@Serializable`.
  - **The backup carries its manga rows.** `libraryEntry`, `readingProgress` and `history` store only manga ids, and the library and continue-reading queries `JOIN manga`, so a restore without the `manga` rows would insert records that nothing can display. `export()` therefore includes every row of `manga` (they are the summaries the app already stores: title, cover file name, content rating, reading direction, added time), and `import` inserts a manga row when it is missing. An existing manga row is left exactly as it is, because its reading direction and added time belong to this device. A test restores into an empty database and then reads the restored manga through `LibraryRepository.entries()` and `HistoryRepository.continueReading()`, which only works when the manga rows came across.
  - `object BackupCodec { fun encode(data: BackupData): String; fun decode(text: String): BackupData }`. It owns its own `Json` — do NOT reuse `MangaDexJson`, whose `coerceInputValues` and `explicitNulls` suit the API rather than a file someone may keep: `ignoreUnknownKeys = true`, `prettyPrint = true`, `encodeDefaults = true`. Decoding a version greater than 1 throws `IllegalArgumentException` with a message naming the version.
  - `data class ImportReport(val addedLibraryEntries: Int, val updatedRecords: Int, val settingsApplied: Boolean)`
  - `class BackupManager(db: BacalahDb, settings: SettingsRepository)` with `suspend fun export(): String`, `suspend fun isFreshInstall(): Boolean` (no library entries and no history), and `suspend fun import(text: String): ImportReport`. It reads and writes the backup's rows through `db` directly (`libraryQueries`, `progressQueries`, `historyQueries`) because the merge needs every stored `updatedAt`, which the repository flows do not expose (progress has no list-all, history's flow is limited). Settings go through `SettingsRepository`.

Import rules: nothing local is deleted. Records only in the backup are added. When both sides have a record, the newer `updatedAt` wins for library status, progress and history; a tie keeps the local record. A `manga` row missing locally is inserted; an existing `manga` row is never modified. A backup is applied in ONE transaction, so a failure part-way leaves the database as it was. Settings are applied only when `isFreshInstall()` is true, and only when the backup actually carries settings; unreadable text or a bad version throws out of `import` before anything is written (`IllegalArgumentException` for a bad version, `SerializationException` for malformed text).

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun export_then_import_round_trips()
@Test fun import_adds_records_missing_locally()
@Test fun import_keeps_the_newer_local_record()
@Test fun import_lets_an_older_backup_overwrite_a_newer_backup_only_when_it_is_newer()   // local updatedAt 1000, backup 2000 -> backup wins
@Test fun settings_are_applied_on_a_fresh_install()
@Test fun settings_are_not_applied_when_the_device_already_has_data()   // adult content stays off
@Test fun nothing_local_is_deleted_by_an_import()
@Test fun a_newer_backup_version_is_rejected()
@Test fun malformed_text_is_rejected_and_changes_nothing()                // SerializationException; the database still holds the old rows
@Test fun a_tie_keeps_the_local_record()
@Test fun restored_library_and_continue_reading_show_their_manga()       // into an empty db: entries() and continueReading() return the restored rows with their manga
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** `export()` collects every `manga` row, every library entry, progress row and history row from `db` into `BackupData`, together with the five settings, and encodes it. `import(text)` decodes first (so a bad file writes nothing), then merges inside one `db.transaction`: a manga row or a library/progress/history record missing locally is inserted; a library/progress/history record present on both sides is replaced only when the backup's `updatedAt` is strictly newer; an existing `manga` row is never touched. `ImportReport` counts inserted library entries in `addedLibraryEntries` and every replaced record (library, progress, history) in `updatedRecords`. Settings are applied only on a fresh install, and `settingsApplied` reports whether they were.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: backup and restore`.

---

### Task 15: Final verification

**Files:**
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/LiveSmokeTest.kt`
- Modify: `README.md`

- [ ] **Step 1: Add `LiveSmokeTest`** in the `jvmTest` source set, guarded by JUnit 5's `@EnabledIfSystemProperty(named = "bacalah.smoke", matches = "true")` (`org.junit.jupiter.api.condition.EnabledIfSystemProperty`; `core/build.gradle.kts` already sets that system property from the `smoke` Gradle property, so a plain `:core:jvmTest` skips it). It calls the real API with `platformEngine()`: a popular page has items, a search for `prison` returns at least one manga, the test manga's chapter list has at least one row, and a page image from the first chapter of that list downloads through `HttpImageFetcher` to bytes longer than 1000. It does NOT assert the `User-Agent` header: the live API never echoes request headers back, and `KtorMangaDexApiTest.every_request_sends_user_agent_and_json_accept` already pins the header against a mock engine, so a live assertion could only restate that test at network cost. Use the known live manga `dc07afaa-643a-4bf4-a9d0-b21ecc101736`; if its feed is empty or the page host errors, the test fails loudly rather than skipping.

- [ ] **Step 2: Run everything**

```powershell
.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain
.\gradlew.bat :core:jvmTest --tests "*LiveSmokeTest*" -Psmoke=true --console=plain
```

Expected: `BUILD SUCCESSFUL` for both, and the smoke test passes against the live API.

- [ ] **Step 3: Update `README.md`** with the two commands above and one sentence on what each proves.

- [ ] **Step 4: Commit and push**

```powershell
git add -A
git push
```

Commit with `chore: live smoke test and README`. `git add -A` stages the plan file `docs/superpowers/plans/2026-12-23-bacalah-backend.md`, which is intentional at this last step: the plan tracks the rulings that shaped the code. `.superpowers/` stays uncommitted (its own `.gitignore` keeps it out) and so does `sample.jpeg` (root `.gitignore`).

Then poll the newest Actions run through the GitHub API, since the repository is public:

```powershell
curl.exe -s -H "Accept: application/vnd.github+json" -A "Bacalah-dev-check" https://api.github.com/repos/ikhwan-93/bacalah/actions/runs?per_page=1
```

Read its `status`/`conclusion` and then `jobs_url` for the per-job result. Both jobs (`tests`, `ios-compile`) must be `success`; the iOS job is the only place the iOS target is compiled, because Windows cannot link it. If a job fails, read the failing step's log, fix, and push again before reporting.

- [ ] **Step 5: Report to the owner**: what was built, the test count, the CI result for both jobs, and the reminder to switch AI provider before any screen design starts.
