# Bacalah screens design

Date: 2026-12-24
Status: awaiting approval

## Intent

Bacalah's backend is finished: browsing, searching, reading, downloading, progress and backup all work in the shared `core` module. This phase turns that into two usable apps, Android first and then iPhone. It is for one person, the project owner, and it should feel like `sample.jpeg` without wearing MangaDex's branding: a dark teal room, one warm ember light, covers doing the talking, glass only where it earns its place, and motion that answers the finger.

## Goals

- Six screens on both platforms: Home, Library, Search, Manga details, Reader, Settings.
- Every backend feature reachable: continue reading, trending and latest updates, library statuses, chapter search, downloads, per-series reading direction, mark read/unread, data saver, preferred groups, backup.
- Reading is the best part: immersive, paged right-to-left by default, vertical for long-strip manga, next chapter ready before the last page.
- One identity from `icon.png` to the app icon on both stores-less installs.
- CI produces an installable `.apk` and an unsigned `.ipa` for SideStore.
- No jank: 60 fps scrolling with images, no layout jump when data arrives.

## Non-goals

- No MangaDex login, sync, notifications, comments or social features.
- No new user-facing backend behaviour. Only the small read helpers listed under "Backend additions" are added; stored data and approved behaviour do not change.
- No tablet or landscape-specific layouts. Phones are the target; layouts must merely not break on larger screens.
- No UI localisation. The language setting chooses content language, not interface language.
- No light theme, no dynamic colour on Android. The identity is fixed.
- No onboarding tour. The first launch lands on Home.

## Anti-goals

- Glass on every card, chip and button. That was the sample's trap; glass stays on five surface types at most.
- MangaDex logo, wordmark or orange bird anywhere in app chrome.
- Numbers MangaDex does not provide, such as chapter view counts.
- Auto-playing carousels, confetti, glowing borders, gradient text, emoji as labels, or an uppercase tracked eyebrow on every section.
- A screen that looks like a generic Material or Cupertino template with a teal skin.

## Constraints and owner decisions

- **iOS 26 minimum**, built with the iOS 26 SDK, using Apple's Liquid Glass system materials. This is the owner's choice.
- **Motion is Expressive**: springs, shared-element handoffs, parallax; nothing linear or mechanical.
- **The app icon comes from `icon.png`** at the repository root: an orange-and-white cat asleep on an orange book, on a dark navy tile with an ember glow and a metallic rim, 2048×2048, currently untracked.
- Android `minSdk 28`, `compileSdk`/`targetSdk` 36, consistent with `core`.
- iOS builds only in GitHub Actions (the development machine is Windows); the owner sideloads the unsigned IPA with SideStore.
- The Android APK must be signed to install. CI signs it with one committed release key (my call below), so updates keep the same signature.
- The backend stays the only data source. Screens never call MangaDex directly, and page images are always served through `ReaderRepository.page`.

## Visual language

### Palette

| Token | Value | Use |
|---|---|---|
| Ink 950 | `#061014` | Page ground, reader background |
| Ink 900 | `#0B1A1F` | Raised sections, tonal rows |
| Ink 800 | `#10262C` | Tonal fill, input fields, chips |
| Teal bloom | `#12343C` | Radial glow behind hero content |
| Ember | `#FA6E4C` | Primary action, active tab, selected chips, ratings |
| Ember bright | `#FF8A6B` | Pressed and hovered ember, progress fills |
| Ember deep | `#C94A2C` | End of ember gradients, depth in the bloom |
| Text primary | `#F2F6F4` | Titles and body on ground |
| Text secondary | `#A9B8BA` | Metadata, supporting lines |
| Text tertiary | `#74888C` | Disabled, timestamps on quiet rows |
| On-ember | `#160B07` | Text and icons on filled ember |
| Hairline | white 10–14% | Top edge of glass, dividers inside glass |

Ember is the only saturated colour in the interface. The bloom behind hero content is a soft radial gradient, ember at 14–20% over teal, blurred and non-interactive. Each screen gets at most one bloom. Covers supply the rest of the colour.

Primary buttons are ember with on-ember text, not white on ember; white on this orange is about 2.8:1 and fails, dark ink is about 6:1.

### Type

Bundle **Manrope** (SIL Open Font License) at weights 500, 600, 700 and 800, used on both platforms for content. System chrome may keep the platform face: SF Symbols and tab labels on iOS, the status bar and system dialogs on Android. Scale:

| Style | Size/line | Weight | Use |
|---|---|---|---|
| Display | 30/36 | 800 | Reader chapter title, empty-state headline |
| Title | 22/28 | 700 | Screen titles, details title |
| Headline | 17/24 | 700 | List row titles, section rows |
| Body | 15/22 | 500 | Descriptions, settings rows |
| Label | 13/18 | 600 | Buttons, chips, tab labels |
| Caption | 12/16 | 500 | Timestamps, page counts, helper text |

Section headings are sentence case at Headline size, with generous space above; no uppercase letter-spaced labels.

### Shape, spacing, imagery

- 4-point grid; screen gutter 20; section gap 32; list row gap 16; minimum touch target 48.
- Radii: thumbs 10, covers and cards 16, hero and sheets 24, buttons and chips full pill.
- No dividers between list rows; use space, and only inside glass surfaces a 1px hairline.
- Covers are the main visual. Use `coverUrl(256)` for thumbs up to 80dp wide, `coverUrl(512)` for the details cover, hero cards and continue-reading cards. Images are loaded by the platform image layer (Coil 3 on Android, a small URLSession loader on iOS) with the app User-Agent, never through the API queue. Reader pages always come from `ReaderRepository` files.
- Covers are clipped to their radius and never shown with a border or drop shadow stronger than 12% black at 16dp blur.

### Glass rules

Five glass surface types only:

1. **Tab bar.** Native Liquid Glass tab bar on iOS 26. Android uses a translucent ink bar with a hairline top edge — no runtime blur.
2. **Details top controls**: circular back button, share and bookmark buttons, and the secondary "Add to Library" capsule.
3. **Reader chrome**: the top bar, bottom bar, page-counter pill and end-of-chapter card.
4. **Sheets and dialogs**: native system sheets on both platforms.
5. **The Home hero's meta panel** is a scrim, not glass; do not double up.

Everything else — list rows, chapter rows, library cards, settings rows, search field — sits on the ground or an Ink 900/800 tonal fill with no blur, no border and no glow. On Android, "glass" means a translucent ink surface at 70–78% with a white 12% hairline; real backdrop blur is not attempted outside static hero imagery.

### App icon

Derive the icon from `icon.png`: crop the dark rounded tile inside the metallic rim, drop the sage background and the 3D rim, and rebuild a full-bleed square with dark navy at the corners so both Apple's mask and Android's adaptive mask only ever cut navy. Android gets adaptive foreground and background layers plus a monochrome layer (silhouette of the cat and book), and legacy mipmaps; iOS gets one 1024×1024 asset. The splash screen is the icon centred on Ink 950.

## Motion (Expressive)

| Token | Android | iOS |
|---|---|---|
| Spatial | `spring(dampingRatio = 0.75f, stiffness = 380f)` | `.spring(response: 0.38, dampingFraction: 0.78)` |
| Press | `spring(dampingRatio = 0.85f, stiffness = 700f)` | `.snappy(duration: 0.28, extraBounce: 0.06)` |
| Effects | `tween(150, easeOut)` | `.easeOut(duration: 0.15)` |
| Large handoff | `spring(dampingRatio = 0.8f, stiffness = 220f)` | `.spring(response: 0.45, dampingFraction: 0.82)` |

Moments that must exist:

- **Cover to details**: the tapped cover and title morph into the details header (Compose `SharedTransitionLayout`; SwiftUI `matchedTransitionSource` with `.navigationTransition(.zoom(...))`).
- **Hero carousel**: off-centre cards sit at 0.94 scale and 0.85 opacity, interpolated with the swipe; dots animate width, not colour only.
- **Tab change**: content crossfades and rises 12dp; the selected icon does a small pop (1.0 → 1.12 → 1.0). No horizontal sliding between tabs.
- **Press**: rows and cards scale to 0.98 on touch-down; iOS darkens to 0.75 opacity instead of scaling text.
- **Sheets**: spring up from the bottom; scrim fades in 200ms.
- **Details header**: backdrop parallaxes at half scroll speed and collapses into a solid bar with the title; the Chapters/Details tabs pin below it.
- **Reader**: pages settle on a spring; chrome fades and slides 12dp; the end card rises; the page counter pops when it changes.
- **Reader chapter handoff**: the end card's button swaps the chapter in place with a 220ms directional slide and crossfade, using the already-prefetched pages.
- **Library grid**: first load fades items in with a 30ms stagger, capped at eight items.

Respect reduced motion: when the OS setting is on, every transform and shared-element animation becomes a 120–150ms crossfade, parallax is off, and the carousel keeps a simple snap.

## Navigation

- Four tabs: **Home, Library, Search, Settings**. Android uses a bottom `NavigationBar` tinted to the theme; iOS uses the native `TabView`, which provides the Liquid Glass tab bar. Selected tint is Ember, unselected Text secondary.
- Details is pushed inside the current tab's stack, so the tab bar stays visible, as in the sample. The Reader is a full-screen cover above the tabs.
- The Reader hides system bars and the tab bar. Any tap shows chrome; Android uses sticky immersive mode, iOS hides the status bar and dims the home indicator.
- Sheets: search filters, add/change library status, chapter group picker, language picker, download-all confirmation, backup import result.
- Back from Details returns to the list with its scroll position intact. Switching tabs preserves each tab's state for the session.

## Shared screen rules

- First load shows skeletons shaped like the content (cover rectangles, two text bars), with a very subtle shimmer; no full-screen spinner except a cold app start.
- Content already on screen stays visible while it refreshes; the refresh indicator is a 2dp Ember line at the top.
- Errors are inline strips with one sentence and a text button "Try again"; a modal error is used only when the screen has nothing else to show (chapter load, details load).
- Empty states are one sentence plus at most one action, e.g. "Nothing saved yet. Find something in Search."
- Relative times: "just now", "12m", "3h", "5d", then a date. All times come from the backend's `Instant`.
- Content policy changes (adult content, language) refresh Home and Search from scratch; older results are dropped, not mixed.
- Accessibility: every icon button has a label, all text scales with system font size, contrast meets 4.5:1 for body text, and the reader supports screen-reader page turning via accessibility actions.

## Screens

### Home

Data: `HomeRepository.popular(offset)` and `latestUpdates(offset)` — the latter enriched with each row's newest uploaded chapter number and publish time — plus `HistoryRepository.continueReading(12)`.

Layout, top to bottom:

1. Header row: "Bacalah" wordmark in Manrope 800 with a small ember book glyph, and a circular search button that switches to the Search tab.
2. **Continue reading** (only when history is not empty): horizontal row of cards 128dp wide: cover 3:4, title two lines, one metadata line `Ch. 12 · p. 8` (chapter number, page + 1). Tap opens the Reader for that chapter and page. Long-press offers "Remove from history" via `HistoryRepository.remove`.
3. **Trending today**: section heading and a hero carousel. Card is full width minus the gutter, 16:10, cover cropped from the top, bottom scrim with title (Title), authors (Body secondary) and up to two genre pills. A sliver of the next card peeks at the right edge. Manual swipe with snap and parallax; no auto-advance. Dots below, active dot Ember and wider.
4. **Latest updates**: list rows with a 56×80 cover, title (Headline), and one metadata line `Ch. 162 · 16m`: the newest uploaded chapter's number and its publish time, not the manga's `lastChapter` or `updatedAt`. If the lookup finds no chapter for a row, the line falls back to `Updated {relative time}` from `updatedAt`. Tap opens Details. The next page loads at 70% scroll; the last page shows the end marker.

States: skeleton hero and five skeleton rows on first load; if popular fails, the carousel is replaced by a short error strip while latest updates still render; if history is empty, the section is absent (no empty placeholder).

### Library

Data: `LibraryRepository.entries()`, `DownloadRepository.downloads()`, `MangaRepository` for chapter labels.

- Title "Library", then a horizontally scrolling filter row: All, Reading, Completed, On Hold, Plan to Read, Dropped. Selected chip is Ember-filled with on-ember text, the rest tonal. Filtering is local.
- A "Downloads" row above the grid: download icon, "Downloads", and a summary such as "2 downloading · 14 saved"; tap switches the body to the downloads list.
- Body is a two-column grid of covers 3:4 with title (Headline, two lines) and status (Caption secondary). Tap opens Details. Long-press or the small overflow button on a card opens a sheet: five statuses with the current one checked, plus "Remove from library".
- Downloads list rows: cover thumb, manga title, chapter label `Vol. 12 Ch. 9`, progress bar with `12 / 24` while downloading, state text. Actions per row: pause, resume, cancel/delete. A completed row's action is "Delete download"; it uses `DownloadRepository.cancel`, which also removes stored pages.
- Empty library: centred book glyph, "Nothing saved yet", "Find something in Search" button that switches tabs.

States: skeleton 2×3 grid; per-row download errors show "Failed · Retry" which enqueues again; the download-all entry shows counts from the flow.

### Search

Data: `SearchRepository.search(query, filters, offset)`, `SearchRepository.tags()`.

- Pinned search field: pill-shaped Ink 800, magnifier icon, placeholder "Search manga", clear button. Submitting or a 350ms pause after typing starts a new search (debounced), offset reset to 0.
- Filter button at the right of the field, with an Ember count badge when filters are active. It opens a large sheet: status chips (multi-select), demographics (Shounen, Shoujo, Seinen, Josei), a compact year picker, and genre chips loaded from `tags()`. Genre chips cycle neutral → included (Ember fill, check) → excluded (outlined, minus) → neutral; a caption explains "Tap to include, tap again to exclude". Footer: "Reset" text button and an Ember "Show results" button.
- Empty query with no filters: an idle state with a large magnifier, "Search MangaDex" and a one-line hint, not a blank result list.
- Results: list rows with a 56×80 cover, title, metadata `Ongoing · 2023 · 2 tags` in secondary text, and the total count as a quiet line above ("128 results"). Tap opens Details. Infinite scroll at 70%, paging errors as an inline retry footer. Filters and query are kept while the session lives.

States: skeleton rows while first page loads; empty result: "Nothing matched. Try fewer words or another filter."; throttling shows "MangaDex asked to slow down — retrying in Ns" in the inline strip.

### Manga details

Data: `MangaRepository.details(id)`, `MangaRepository.chapters(id)` (Flow), `MangaRepository.searchChapters(id, query)`, `MangaRepository.chapter(chapterId)`, `ProgressRepository` (saved state, last read, per-series direction), `LibraryRepository`, `DownloadRepository`.

Header, over a full-bleed backdrop of the blurred `coverUrl(512)` with one ember bloom fading into the ground by 320dp:

- Top row of circular glass buttons: back, share (system share sheet with `https://mangadex.org/title/{id}`), bookmark. The bookmark fills Ember when the manga is in the library.
- Cover 112×160, radius 16, at the left; on the right: title (Title 22), author and artist lines with tiny person and brush glyphs, one metadata line `Ongoing · 2023 · ★ 8.4`, and a genre flow of pills. The star shows the API's rating average on a 10-point scale (the bayesian value only if no average came back); follower and comment counts are shown in the Details tab.
- Action row pinned under the header: one primary Ember button whose label and target follow progress:
  - no saved progress: "Start reading", opening the first readable chapter in reading order;
  - saved page on an unfinished chapter: "Continue Ch. 12", opening that chapter at the saved page;
  - last-read chapter finished and a next chapter exists: "Continue Ch. 13", opening the next readable chapter at page 0;
  - everything readable finished: "Read again" in the tonal style, opening the first readable chapter.

  Secondary glass capsule "Add to Library"; once saved it shows the current status ("Reading") and opens the status sheet, which includes "Remove from library". Adding calls `LibraryRepository.add`, which stores Reading; the status sheet can change it immediately.
- Tabs: "Chapters · 129" and "Details", sticky under the action row, with an Ember indicator that slides.

**Chapters tab:**

- A chapter search field (Ink 800 pill) filters the merged rows on device via `searchChapters`, matching volume, number and title as the user types.
- Rows in reading order, one per merged chapter number: label `Vol. 12 · Ch. 129 — The Journey's End` (volume omitted when absent; unnumbered rows read "Oneshot"), a second line with the selected group name, page count and date, and a trailing read mark (Ember check) when the chapter is finished. Downloaded chapters show a filled download glyph in Ember; in-progress downloads show a thin Ember progress ring.
- Tapping a row opens the Reader for that merged row's chosen chapter. The chosen chapter is the preferred group's version when present, otherwise the first stored version. When a row has more than one group, a small groups affordance (chevron or overflow on the row) opens a sheet listing each version with group, pages and date; tapping one reads it, and a "Prefer this group" action prepends the group to preferred groups.
- Long-press opens a sheet: "Mark as read/unread" (uses `ProgressRepository.setChapterRead`), "Download" or "Delete download", "Read with another group" when applicable.
- The list streams: stored rows appear first, then refresh from the network, so reopening a manga shows chapters instantly.

**Details tab:**

- Description (collapsed to six lines with "More"), alternate titles, authors and artists, status, year, content rating, original language, last volume and chapter.
- Rating block: average, vote count and the 10-bucket distribution as slim vertical Ember bars, plus followers and comment count from statistics.
- Reading direction for this series: three segmented options Right to left / Left to right / Vertical, seeded from the global setting and stored per manga via `ProgressRepository.setReadingDirection`. Default is derived as Vertical when the manga carries a long-strip or web-comic tag, otherwise the global default.
- Actions: "Download all chapters" (confirmation sheet with count; enqueues every readable chapter not already downloaded), "Mark series read/unread" (all chapters), and "Open on MangaDex" attribution link.

States: header skeleton while details load; chapters show stored rows with an inline "Updating…" strip while the network refresh runs; a failed details request leaves a back button and a retry panel.

### Reader

Data: `ReaderRepository.load(mangaId, chapterId)`, `page(loaded, index)`, `recordProgress`, `nextChapterId(chapterId, chapters)`, `prefetchNextChapter`; reading direction from the per-manga override or the global setting.

- Full-screen Ink 950. No chrome on entry; tapping the middle toggles chrome.
- **Paged mode** (default right-to-left): one page per screen, aspect-fit with black letterboxing. In RTL, page 0 sits on the right and the next page is reached by swiping rightward (finger left-to-right); LTR is mirrored. Page settle snaps one page at a time on a spring; no free scrolling. Tap zones in paged mode: the forward third turns forward (the left third in RTL, the right third in LTR), the back third goes back, the middle toggles chrome. Zoom: pinch to 1–4×, double-tap to 2× and back; panning only while zoomed, and a fling at the edge turns the page.
- **Vertical mode** for long-strip manga: pages stacked at full width with no gaps, continuous scroll. The saved page is the one covering the viewport centre. No tap zones; the middle tap still toggles chrome.
- Chrome: a glass top bar with back, chapter label `Vol. 12 Ch. 129` and the chapter title, plus a reading-mode button cycling RTL → LTR → Vertical (this writes the per-manga override). A glass bottom bar with a draggable page slider (`12 / 24`) and the same mode control. Chrome auto-hides after three seconds.
- Page counter pill at the bottom centre on page change, fading after a moment; the chapter title appears once when a chapter opens.
- Pages load through `ReaderRepository.page`: the current page first, then ±1, then ±2. A failed page shows an Ink 900 placeholder with "Tap to retry"; the rest of the chapter keeps working.
- **End of chapter**: after the last page, in the pager or at the bottom of the vertical scroll, a glass end card: "End of Ch. 12", the next chapter's label and title, and one Ember button "Next chapter"; with no next chapter, "You're up to date" and a tonal "Back to details" button. When the reader is within three pages of the end it calls `prefetchNextChapter`, so the handoff is instant. The next chapter opens at page 0 in the same mode, and the pager or scroll resets with a directional transition.
- Progress: `recordProgress(loaded, index)` on every settled page, when the app goes to the background, and when the reader closes. Reopening resumes at the saved page unless the chapter is completed, in which case it starts at page 0.
- External or unavailable chapters (`externalUrl != null` or `unavailable`): a full-screen explanation with "Open on MangaDex" (system browser) and "Back", instead of the pager. A deleted or missing chapter uses the same page with "Chapter unavailable".
- Errors: chapter load failure shows a centred message, "Retry" and "Back"; network loss on a non-downloaded chapter says so plainly. Downloaded chapters never touch the network.

### Settings

Quiet Ink 900 grouped rows on Ink 950, section headings in Headline, no glass except system dialogs. Sections:

1. **Reading**
   - Language: row showing the current language; picker sheet with a curated MangaDex list (English, Indonesian, Japanese, Korean, Chinese, Spanish, Portuguese (Brazil), French, German, Italian, Russian, Arabic, Turkish, Polish, Vietnamese, Thai). English default. Changing it clears Home and Search and refetches.
   - Data saver: switch, Ember when on, caption "Smaller images when reading online".
   - Default reading direction: segmented Right to left / Left to right / Vertical.
2. **Content**
   - Show adult content: switch, off by default. Turning it on opens a confirmation ("Shows 18+ titles across Home and Search") before writing the setting; turning it off applies immediately.
3. **Preferred groups**: ordered list of preferred scanlation groups with names, up/down reorder and remove. Empty state: "Prefer a group from a manga's chapter list to see it here." Groups are added from the chapter sheet in Details, not from Settings.
4. **Data**
   - Export backup: writes `bacalah-backup-YYYY-MM-DD.json` via the system save/share sheet.
   - Import backup: system file picker, then `BackupManager.import`; a result sheet shows "N added, M updated" and whether settings were applied (fresh install only).
   - Storage: downloaded chapters count and total bytes from `PageStore.totalBytes`; tap opens Library's downloads view. Online page cache size is shown as a caption; clearing it is not offered in this version.
5. **About**: version from `AppInfo.VERSION`, "Data from MangaDex" with a link, and the licence note for Manrope.

## How it is wired

### One container, one of each

Add a `core` `AppContainer` (commonMain) that constructs exactly one of each singleton per process:

- `RequestScheduler`, one JSON `HttpClient` plus `KtorMangaDexApi`, one image `HttpClient` plus `HttpImageFetcher`.
- `BacalahDb` over the platform driver, `SettingsRepository` over platform settings.
- Online `PageStore` (trim-managed, 500 MB cap) and download `PageStore` (unlimited); one `ImageDownloader` for online pages; one `DownloadRepository` on an application `CoroutineScope(SupervisorJob() + Dispatchers.Default)`.
- All repositories: Home, Search, Manga, Library, Progress, History, Reader, BackupManager.

Both apps build the container once at launch and keep it for the process. Android creates it in `Application`; iOS creates it in the app delegate/`@main` type and holds it in an `ObservableObject`. The repositories must never be re-created on a screen visit.

### Flow into SwiftUI

Use SKIE to export Kotlin `Flow` as Swift `AsyncSequence` and sealed types as Swift enums. If SKIE does not support the pinned Kotlin toolchain in CI, fall back to a hand-written bridge in `iosMain`: a small facade exposing `suspend` functions (Swift `async`) and callback-based subscriptions returning a cancel handle. The first iOS CI job proves which path works; decide there, once.

All repository calls are main-safe; view models and the iOS adapter collect on the main dispatcher and expose immutable UI state.

### Backend additions

Small and read-mostly, allowed in this phase:

1. `AppContainer` as above.
2. `Manga.coverUrl(size: Int)` (256/512, with the existing 256 property kept for compatibility).
3. `ProgressRepository.progressForManga(mangaId): Flow<List<ReadingProgress>>` for chapter read marks.
4. `MangaRepository.storedManga(id): Manga?` for download rows that are not in the library.
5. Preferred group names: store a group's name when the user prefers it and expose `preferredGroupsWithNames` so Settings can show names, not UUIDs. If a name is unknown, show "Group" plus the first six characters of the id.
6. Richer statistics, parsed additively from the response the app already receives: `MangaStatistics` gains `average`, a ten-bucket `distribution` map and a nullable comment count. The existing bayesian `rating` and `votes` stay. This feeds the header star, the Details rating block and the comment count.
7. Latest-update rows: `HomeRepository.latestUpdates` resolves each manga's newest uploaded chapter with one batched queued `/chapter` request per page (the page's manga ids, the active language, newest publish time first, up to 100 rows), cached with the page. A manga with no match falls back to its `updatedAt`. No per-row requests.

Nothing else in the backend changes.

## How it is built and delivered

### Android

- New `:app` module, application id `app.bacalah`, Min 28, target 36, Compose with Material 3, Navigation Compose, Coil 3, lifecycle view models, one Activity, edge-to-edge, forced dark theme.
- App icon from the processed `icon.png`; splash icon on Ink 950.
- Release build signed with a dedicated keystore committed under `signing/` with its password documented in `signing/README.md`. This is a personal sideloaded app with no Play listing; a committed key is the only way CI can produce update-compatible APKs without external secret setup. It can move to Actions secrets later.
- `versionName` and `versionCode` come from one place (`AppInfo.VERSION`, code 1).

### iOS

- New `ios/` project generated by XcodeGen from `project.yml`, bundle id `app.bacalah.ios`, display name Bacalah, deployment target 26.0, iPhone portrait.
- `core` exports a static framework named `Core` for `iosArm64` and `iosSimulatorArm64`; Xcode runs the Gradle `embedAndSignAppleFrameworkForXcode` task before compiling.
- Liquid Glass comes from the system where possible (`TabView`, toolbars, sheets) and from `.glassEffect` on the surfaces listed above; `GlassEffectContainer` groups the details top controls and the reader chrome so hides and shows morph.
- Unsigned IPA: `xcodebuild` Release for `generic/platform/iOS` with code signing disabled, then zip `Payload/Bacalah.app`.

### CI

Keep the existing `tests` and `ios-compile` jobs. Add:

- `android-app` on `ubuntu-latest`: Gradle `:app:assembleRelease`, upload `Bacalah-0.1.0-release.apk` as an artifact.
- `ios-app` on the macOS runner with Xcode 26: `xcodegen`, the framework task, `xcodebuild`, package the unsigned IPA, upload `Bacalah-0.1.0-unsigned.ipa`.
- Both jobs run on push to `main` and on manual dispatch, alongside the existing ones. A red Android job blocks a release; iOS may be re-run on runner capacity without blocking the Android artifact.
- Best effort, not a gate: boot a simulator on the macOS runner, install the app, capture screenshots of the five main screens as an artifact.

## How it is checked

- Backend suite stays green: `:core:jvmTest` and `:core:compileAndroidMain` on every change; the smoke test is not part of CI. Each backend addition comes with unit tests: statistics parsing (average, buckets, comments, missing fields), the batched latest-update lookup with a mock API, per-manga progress, stored-manga lookup, group names and `coverUrl(512)`.
- Android is verified locally on the existing `Medium_Phone_API_36.1` emulator: install the release APK, walk every screen with real data, capture `adb exec-out screencap` images of Home, Library, Search, Details, Chapters, Reader (paged and vertical), the end card and Settings, and review them against this document. Reduce-motion and 200% font scale get one pass each.
- iOS is verified by CI compilation and packaging; the simulator screenshot job gives visual evidence where the runner allows it. No local Mac exists, so iOS runtime bugs are found by reading, by previews where possible, and by the screenshot artifact.
- Before the phase is called done, run the `unslop` audit over both UIs: spacing and type from the scales above, one ember action per screen, glass only on the five surfaces, no uppercase eyebrows, no emoji, no glows on chrome.
- Definition of done: a CI run produces an installable APK and an unsigned IPA; all six screens work against live MangaDex; reading, downloads, offline reading, backup export/import and progress survive an app restart; screenshots match the design.

## Decisions made along the way

These are my calls. The owner can change any of them.

- Dark-only, fixed palette; no dynamic colour on Android.
- Manrope bundled on both platforms for content type.
- Ember buttons carry dark ink text for contrast.
- Exactly five glass surface types; Android glass is translucency plus hairlines, no runtime blur.
- The Home hero omits ratings because the home page model carries no statistics; ratings appear on Details, where the data exists.
- Details shows the API's rating average, vote distribution and comment count rather than only the single bayesian value; statistics parsing grows additively to carry them.
- The "Latest updates" line shows the real newest chapter (one batched request per page), never the manga's declared `lastChapter`, which is often blank and means the final chapter, not the latest release.
- The Details primary button advances to the next chapter after a finished one; it only returns to chapter 1 when there is nothing left to read.
- Library is a two-column cover grid with status filters; no reading-progress bar, because the library entry has no page total.
- Adding to the library defaults to Reading; status changes through the same button afterwards.
- The default reading direction becomes Vertical automatically for long-strip or web-comic manga, and the user can override per series.
- Preferred groups are added from a chapter's group sheet, not from Settings; Settings only orders and removes them.
- Committed Android signing keystore, documented, for update-compatible sideload builds.
- XcodeGen project, iOS 26 deployment target, single 1024 icon asset.
- SKIE first, hand-written Swift bridge as the fallback.

## Decisions made by the owner

- The app is called Bacalah, with the icon from `icon.png`.
- The look follows `sample.jpeg`; the glass is on large surfaces, not every card.
- iPhone target is iOS 26 with Apple Liquid Glass; motion is Expressive.
- Android is built first, then iOS.
- Deliverables are an installable `.apk` and an unsigned `.ipa` for SideStore, produced by CI.
- The reading language is one at a time, English by default; adult content hidden by default.

## What is left to the builder

- Exact library versions and build configuration (Compose BOM, Navigation, Coil, lifecycle; Swift packages if any).
- View-model and state-holder structure, route names, and how tab state is preserved.
- Font files and licence text for Manrope; the icon-processing script.
- The exact mechanics of the Swift flow bridge, within the SKIE-first rule.
- The shape of the Android signing task and the XcodeGen spec.
- Tests for pure UI helpers (time formatting, chapter labels, filter mapping) and any screenshot tooling beyond the described capture.
- Anything this document leaves silent that does not change what gets built.
