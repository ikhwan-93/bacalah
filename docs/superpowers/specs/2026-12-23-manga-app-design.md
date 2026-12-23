# Manga app design

Date: 2026-12-23
Status: awaiting approval

## Intent

A manga reading app named Bacalah, for Android and iPhone, that reads from the MangaDex API. It is for one person, the project owner, who wants a dark glass look like `sample.jpeg` and smooth animation. This document covers the backend only. Screens are designed and built later.

## Goals

- Browse, search and read manga from MangaDex on Android and iOS.
- Feel fast while reading: pages load ahead, and the next chapter is ready before it is needed.
- Work offline for chapters that were downloaded.
- Never lose the library or reading progress, even though nothing is stored online.

## Non-goals

- No server of our own.
- No MangaDex login, and no syncing of library or progress with a MangaDex account.
- No new-chapter notifications.
- No comments, reviews or art sections, because the API does not provide them.
- No tracking on other services such as AniList or MyAnimeList.
- No screen design in this phase.

## Anti-goals

- Sending so many requests that MangaDex throttles or blocks the user.
- Showing numbers that MangaDex does not provide, such as chapter view counts.
- A design that uses the glass effect on every small card. It goes on a few large surfaces only.

## Constraints

Verified against the live API on 2026-12-23 from this machine.

| Fact | Consequence |
|---|---|
| Requests without an app-specific `User-Agent` are redirected to a browser check. An app-style header such as `MangaReaderApp/0.1 (Windows; personal project)` is accepted. | Every request sends a descriptive `User-Agent` identifying the app: `Bacalah/` followed by the app version, for example `Bacalah/0.1 (Android)`. |
| Responses carry `x-ratelimit-limit: 40` per minute and a retry time. | All requests go through one queue that stays under the limit and obeys 429 responses. |
| A chapter has no view count. Attributes are volume, chapter, title, translatedLanguage, externalUrl, isUnavailable, publishAt, readableAt, pages. | Chapter rows show page count and date, never views. |
| `GET /manga/{id}/reviews`, `/art` and `/covers` return 404. | No reviews or art. The details screen has Chapters and Details only. |
| `GET /statistics/manga/{id}` returns rating (average, distribution), follows and a comment count. | Rating and follower count come from here. |
| `GET /manga/{id}/feed` lists chapters with their scanlation groups. | This is the chapter source. |
| `GET /at-home/server/{chapterId}` returns a base URL, a hash, and two lists of page file names: `data` (full quality) and `dataSaver` (small). A page image at `{baseUrl}/data/{hash}/{file}` returned 200 with `image/png`. | This is the reading source, and it enables the data saver setting. |
| A chapter with an `externalUrl` is hosted on another site. | The reader cannot show it. The app says so and offers to open the link. |

- The developer machine is Windows. iOS code can be written here but only built on a cloud Mac.
- The iOS deliverable is an unsigned `.ipa` that the owner installs with SideStore. The Android deliverable is an installable `.apk`.

## How it is built

### Technology

- Native screens: SwiftUI on iOS, Jetpack Compose with Material 3 on Android. These are built in a later phase.
- One shared backend written in Kotlin Multiplatform, used by both apps. It is written once and compiled into the Android app and into an iOS framework.
- Suggested libraries, which the builder may swap for equivalents if a better-tested one exists:
  - `kotlinx.coroutines` and `StateFlow` for work that runs in the background.
  - `kotlinx.serialization` for JSON.
  - Ktor for HTTP.
  - SQLDelight for the local database.
  - multiplatform-settings for settings.
- Minimum Android version: 28. This is the builder's call and can be raised if a required library needs it.
- Minimum iOS version: left to the screen phase, because it depends on which system glass style is used. The backend must not depend on it.

### Layout of the shared backend

Four layers, each depending only on the one below it.

1. **Remote:** the MangaDex client. One place that knows URLs, query parameters, error responses, the request queue and retries.
2. **Storage:** the local database and the file store for page images and downloads.
3. **Repositories:** combine the two above and decide what is cached and for how long.
4. **Use cases:** one object per thing the screens will ask for, such as "get home screen", "open chapter", "search". They return flows of data plus a loading and error state.

Screens never call the MangaDex client directly.

### Remote layer

- **Request queue:** a single queue for all calls to `api.mangadex.org`, targeting at most 30 requests a minute. A 429 or 5xx response is retried with increasing waits, using the server's retry time when it is given. Identical requests that are in flight are shared rather than repeated.
- **Images:** page images and covers come from separate hosts, and those hosts sent no rate limit headers when checked. So images do not wait in the API queue. They use their own downloader that fetches a few at a time, 3 as a starting point, and slows down and retries if an image host ever answers 429.
- **Errors:** MangaDex error bodies are turned into typed errors, so the app can tell "no connection", "throttled", "not found" and "server problem" apart.
- **Caching:** list and detail responses are kept in memory for a short time, about 15 seconds to match MangaDex's own cache, and on disk where it makes sense.
- **Pagination:** every list can load the next page.

### Storage layer

Tables for manga, chapters, library entries, reading progress, history, downloads, preferred scanlation groups and settings. The exact schema is the builder's choice.

The page image store has two parts:

- A temporary store for pages read online. It keeps a bounded amount, for example 500 MB, and deletes the oldest pages first.
- A permanent store for downloaded chapters. It is removed only when the owner deletes the download.

### Repositories and features

**Home**

- A carousel of popular manga. MangaDex has no trending measure, so this is the most-followed manga that are currently publishing. This is my call, since the sample says "Trending Today".
- A list of the latest chapter updates for English manga.
- A "Continue reading" row from the history, with the exact chapter and page.

**Search**

- Search covers titles and alternate titles.
- Filters: genre tags to include or exclude, publication status, publication year and demographic.
- One language is chosen at a time, and English is the default. Search results and chapter lists only show that language. Manga in other languages stay hidden until the language setting is changed.

**Manga details**

- Title, alternate titles, cover, author, artist, description, genres, publication status, year, content rating, rating, follower count and related manga.
- Chapters, merged so that there is one row per volume and chapter number. Where several groups released the same chapter, the row keeps all of them. The one that opens first is chosen by the preferred groups setting, and otherwise by the builder's rule. Chapters with no number, such as a oneshot, are ordered sensibly.
- Chapters are listed in reading order, starting from volume 1 and chapter 1. The owner chose this instead of newest first.
- The chapter list can be searched. A query matches chapter number, volume number and chapter title, and narrows the list as the owner types. This filters the merged list on the device and makes no network request.

**Library**

- Add or remove a manga.
- A reading status per manga: Reading, Completed, On hold, Plan to read, Dropped.
- Mark a chapter or a whole series as read or unread.

**Reader**

- Given a chapter, it returns the ordered page image files.
- Pages load ahead of the current page by a few pages, and pages already read are dropped from the temporary store when space is needed.
- While the owner reads the last pages of a chapter, the next chapter in reading order starts loading.
- If the chapter is already downloaded, it is read from the permanent store with no network access.
- Data saver setting switches to the `dataSaver` images.
- Data saver does not apply to downloaded chapters.

**Reading progress and history**

- Per chapter: the last page read and whether the chapter is finished.
- Per manga: the last chapter opened, for "Continue reading".
- Per series: the reading direction, right to left by default, with vertical and left to right as options.
- Progress is recorded when the app goes to the background, when the page changes and when the reader closes.

**Downloads**

- Download one chapter or all chapters of a manga, in the background.
- Show progress, and allow cancelling, pausing and deleting.
- Downloads obey the same request queue as everything else.

**Backup**

- Export library, reading statuses, progress, history and settings to one file.
- Import the file by merging, with these rules:
  - Nothing stored on the device is deleted by an import.
  - Anything that exists only in the backup file is added.
  - When both sides have the same manga, the newer record wins for reading status, chapter progress and history. Every such record stores the time it was last changed, so this can be compared.
  - Settings from the backup are applied only when the app is fresh, meaning it has no library and no history yet. Otherwise the settings on the device are kept, so restoring an old backup cannot switch adult content back on without the owner knowing.
- The file format has a version number, so a later version of the app can still read it.

**Settings**

- Content filter: adult content is hidden by default and can be shown by a setting.
- Language: English by default.
- Data saver on or off.
- Preferred scanlation groups, in order.

## How it is checked

- The shared backend is tested on this Windows machine as ordinary Kotlin tests, with a fake MangaDex server. No phone or emulator is needed for this.
- One extra test talks to the real MangaDex API and is run on purpose, not on every run.
- Tests cover at least:
  - the request queue staying under the limit and backing off on 429
  - chapter merging
  - page loading ahead and eviction from the temporary store
  - progress being saved and restored
  - backup export and merge on import
- A cloud build produces the unsigned `.ipa` and the `.apk` when the screen phases begin.
- The iOS side of the backend cannot be compiled on Windows. A compile-only cloud build of the backend's iOS framework runs right after the project is set up, and again at the end of the backend work. Between those builds, the iOS side is unverified, so time for fixing compile errors on iOS is planned for the backend phase and not left until the screens.

## Decisions made along the way

These were my calls. The owner can change any of them.

- Native apps with one shared Kotlin backend, instead of Flutter or two separate backends.
- The "Trending Today" carousel shows most-followed publishing manga.
- The details screen has Chapters and Details tabs.
- No login in the first version.
- Downloads and a backup file are part of the first version.
- Right to left is the default reading direction.
- Page images and covers are downloaded separately from the API request queue, a few at a time.
- A backup import never deletes anything, the newer record wins when both sides have the same manga, and settings from a backup are applied only on a fresh install.
- One reading language at a time, starting with English.

## Decisions made by the owner

- The app is called Bacalah.
- Chapters are listed in reading order, not newest first.
- The chapter list of a manga can be searched by number, volume or title.
- The six backend additions and the three follow-up additions are all included.
- Screens are not designed in this phase. Before any screen design starts, the owner switches to a different AI provider for that work, and the agent must prompt them to do so first.
