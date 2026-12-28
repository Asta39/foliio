<p align="center">
  <img src="docs/images/icon.png" width="112" height="112" alt="Folio app icon">
</p>

<h1 align="center">Folio</h1>

<p align="center">
  A calm, free reading app for Android.<br>
  Classic books and audiobooks, plus your own EPUBs and PDFs, with no account, no ads and no tracking.
</p>

<p align="center">
  <a href="https://github.com/Asta39/foliio/releases/latest"><img src="https://img.shields.io/github/v/release/Asta39/foliio?sort=semver&amp;display_name=tag&amp;label=release&amp;color=e8743b" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?logo=android&amp;logoColor=white" alt="Android 8.0 or later">
  <img src="https://img.shields.io/badge/Kotlin-2.5-7f52ff?logo=kotlin&amp;logoColor=white" alt="Kotlin 2.5">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-UI-4285f4?logo=jetpackcompose&amp;logoColor=white" alt="Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0-blue" alt="Licence: GPL-3.0"></a>
</p>

<p align="center">
  <a href="https://github.com/Asta39/foliio/releases/latest"><b>Download</b></a> ·
  <a href="https://asta39.github.io/foliio/"><b>Website</b></a> ·
  <a href="#features">Features</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="docs/DEVELOPMENT.md">Developer guide</a>
</p>

<p align="center">
  <img src="docs/images/hero.webp" width="860" alt="Folio on five phones: reader settings, a Frankenstein cover, the Home screen, the Dracula audiobook player and a highlighted passage">
</p>

## Why Folio

Most free reading apps feel like file browsers. Folio puts the covers first and keeps everything else quiet, so it feels like a bookshop shelf rather than a folder of downloads.

* **78,518 Project Gutenberg books ship with the app.** Browsing and search work offline, and a book downloads the moment you tap **Get**.
* **12,043 LibriVox audiobooks**, plus four more free libraries: Standard Ebooks, Wikisource, Unglue.it and OAPEN.
* **Everything stays on your phone.** Recommendations are worked out on the device. There's no Folio server, no account and no analytics.

## Features

**Reading**
* Page curl, slide or continuous scroll, with themes (Original, Paper, Calm, Night), fonts, line spacing, margins and justified text
* Highlights in five colours, notes, bookmarks, and search inside books, with highlights exportable as Markdown
* Look Up any word (definitions from Wiktionary), with a **Word List** that keeps the words you looked up and brings them back as flashcards
* Every highlight and note from all your books in one searchable place
* EPUB, fixed-layout EPUB (picture books, comics) with two-page spreads in landscape, and PDF

**Listening**
* LibriVox audiobooks with chapters, 0.75–2× speed, a sleep timer, and lock-screen and notification controls
* Download a whole audiobook to listen offline
* Read Aloud reads any reflowable EPUB and highlights each sentence as it goes, in your phone's text-to-speech voices or in a natural English voice that downloads once and runs on the phone

**Your library**
* **For You** recommendations learned from what you read and finish, never sent anywhere
* Collections, Want to Read, and "Open with" for EPUBs and PDFs from any app
* Reading goals with daily minutes, streaks, rest days, a yearly books goal and **Your Year in Reading**
* **Reading Stats** for the week, the month and the year, with a year in review to share
* Home-screen widgets for Continue Reading and Reading Goals, and a Quick Settings tile
* Light, Dark or System appearance, and an optional photo banner on Home
* Your library, places and highlights move to a new phone with Android's own backup, or with a backup file you save yourself

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/images/screens/home.jpg" width="260" alt="Home screen with Continue, Reading Goals and For You"><br><sub><b>Home</b></sub></td>
    <td align="center"><img src="docs/images/screens/book.jpg" width="260" alt="Dracula's book page with Get and the LibriVox audiobook"><br><sub><b>Book page</b></sub></td>
    <td align="center"><img src="docs/images/screens/search.jpg" width="260" alt="Search results for Dracula"><br><sub><b>Search</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/images/screens/highlights.jpg" width="260" alt="Selected text with Highlight, Note, Look Up, Copy and Share"><br><sub><b>Highlights and Look Up</b></sub></td>
    <td align="center"><img src="docs/images/screens/themes.jpg" width="260" alt="Themes and Settings sheet in the reader"><br><sub><b>Themes and settings</b></sub></td>
    <td align="center"><img src="docs/images/screens/night.jpg" width="260" alt="Reader on a dark page"><br><sub><b>Night reading</b></sub></td>
  </tr>
</table>

## Install

1. Download **`Folio-<version>.apk`** from the [latest release](https://github.com/Asta39/foliio/releases/latest).
2. Open it on your phone. Android asks once to allow installs from your browser or file manager.

Folio needs Android 8.0 or later. Searching and highlighting PDFs needs Android 15 or later.

**Updates.** Settings → Updates checks this repository's releases when you tap it, then downloads and installs the new version over the old one, keeping your library. App stores that read GitHub releases, such as Obtainium and Orion Store, work too: point them at `https://github.com/Asta39/foliio`.

**Verify the download.** Every release is signed with the same key. Its SHA-256 certificate fingerprint is:

```
A0:3F:E5:5D:6F:5A:6A:F6:0A:F0:5B:FA:42:B1:61:EF:6C:AE:E4:25:71:46:5A:1C:4A:2F:5A:D9:55:0B:A1:5C
```

Check it with `apksigner verify --print-certs Folio-<version>.apk`, which prints the same digest in lower case without colons. Android won't install an update signed with a different key, so a copy from somewhere else can't replace this one.

## Where the books come from

Folio only offers books that are in the public domain or openly licensed, from libraries that allow apps to download them.

| Library | What it offers | Rights |
|---|---|---|
| [Project Gutenberg](https://www.gutenberg.org) | 78,518 books, built into the app's catalog | Public domain in the United States; check your local law |
| [LibriVox](https://librivox.org) | 12,043 audiobooks, read by volunteers and streamed from the Internet Archive | Public domain |
| [Standard Ebooks](https://standardebooks.org) | Newest releases of their carefully produced editions | Public domain |
| [Wikisource](https://en.wikisource.org) | About 700 complete, proofread works, plus search | Public domain texts; formatting CC BY-SA |
| [Unglue.it](https://unglue.it) | Popular free EPUBs | Creative Commons, shown on each book |
| [OAPEN](https://www.oapen.org) | Open-access academic books, by search | Open licences, shown on each book |

Nothing is sent to a library until you open it or search it. The Gutenberg catalog refreshes weekly from this repository's [catalog snapshot](https://github.com/Asta39/foliio/releases/tag/catalog-latest).

## Privacy

Folio has no backend. It connects only to the libraries above when you browse, listen or download, to Wiktionary when you use Look Up, and to GitHub for the weekly catalog refresh, when you check for updates and when you download a Read Aloud voice. The natural voices speak on your phone: the text being read is never sent anywhere. Your library, highlights, reading history and recommendations never leave your phone, except in Android's own backup if you have it switched on.

## Build from source

Requirements: JDK 17 or later, Android SDK Platform 37.2 (`sdkmanager "platforms;android-37.2"`).

```bash
git clone https://github.com/Asta39/foliio.git
cd foliio
./gradlew :app:assembleDebug        # debug build
./gradlew :app:testDebugUnitTest    # unit tests
```

| | |
|---|---|
| UI | Kotlin 2.5, Jetpack Compose with Folio's own components, Navigation 3 |
| Reader | [Readium Kotlin toolkit](https://github.com/readium/kotlin-toolkit) 3.4 for EPUB; Android's `PdfRenderer` for PDF |
| Audio | Media3 ExoPlayer and MediaSession |
| Data | Room for your library; a read-only SQLite catalog with full-text search |
| Images | Coil 3, AndroidX Palette, Haze for blur |

The [developer guide](docs/DEVELOPMENT.md) covers the project layout, release builds and signing, how each feature works, the rules for adding book sources, and notes on working around Readium.

## Known limitations

* Read Aloud works in reflowable EPUBs, not fixed-layout books or PDFs. The natural voices read English only; other languages use the voices your phone's text-to-speech engine has.
* PDF search and highlighting need Android 15 or later.
* Books you imported yourself aren't in Google's cloud backup, so after restoring to a new phone you import them again.

The full list is in the [developer guide](docs/DEVELOPMENT.md#known-gaps).

## Contributing

Bug reports and ideas are welcome in [Issues](https://github.com/Asta39/foliio/issues). For a pull request, read the [developer guide](docs/DEVELOPMENT.md) first. New book sources must be public domain or openly licensed, and must allow apps to download from them.

## Licence

Folio is free software, licensed under the [GNU General Public License, version 3](LICENSE). You can use it, study it, change it and share it; if you share a changed version, you share its source under the same licence.

The licence covers Folio's own code. The books come under the terms shown for each library above, and the bundled reading fonts (Literata, Source Serif 4, Inter) under the SIL Open Font License, included beside them in `app/src/main/assets/fonts`.

Read Aloud's natural voices are built on [eSpeak NG](https://github.com/espeak-ng/espeak-ng) (GPL-3.0-or-later), which is why Folio is GPL too, with [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) and [ONNX Runtime](https://onnxruntime.ai) (MIT). The two voices are [Piper](https://github.com/rhasspy/piper) voices trained by Bryce Beattie on public-domain recordings: the LJ Speech dataset and LibriVox.

## Acknowledgements

Folio stands on the work of [Project Gutenberg](https://www.gutenberg.org), the [LibriVox](https://librivox.org) volunteers, the [Internet Archive](https://archive.org), [Standard Ebooks](https://standardebooks.org), [Wikisource](https://wikisource.org), [Unglue.it](https://unglue.it), [OAPEN](https://www.oapen.org), [Wiktionary](https://www.wiktionary.org), the [Readium](https://readium.org) project, and [Piper](https://github.com/rhasspy/piper), [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) and [eSpeak NG](https://github.com/espeak-ng/espeak-ng) for the natural voices.
