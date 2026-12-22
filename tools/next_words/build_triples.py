"""Builds app/src/main/assets/next_words3.tsv and next_words3_de.tsv: next words after two words in a row.

    python3 tools/next_words/build_triples.py [en|de] [--out DIR]

From Tatoeba's sentences: how much likelier a word is after both words than after the last one alone.
Run tools/words/build.py first: only words of the app's lists are used.
"""
import argparse
import collections
import math
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import common
from build import START, names, tokens

OUT = {"en": "next_words3.tsv", "de": "next_words3_de.tsv"}
# Two words need this many next words counted for a row, and a next word this many uses to be listed.
MIN_ROW, MIN_NEXT = 12, 3
# Taken off every count, as in build.py.
DISCOUNT = 0.5
# ln of how much likelier a next word must be to be worth listing.
WORTH = 0.25
MAX_NEXT = 12


def count(lang, known, left_out):
    pairs = collections.defaultdict(collections.Counter)
    triples = collections.defaultdict(collections.Counter)
    for s in common.tatoeba(lang):
        before = prev = None
        for k, start, _ in tokens(s):
            if start:
                before, prev = None, START
            if k not in known or k in left_out:
                before = prev = None
                continue
            if prev:
                pairs[prev][k] += 1
                if before:
                    triples[before, prev][k] += 1
            before, prev = prev, k
    return pairs, triples


def build(pairs, triples):
    out = {}
    for (w1, w2), next_words in triples.items():
        n = sum(next_words.values())
        if n < MIN_ROW:
            continue
        after = pairs[w2]
        m = sum(after.values())
        ratios = {}
        for k, c in next_words.items():
            if c >= MIN_NEXT:
                ratio = (c - DISCOUNT) / n / (after[k] / m)
                if math.log(ratio) >= WORTH:
                    ratios[k] = ratio
        best = sorted(ratios, key=lambda k: (-next_words[k], k))[:MAX_NEXT]
        if not best:
            continue
        # What is left for all the other words, against their share after the last word alone.
        both, alone = sum(next_words[k] - DISCOUNT for k in best) / n, sum(after[k] for k in best) / m
        rest = max(0.05, 1 - both) / max(0.05, 1 - alone)
        out[f"{w1} {w2}"] = math.log(rest), [(k, math.log(ratios[k])) for k in best]
    return out


HEADER = """# Next words after two words: how much likelier a word is after both than after the last alone.
# Built by tools/next_words/build_triples.py from Tatoeba sentences (https://tatoeba.org), by the Tatoeba contributors,
# CC BY 2.0 FR (https://creativecommons.org/licenses/by/2.0/fr/). See THIRD_PARTY_NOTICES.md.
# Row: w1 w2<TAB>backoff<TAB>next ln(ratio) ...
"""


def main():
    args = argparse.ArgumentParser()
    args.add_argument("lang", nargs="*", default=["en", "de"])
    args.add_argument("--out", type=pathlib.Path, default=common.ASSETS)
    args = args.parse_args()
    left_out = names()
    for lang in args.lang:
        known = common.known_words(lang)
        rows = build(*count(lang, known, left_out))
        lines = [f"{p}\t{b:.2f}\t" + " ".join(f"{k} {v:.2f}" for k, v in r) for p, (b, r) in sorted(rows.items())]
        (args.out / OUT[lang]).write_text(HEADER + "\n".join(lines) + "\n", encoding="utf-8")
        print(f"{lang}: {len(rows)} word pairs with {sum(len(r) for _, r in rows.values())} next words")


if __name__ == "__main__":
    main()
