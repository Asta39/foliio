# Developing Folio

Everything a contributor or maintainer needs: how the app is put together, how to build and release it, the rules for book sources, and notes on the libraries it builds on. For what Folio is and how to install it, see the [README](../README.md).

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
| Audio | Media3 ExoPlayer + MediaSession (LibriVox streams); Readium TTS navigator for Read Aloud, over Android's text-to-speech or a Piper voice run by sherpa-onnx 1.13.8 |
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
    books/                 import from Files, download from Gutenberg and the other libraries, Readium parsing, restore after backup
    sources/               the other free libraries: feed parsers (SourceFeeds, unit tested) and fetching (OnlineSources)
    user/                  Room: library_book, reading_event, bookmark, highlight, collections
    voice/                 Read Aloud's natural voices: the list, downloads and the chosen one (FolioVoices)
  recommend/
    Recommender.kt         pure-Kotlin recommender (unit tested)
    HomeFeed.kt            turns stored events into Home shelves
  goals/                   reading goals and streaks (pure logic, unit tested) and their Home card
  reader/                  Readium reader, themes, appearance, contents, search, highlights,
                           Read Aloud (ReadAloudText.kt, PiperTts.kt), Look Up (LookUp.kt)
  widget/                  Continue Reading home-screen widget
  ui/                      theme, tab bar, Home, Library, Search, book page, Listen
design/icon/                     app icon artwork (PNG, 2048/1024/512)
tools/catalog/build_catalog.py   builds the catalog SQLite
tools/voices/pack_voices.py      packs Read Aloud's natural voices for a release
.github/workflows/catalog.yml    runs it weekly, publishes a release asset
```

## Build and run

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Needs Android SDK Platform 37.2 (`sdkmanager "platforms;android-37.2"`), because the current Compose release requires it.

### Judge speed on a release build

Debug builds are much slower than what people will get: Compose runs unoptimised, and nothing is compiled ahead of time. To feel how Folio really scrolls, install a release build:

```bash
./gradlew :app:assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell cmd package compile -f -m speed-profile app.folio
```

The last line compiles the app with its baseline profile straight away, as Google Play does at install; otherwise Android does it in the background some time later. Release builds are signed with the release key when `keystore.properties` exists (see below), and Android won't let a build signed with one key update an app signed with another. To try a release build on a phone that has a debug-signed Folio, without wiping its library, sign it with the debug key: `./gradlew :app:assembleRelease -PdebugSigned`.

What keeps scrolling smooth:
* **R8** shrinks and optimises release builds (`isMinifyEnabled`, `isShrinkResources`).
* **Baseline profile.** `app/src/main/baseline-prof.txt` lists Folio's own code, Coil and Haze for compiling at install; Compose and the other AndroidX libraries bring their own.
* **Covers** use Coil's `AsyncImage`. `SubcomposeAsyncImage` builds a second composition per cover, which made long shelves and grids drop frames.
* **List keys and content types** on Home, Library and Search, so a shelf scrolling into view reuses one that scrolled out.
* **Page curl** reuses one screen-sized buffer and moves the copy to the GPU on a background thread before the turn starts.
* **PDF pages** are uploaded to the GPU as soon as they're rendered, off the main thread.

Measured on a 120 Hz phone (Android 17), scrolling Home: late frames fell from about 6% (debug) to about 1% (release), and the slowest 1% of frames from about 50 ms to 25 ms.

## Releasing

1. **Signing key.** Folio ships to open-source stores such as Orion Store, not Google Play, so the release key signs the APK people install: every update must be signed with it, and losing it means people have to uninstall to update. The key is `~/keystores/folio-release.jks` (alias `folio`, RSA 4096, valid 30 years); its password is in `~/keystores/folio-release-PASSWORD.txt`. Back both up somewhere other than this Mac. `keystore.properties` in the project folder points Gradle at it:
   ```properties
   storeFile=/absolute/path/to/folio-release.jks
   storePassword=…
   keyAlias=folio
   keyPassword=…
   ```
   Both files are ignored by git. Without `keystore.properties`, release builds fall back to the debug key. Check a build's signer with `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`.
2. **Package name.** The app is called Folio. Its applicationId is `app.folio`; Google Play needs it to be unique, so change it in `app/build.gradle.kts` if it's taken.
3. **Contact address.** `CONTACT_URL` in `app/build.gradle.kts` is this repository's page, sent in the User-Agent (`Folio/0.2.0 (Android; +https://github.com/Asta39/foliio)`), because Project Gutenberg asks apps to identify themselves.
4. **Catalog URL.** `CATALOG_URL` points at this repository's `catalog-latest` release. Push to GitHub and run the *Weekly catalog* workflow once so that release exists; until then the app keeps the catalog bundled with it.
5. **Bundled catalog.** `app/src/main/assets/catalog/starter.sqlite` is a full build from 28 December 2026: 78,572 Gutenberg books (all languages) and 12,060 linked LibriVox recordings. It is 72 MB on the phone and about 21 MB inside the APK. Rebuild it before each release so a fresh install starts current:
   ```bash
   python3 tools/catalog/build_catalog.py --fetch --librivox --out app/src/main/assets/catalog/starter.sqlite
   ```
   That downloads Gutenberg's offline catalog (about 6 MB) and RDF archive (about 127 MB), and pages through the LibriVox API (about 10 minutes). An app update replaces the phone's copy only when the bundled one is newer. The *Weekly catalog* workflow runs the same script, so a recent `catalog.sqlite.gz` from the `catalog-latest` release, unpacked to that path, does just as well.
6. **Fonts.** Apple's SF Pro and New York are licensed for Apple platforms only, so Folio bundles open ones. The reader offers Literata, Source Serif 4 and Inter (`reader/ReaderFonts.kt`); the files are variable fonts in `app/src/main/assets/fonts`, taken unchanged from Google's fonts repository, each with its SIL Open Font License beside it. To add a font, put its upright and italic files and licence there and add a line to `ReaderFont` with a new id. The app's own screens still use the phone's serif and sans (`ui/theme/Type.kt`); Inter and Source Serif 4 are the candidates.
7. **Read Aloud voices.** The natural voices aren't in the APK. `VOICES_URL` in `app/build.gradle.kts` points at this repository's `voices-1` release, which holds one zip per voice and `espeak-ng-data.zip` (pronunciation data every voice shares). That release must exist before a version with the voices ships; mark it a pre-release so it never becomes Latest. To build its files:
   ```bash
   gh release download tts-models --repo k2-fsa/sherpa-onnx --pattern 'vits-piper-en_US-ljspeech-medium-int8.tar.bz2' --pattern 'vits-piper-en_GB-cori-medium-int8.tar.bz2'
   for f in vits-piper-*.tar.bz2; do tar -xjf "$f"; done
   python3 tools/voices/pack_voices.py --out out vits-piper-en_US-ljspeech-medium-int8 vits-piper-en_GB-cori-medium-int8
   ```
   The script prints each zip's size and SHA-256, which must match `FolioVoice` and `EspeakData` in `data/voice/FolioVoices.kt`: the app refuses a download whose checksum differs. Packing the same input twice gives identical zips. To add a voice, read its `MODEL_CARD` first (many Piper voices were trained on recordings licensed for research only and can't ship), pack it, upload the zip and add a line to `FolioVoice`. A change to files already published needs a new release tag (`voices-2`) so installed versions keep working.
8. **App icon.** The artwork is in `design/icon/` (generated in Magnific; 1024 px for stores, 512 px for Google Play). The launcher icon is the artwork as the adaptive icon's background layer; the old outline drawing stays as the monochrome layer for Android 13's themed icons. Use the 512 px PNG as the Play Store icon.
9. **Publishing a version.** Settings → Updates and stores such as Orion Store read this repository's GitHub releases. For each version:
   * Raise `versionCode` and `versionName` in `app/build.gradle.kts`. Android only installs an update with a higher `versionCode`.
   * Build with the release key (`./gradlew :app:assembleRelease`) and check the signer.
   * Create a release tagged `v` + `versionName` (for example `v0.2.0`), mark it Latest, write the notes people will see in Settings, and attach the APK.
   
   Folio offers only releases tagged like a version with an APK attached. It skips drafts, pre-releases and the `catalog-latest` snapshot. Stores such as Orion Store and Obtainium read the release marked Latest, so that must always be the newest app release; the weekly catalog job created its release with `--latest=false` and only uploads to it afterwards, so it never takes Latest back.

## Content rules

* **Project Gutenberg** books are public domain in the United States. Readers elsewhere must check their local law (the book page says so). Keep Gutenberg's licence text in the files as downloaded; if you ever strip it, remove all Gutenberg trademarks too. Downloads are user-initiated, one book at a time, and the catalog comes from Gutenberg's offline files rather than crawling the site.
* **LibriVox** recordings are public domain. The player streams the MP3s that LibriVox's RSS feed points to (hosted by the Internet Archive) and credits the volunteer readers on the player screen. Feeds are cached for 30 days; audio is streamed, not downloaded.
* **Other free libraries** (Search → Free Libraries, `data/sources/`, `ui/sources/`). Each one is public domain or openly licensed and lets apps download without an account. Nothing is sent to them until the reader opens one or taps "Search Wikisource and OAPEN". A downloaded book records its download address (`library_book.sourceUrl`, database version 3), so it downloads again after a restore like a Gutenberg book.
  * **Standard Ebooks**: only the New Releases Atom feed (about 15 books). Their full OPDS feed is for Patrons Circle members, corporate sponsors and some open-source projects, and their site bans IPs that crawl it, so don't scrape. To offer the whole catalogue, ask them for feed access for Folio.
  * **Wikisource** (English): the list is WS Export's "Ready for export" OPDS (about 700 complete, proofread books); search is the MediaWiki API, keeping whole works with an author in their header. EPUBs are built on request by WS Export, which can take a while for long books (the download timeout is 90 s). Texts are public domain; Wikisource's formatting is CC BY-SA.
  * **Unglue.it**: the popular free EPUBs OPDS feed, 10 per page. Browse only: their OPDS search ignores the query and the title search times out. Each book shows its Creative Commons licence.
  * **OAPEN**: search by OpenSearch, then each book's OAI-PMH record (xoai) for its file, licence and cover. Their REST API refuses requests from apps. Some records have no file, only a page; those offer "Read on OAPEN".
  * **Left out:** DPLA's Open Bookshelf (its server no longer exists), StoryWeaver (downloads need a signed-in account) and African Storybook (its download pages fail on their server as of December 2026). Revisit the last two if that changes.
* Never add sources that distribute books without the rights to do so.

## Recommendations

`Recommender.kt` learns from finished books, reading time, Want to Read, "More Like This", "Not Interested" and abandoned books, with a 90-day half-life. It builds a taste profile from authors, subjects, bookshelves, language and era, and fills **For You** roughly 7 personal : 2 popular : 1 exploration, at most 2 books per author. Trending, Browse and Search keep the rest of the catalog in view. Settings → Privacy has *Reset Recommendations*. Nothing leaves the phone.

## Reading and listening features

* **Highlights and notes.** Select text and pick Highlight, Note, Copy or Share. Five colours. Tap a highlight to change its colour, add a note, copy, share or delete it. In PDFs, press and hold a word to select it, then drag the blue handles (selections snap to whole words); this uses the system's PDF text layer, so it needs Android 15 or later.
* **Updates.** Settings → Updates shows the version and checks this repository's GitHub releases when tapped (never on its own). A newer version downloads, Folio checks it's Folio, newer, and signed with the same key, then hands it to Android's installer, which updates in place and keeps the library. Android asks once to allow Folio to install apps (`AppUpdates.kt`).
* **Export highlights.** The Highlights tab's Export menu offers Share…, Save as File… and Copy All. The export is Markdown: the book's title and author, then highlights in reading order under chapter (or page) headings, with notes and dates (`HighlightExport.kt`).
* **Bookmarks** (EPUB and PDF). The bookmark button in the reader's top bar marks the page you're on; a ribbon shows on bookmarked pages while the controls are hidden.
* **Contents sheet** has tabs: Contents, Bookmarks and Highlights (EPUB) or Contents, Pages, Bookmarks and Highlights (PDF).
* **Fixed-layout EPUBs** (picture books, comics, cookbooks) open with Readium's fixed-layout renderer, a page at a time as the publisher laid them out. Highlights, notes, bookmarks, search and contents work as in other books; the Aa sheet is hidden because the type can't change.
* **Page curl.** Tapping the left or right fifth of the page, or swiping sideways, turns it with a paper curl: the page lifts from the corner, its print shows faintly through the back, and it casts a shadow. A swipe follows the finger and springs back if let go early. The reader's controls are hidden first so they aren't caught in the turning page. Aa sheet → Page Curl switches back to Readium's slide; Scrolling View turns it off. The pages are WebViews, which can't be bent, so the turn works on a copy of the screen (`PageCurl.kt`). It applies to EPUBs; PDFs scroll.
* **Search inside books.** EPUBs use Readium's search; PDFs use the system's text search (Android 15 or later). Results show the chapter or page, and the reader steps through matches.
* **Collections.** Library has a chip row (All Books, your collections, + New Collection). Add a book from its ••• menu; rename or delete collections from the Library menu.
* **Audiobook player.** On a book page with a LibriVox recording, Listen opens the player. Behind the cover, title and progress bar is a blurred wash of the cover's own colours (`ui/listen/CoverWash.kt`: the cover shrunk to 12 × 18 px, saturated, stretched and blurred), fading into the page colour just above the controls. Behind the text the page colour is laid over it as thickly as that cover needs for 5.5:1 contrast (`veilFor`, unit tested). The player has chapters, 15 s back / 30 s forward, speed 0.75–2×, sleep timer (minutes or end of chapter), a mini player above the tab bar, and lock-screen and notification controls. Position is saved per audiobook.
* **Offline audiobooks.** The download button on the player saves every chapter to the phone (the dialog shows the size, estimated at 64 kbps since LibriVox doesn't publish sizes, and an "Only over Wi-Fi" switch, on by default). It runs as a WorkManager job with a progress notification and a Cancel action, so it carries on when you leave the app, and retries if the network drops. Saved chapters play from the phone, with or without a connection; a tick marks them in the chapter list. The button's menu pauses or removes the download (`AudioDownloads.kt`).

* **Reader settings.** The Aa sheet has line spacing (Tight, Normal, Loose), margins (Narrow, Normal, Wide) and Justify Text, alongside the theme, font and size. The fonts are Book (the publisher's own), Literata, Source Serif and Inter, which ship with the app so they look the same on every phone; a PDF's text view uses them too, with Literata for Book. They're remembered for every book.
* **Two-page spreads.** Fixed-layout books (picture books, comics) show two pages side by side whenever the window is wider than it is tall: in landscape, and on tablets and unfolded foldables. Turning the phone switches between one page and two.
* **Look Up.** Select a word and pick Look Up (EPUB and PDF) for its definition: part of speech, numbered meanings and examples from Wiktionary's REST API, with Search the Web below. Wiktionary's content is CC BY-SA 4.0; the sheet credits it, as the licence requires. Offline, the sheet says so.
* **Read Aloud.** The speaker button in a reflowable EPUB's top bar reads the book with Android's own text-to-speech, starting from the page on screen. The sentence being read is highlighted, and the page turns as the voice moves on. A small player at the bottom has back and forward a sentence, pause, speed (0.75–2×, remembered) and stop. Starting it pauses any audiobook. Readium reads the text; `ReadAloudText.kt` finds each sentence in the page's own text so the highlight lands exactly (see the notes in that file).
* **Reading goals and streaks.** Home has a Reading Goals card: a ring for today's minutes against a daily target (5 minutes to start), the current streak and your best ("Best: 12 days"), this week's days, and books finished this year against a yearly goal (3 to start). Tap it to change either goal, take a **Rest Day** (2 a week) or **Pause Goals** for up to 3 months; rest and paused days carry a streak over without adding to it. Reading and audiobook listening both count (each can be switched off), and the ring moves while you read, not only afterwards. Meeting the day's goal while reading shows a small note and a light haptic; finishing a book shows one **You finished** sheet once it's closed. On Mondays Home shows **Your Week in Reading**, and from December 1 to January 7 **Your Year in Reading** with a shareable card. A 2×2 **goals widget** mirrors the card. Two opt-in notifications (Goal Completion, Coaching at 7:30 pm) never badge the icon. Logic is in `goals/ReadingGoals.kt` (pure, unit tested); the engine is `goals/Goals.kt`. Why each piece works the way it does: `docs/reading-motivation.md`.
* **Home-screen widget.** *Continue Reading* (4 × 2) shows the cover, title, author and progress of the book you read last and haven't finished. Tapping it opens the book at your place. It updates when you leave the reader.
* **Settings** (Home → ••• → Settings):
  * **Appearance:** Light, Dark or System. Folio's theme, its system bars and the reader's Original page colour all follow the choice. On Android 12 and later the system is told too, so the launch screen matches.
  * **Home Banner:** a photo chosen with the system photo picker (no permission needed). Folio keeps an upright copy, at most 2048 px on its long side. On Home it runs from behind the status bar to just above the first heading and fades into the page colour, so it suits Light and Dark. The Home title sits on the faded part, and the status icons turn light while the photo is behind them.
  * **Reading Goals and Notifications:** goals on/off, Count Audiobook Listening, Include PDFs, Goal Completion and Coaching (Android asks for notification permission only when one is switched on), and Clear Reading Goals Data.
  * **Reading:** Page Turns (Curl, Slide, Scroll), Tap Either Side to Turn Forward, Volume Buttons Turn Pages, Keep Screen On, Show Time and Battery, Show Time Left in Chapter (from your own pace in each book).
  * **Read Aloud:** speed, and **Voice** (`ui/settings/VoicesScreen.kt`): the phone's text-to-speech voices per language, grouped by region, with a sample when one is tapped. Voices are downloaded in the engine's own screen, and the list refreshes on return. The choice is kept per language (`ReadAloudVoices`) and handed to Readium, which falls back from "en-GB" to "en".
  * **Natural voices** (top of the Voice screen, "Read Aloud With"): two English Piper voices, American and British, about 13 MB each plus 9 MB of shared pronunciation data the first time. `FolioVoices` downloads them from the `voices-1` release into `filesDir/voices`, checks each zip's SHA-256 and unpacks it; the folder is in no backup, because a voice downloads again in seconds. When one is chosen and the book is in English (or doesn't say), `ReaderViewModel` gives Readium a `PiperTtsEngine` instead of Android's: sherpa-onnx turns each sentence into sound on two threads and `PiperSpeaker` plays it through an `AudioTrack`. (Don't use the library's `generateWithCallback`: its native code needs a method Kotlin's lambdas don't have, and the app aborts.) The next sentence is made while the current one plays (`ReadAhead.kt`), so there's no wait between sentences. Readium still picks the sentences, moves the highlight, owns the media controls and holds audio focus; a second focus request in the engine makes Read Aloud pause itself. If the voice can't start, Read Aloud uses the phone's voice. sherpa-onnx is pinned to 1.13.8, the last version with eSpeak NG built in, which pronounces names and invented words; 2.x only looks words up in a list and skips the rest. eSpeak NG is GPL-3.0-or-later, which is why Folio is GPL-3.0. The library comes from the project's GitHub releases (an ivy repository in `settings.gradle.kts`), and only its JNI library and ONNX Runtime are packaged, for arm64-v8a and armeabi-v7a (debug builds add x86_64 for emulators).
  * **Scroll mode margins:** text runs to about 22dp from the edges (Narrow 11dp, Wide 40dp). Readium 3.4 divides the line length by the font size, which current WebViews don't undo, so Folio appends one rule to Readium CSS at build time (`src/main/readium-css/folio-after.css`, `patchReadiumCss` in `app/build.gradle.kts`). The patch is regenerated from whichever Readium version is in use.
  * **Audiobooks and Storage:** Download on Wi-Fi Only, downloaded audiobooks' size with Remove All Downloads, and the cover cache with Clear Cover Cache.
  * **Privacy:** Reset Recommendations (moved here from Home's ••• menu) and Clear Reading History.
  * **Reset Preferences:** every setting above goes back to its default. Books, places, highlights, history, streaks and rest days stay (`AppContainer.resetPreferences`).
* **Backup and moving to a new phone.** Folio uses Android's own backup, with rules in `res/xml/data_extraction_rules.xml` (Android 12+) and `backup_rules.xml` (older):
  * *Google cloud backup* keeps the library, places, highlights, notes, bookmarks, collections, reading history, goals and settings (about 0.5 MB). Android skips any app over 25 MB, so books, covers and audiobooks stay out. After a restore, Project Gutenberg books, books from the other free libraries, and their covers download again by themselves on Wi-Fi (`LibraryRestoreWorker`), and opening one first downloads it on the spot. Files you imported yourself can't be fetched again: opening one says to import it again.
  * *Copying to a new phone* with a cable or over Wi-Fi during setup also brings the books, covers and downloaded audiobooks.
  * The catalog is never backed up; it comes with the app and refreshes weekly.

Database version 2 adds the bookmark, highlight and collection tables; `MIGRATION_1_2` keeps existing libraries.

Ideas for making people want to read more, and what Apple does, are in [reading-motivation.md](reading-motivation.md).

### Notes on Readium 3.4

* **Older WebViews.** Readium 3.4's page scripts use `currentCSSZoom`, which Chromium has only from version 128. On older Android System WebViews, selecting text failed. Folio adds a small script to each chapter that supplies it (`injectZoomPolyfill` in `Books.kt`). Readium ignores the `onCreatePublication` hook given to `PublicationOpener`'s constructor; only the one passed to `open()` runs, which is where Folio adds it.
* **Read Aloud locations.** Readium's sentence locators don't fit the page as written: their CSS selectors come from an HTML parse of XHTML chapters, and their surrounding text has whitespace collapsed. Folio places each sentence itself. A `goTo` to a locator without highlight text only reaches the paragraph's first line, so Folio always includes it.

## Known gaps

* PDF text selection and search need Android 15 or later. On older phones PDFs can be read and bookmarked, but not searched or highlighted.
* Read Aloud works in reflowable EPUBs, not fixed-layout books or PDFs. The natural voices read English only; other languages are whatever the phone's text-to-speech engine has.
* The natural voices don't highlight word by word (the phone's voices don't either), and the speech library is built for arm64-v8a and armeabi-v7a only. On other phone types Read Aloud falls back to the phone's voice.
* On Android System WebView older than 128, with a text size other than 100%, highlights (including Read Aloud's) sit a little to the side on pages after a chapter's first. Phones that update WebView through Google Play are well past 128.
* Imported books aren't in Google's cloud backup (see above). Re-importing one after a restore adds it as a new book rather than reattaching its old highlights.
* Look Up in fixed-layout books hasn't been checked on a device.
* The Home banner is always centred; there's no way yet to choose which part of a photo shows.
