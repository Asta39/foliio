# Folio website: decisions

Written before building, following the `apple-inspired-fundamentals` and
`apple-inspired-website` skills. This file is the one source of truth for the idea and
the line; the page quotes it.

## Fundamentals

1. **Medium.** A single-page marketing site for an Android app, read mostly on phones
   (Android visitors) and on laptops (press, people who heard about it). Static HTML,
   CSS and a little JS; no build step, no third-party requests.
2. **The one idea.** *Folio is the calm, free way to read the classics: 78,518 books and
   12,043 audiobooks, with nothing to sign up for and nothing watching you.*
3. **The person and the moment.** Someone who reads on their phone in the gaps of a
   day and before sleep, likes the old books, and is tired of apps that want an account,
   a subscription or their data. They land from a link, skim for a minute, decide.
4. **Hero content.** The books themselves: real public-domain covers, shown in the app.
5. **Tokens.** See "Tokens" below.
6. **Signature and divergence.** See below.
7. **Accessibility.** WCAG 2.2 AA; works at 200% zoom and 320px; reduced motion and
   reduced transparency paths; every image has alt text that says what the screen
   shows; labelled pause/skip for the one animated moment.

## Website decisions

0. **Launch?** Not a campaign launch yet (Folio isn't on Google Play). The idea comes
   from the fundamentals above. When a launch happens, run `apple-inspired-campaign`
   decisions 1–3 and update this file first.
1. **Page type.** Product page for one app.
2. **Chapter list** (one benefit each):
   1. **Library.** A library that's already on your phone (78,518 books, offline search).
   2. **Reading.** Pages that turn like paper (page curl, themes, type settings).
   3. **Night.** Made for the last chapter before sleep (dark themes, Read Aloud).
   4. **Listening.** Keep going when your eyes are done (12,043 LibriVox audiobooks).
   5. **Your marks.** Highlights, notes and look-ups that stay yours (export to Markdown).
   6. **Picks.** It learns what you like and tells no one (on-device recommendations).
   7. **Habit.** A gentle daily goal, a streak and a widget.
3. **Hero asset.** One shelf of real public-domain books (covers from Folio's own
   shelves, standing at different heights on a ledge), with the phone standing among
   them as the newest book, open at a page of Frankenstein with its corner starting to
   turn. The line sits centred above it; one action. It replaces the earlier "copy left,
   two floating phones right" hero, which read as a generic template.
4. **Signature: the cover is the colour.** The page is neutral white and light grey, so
   the only colour comes from the books: real public-domain covers and the app's
   cover-tinted cards. Supporting signature: Folio's rust, used only for actions and
   numbers.

   **Direction from Ian (14 Dec 2026):** backgrounds like Apple's (white and light grey,
   black for the night chapters), imagery as cut-outs on those backgrounds, and no
   serif ("stroked") type. Earlier paper/serif direction retired.

   **Divergences from apple.com** (still visible in the build):
   1. Rust accent for links, buttons and proof numbers; no blue.
   2. Square-cornered buttons (4px radius) with full verb labels; no pills.
   3. Inter, not SF Pro, with left-aligned chapter heads on desktop.
   4. A numbered "Contents" list instead of a sticky product bar.
   5. Real footnotes for every condition behind a claim.
   6. Android phones with Android's status bar; no Apple devices, icons or glyphs.
5. **Canvas.** Light only: the page ignores the system's dark setting (Ian, 14 Dec
   2026). White for the page, light grey (`#f5f5f7`) for alternate sections and the
   bento cards, black for Night and Listening. Questions is light grey, Get white.
   Layouts change per chapter (no repeated template): hero pair; Library cover wall with
   phones in front; Reading as a full-height page-turn stage; Night as a centred phone
   rising from the section edge; Listening two-column; Marks, Picks and Habit inside the bento.
6. **Actions.** Primary everywhere: **Get Folio** (goes to the Get section). The Get
   section's button is a real destination: **Follow Folio on GitHub** (the public repo,
   where releases appear), with "Coming soon to Google Play" as plain text. When the
   Play listing exists, the button becomes "Get it on Google Play" (see README).
7. **Scale and commerce.** Free, no in-app purchases, no ads, no account. Availability:
   Android 8.0 and later, coming soon to Google Play. No email capture (no backend; the
   app's whole point is that nothing is collected). Analytics: none. SEO basics: title,
   description, canonical (set at deploy), Open Graph image, `SoftwareApplication`
   structured data.
8. **Motion budget.** One scrubbed moment: the page curl, driven by scroll, built from
   13 real frames captured from the app. Reduced motion: the finished frames as a still
   pair (page before, page lifting) and no scrubbing. Everything else: none, or a short
   fade.
9. **Performance budget.** LCP < 2.5s on a mid-range phone; hero image ≤ 250 KB at phone
   size; fonts ≤ 200 KB total, `font-display: swap`; no video; total page < 2 MB.
10. **Type.** Inter (SIL OFL) only, self-hosted variable Latin subset: 700 for
    display with tight tracking, 600 for labels, 400 for text. No serif on the page; the
    serif inside the screenshots is the app's own reading type.

## Tokens

| Role | Light | Dark (night chapters, and dark mode) |
| --- | --- | --- |
| canvas | `#ffffff` | `#000000` |
| canvas-alt | `#f5f5f7` | `#161617` |
| text | `#1d1d1f` (16.8:1, 15.5:1 on alt) | `#f5f5f7` (19.3:1) |
| text-secondary | `#6e6e73` (5.1:1, 4.7:1 on alt) | `#a1a1a6` (8.2:1, 7.0:1 on alt) |
| rule | `#d2d2d7` | `#333336` |
| accent (links, numbers, focus) | `#b0451a` rust (5.7:1, 5.2:1 on alt) | `#f0834e` ember (8.1:1, 6.9:1 on alt) |
| accent fill (buttons) | `#a8411a` with white text (6.1:1) | `#f0834e` with black text (8.1:1) |

Type scale (Inter, 17px body): hero `clamp(3rem → 5.5rem)`, headline `clamp(2.2rem → 3.75rem)`,
title 1.5rem. Space on a base of 4. Radius: buttons 4px, tiles 24px.

## Copy rules

- The line (structural pair): **Old books. New pages.**
- Puns only in chapter headlines, above a plain fact.
- Every number has a source: 78,518 books and 12,043 recordings are the bundled catalog
  built 13 December 2026 (README). Feature claims match the README; conditions go in
  footnotes.
- Mockups show only public-domain books.

## Everything in Folio (added 14 Dec 2026)

After the story chapters, every feature in the app appears once, in seven bento groups (Finding books, Reading, Highlights, Listening, Picks, Goals, Your data). Cards with a real screen use flat crops of emulator captures (`assets/img/ui/`, no status bar, no test books or personal shelves); the rest are type-only cards, some with one big number. Every claim was checked against the app code (theme and font names, highlight colours, export format, Open Library hand-off). The header is a centred pill with only the icon and Get Folio; chapter labels were removed. The older "And it stays yours." tiles (Marks, Picks, Habit) were folded into the bento on 14 Dec 2026; Contents now links to those bento groups.

## Free libraries and the new player (added 14 Dec 2026)

The app now has four more free libraries under Search (Standard Ebooks, Wikisource, Unglue.it, OAPEN) and a player washed in a blur of the book's cover. The site says so in the hero, the Library chapter, Finding books (two new cards), Listening, Questions, the Get facts, footnote 6 and the footer. New screens were captured from Ian's phone at his request (Folio only, status bar replaced with 9:41 for the modelled phone, cropped off the flat crops): `ui/free-*` (Standard Ebooks grid), `ui/player-*`, and `phone-listen-*` re-modelled with `cutouts.py`. The Contents list after the hero was removed.
