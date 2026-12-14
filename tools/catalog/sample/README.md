# Sample catalog data

A small development sample (262 public-domain titles, 63 LibriVox recordings). The app now bundles a full build instead; use this sample for quick, offline test builds of the catalog tools.

* `pg_catalog_sample.csv`: same columns as Project Gutenberg's `pg_catalog.csv`. Titles, authors, subjects and bookshelves are Gutenberg's own metadata, taken from Gutendex's popular listings and a few subject searches on 13 December 2026. `Issued` and `LoCC` are blank.
* `downloads_sample.tsv`: Gutenberg's 30-day download counts for the same books, from the same source.
* `librivox_sample.json`: LibriVox API records for the 40 most-downloaded titles, matched to Gutenberg numbers through `url_text_source`.

Build a test catalog from it with:

```bash
python3 tools/catalog/build_catalog.py --csv tools/catalog/sample/pg_catalog_sample.csv \
  --downloads tools/catalog/sample/downloads_sample.tsv \
  --librivox-json tools/catalog/sample/librivox_sample.json \
  --out /tmp/sample-catalog.sqlite
```

The bundled catalog is a full build (`--fetch --librivox`); see [docs/DEVELOPMENT.md](../../../docs/DEVELOPMENT.md).
