# Bacalah backend Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the shared Kotlin backend that both Bacalah apps will use: MangaDex access, local storage, library, progress, reader page loading, downloads and backup.

**Architecture:** One Kotlin Multiplatform library module, `core`, with four layers: remote (MangaDex client behind a request queue), storage (SQLDelight database plus a file store for page images), repositories, and use cases that screens will call. All behavior is tested as ordinary Kotlin tests on this Windows machine with a fake web server, fake file system and virtual time.

**Tech Stack:** Kotlin 2.5.0, Gradle 9.8.1, AGP 9.5.3 (KMP Android library), Ktor client 3.6.3 (OkHttp on JVM and Android, Darwin on iOS), kotlinx.serialization 1.13.0, kotlinx.coroutines 1.11.0, SQLDelight 2.4.1, multiplatform-settings 1.3.0, okio 3.19.0, kotlin.test with JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-23-manga-app-design.md`

## Global Constraints

- Every request to `api.mangadex.org` sends `User-Agent: Bacalah/0.1.0 (<platform>)`, for example `Bacalah/0.1.0 (Android)`.
- All calls to `api.mangadex.org` go through one queue: at most 30 requests a minute, with a burst of 4.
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
  - `@JvmInline value class MangaId(val value: String)`, `ChapterId`, `GroupId`
  - `enum class PublicationStatus { ONGOING, HIATUS, COMPLETED, CANCELLED, UNKNOWN }` with `val wire: String` (lowercase name)
  - `enum class ContentRating { SAFE, SUGGESTIVE, EROTICA, PORNOGRAPHIC }` with `val wire: String`
  - `enum class ReadingDirection { RIGHT_TO_LEFT, LEFT_TO_RIGHT, VERTICAL }`
  - `enum class ReadingStatus { READING, COMPLETED, ON_HOLD, PLAN_TO_READ, DROPPED }`
  - `data class Tag(val id: String, val name: String, val group: String)`
  - `data class Manga(id: MangaId, title: String, altTitles: List<String>, description: String?, coverFileName: String?, authors: List<String>, artists: List<String>, tags: List<Tag>, status: PublicationStatus, year: Int?, contentRating: ContentRating, originalLanguage: String, availableLanguages: List<String>, lastVolume: String?, lastChapter: String?, updatedAt: Instant)` with `val coverUrl: String?` equal to `https://uploads.mangadex.org/covers/{mangaId}/{fileName}.256.jpg`
  - `data class MangaStatistics(val mangaId: MangaId, val rating: Double?, val votes: Int, val follows: Long)`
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

Each test ends by decoding one live response too, to prove the real shape still fits. Save each file first and load it through `javaClass.classLoader.getResourceAsStream("mangadex/<name>.json")`:

```powershell
$ua = "Bacalah/0.1 (Windows; personal project)"; $r = "core/src/commonTest/resources/mangadex"; New-Item -ItemType Directory -Force $r | Out-Null
$m = "dc07afaa-643a-4bf4-a9d0-b21ecc101736"
curl.exe -g -s -A $ua -o "$r/manga.json" "https://api.mangadex.org/manga/$m?includes[]=cover_art,author,artist"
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
    - `suspend fun statistics(ids: List<MangaId>): Map<MangaId, MangaStatistics>`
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
@Test fun array_parameters_are_repeated_not_comma_joined()   // query contains "contentRating[]=safe&contentRating[]=suggestive" and "availableTranslatedLanguage[]=en"; contains "status[]=ongoing"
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

Query rules for `/manga` requests: `contentRating[]` once per rating, `availableTranslatedLanguage[]` once per language, `hasAvailableChapters=true`, `includes[]=cover_art,author,artist`, `limit`, `offset`. Popular adds `order[followedCount]=desc` and `status[]=ongoing`. Latest adds `order[latestUploadedChapter]=desc`. Search adds `title` only when not blank, plus `status[]`, `includedTags[]`, `excludedTags[]`, `year`, `publicationDemographic[]`.

Other paths: `/manga/{id}/feed` with `translatedLanguage[]`, `includes[]=scanlation_group`, `order[volume]=asc`, `order[chapter]=asc`, `contentRating[]`, `limit`, `offset`; `/chapter/{chapterId}` with `includes[]=scanlation_group`; `/statistics/manga` with `ids[]`; `/at-home/server/{chapterId}`; `/manga/tag`.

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
- Create: `core/src/commonTest/kotlin/app/bacalah/core/db/BacalahDbTest.kt`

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
- Create: `core/src/commonTest/kotlin/app/bacalah/core/data/MangaRepositoryTest.kt`, and a test helper `core/src/commonTest/kotlin/app/bacalah/core/Fakes.kt`

**Interfaces:**
- Consumes: `MangaDexApi`, `BacalahDb`, `SettingsRepository`, `ChapterMerger`.
- Produces:
  - `data class MangaDetails(val manga: Manga, val statistics: MangaStatistics)`
  - `class MangaRepository(api: MangaDexApi, db: BacalahDb, settings: SettingsRepository, scheduler: RequestScheduler = RequestScheduler())`:
    - `suspend fun details(id: MangaId): MangaDetails`: refreshed from the API through the scheduler, saved, then returned with statistics.
    - `fun chapters(mangaId: MangaId): Flow<List<ChapterRow>>`: emits the stored chapters at once, then fetches every chapter page from the API (500 per request), merges, stores each chapter with its reading-order index, and emits again.
    - `suspend fun searchChapters(mangaId: MangaId, query: String): List<ChapterRow>`
    - `suspend fun chapter(chapterId: ChapterId): Chapter?`: from storage, else from the API by id.
  - `Fakes.kt`: `class FakeMangaDexApi : MangaDexApi` recording calls, with settable results and exceptions; `fun testDb(): BacalahDb` using the in-memory JDBC driver; `fun testSettings(): SettingsRepository`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun details_saves_the_manga_and_combines_statistics()
@Test fun chapters_emits_stored_rows_then_refreshed_rows()
@Test fun chapters_fetches_every_page_of_a_long_feed()          // fake returns total 1200 with limit 500 -> 3 feed calls
@Test fun chapters_stores_reading_order_index()                   // stored chapterIndex matches row position
@Test fun search_chapters_filters_stored_rows()                   // FakeMangaDexApi.chaptersCalls does not grow
@Test fun offline_with_empty_cache_ends_in_network_error()      // fake throws Network; details throws MangaDexException.Network after the scheduler's retries
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** Every API call is wrapped in `scheduler.run(key = requestPath)`, so `offline_with_empty_cache_ends_in_network_error` observes the retries before the error arrives.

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
  - `class HomeRepository(api: MangaDexApi, scheduler: RequestScheduler, settings: SettingsRepository)` with `suspend fun popular(offset: Int = 0): MangaPage` and `suspend fun latestUpdates(offset: Int = 0): MangaPage`
  - `class SearchRepository(api: MangaDexApi, scheduler: RequestScheduler, settings: SettingsRepository)` with `suspend fun search(query: String, filters: SearchFilters, offset: Int = 0): MangaPage` and `suspend fun tags(): List<Tag>` (cached for one hour)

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

- [ ] **Step 3: Implement.** `TtlCache` must call `delay` only; it must not read the wall clock, so virtual time works. The default `clock` reads `kotlin.time.TimeSource.Monotonic`.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: browse and search`.

---

### Task 10: Library, reading progress and history

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/data/LibraryRepository.kt`, `data/ProgressRepository.kt`, `data/HistoryRepository.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/data/LibraryTest.kt`

**Interfaces:**
- Produces:
  - `data class LibraryEntry(val manga: Manga, val status: ReadingStatus, val updatedAt: Instant, val lastReadChapterId: ChapterId?)`
  - `class LibraryRepository(db: BacalahDb)` with `fun entries(): Flow<List<LibraryEntry>>`, `fun contains(mangaId: MangaId): Flow<Boolean>`, `suspend fun add(manga: Manga)`, `suspend fun remove(mangaId: MangaId)`, `suspend fun setStatus(mangaId: MangaId, status: ReadingStatus)`, `suspend fun setChaptersRead(mangaId: MangaId, chapterIds: List<ChapterId>, read: Boolean)`
  - `data class ReadingProgress(val chapterId: ChapterId, val mangaId: MangaId, val page: Int, val completed: Boolean, val updatedAt: Instant)`
  - `class ProgressRepository(db: BacalahDb)` with `fun progress(chapterId: ChapterId): Flow<ReadingProgress?>`, `suspend fun save(progress: ReadingProgress)`, `suspend fun lastRead(mangaId: MangaId): ReadingProgress?`, `suspend fun setChapterRead(chapterId: ChapterId, mangaId: MangaId, read: Boolean)`, and the reading direction remembered for one series: `fun readingDirection(mangaId: MangaId): Flow<ReadingDirection?>` and `suspend fun setReadingDirection(mangaId: MangaId, direction: ReadingDirection)`.
  - `data class ContinueReading(val manga: Manga, val chapterId: ChapterId, val chapterNumber: String?, val page: Int, val updatedAt: Instant)`
  - `class HistoryRepository(db: BacalahDb)` with `suspend fun record(mangaId: MangaId, chapterId: ChapterId, page: Int)` and `fun continueReading(limit: Int = 12): Flow<List<ContinueReading>>`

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
  - `@JvmInline value class PageKey(val value: String)`
  - `class PageStore(fileSystem: FileSystem, root: Path, maxBytes: Long)`:
    - `suspend fun file(key: PageKey): Path?` (records this access)
    - `suspend fun put(key: PageKey, bytes: ByteArray)`
    - `suspend fun remove(key: PageKey)`
    - `suspend fun totalBytes(): Long`
    - `suspend fun trim()` (deletes least recently used files until the total is at or under `maxBytes`)
  - Companion helpers `fun PageKey.online(chapterId: ChapterId, fileName: String): PageKey` giving `online/{chapterId}/{fileName}` and `fun PageKey.downloaded(chapterId: ChapterId, fileName: String): PageKey` giving `downloaded/{chapterId}/{fileName}`.
  - Two stores are created by the caller: the online store with `maxBytes = 500L * 1024 * 1024`, and the downloaded store, whose `trim` does nothing because the limit is `Long.MAX_VALUE`.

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
- Create: `core/src/commonMain/kotlin/app/bacalah/core/reader/ImageDownloader.kt`, `reader/ReaderRepository.kt`
- Modify: `core/src/commonTest/kotlin/app/bacalah/core/Fakes.kt` (add `FakeImageFetcher`)
- Create: `core/src/commonTest/kotlin/app/bacalah/core/reader/ReaderTest.kt`

**Interfaces:**
- Produces:
  - `fun interface ImageFetcher { suspend fun fetch(url: String): ByteArray }`. The default implementation downloads with an `HttpClient` without content negotiation.
  - `class ImageDownloader(fetcher: ImageFetcher, store: PageStore, concurrency: Int = 3)` with `suspend fun page(url: String, key: PageKey): Path` (returns the stored file when it exists; otherwise downloads through a `Semaphore(concurrency)` and stores it) and `suspend fun prefetch(url: String, key: PageKey)` launching the same work in a `CoroutineScope` without waiting.
  - `data class LoadedChapter(val chapter: Chapter, val pages: List<PageSource>)` and `data class PageSource(val url: String, val key: PageKey)`; a downloaded page has no URL.
  - `class ReaderRepository(api: MangaDexApi, scheduler: RequestScheduler, downloader: ImageDownloader, onlineStore: PageStore, downloadStore: PageStore, db: BacalahDb, settings: SettingsRepository, progress: ProgressRepository, history: HistoryRepository)`:
    - `suspend fun load(mangaId: MangaId, chapterId: ChapterId): LoadedChapter`. When the chapter's download row is completed, it reads the stored page file names and builds pages from the download store with no network call. Otherwise it asks the API for the page server through the scheduler and builds URLs: `{baseUrl}/data/{hash}/{file}` normally and `{baseUrl}/data-saver/{hash}/{file}` with data saver on.
    - `suspend fun page(chapter: LoadedChapter, index: Int): Path`
    - `suspend fun recordProgress(chapter: LoadedChapter, index: Int)`: saves progress, marks the chapter completed when `index` is the last page, and records history.
    - `fun nextChapterId(mangaId: MangaId, chapterId: ChapterId, chapters: List<ChapterRow>): ChapterId?`
    - `suspend fun prefetchNextChapter(mangaId: MangaId, next: ChapterId)`: loads the page list and prefetches the first 3 pages.

- [ ] **Step 1: Write the failing tests** in `runTest` with `FakeMangaDexApi`, `FakeImageFetcher` (counts calls, can throw) and `PageStore` on `FakeFileSystem`

```kotlin
@Test fun load_builds_full_quality_urls_from_the_page_server()
@Test fun data_saver_switches_to_data_saver_urls()
@Test fun page_downloads_once_and_then_reads_the_stored_file()       // fetcher called 1 time for 2 calls
@Test fun page_of_a_downloaded_chapter_never_calls_the_network()
@Test fun page_fails_with_network_error_when_offline_and_not_stored()
@Test fun page_on_a_full_disk_fails_for_that_page_only()             // a PageStore whose file system throws IOException on write; next page still loads
@Test fun record_progress_saves_page_and_history_and_completes_last_page()
@Test fun prefetch_next_chapter_loads_pages_and_fetches_the_first_three()
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** `load` also records history.

- [ ] **Step 4: Run** `.\gradlew.bat :core:jvmTest :core:compileAndroidMain --console=plain`. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: image downloader and reader`.

---

### Task 13: Downloads

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/download/DownloadRepository.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/download/DownloadTest.kt`

**Interfaces:**
- Consumes: `ReaderRepository.load`, `ImageDownloader.page`, `BacalahDb.downloadQueries`.
- Produces:
  - `enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }`
  - `data class Download(val chapterId: ChapterId, val mangaId: MangaId, val state: DownloadState, val pagesDone: Int, val pagesTotal: Int)`
  - `class DownloadRepository(api: MangaDexApi, downloader: ImageDownloader, downloadStore: PageStore, db: BacalahDb, scope: CoroutineScope, scheduler: RequestScheduler = RequestScheduler())`:
    - `fun downloads(): Flow<List<Download>>`
    - `suspend fun enqueue(mangaId: MangaId, chapterIds: List<ChapterId>)`
    - `suspend fun pause(chapterId: ChapterId)`, `suspend fun resume(chapterId: ChapterId)`
    - `suspend fun cancel(chapterId: ChapterId)` (deletes stored pages and the row; this is also how a finished download is deleted)
    - `suspend fun isDownloaded(chapterId: ChapterId): Boolean`

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun enqueue_downloads_every_page_and_ends_completed()
@Test fun downloads_work_one_chapter_at_a_time()
@Test fun pause_stops_and_resume_continues_from_the_next_page()   // fetcher call count grows after resume, not before
@Test fun cancel_deletes_stored_pages_and_the_row()
@Test fun a_failed_page_marks_the_chapter_failed_and_resume_retries_it()
@Test fun downloads_left_running_by_a_killed_app_show_as_paused_on_start()
@Test fun downloads_obey_the_api_queue()                           // scheduler used for page-server requests; fake records ≤ 30 requests in a virtual minute
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.** A single worker loop in `scope` takes the first queued chapter, loads its page list from the API through the scheduler, and fetches pages three at a time through `ImageDownloader`, storing each under a downloaded key and updating the row after every page. When the last page is stored it writes the page file names into the row and marks the chapter completed.

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: downloads`.

---

### Task 14: Backup and restore

**Files:**
- Create: `core/src/commonMain/kotlin/app/bacalah/core/backup/Backup.kt`, `backup/BackupManager.kt`
- Create: `core/src/commonTest/kotlin/app/bacalah/core/backup/BackupTest.kt`

**Interfaces:**
- Consumes: `LibraryRepository`, `ProgressRepository`, `HistoryRepository`, `SettingsRepository`, `BacalahDb`.
- Produces:
  - `@Serializable data class BackupData(val version: Int = 1, val exportedAt: Instant, val library: List<LibraryRecord>, val progress: List<ProgressRecord>, val history: List<HistoryRecord>, val settings: SettingsRecord?)`. `LibraryRecord(mangaId, status, updatedAt)`, `ProgressRecord(chapterId, mangaId, page, completed, updatedAt)` and `HistoryRecord(mangaId, chapterId, page, updatedAt)` hold plain values; `SettingsRecord(language, showAdultContent, dataSaver, readingDirection, preferredGroups: List<String>)`. All are `@Serializable`.
  - `object BackupCodec { fun encode(data: BackupData): String; fun decode(text: String): BackupData }`. Decoding a version greater than 1 throws `IllegalArgumentException` with a message naming the version.
  - `data class ImportReport(val addedLibraryEntries: Int, val updatedRecords: Int, val settingsApplied: Boolean)`
  - `class BackupManager(db: BacalahDb, library: LibraryRepository, progress: ProgressRepository, history: HistoryRepository, settings: SettingsRepository)` with `suspend fun export(): String`, `suspend fun isFreshInstall(): Boolean` (no library entries and no history), and `suspend fun import(text: String): ImportReport`.

Import rules: nothing local is deleted. Records only in the backup are added. When both sides have a record, the newer `updatedAt` wins for library status, progress and history. Settings are applied only when `isFreshInstall()` is true.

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
```

- [ ] **Step 2: Run** the tests. Expected: FAIL.

- [ ] **Step 3: Implement.**

- [ ] **Step 4: Run** the tests. Expected: all pass.

- [ ] **Step 5: Commit** with message `feat: backup and restore`.

---

### Task 15: Final verification

**Files:**
- Create: `core/src/jvmTest/kotlin/app/bacalah/core/LiveSmokeTest.kt`
- Modify: `README.md`

- [ ] **Step 1: Add `LiveSmokeTest`** in the `jvmTest` source set, guarded by JUnit 5's `@EnabledIfSystemProperty(named = "bacalah.smoke", matches = "true")`. That annotation comes with the JUnit 5 copy that `kotlin-test` brings for the JVM platform. It calls the real API with `platformEngine()`: popular page has items, search for `prison` returns at least one manga, a chapter list has at least one row, a page image from the first chapter downloads to bytes longer than 1000, and the `User-Agent` header is sent.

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
git commit -m "chore: live smoke test and README"
git push
```

The owner confirms the iOS compile job is green in the Actions tab.

- [ ] **Step 5: Report to the owner**: what was built, the test count, and the reminder to switch AI provider before any screen design starts.
