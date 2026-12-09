#!/usr/bin/env python3
"""Regenerate android/src/main/java/com/novaboard/ime/emoji/EmojiData.kt
from the official Unicode emoji-test.txt for a given emoji version.

Usage:
    scripts/generate-emoji-data.py [--version 16.0] [--input emoji-test.txt]

Without --input the file is downloaded from
https://www.unicode.org/Public/emoji/<version>/emoji-test.txt .

Inclusion rules (verified to reproduce the shipped dataset exactly):
  * keep every entry except `component` ones (the skin tones / hair
    styles themselves) and except sequences that contain a Fitzpatrick
    skin-tone modifier — those collapse onto their base entry;
  * an entry gets supportsTone=true when stripping the modifiers from
    some entry in the file yields exactly its sequence (the panel then
    offers the variants through a long-press instead of separate cells);
  * names and order come straight from emoji-test.txt, groups map to
    EmojiCategory in file order.

After regenerating, run `./gradlew :android:spotlessApply` so ktfmt puts
the long entries into their canonical wrapped form.
"""
import argparse
import re
import sys
import urllib.request
from pathlib import Path

TONES = {0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF}

GROUP_TO_CATEGORY = {
    "Smileys & Emotion": "SMILEYS",
    "People & Body": "PEOPLE",
    "Animals & Nature": "NATURE",
    "Food & Drink": "FOOD",
    "Travel & Places": "TRAVEL",
    "Activities": "ACTIVITIES",
    "Objects": "OBJECTS",
    "Symbols": "SYMBOLS",
    "Flags": "FLAGS",
}

ENTRY_RE = re.compile(
    r"^([0-9A-F ]+);\s*([\w-]+)\s*#\s*\S+\s+E[\d.]+\s+(.*)$")

HEAD = '''package com.novaboard.ime.emoji

/** Emoji dataset generated from Unicode {version} emoji-test.txt (official, public data). */
enum class EmojiCategory(val key: String, val label: String, val icon: String) {
    SMILEYS("smileys", "Smileys & Emotion", "\\uD83D\\uDE00"),
    PEOPLE("people", "People & Body", "\\uD83D\\uDC4B"),
    NATURE("nature", "Animals & Nature", "\\uD83D\\uDC31"),
    FOOD("food", "Food & Drink", "\\uD83C\\uDF54"),
    TRAVEL("travel", "Travel & Places", "\\uD83D\\uDE97"),
    ACTIVITIES("activities", "Activities", "\\u26BD"),
    OBJECTS("objects", "Objects", "\\uD83D\\uDCA1"),
    SYMBOLS("symbols", "Symbols", "\\u2764\\uFE0F"),
    FLAGS("flags", "Flags", "\\uD83D\\uDEA9");

    companion object {
        val DISPLAY_ORDER =
            listOf(SMILEYS, PEOPLE, NATURE, FOOD, TRAVEL, ACTIVITIES, OBJECTS, SYMBOLS, FLAGS)
    }
}

data class EmojiItem(
    val emoji: String,
    val name: String,
    val category: EmojiCategory,
    val supportsTone: Boolean,
)

val SKIN_TONES =
    listOf("\\uD83C\\uDFFB", "\\uD83C\\uDFFC", "\\uD83C\\uDFFD", "\\uD83C\\uDFFE", "\\uD83C\\uDFFF")

/**
 * Compose [base] with a Fitzpatrick skin tone (0..4), inserting the modifier after the first code
 * point.
 */
fun withSkinTone(base: String, toneIndex: Int): String {
    if (toneIndex < 0 || toneIndex >= SKIN_TONES.size) return base
    val tone = SKIN_TONES[toneIndex]
    val cp = base.codePointAt(0)
    val len = Character.charCount(cp)
    return base.substring(0, len) + tone + base.substring(len)
}

private val _items =
    listOf(
'''

TAIL = '''    )

val EMOJI_ITEMS: List<EmojiItem> = _items
val EMOJI_BY_CATEGORY: Map<EmojiCategory, List<EmojiItem>> = _items.groupBy { it.category }
'''


def parse_test_file(text):
    entries = []
    group = None
    for line in text.splitlines():
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            continue
        m = ENTRY_RE.match(line)
        if m:
            cps = tuple(int(x, 16) for x in m.group(1).split())
            entries.append((cps, m.group(2), m.group(3).strip(), group))
    return entries


def kotlin_escape(cps):
    out = []
    for cp in cps:
        if cp <= 0xFFFF:
            out.append(f"\\u{cp:04X}")
        else:
            v = cp - 0x10000
            out.append(f"\\u{0xD800 + (v >> 10):04X}\\u{0xDC00 + (v & 0x3FF):04X}")
    return "".join(out)


def kotlin_string(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--version", default="16.0", help="emoji version (default 16.0)")
    ap.add_argument("--input", help="local emoji-test.txt instead of downloading")
    ap.add_argument("--output", help="output path (default: the repo's EmojiData.kt)")
    args = ap.parse_args()

    if args.input:
        text = Path(args.input).read_text(encoding="utf-8")
    else:
        url = f"https://www.unicode.org/Public/emoji/{args.version}/emoji-test.txt"
        print(f"downloading {url}", file=sys.stderr)
        with urllib.request.urlopen(url) as resp:
            text = resp.read().decode("utf-8")

    entries = parse_test_file(text)
    if not entries:
        sys.exit("no entries parsed — wrong file?")

    def has_tone(cps):
        return any(cp in TONES for cp in cps)

    tone_bases = {
        tuple(cp for cp in cps if cp not in TONES)
        for cps, *_ in entries if has_tone(cps)
    }

    items = []
    for cps, status, name, group in entries:
        if status == "component" or has_tone(cps):
            continue
        category = GROUP_TO_CATEGORY[group]
        tone = "true" if cps in tone_bases else "false"
        items.append(
            f'        EmojiItem("{kotlin_escape(cps)}", '
            f"{kotlin_string(name)}, EmojiCategory.{category}, {tone}),")

    output = HEAD.replace("{version}", args.version) + "\n".join(items) + "\n" + TAIL
    out_path = Path(args.output) if args.output else (
        Path(__file__).resolve().parent.parent
        / "android/src/main/java/com/novaboard/ime/emoji/EmojiData.kt")
    out_path.write_text(output, encoding="utf-8")
    tone_count = sum(1 for i in items if i.endswith("true),"))
    print(f"wrote {out_path}: {len(items)} items, {tone_count} with skin tones")


if __name__ == "__main__":
    main()
