#!/usr/bin/env python3
"""Packs Piper voices for Folio's Read Aloud into zip files for a GitHub release.

Folio downloads a voice as two zips: the voice itself (model.onnx, tokens.txt, MODEL_CARD) and,
once, the eSpeak NG data every Piper voice needs to turn words into sounds. Each zip holds its
files directly, with no folder inside; Folio unpacks it into a folder named after the zip. The zips are built
from the voice archives the sherpa-onnx project publishes:

    https://github.com/k2-fsa/sherpa-onnx/releases/tag/tts-models

Usage:
    tar -xjf vits-piper-en_US-ljspeech-medium-int8.tar.bz2
    python3 tools/voices/pack_voices.py --out out vits-piper-en_US-ljspeech-medium-int8 [more...]

It prints each zip's size and SHA-256 for FolioVoices.kt. Timestamps are fixed, so packing the
same input twice gives the same zip. eSpeak NG's data is GPL-3.0-or-later, so the repository's
LICENSE goes into that zip with it.
"""
import argparse
import hashlib
import pathlib
import sys
import zipfile

EPOCH = (2026, 1, 1, 0, 0, 0)
ROOT = pathlib.Path(__file__).resolve().parents[2]


def add(zf: zipfile.ZipFile, name: str, data: bytes) -> None:
    info = zipfile.ZipInfo(name, EPOCH)
    info.compress_type = zipfile.ZIP_DEFLATED
    info.external_attr = 0o644 << 16
    zf.writestr(info, data, compresslevel=9)


def report(path: pathlib.Path) -> None:
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    print(f"{path.name}\t{path.stat().st_size}\t{digest}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", required=True, type=pathlib.Path)
    parser.add_argument("voices", nargs="+", type=pathlib.Path)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)

    espeak = None
    for folder in args.voices:
        models = sorted(folder.glob("*.onnx"))
        if len(models) != 1:
            print(f"{folder}: expected one .onnx file, found {len(models)}", file=sys.stderr)
            return 1
        voice_id = models[0].stem  # en_US-ljspeech-medium
        target = args.out / f"{voice_id}.zip"
        with zipfile.ZipFile(target, "w") as zf:
            add(zf, "model.onnx", models[0].read_bytes())
            add(zf, "tokens.txt", (folder / "tokens.txt").read_bytes())
            add(zf, "MODEL_CARD", (folder / "MODEL_CARD").read_bytes())
        report(target)
        espeak = espeak or folder / "espeak-ng-data"

    target = args.out / "espeak-ng-data.zip"
    with zipfile.ZipFile(target, "w") as zf:
        add(zf, "COPYING", (ROOT / "LICENSE").read_bytes())
        for path in sorted(p for p in espeak.rglob("*") if p.is_file()):
            add(zf, path.relative_to(espeak).as_posix(), path.read_bytes())
    report(target)
    return 0


if __name__ == "__main__":
    sys.exit(main())
