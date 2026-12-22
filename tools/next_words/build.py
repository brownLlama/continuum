"""Builds app/src/main/assets/next_words.tsv and next_words_de.tsv: how much likelier a word is after the one before.

    python3 tools/next_words/build.py [en|de] [--out DIR]

Blends two sources, more of the second the more it knows about a word:
- Google Books word pairs, as made for the first version of the files (kept in git, see BOOKS);
- pairs counted in Tatoeba's everyday sentences.
Run tools/words/build.py first: only words of the app's lists are used. Then run build_triples.py.
"""
import argparse
import collections
import math
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import common

START = "<s>"
OUT = {"en": "next_words.tsv", "de": "next_words_de.tsv"}
# The commits whose files hold the Google Books rows alone.
BOOKS = {"en": "5bdcd10", "de": "e0e586e"}

# Tatoeba's share of a word's row is MOST * n / (n + HALF), with n pairs counted for the word.
MOST, HALF = 0.9, 250
# A word needs this many pairs for a row from Tatoeba alone, and a pair this many uses to be listed.
MIN_ROW, MIN_PAIR = 20, 3
MAX_NEXT = 48
# Taken off every pair's count: what was seen three times by chance would otherwise look too sure.
DISCOUNT = 0.5
# A word this often written with a capital in English sentences is a name (or Monday, French): Tatoeba is full of them.
NAME_SHARE, NAME_USES = 0.95, 20


def read_rows(text):
    """A next-word file: previous word -> (ln backoff, {next word: ln lift})."""
    out = {}
    for line in text.splitlines():
        if line and not line.startswith("#"):
            prev, backoff, rest = line.split("\t")
            f = rest.split(" ")
            out[prev] = float(backoff), {f[i]: float(f[i + 1]) for i in range(0, len(f), 2)}
    return out


def tokens(sentence):
    """The sentence's words as (key, starts a sentence, written with a capital)."""
    start = True
    for w in sentence.replace("’", "'").split():
        k = common.key(w)
        if not k:
            continue
        yield k, start, w.lstrip("\"„“'(«»¿¡")[:1].isupper()
        start = w.rstrip("\"”“»«')")[-1:] in (".", "!", "?")


def names():
    """Words that are names, from the English sentences (in German every noun has a capital)."""
    seen, capital = collections.Counter(), collections.Counter()
    for s in common.tatoeba("en"):
        for k, start, upper in tokens(s):
            if not start:
                seen[k] += 1
                capital[k] += upper
    found = {k for k, n in seen.items() if n >= NAME_USES and capital[k] >= NAME_SHARE * n}
    # Always written with a capital, but no names.
    found -= {"i", "im", "ill", "id", "ive", "ok", "tv"}
    # "Toms Haus": German has no apostrophe there. Not "bills" or "marks", which are words of their own.
    return found | {k + "s" for k in found if capital[k + "s"] >= 0.5 * seen[k + "s"]}


def everyday(lang, known):
    """Tatoeba's words and word pairs, of [known] words."""
    single, pairs = collections.Counter(), collections.defaultdict(collections.Counter)
    for s in common.tatoeba(lang):
        prev = None
        for k, start, _ in tokens(s):
            if start:
                prev = START
            if k not in known:
                prev = None
                continue
            single[k] += 1
            if prev:
                pairs[prev][k] += 1
            prev = k
    return single, pairs


def blend(books, single, pairs, left_out):
    total = sum(single.values())
    out = {}
    for prev in books.keys() | {p for p, c in pairs.items() if sum(c.values()) >= MIN_ROW}:
        # Of the names, only the ones the books know get a row: few people know a Tom, a Mary and a Boston.
        if prev in left_out and prev not in books:
            continue
        book_backoff, book = books.get(prev, (0.0, {}))
        counted = pairs.get(prev, {})
        n = sum(counted.values())
        # Without a row from the books the other side is "no likelier than usual".
        w = MOST * n / (n + HALF)
        lifts = {}
        for k in book.keys() | {k for k, c in counted.items() if c >= MIN_PAIR}:
            if k in left_out or k == prev and k not in book:
                continue
            here = max(0.0, counted.get(k, 0) - DISCOUNT) / n / (single[k] / total) if n and single[k] else 0.0
            lift = (1 - w) * math.exp(book.get(k, book_backoff)) + w * here
            # Listed only if it is likelier here than elsewhere.
            if lift > 1:
                lifts[k] = lift
        # The likeliest: how common the word is in everyday sentences, times the lift.
        best = sorted(lifts, key=lambda k: (-lifts[k] * (single[k] + 0.5), k))[:MAX_NEXT]
        if not best:
            continue
        # What is left for all the other words, against their usual share, blended the same way.
        rest = 0.0
        if n:
            here = sum(max(0.0, counted.get(k, 0) - DISCOUNT) for k in best) / n
            rest = max(0.02, 1 - here) / (1 - sum(single[k] for k in best) / total)
        backoff = min(0.0, math.log((1 - w) * math.exp(book_backoff) + w * rest))
        out[prev] = backoff, [(k, math.log(lifts[k])) for k in best]
    return out


HEADER = """# Next words: how much likelier a word is after the word before it. Built by tools/next_words/build.py.
# Blended from Google Books Ngram Corpus ({books}, 2020 version, counts from 1970 on), CC BY 3.0
# (https://creativecommons.org/licenses/by/3.0/), and Tatoeba sentences (https://tatoeba.org),
# CC BY 2.0 FR (https://creativecommons.org/licenses/by/2.0/fr/). See THIRD_PARTY_NOTICES.md.
"""


def main():
    args = argparse.ArgumentParser()
    args.add_argument("lang", nargs="*", default=["en", "de"])
    args.add_argument("--out", type=pathlib.Path, default=common.ASSETS)
    args = args.parse_args()
    left_out = names()
    for lang in args.lang:
        known = common.known_words(lang)
        books = {}
        for p, (b, r) in read_rows(common.from_git(BOOKS[lang], OUT[lang])).items():
            if p == START or p in known:
                books[p] = b, {k: v for k, v in r.items() if k in known}
        rows = blend(books, *everyday(lang, known), left_out)
        lines = [f"{p}\t{b:.2f}\t" + " ".join(f"{k} {v:.2f}" for k, v in r) for p, (b, r) in sorted(rows.items())]
        head = HEADER.format(books={"en": "English Fiction", "de": "German"}[lang])
        (args.out / OUT[lang]).write_text(head + "\n".join(lines) + "\n", encoding="utf-8")
        print(f"{lang}: {len(rows)} words with {sum(len(r) for _, r in rows.values())} next words")


if __name__ == "__main__":
    main()
