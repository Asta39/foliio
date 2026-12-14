#!/usr/bin/env python3
"""Build the app's offline catalog: one read-only SQLite file.

Sources (all public, no keys):
  * Project Gutenberg offline catalog CSV (titles, authors, languages, subjects, bookshelves)
      https://www.gutenberg.org/cache/epub/feeds/pg_catalog.csv.gz
  * Project Gutenberg RDF archive, for 30-day download counts (popularity)
      https://www.gutenberg.org/cache/epub/feeds/rdf-files.tar.bz2
  * LibriVox API, for audiobooks and their genres, linked to Gutenberg ids through url_text_source
      https://librivox.org/api/feed/audiobooks/

Gutenberg asks automated tools to use these offline files rather than crawl the website,
which is why the app ships this snapshot instead of calling an API per user.

Typical weekly run (what .github/workflows/catalog.yml does):
  python3 tools/catalog/build_catalog.py --fetch --librivox --previous previous.sqlite \
      --out out/catalog.sqlite --gzip

Local run from the bundled sample (no network):
  python3 tools/catalog/build_catalog.py --csv tools/catalog/sample/pg_catalog_sample.csv \
      --downloads tools/catalog/sample/downloads_sample.tsv \
      --librivox-json tools/catalog/sample/librivox_sample.json \
      --out /tmp/sample-catalog.sqlite
"""

from __future__ import annotations

import argparse
import csv
import datetime as dt
import gzip
import io
import json
import os
import re
import shutil
import sqlite3
import sys
import tarfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

# Must match CatalogUpdateWorker.SCHEMA_VERSION in the app.
SCHEMA = "2"  # 2: tags stored once in `tag`, book_tag holds ids only

PG_CSV_URL = "https://www.gutenberg.org/cache/epub/feeds/pg_catalog.csv.gz"
PG_RDF_URL = "https://www.gutenberg.org/cache/epub/feeds/rdf-files.tar.bz2"
LIBRIVOX_URL = "https://librivox.org/api/feed/audiobooks/"
USER_AGENT = os.environ.get("CATALOG_USER_AGENT", "FolioCatalogBuilder/1.0 (+https://github.com/OWNER/REPO)")

csv.field_size_limit(10_000_000)


def log(msg: str) -> None:
    print(msg, file=sys.stderr, flush=True)


def fetch(url: str, dest: Path) -> Path:
    log(f"Downloading {url}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=120) as resp, open(dest, "wb") as out:
        shutil.copyfileobj(resp, out, 1 << 20)
    return dest


# ---------- Gutenberg CSV ----------

AUTHOR_DATES = re.compile(r",\s*(?:-?\d{1,4}\??\s*(?:BCE?)?\s*-\s*(?:-?\d{1,4}\??\s*(?:BCE?)?)?|-\s*\d{1,4}|\d{1,4}\s*-)\s*$")
AUTHOR_ROLE = re.compile(r"\s*\[[^\]]*\]\s*")
BIRTH = re.compile(r",\s*(\d{3,4})\??\s*-")


def clean_author(raw: str) -> str:
    """'Austen, Jane, 1775-1817 [Editor]' -> 'Austen, Jane'"""
    name = AUTHOR_ROLE.sub(" ", raw).strip()
    name = AUTHOR_DATES.sub("", name).strip().rstrip(",")
    return name


def era_tag(authors: list[str]) -> str | None:
    for a in authors:
        m = BIRTH.search(a)
        if m:
            year = int(m.group(1)) + 30  # roughly when they were writing
            return f"e:{(year // 100) * 100}"
    return None


def split(value: str) -> list[str]:
    return [p.strip() for p in (value or "").split(";") if p.strip()]


def read_csv(path: Path, languages: set[str] | None) -> list[dict]:
    opener = gzip.open if path.suffix == ".gz" else open
    books = []
    with opener(path, "rt", encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            if row.get("Type") != "Text":
                continue
            langs = split(row.get("Language", "").replace(",", ";"))
            lang = langs[0] if langs else ""
            if languages and lang not in languages:
                continue
            authors_raw = split(row.get("Authors", ""))
            authors = [clean_author(a) for a in authors_raw if clean_author(a)]
            subjects = split(row.get("Subjects", ""))
            shelves = split(row.get("Bookshelves", ""))
            title = " ".join((row.get("Title") or "").split())
            if not title:
                continue
            tags: list[str] = []
            tags += [f"a:{a}" for a in authors]
            for s in subjects:
                tags.append(f"s:{s}")
                head = s.split(" -- ")[0].strip()
                if head and head != s:
                    tags.append(f"s:{head}")
            tags += [f"b:{b}" for b in shelves]
            if lang:
                tags.append(f"l:{lang}")
            e = era_tag(authors_raw)
            if e:
                tags.append(e)
            books.append(
                {
                    "id": int(row["Text#"]),
                    "title": title,
                    "authors": "|".join(authors_raw),
                    "language": lang,
                    "issued": row.get("Issued", ""),
                    "subjects": "|".join(subjects),
                    "shelves": "|".join(shelves),
                    "tags": list(dict.fromkeys(tags)),
                }
            )
    log(f"Read {len(books)} text records from {path.name}")
    return books


# ---------- popularity ----------

DOWNLOADS = re.compile(rb"<pgterms:downloads[^>]*>(\d+)</pgterms:downloads>")
RDF_NAME = re.compile(r"pg(\d+)\.rdf$")


def read_rdf_downloads(path: Path) -> dict[int, int]:
    counts: dict[int, int] = {}
    with tarfile.open(path, "r|*") as tar:
        for member in tar:
            m = RDF_NAME.search(member.name)
            if not m or not member.isfile():
                continue
            f = tar.extractfile(member)
            if f is None:
                continue
            d = DOWNLOADS.search(f.read())
            if d:
                counts[int(m.group(1))] = int(d.group(1))
    log(f"Read download counts for {len(counts)} books")
    return counts


def read_downloads_tsv(path: Path) -> dict[int, int]:
    counts = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            book_id, n = line.split("\t")[:2]
            counts[int(book_id)] = int(n)
    return counts


def read_previous(path: Path) -> dict[int, int]:
    try:
        con = sqlite3.connect(f"file:{path}?mode=ro", uri=True)
        rows = con.execute("SELECT id, downloads FROM book").fetchall()
        con.close()
        return dict(rows)
    except sqlite3.Error as e:
        log(f"Could not read previous catalog ({e}); trending falls back to popularity")
        return {}


# ---------- LibriVox ----------

PG_ID = re.compile(r"gutenberg\.org/(?:etext|ebooks|files)/(\d+)")
LIBRIVOX_FIELDS = "{id,title,authors,url_text_source,url_librivox,url_rss,url_zip_file,totaltimesecs,language,genres}"


def fetch_librivox(page_size: int = 500, pause: float = 1.0) -> list[dict]:
    """The API answers 400 Bad Request for pages of 1000, so keep pages at 500."""
    out: list[dict] = []
    offset = 0
    while True:
        query = urllib.parse.urlencode(
            {"format": "json", "extended": 1, "limit": page_size, "offset": offset, "fields": LIBRIVOX_FIELDS}
        )
        url = f"{LIBRIVOX_URL}?{query}"
        log(f"LibriVox offset {offset}")
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                data = json.load(resp)
        except urllib.error.HTTPError as e:
            if e.code == 404:  # LibriVox answers 404 past the last page
                break
            raise
        books = data.get("books") or []
        if not books:
            break
        out += books
        offset += page_size
        time.sleep(pause)  # be gentle: this runs once a week
    log(f"Fetched {len(out)} LibriVox records")
    return out


def audiobook_rows(records: list[dict]) -> list[dict]:
    rows = []
    for r in records:
        m = PG_ID.search(r.get("url_text_source") or "")
        authors = ", ".join(
            " ".join(p for p in (a.get("first_name"), a.get("last_name")) if p) for a in (r.get("authors") or [])
        )
        rows.append(
            {
                "id": int(r["id"]),
                "title": (r.get("title") or "").strip(),
                "authors": authors,
                "gutenberg_id": int(m.group(1)) if m else None,
                "url_librivox": r.get("url_librivox") or f"https://librivox.org/{r['id']}",
                "url_rss": r.get("url_rss"),
                "url_zip": r.get("url_zip_file"),
                "total_seconds": int(r.get("totaltimesecs") or 0),
                "language": r.get("language") or "",
                "genres": "|".join(g.get("name", "") for g in (r.get("genres") or []) if g.get("name")),
            }
        )
    return rows


# ---------- output ----------

DDL = """
CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE book(
  id INTEGER PRIMARY KEY,
  title TEXT NOT NULL,
  authors TEXT,
  language TEXT,
  issued TEXT,
  subjects TEXT,
  shelves TEXT,
  tags TEXT,
  downloads INTEGER NOT NULL DEFAULT 0,
  trend REAL NOT NULL DEFAULT 0,
  has_audio INTEGER NOT NULL DEFAULT 0
);
-- Each tag name is stored once; book_tag is keyed for "books with tag X", the only lookup the
-- app makes. Storing the names on every row (schema 1) took over half the file.
CREATE TABLE tag(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, book_count INTEGER NOT NULL);
CREATE TABLE book_tag(
  tag_id INTEGER NOT NULL,
  book_id INTEGER NOT NULL,
  PRIMARY KEY (tag_id, book_id)
) WITHOUT ROWID;
CREATE TABLE audiobook(
  id INTEGER PRIMARY KEY,
  title TEXT NOT NULL,
  authors TEXT,
  gutenberg_id INTEGER,
  url_librivox TEXT NOT NULL,
  url_rss TEXT,
  url_zip TEXT,
  total_seconds INTEGER NOT NULL DEFAULT 0,
  language TEXT,
  genres TEXT
);
CREATE VIRTUAL TABLE book_fts USING fts4(content="book", title, authors, subjects, tokenize=unicode61);
"""


def write(out: Path, books: list[dict], downloads: dict[int, int], previous: dict[int, int], audio: list[dict]) -> None:
    tmp = out.with_suffix(".tmp")
    tmp.unlink(missing_ok=True)
    con = sqlite3.connect(tmp)
    con.executescript(DDL)

    by_gid: dict[int, list[dict]] = {}
    for a in audio:
        if a["gutenberg_id"]:
            by_gid.setdefault(a["gutenberg_id"], []).append(a)

    book_rows, tag_rows = [], []
    for b in books:
        n = downloads.get(b["id"], 0)
        before = previous.get(b["id"])
        trend = 0.0
        if before is not None and n >= 100:
            trend = round((n - before) / max(before, 50), 4)
        tags = list(b["tags"])
        recordings = by_gid.get(b["id"], [])
        for rec in recordings:
            tags += [f"g:{g}" for g in rec["genres"].split("|") if g]
        tags = list(dict.fromkeys(tags))
        book_rows.append(
            (b["id"], b["title"], b["authors"], b["language"], b["issued"], b["subjects"], b["shelves"],
             "|".join(tags), n, trend, 1 if recordings else 0)
        )
        tag_rows += [(t, b["id"]) for t in tags]

    con.executemany("INSERT INTO book VALUES (?,?,?,?,?,?,?,?,?,?,?)", book_rows)
    counts: dict[str, int] = {}
    for t, _ in tag_rows:
        counts[t] = counts.get(t, 0) + 1
    tag_ids = {name: i for i, name in enumerate(sorted(counts), start=1)}
    con.executemany("INSERT INTO tag VALUES (?,?,?)", [(i, name, counts[name]) for name, i in tag_ids.items()])
    con.executemany("INSERT INTO book_tag VALUES (?,?)", sorted({(tag_ids[t], book_id) for t, book_id in tag_rows}))
    known = {b["id"] for b in books}
    con.executemany(
        "INSERT INTO audiobook VALUES (:id,:title,:authors,:gutenberg_id,:url_librivox,:url_rss,:url_zip,:total_seconds,:language,:genres)",
        [a for a in audio if a["gutenberg_id"] in known],
    )
    con.execute("CREATE INDEX book_downloads ON book(downloads DESC)")
    con.execute("CREATE INDEX audiobook_gid ON audiobook(gutenberg_id)")
    con.execute("INSERT INTO book_fts(book_fts) VALUES('rebuild')")

    now = dt.datetime.now(dt.timezone.utc)
    meta = {
        "schema": SCHEMA,
        "version": now.strftime("%Y%m%d%H%M"),
        "built_at": now.isoformat(timespec="seconds"),
        "books": str(len(book_rows)),
        "audiobooks": str(sum(1 for a in audio if a["gutenberg_id"] in known)),
        "sources": "Project Gutenberg offline catalog; LibriVox API",
    }
    con.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    con.commit()
    con.execute("VACUUM")
    con.close()
    tmp.replace(out)
    log(f"Wrote {out} ({out.stat().st_size / 1e6:.1f} MB): {meta['books']} books, {meta['audiobooks']} audiobooks")


def main() -> None:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--fetch", action="store_true", help="download the Gutenberg CSV and RDF archive")
    p.add_argument("--csv", type=Path, help="pg_catalog.csv or .csv.gz")
    p.add_argument("--rdf", type=Path, help="rdf-files.tar.bz2, for download counts")
    p.add_argument("--downloads", type=Path, help="TSV of 'id<TAB>downloads' instead of --rdf")
    p.add_argument("--librivox", action="store_true", help="fetch audiobooks from the LibriVox API")
    p.add_argument("--librivox-json", type=Path, help="saved LibriVox API records instead of --librivox")
    p.add_argument("--previous", type=Path, help="last week's catalog, to compute Trending")
    p.add_argument("--languages", help="comma-separated language codes to keep (default: all)")
    p.add_argument("--cache", type=Path, default=Path("tools/catalog/.cache"))
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--gzip", action="store_true", help="also write OUT.gz for publishing")
    args = p.parse_args()

    args.cache.mkdir(parents=True, exist_ok=True)
    if args.fetch:
        args.csv = args.csv or fetch(PG_CSV_URL, args.cache / "pg_catalog.csv.gz")
        if not args.downloads:
            args.rdf = args.rdf or fetch(PG_RDF_URL, args.cache / "rdf-files.tar.bz2")
    if not args.csv:
        p.error("give --csv or --fetch")

    languages = set(args.languages.split(",")) if args.languages else None
    books = read_csv(args.csv, languages)
    downloads = (
        read_rdf_downloads(args.rdf) if args.rdf else read_downloads_tsv(args.downloads) if args.downloads else {}
    )
    previous = read_previous(args.previous) if args.previous and args.previous.exists() else {}

    records: list[dict] = []
    if args.librivox_json:
        records = json.loads(args.librivox_json.read_text(encoding="utf-8"))
    elif args.librivox:
        records = fetch_librivox()
    audio = audiobook_rows(records)

    args.out.parent.mkdir(parents=True, exist_ok=True)
    write(args.out, books, downloads, previous, audio)
    if args.gzip:
        with open(args.out, "rb") as src, gzip.open(str(args.out) + ".gz", "wb", compresslevel=9) as dst:
            shutil.copyfileobj(src, dst)
        log(f"Wrote {args.out}.gz")


if __name__ == "__main__":
    main()
