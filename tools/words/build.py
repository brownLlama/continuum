"""Builds app/src/main/assets/words.txt (English) and words_de.txt (German).

    python3 tools/words/build.py [en|de] [--dry-run]

1. The top 45,000 of hermitdave/FrequencyWords (film subtitles, 2018): how people talk.
2. In English, without the subtitles' misread words ("lmpossible", "ofhere"): those wordfreq has never seen. (German
   has too many real forms it lacks, like "schummelst".)
3. With the everyday and modern words subtitles lack, from wordfreq (Wikipedia, news, web, Twitter, Reddit; to 2021).
4. With extra_<language>.txt: newer words, brands and chat abbreviations, picked by hand.
"""
import argparse
import collections
import pathlib
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import common
from common import key

HERE = pathlib.Path(__file__).resolve().parent
TOP = 45_000
# How common a word must be in wordfreq to be added (share of all words).
MIN_SHARE = {"en": 5e-7, "de": 1e-6}
# Subtitle words this common are never dropped, whatever wordfreq says.
KEEP_TOP = 5_000
# A word wordfreq has this many times as often as the subtitles is raised to this part of wordfreq's share.
RAISE_FROM, RAISE_TO = 10, 0.25

# Words the keyboard shouldn't offer by itself (they can be typed, and are then learned like any other).
UNWANTED = re.compile(
    r"nigg|fagg|\bfags?\b|kike|tranny|retard|\brap(e[ds]?|ist|ists|ing)\b|porn|xxx|milf|hentai|cumshot|blowjob|gangbang|"
    r"creampie|bukkake|bdsm|dildo|jizz|\bcunts?\b|\bsluts?\b|\bwhores?\b|kanak|neger|vergewaltig|schwuchtel|fotze|hure|"
    r"^https?$|^html?$|^hrsg$|^calif$|^blvd$|^approx$|^inkl$|^abbr$|"
    r"nutte|wichs|titten|muschi|kinderschänd|untermensch|nsfw|sexkontakt|sextreffen|incest|\bpedos?\b"
)

# ---- German spelling and capitals ----------------------------------------------------------------

# wordfreq writes ss for every ß. Where Tatoeba and Global Voices don't show the spelling, these do.
SHARP_S = [
    (r"strass(?!burg)", "straß"), (r"gross", "groß"), (r"iess", "ieß"), (r"(?<![pk])reiss", "reiß"),
    (r"(?<!be)(?<!hin)(?<!nach)(?<!aus)(?<!ver)weiss", "weiß"), (r"heiss", "heiß"), (r"fleiss", "fleiß"),
    (r"(?<!e)beiss", "beiß"), (r"dreissig", "dreißig"), (r"(sch|schm)eiss", r"\1eiß"), (r"schweiss", "schweiß"),
    (r"(?<!w)meissen|(?<!w)meissner", lambda m: m.group().replace("ss", "ß")),
    (r"äusser", "äußer"), (r"(?<![hw])ausser", "außer"), (r"(?<!h)aussen(?!d)", "außen"),
    (r"mässig", "mäßig"), (r"gemäss", "gemäß"), (r"massnahm", "maßnahm"), (r"massst", "maßst"), (r"massgeb", "maßgeb"),
    (r"ausmass", "ausmaß"), (r"stoss", "stoß"), (r"stöss", "stöß"), (r"füss", "füß"), (r"(?<!n)fuss(?!el)", "fuß"),
    (r"süss", "süß"), (r"grüss", "grüß"), (r"gruss", "gruß"), (r"büss", "büß"), (r"bussgeld", "bußgeld"),
    (r"^spass", "spaß"), (r"bloss", "bloß"), (r"blöss", "blöß"), (r"preuss", "preuß"), (r"gröss", "größ"),
    (r"gefäss", "gefäß"), (r"scheuss", "scheuß"), (r"strauss", "strauß"),
]
# Not nouns, though the sentences always have them with a capital ("Hi, Tom!") or don't have them at all.
LOWER = set("""
hi stopp mmm hmm boom bon lmao imho evtl aufl bzgl univ incl inkl quali resp allg insb eigtl exkl zzgl ggf bearb verf stellv
nachm bissl bissi nahles scho iwie griech österr febr moinmoin ohje jain hihi compact inclusive publisher settings mess
nordic escort orth comp badass identitäre identitären kenntlich bergisch gewerbetreibende eindrücklich köpfige
gings sichs fands ehem dipl ziff gesch ausg techn theol psych pers westf rausgehauen googlen vorneherein längerfristig
happy high old know little male day
""".split())
# Names and nouns that sentences also have in lower case, as verbs or in English.
UPPER = set("""
jan nick rick sue emilie finale serien amateur ensemble metro pixel audio updates deadline eingriff korallen platte untreue
arrest tagträume gene guru ration abgaben
""".split())
# What a word that is in no source but wordfreq ends in when it is an adjective, an adverb or a verb.
NO_NOUN = r"(ig|ich|isch|bar|sam|los|haft|weise|mäßig|(ig|lich|isch|bar|sam|los|haft|mäßig|al)(e|en|er|es|em)|igt|ierte?|ieren|klingen)$"
# Misspelled in wordfreq's web pages ("vorraus", "vor allem" as one word): not in the list, so that they are corrected.
TYPOS = set("""
vorallem desweiteren warscheinlich warscheinlichkeit vorraus vorraussetzung nurnoch darüberhinaus ausversehen garnicht
garnichts aufjedenfall jedenfall wiederrum wärend orginal standart entgültig nähmlich ebend desshalb desswegen garkein
garkeine
""".split())
# The first halves of "Forschungs- und Entwicklungskosten".
HALF = re.compile(r"(ungs|tions|schafts|heits|keits|täts|ichts|hochschul|kontroll|wochenend)$")
NOUN_ENDINGS = (
    "ung", "heit", "keit", "schaft", "tion", "tät", "ismus", "nisse",
    # Towns.
    "burg", "stadt", "dorf", "hausen", "berg", "furt", "bruck", "brück",
)
LINKS = ("", "s", "es", "n", "en")


class German:
    """How German words are written: from the sentences of Tatoeba and Global Voices, then from Wiktionary, then by rules."""

    def __init__(self):
        self.seen, self.capital, self.upper, self.chat = (collections.Counter() for _ in range(4))
        spellings, self.forms = (collections.defaultdict(collections.Counter) for _ in range(2))
        letters = re.compile(r"[A-Za-zÄÖÜäöüß]+")
        for everyday, source in ((True, common.tatoeba("de")), (False, common.global_voices("de"))):
            for s in source:
                if s.upper() == s:
                    continue
                at = 0
                for i, m in enumerate(letters.finditer(s)):
                    between, at = s[at:m.start()], m.end()
                    w = m.group()
                    low = w.lower()
                    spellings[low.replace("ß", "ss")][low] += 1
                    # The first word of a sentence, or of a quote, has a capital whatever it is.
                    if i == 0 or re.search(r"[.!?:„\"“»«'‚]", between):
                        continue
                    self.seen[low] += 1
                    self.capital[low] += w[0].isupper()
                    self.forms[low][w] += 1
                    # Abbreviations by everyday sentences only: in the news a "COP" is a climate conference.
                    if everyday:
                        self.chat[low] += 1
                        self.upper[low] += len(w) > 1 and w.isupper()
        self.spelling = {k: v.most_common(1)[0][0] for k, v in spellings.items()}
        self.nouns = {w for w, n in self.seen.items() if n >= 3 and self.capital[w] >= 0.95 * n}
        self.entries = collections.defaultdict(set)
        for t in common.wiktionary_titles():
            self.entries[t.lower()].add(t)
        # Swiss spellings ("Strasse") have entries too, and so have old ones ("Anschluß").
        self.with_sharp = {w.replace("ß", "ss"): w for w in self.entries if "ß" in w}

    def sharp(self, w):
        """[w], written with ss throughout, with its ß."""
        if "ss" not in w:
            return w
        if w in self.spelling:
            return self.spelling[w]
        by_rule = w
        for pattern, to in SHARP_S:
            by_rule = re.sub(pattern, to, by_rule)
        entry = self.with_sharp.get(w)
        # ß is right after two vowels, whatever the word; after one, today's rules decide.
        if entry and (w not in self.entries or re.search("(au|äu|ei|eu|ie)ß", entry)):
            return entry
        return by_rule if by_rule in self.entries or w not in self.entries else w

    def cased(self, w, nouns, known, new):
        """[w] with the capitals it has inside a sentence; [new] words are mostly from the news, so names more often."""
        n = self.seen[w]
        if self.chat[w] >= 3 and 2 <= len(w) <= 5 and self.upper[w] >= 0.95 * self.chat[w]:
            return w.upper()
        if w in LOWER:
            return w
        big = w[0].upper() + w[1:]
        if w in UPPER:
            return big
        capital = self.capital[w] / n if n else 0
        entries = self.entries.get(w, ())
        entry = next(iter(entries)) if len(entries) == 1 else None
        if n >= 3 and capital >= 0.92:
            # As it is written most: "GmbH", but not "COP", which only headlines have.
            form = self.forms[w].most_common(1)[0][0]
            return big if form.isupper() else form
        # Too rare to tell, or seen both ways ("der Passant", and once "passant"): Wiktionary knows, if it has it one way.
        if (n < 3 or capital > 0.3) and entry:
            if entry[1:].islower() or new and len(w) <= 5 and entry.isupper():
                return entry
        if n >= 3:
            return w
        if new and (n and capital == 1 or not entries and not re.search(NO_NOUN, w)):
            return big
        return big if self.is_noun(w, nouns, known) else w

    @staticmethod
    def is_noun(w, nouns, known):
        """Whether [w], too rare to have been seen, is a noun by how it is made."""
        if w.endswith(NOUN_ENDINGS):
            return True
        # A compound is what its last part is: Umsatz + Steuer.
        for i in range(3, len(w) - 3):
            if w[i:] in nouns:
                head = w[:i]
                if any(head.endswith(x) and head[:len(head) - len(x)] in known for x in LINKS):
                    return True
        # A noun's other forms: Klassiker + n, Mozart + s.
        return any(len(w) - len(x) >= 4 and w.endswith(x) and w[:-len(x)] in nouns for x in ("s", "n", "en"))


# ---- the lists -----------------------------------------------------------------------------------

def base(lang):
    """The top of FrequencyWords as the app has always had it: letters only, one-letter words left out (but a, i)."""
    out = {}
    for w, c in common.frequency_words(lang).items():
        good = re.fullmatch(r"[a-z]+", w) if lang == "en" else re.fullmatch(r"[a-zäöüß]+", w)
        if good and (len(w) > 1 or lang == "en" and w in "ai"):
            out[w] = c
            if len(out) == TOP:
                break
    return out


def extras(lang):
    """extra_<lang>.txt: word (as shown) -> how often per million words, or None to ask wordfreq."""
    out = {}
    for line in (HERE / f"extra_{lang}.txt").read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            w, _, n = line.strip().partition(" ")
            out[w] = float(n) * 1e-6 if n else None
    return out


def raise_modern(lang, counts, total):
    """Raises the words films hardly use but everyone else does ("website", "Berlin") part of the way to wordfreq's share."""
    share = common.wordfreq(lang)
    often = {}
    for w, c in counts.items():
        if c > counts.get(often.get(key(w)), 0):
            often[key(w)] = w
    skip = common.contractions() if lang == "en" else set()
    for w, c in list(counts.items()):
        # wordfreq's "im" is mostly "I'm", and a short one ("th", "co") is mostly a piece of something.
        if len(w) < 3 or key(w) in skip or often[key(w)] != w:
            continue
        theirs = share.get(w.replace("ß", "ss"), 0) * total
        if theirs >= RAISE_FROM * c:
            counts[w] = max(c, round(RAISE_TO * theirs))


def build(lang):
    subtitles = base(lang)
    total = sum(subtitles.values())
    share = collections.Counter()
    for w, p in common.wordfreq(lang).items():
        share[key(w)] = max(share[key(w)], p)
    english = collections.Counter()
    if lang == "de":
        for w, p in common.wordfreq("en").items():
            english[key(w)] = max(english[key(w)], p)

    top = set(list(subtitles)[:KEEP_TOP])
    german = German() if lang == "de" else None
    dropped = [w for w in subtitles if (w not in top and key(w) not in share if lang == "en" else re.match(r"ch(ff|white|00)", w))]
    kept = {w: c for w, c in subtitles.items() if w not in set(dropped)}

    # Known typos ("definately") are in wordfreq too; the app has them from misspellings.txt.
    typos = {line.split("\t")[0] for line in (common.ASSETS / "misspellings.txt").read_text(encoding="utf-8").splitlines()}
    have = {key(w) for w in kept}
    pattern = re.compile(r"[a-z]{4,}" if lang == "en" else r"[a-zäöüß]{4,}")
    added = {}
    for w, p in common.wordfreq(lang).items():
        if p < MIN_SHARE[lang] or not pattern.fullmatch(w) or key(w) in have or UNWANTED.search(w):
            continue
        if lang == "en" and w in typos or lang == "de" and w in TYPOS:
            continue
        if german and HALF.search(w) and w not in german.entries and not german.seen[w]:
            continue
        # "koennte" for "könnte".
        if lang == "de" and re.search("[aou]e", w) and re.sub("([aou])e", r"\1", w) in have:
            continue
        # English words in German web pages ("their") are not German; the ones Germans use are much more common.
        if lang == "de" and english[key(w)] > 20 * p and p < 1e-5:
            continue
        # Letters like "aaaaah" and "hahahaha", which nobody needs suggested.
        if re.search(r"(.)\1\1|(..)\2\2", w):
            continue
        if german:
            w = german.sharp(w)
        if key(w) not in have:
            have.add(key(w))
            added[w] = p * total

    raise_modern(lang, kept, total)
    counts = collections.Counter({**kept, **added})
    if german:
        known = {w.lower() for w in counts}
        nouns = {w for w in known if w in german.nouns and len(w) >= 4}
        counts = {german.cased(w, nouns, known, w in added): c for w, c in counts.items()}
    byhand = extras(lang)
    for w, p in byhand.items():
        same = [x for x in counts if key(x) == key(w)] if key(w) in have else []
        n = p if p is not None else share[key(w)]
        if not n:
            raise SystemExit(f"extra_{lang}.txt: wordfreq doesn't know {w}; say how often it is used")
        n = max([n * total] + [counts[x] for x in same])
        for x in same:
            del counts[x]
        counts[w] = n
        have.add(key(w))

    out = sorted(((w, max(1, round(c))) for w, c in counts.items()), key=lambda e: (-e[1], e[0]))
    return out, dropped, added, byhand


HEADER = {
    "en": [
        "# English words and how often they are used. Built by tools/words/build.py; see THIRD_PARTY_NOTICES.md.",
        "# From hermitdave/FrequencyWords en_50k (OpenSubtitles 2018) by Hermit Dave and wordfreq by Robyn Speer.",
        "# CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/).",
    ],
    "de": [
        "# German words and how often they are used. Built by tools/words/build.py; see THIRD_PARTY_NOTICES.md.",
        "# From hermitdave/FrequencyWords de_50k (OpenSubtitles 2018) by Hermit Dave and wordfreq by Robyn Speer.",
        "# CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). Spelling and capitals from Tatoeba (CC BY 2.0 FR)",
        "# and Global Voices (CC BY 3.0), and from the entries of the German Wiktionary (CC BY-SA 4.0).",
    ],
}


def main():
    args = argparse.ArgumentParser()
    args.add_argument("lang", nargs="*", choices=["en", "de"], default=["en", "de"])
    args.add_argument("--dry-run", action="store_true", help="only say what would change")
    args = args.parse_args()
    for lang in args.lang:
        out, dropped, added, byhand = build(lang)
        print(f"{lang}: {len(out)} words; {len(dropped)} misread ones dropped, {len(added)} added from wordfreq, {len(byhand)} by hand")
        if not args.dry_run:
            name = "words.txt" if lang == "en" else "words_de.txt"
            text = "\n".join(HEADER[lang] + [f"{w} {c}" for w, c in out]) + "\n"
            (common.ASSETS / name).write_text(text, encoding="utf-8")


if __name__ == "__main__":
    main()
