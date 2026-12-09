#!/usr/bin/env python3
"""Generate NovaBoard's per-language bigram (next-word) tables.

Sources: the AOSP-format `.combined` wordlists in Helium314's
aosp-dictionaries repository (https://codeberg.org/Helium314/aosp-dictionaries):

  * English (US): wordlists/main_en_US.combined — via OpenBoard v1.4.5's
    en_wordlist.combined (AOSP English dictionary, Apache-2.0).
  * Indonesian: wordlists/main_id__experimental.combined — built from the
    Leipzig Corpora Collection (https://wortschatz.uni-leipzig.de),
    CC BY 4.0. See assets/dict/ATTRIBUTION.txt.

In the combined format each `word=` entry is followed by up to three
`bigram=` lines whose f=1,2,3 values are likelihood ranks (most likely
first) — this script preserves that order.

A bigram is kept only when both words are members of the matching
unigram pack (assets/dict/<code>.txt, see generate-dictionaries.py), so
predictions never suggest words the unigram engine doesn't know. To
bound the APK size only the most frequent previous-words are kept
(--max-prev); lines are emitted in descending pack-frequency order of
the previous word.

Usage:
    python3 scripts/generate-bigrams.py \
        --en-combined ~/aosp-dict/main_en_US.combined \
        --id-combined ~/aosp-dict/main_id__experimental.combined \
        [--output-dir DIR] [--max-prev 6000]

Outputs assets/dict/<code>_bigrams.txt, one line per previous word:
    prev<TAB>next1,next2,next3
"""

import argparse
import sys
from pathlib import Path

MAX_NEXT = 3


def load_pack(path: Path) -> dict[str, int]:
    pack: dict[str, int] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        word, _, freq = line.rpartition(" ")
        pack[word] = int(freq)
    return pack


def parse_combined(path: Path):
    """Yield (word, [next words in likelihood order]) from a .combined file."""
    current: str | None = None
    nexts: list[str] = []
    for raw in path.read_text(encoding="utf-8", errors="replace").splitlines():
        if raw.startswith(" word="):
            if current is not None:
                yield current, nexts
            current = raw[len(" word="):].split(",", 1)[0]
            nexts = []
        elif raw.startswith("  bigram=") and current is not None:
            nexts.append(raw[len("  bigram="):].split(",", 1)[0])
    if current is not None:
        yield current, nexts


def build(code: str, combined: Path, pack: dict[str, int], max_prev: int) -> list[str]:
    entries: list[tuple[int, str, list[str]]] = []
    for prev, nexts in parse_combined(combined):
        freq = pack.get(prev)
        if freq is None:
            continue
        kept: list[str] = []
        for nxt in nexts:
            if nxt != prev and nxt in pack and nxt not in kept:
                kept.append(nxt)
            if len(kept) >= MAX_NEXT:
                break
        if kept:
            entries.append((freq, prev, kept))
    entries.sort(key=lambda e: (-e[0], e[1]))
    lines = [
        f"{prev}\t{','.join(kept)}" for _, prev, kept in entries[:max_prev]
    ]
    print(f"{code}: {len(lines)} previous words kept (max {max_prev})")
    return lines


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--en-combined", type=Path, required=True)
    parser.add_argument("--id-combined", type=Path, required=True)
    parser.add_argument(
        "--assets-dir",
        type=Path,
        default=Path(__file__).resolve().parent.parent
        / "android/src/main/assets/dict",
    )
    parser.add_argument("--max-prev", type=int, default=6000)
    args = parser.parse_args()

    combined = {"en": args.en_combined, "id": args.id_combined}
    for code, path in combined.items():
        pack = load_pack(args.assets_dir / f"{code}.txt")
        lines = build(code, path, pack, args.max_prev)
        out = args.assets_dir / f"{code}_bigrams.txt"
        out.write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"wrote {out} ({out.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
