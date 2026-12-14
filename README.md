# Folio

An Android reading app with the calm, cover-led feel of Apple Books. Everything runs on the phone: the free catalog ships as an SQLite file, recommendations are worked out on the device, and books download straight from their source when the reader taps **Get**. There is no backend.

## Stack

| Part | Choice |
|---|---|
| UI | Kotlin, Jetpack Compose (own components, not the Material look) |
| Navigation | Navigation 3, shared-element cover → book zoom, predictive back |
| Glass | Haze 2 (real blur on Android 12+, tinted fallback below) |
| Reader | Readium Kotlin toolkit 3.4 (Compose reflowable and fixed-layout EPUB renderers); PDFs with Android's built-in `PdfRenderer` (no extra library) |
| Images | Coil 3, AndroidX Palette for cover-tinted cards |
| Data | Room (library, reading signals), read-only SQLite (catalog, FTS4 search) |
| Updates | WorkManager, weekly catalog download |
| Audio | Media3 ExoPlayer + MediaSession (LibriVox streams); Readium TTS navigator over Android's text-to-speech for Read Aloud |
| Widget | `AppWidgetProvider` with RemoteViews (no Glance dependency) |

Min SDK 26, target/compile SDK 37. AGP 9.5 with built-in Kotlin 2.5, Gradle 9.9.

## Layout

```
app/src/main/java/app/folio/
  FolioApp.kt              app container, Coil setup, schedules the catalog and library-restore workers
  MainActivity.kt          edge-to-edge, "Open with" EPUB and PDF handling (a file already in the library opens that copy)
  audio/                   LibriVox feed parser, playback service, player controller
  data/
    catalog/               offline catalog (CatalogStore), weekly update worker
    books/                 import from Files, download from Gutenberg, Readium parsing, restore after backup
    user/                  Room: library_book, reading_event, bookmark, highlight, collections
  recommend/
    Recommender.kt         pure-Kotlin recommender (unit tested)
    HomeFeed.kt            turns stored events into Home shelves
  goals/                   reading goals and streaks (pure logic, unit tested) and their Home card
  reader/                  Readium reader, themes, appearance, contents, search, highlights,
                           Read Aloud (ReadAloudText.kt), Look Up (LookUp.kt)
  widget/                  Continue Reading home-screen widget
  ui/                      theme, tab bar, Home, Library, Search, book page, Listen
design/icon/                     app icon artwork (PNG, 2048/1024/512)
tools/catalog/build_catalog.py   builds the catalog SQLite
.github/workflows/catalog.yml    runs it weekly, publishes a release asset
```

## Build and run

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Needs Android SDK Platform 37.2 (`sdkmanager "platforms;android-37.2"`), because the current Compose release requires it.

## Before the first release

1. **Package name.** The app is called Folio. Its applicationId is `app.folio`; Google Play needs it to be unique, so change it in `app/build.gradle.kts` if it's taken.
2. **Contact address.** Set `CONTACT_URL` in `app/build.gradle.kts`. Project Gutenberg asks apps to identify themselves in the User-Agent.
3. **Catalog URL.** `CATALOG_URL` points at this repository's `catalog-latest` release. Push to GitHub and run the *Weekly catalog* workflow once so that release exists; until then the app keeps the catalog bundled with it.
4. **Bundled catalog.** `app/src/main/assets/catalog/starter.sqlite` is a full build from 13 December 2026: 78,518 Gutenberg books (all languages) and 12,043 linked LibriVox recordings. It is 72 MB on the phone and about 21 MB inside the APK. Rebuild it before each release so a fresh install starts current:
   ```bash
   python3 tools/catalog/build_catalog.py --fetch --librivox --out app/src/main/assets/catalog/starter.sqlite
   ```
   That downloads Gutenberg's offline catalog (about 6 MB) and RDF archive (about 127 MB), and pages through the LibriVox API (about 10 minutes). An app update replaces the phone's copy only when the bundled one is newer.
5. **Fonts.** Apple's SF Pro and New York are licensed for Apple platforms only. Add open-licensed fonts to `res/font` and point `ui/theme/Type.kt` at them (suggested: Inter for UI, Source Serif 4 for headings, Literata for reading; all SIL OFL).
6. **App icon.** The artwork is in `design/icon/` (generated in Magnific; 1024 px for stores, 512 px for Google Play). The launcher icon is the artwork as the adaptive icon's background layer; the old outline drawing stays as the monochrome layer for Android 13's themed icons. Use the 512 px PNG as the Play Store icon.

## Content rules

* **Project Gutenberg** books are public domain in the United States. Readers elsewhere must check their local law (the book page says so). Keep Gutenberg's licence text in the files as downloaded; if you ever strip it, remove all Gutenberg trademarks too. Downloads are user-initiated, one book at a time, and the catalog comes from Gutenberg's offline files rather than crawling the site.
* **LibriVox** recordings are public domain. The player streams the MP3s that LibriVox's RSS feed points to (hosted by the Internet Archive) and credits the volunteer readers on the player screen. Feeds are cached for 30 days; audio is streamed, not downloaded.
* Never add sources that distribute books without the rights to do so.

## Recommendations

`Recommender.kt` learns from finished books, reading time, Want to Read, "More Like This", "Not Interested" and abandoned books, with a 90-day half-life. It builds a taste profile from authors, subjects, bookshelves, language and era, and fills **For You** roughly 7 personal : 2 popular : 1 exploration, at most 2 books per author. Trending, Browse and Search keep the rest of the catalog in view. Home's **…** menu has *Reset recommendations*. Nothing leaves the phone.

## Reading and listening features

* **Highlights and notes.** Select text and pick Highlight, Note, Copy or Share. Five colours. Tap a highlight to change its colour, add a note, copy, share or delete it. In PDFs, press and hold a word to select it, then drag the blue handles (selections snap to whole words); this uses the system's PDF text layer, so it needs Android 15 or later.
* **Export highlights.** The Highlights tab's Export menu offers Share…, Save as File… and Copy All. The export is Markdown: the book's title and author, then highlights in reading order under chapter (or page) headings, with notes and dates (`HighlightExport.kt`).
* **Bookmarks** (EPUB and PDF). The bookmark button in the reader's top bar marks the page you're on; a ribbon shows on bookmarked pages while the controls are hidden.
* **Contents sheet** has tabs: Contents, Bookmarks and Highlights (EPUB) or Contents, Pages, Bookmarks and Highlights (PDF).
* **Fixed-layout EPUBs** (picture books, comics, cookbooks) open with Readium's fixed-layout renderer, a page at a time as the publisher laid them out. Highlights, notes, bookmarks, search and contents work as in other books; the Aa sheet is hidden because the type can't change.
* **Page curl.** Tapping the left or right fifth of the page, or swiping sideways, turns it with a paper curl: the page lifts from the corner, its print shows faintly through the back, and it casts a shadow. A swipe follows the finger and springs back if let go early. The reader's controls are hidden first so they aren't caught in the turning page. Aa sheet → Page Curl switches back to Readium's slide; Scrolling View turns it off. The pages are WebViews, which can't be bent, so the turn works on a copy of the screen (`PageCurl.kt`). It applies to EPUBs; PDFs scroll.
* **Search inside books.** EPUBs use Readium's search; PDFs use the system's text search (Android 15 or later). Results show the chapter or page, and the reader steps through matches.
* **Collections.** Library has a chip row (All Books, your collections, + New Collection). Add a book from its ••• menu; rename or delete collections from the Library menu.
* **Audiobook player.** On a book page with a LibriVox recording, Listen opens the player: chapters, 15 s back / 30 s forward, speed 0.75–2×, sleep timer (minutes or end of chapter), a mini player above the tab bar, and lock-screen and notification controls. Position is saved per audiobook.
* **Offline audiobooks.** The download button on the player saves every chapter to the phone (the dialog shows the size, estimated at 64 kbps since LibriVox doesn't publish sizes, and an "Only over Wi-Fi" switch, on by default). It runs as a WorkManager job with a progress notification and a Cancel action, so it carries on when you leave the app, and retries if the network drops. Saved chapters play from the phone, with or without a connection; a tick marks them in the chapter list. The button's menu pauses or removes the download (`AudioDownloads.kt`).

* **Reader settings.** The Aa sheet has line spacing (Tight, Normal, Loose), margins (Narrow, Normal, Wide) and Justify Text, alongside the theme, font and size. They're remembered for every book.
* **Two-page spreads.** Fixed-layout books (picture books, comics) show two pages side by side whenever the window is wider than it is tall: in landscape, and on tablets and unfolded foldables. Turning the phone switches between one page and two.
* **Look Up.** Select a word and pick Look Up (EPUB and PDF) for its definition: part of speech, numbered meanings and examples from Wiktionary's REST API, with Search the Web below. Wiktionary's content is CC BY-SA 4.0; the sheet credits it, as the licence requires. Offline, the sheet says so.
* **Read Aloud.** The speaker button in a reflowable EPUB's top bar reads the book with Android's own text-to-speech, starting from the page on screen. The sentence being read is highlighted, and the page turns as the voice moves on. A small player at the bottom has back and forward a sentence, pause, speed (0.75–2×, remembered) and stop. Starting it pauses any audiobook. Readium reads the text; `ReadAloudText.kt` finds each sentence in the page's own text so the highlight lands exactly (see the notes in that file).
* **Reading goals and streaks.** Home has a Reading Goals card: a ring for today's minutes against a daily target (5 minutes to start), the current streak, this week's days, and books finished this year against a yearly goal (3 to start). Tap it to change either goal. A streak counts the days in a row the daily goal was met; today counts once it's met, so a streak isn't broken until a whole day is missed. Reading time comes from the same signals as recommendations; resetting recommendations no longer wipes it.
* **Home-screen widget.** *Continue Reading* (4 × 2) shows the cover, title, author and progress of the book you read last and haven't finished. Tapping it opens the book at your place. It updates when you leave the reader.
* **Backup and moving to a new phone.** Folio uses Android's own backup, with rules in `res/xml/data_extraction_rules.xml` (Android 12+) and `backup_rules.xml` (older):
  * *Google cloud backup* keeps the library, places, highlights, notes, bookmarks, collections, reading history, goals and settings (about 0.5 MB). Android skips any app over 25 MB, so books, covers and audiobooks stay out. After a restore, Project Gutenberg books and their covers download again by themselves on Wi-Fi (`LibraryRestoreWorker`), and opening one first downloads it on the spot. Files you imported yourself can't be fetched again: opening one says to import it again.
  * *Copying to a new phone* with a cable or over Wi-Fi during setup also brings the books, covers and downloaded audiobooks.
  * The catalog is never backed up; it comes with the app and refreshes weekly.

Database version 2 adds the bookmark, highlight and collection tables; `MIGRATION_1_2` keeps existing libraries.

### Notes on Readium 3.4

* **Older WebViews.** Readium 3.4's page scripts use `currentCSSZoom`, which Chromium has only from version 128. On older Android System WebViews, selecting text failed. Folio adds a small script to each chapter that supplies it (`injectZoomPolyfill` in `Books.kt`). Readium ignores the `onCreatePublication` hook given to `PublicationOpener`'s constructor; only the one passed to `open()` runs, which is where Folio adds it.
* **Read Aloud locations.** Readium's sentence locators don't fit the page as written: their CSS selectors come from an HTML parse of XHTML chapters, and their surrounding text has whitespace collapsed. Folio places each sentence itself. A `goTo` to a locator without highlight text only reaches the paragraph's first line, so Folio always includes it.

## Known gaps

* PDF text selection and search need Android 15 or later. On older phones PDFs can be read and bookmarked, but not searched or highlighted.
* Read Aloud works in reflowable EPUBs, not fixed-layout books or PDFs. Its voice and languages are whatever text-to-speech engine the phone has.
* On Android System WebView older than 128, with a text size other than 100%, highlights (including Read Aloud's) sit a little to the side on pages after a chapter's first. Phones that update WebView through Google Play are well past 128.
* Imported books aren't in Google's cloud backup (see above). Re-importing one after a restore adds it as a new book rather than reattaching its old highlights.
* Look Up in fixed-layout books hasn't been checked on a device.
