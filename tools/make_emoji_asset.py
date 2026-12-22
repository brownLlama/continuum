"""Builds app/src/main/assets/emoji.tsv, the emoji panel's groups, from Unicode's emoji-test.txt.

    python3 tools/make_emoji_asset.py

(emoji_keywords.tsv and emoji_keywords_de.tsv, the emoji offered for words, were picked from CLDR's names partly by hand and
are kept as they are.)
"""
import re

import common

# The panel's tab for each of Unicode's groups, in the panel's order. Skin tones are chosen by a long press in the app.
GROUPS = [
    ("smileys", ["Smileys & Emotion", "People & Body"]), ("nature", ["Animals & Nature"]), ("food", ["Food & Drink"]),
    ("activities", ["Activities"]), ("travel", ["Travel & Places"]), ("objects", ["Objects"]), ("symbols", ["Symbols"]),
    ("flags", ["Flags"]),
]
HEADER = """# Emoji groups from Unicode emoji-test.txt (Emoji 16.0), Copyright © 1991-2026 Unicode, Inc.
# Unicode License V3; the full copyright and permission notice is in THIRD_PARTY_NOTICES.md.
"""


def main():
    text = common.fetch(common.EMOJI_TEST, "emoji-test.txt").read_text(encoding="utf-8")
    groups, now = {}, None
    for line in text.splitlines():
        if line.startswith("# group: "):
            now = groups.setdefault(line[len("# group: "):], [])
        elif "; fully-qualified" in line:
            now.append("".join(chr(int(c, 16)) for c in line.split(";")[0].split()))
    skin = re.compile("[\U0001F3FB-\U0001F3FF]")
    lines = [name + "\t" + " ".join(e for g in theirs for e in groups[g] if not skin.search(e)) for name, theirs in GROUPS]
    (common.ASSETS / "emoji.tsv").write_text(HEADER + "\n".join(lines) + "\n", encoding="utf-8")
    print({name: line.count(" ") + 1 for (name, _), line in zip(GROUPS, lines)})


if __name__ == "__main__":
    main()
