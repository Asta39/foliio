# Folio website

A one-page marketing site for Folio. Plain HTML, CSS and a little JavaScript: no build
step, no frameworks, no third-party requests (fonts are self-hosted, there are no
analytics). Built with the `apple-inspired-website` skill: Apple's craft (one idea per
section, scale-led type, real product imagery, one purposeful motion), Folio's own look.
Every decision, the idea, the line and the colour tokens are in
[DECISIONS.md](DECISIONS.md). Change that file first.

## Run it

```bash
python3 -m http.server 4173 --directory website
```

Then open http://localhost:4173. Any static host works (GitHub Pages, Netlify,
Cloudflare Pages): publish the `website/` folder as it is.

## Before it goes live

1. **Google Play link.** The Get section's button goes to the public GitHub repo
   ("Follow Folio on GitHub") until the Play listing exists. When it does, swap that
   link for the one in the comment above it, and change the "Coming soon to Google
   Play" lines in the hero and the Get section.
2. **Canonical URL and Open Graph.** Set the `<link rel="canonical">` in the head and
   make `og:image` an absolute URL on your domain.
3. **Numbers.** The book and audiobook counts (78,518 and 12,043) match the catalog
   bundled on 13 December 2026. If a rebuilt catalog changes them, update the hero,
   chapters 1 and 4, the meta description and footnote 1.

## Files

| Path | What it is |
| --- | --- |
| `index.html` | The page: hero, contents, seven chapters, questions, Get, notes |
| `styles.css` | Tokens (white, light grey, black night chapters, rust accent) and layout |
| `main.js` | The page curl (scroll picks one of 13 frames) and early image loading |
| `assets/fonts/` | Inter, Latin subset, SIL OFL (`OFL.txt`) |
| `assets/img/` | Phone cut-outs (two sizes each, WebP with transparency), the Goals card, curl frames, covers, icons |

## Where the images come from

- **Screens** are real captures of Folio's release build (13 December 2026), taken on
  the project's emulator with Android's demo-mode status bar (9:41, full battery).
  Originals: `design/screenshots/`.
- **Phones** are two studio renders made in Magnific (one straight-on, one turned; the
  turned one is also used mirrored), cut out with Magnific's background removal. The
  real screenshots were modelled in (fitted to the screen edges, display response,
  lighting from the render, glass, grain) and a soft shadow baked in, so they sit on
  white, grey or black. Reader pages, which hide Android's status bar, get the same
  9:41 bar the emulator showed. PNG masters: `design/mockups/cutouts/`. The earlier
  lifestyle mockups are in `design/mockups/` but no longer used on the page.
- **Covers** are public-domain book covers cut from Folio's own shelves.
- **Page curl** frames are 13 captures of one real page turn in the Paper theme, each
  modelled into the straight-on phone.

Nothing on the page shows a book that isn't in the public domain.

## Accessibility and motion

- Contrast: every text pair passes WCAG AA (ratios in DECISIONS.md).
- The page curl only moves when you scroll; with reduced motion on, it's replaced by
  two still frames. Without JavaScript, one mid-turn frame shows.
- Anchors and focus land below the sticky header; works at 320px and 200% zoom.
