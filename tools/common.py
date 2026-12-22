"""Shared by the scripts that build the app's word data: downloads, reading the sources, and word keys.

Only Python's standard library is used. Downloads are kept in tools/.data (not in git).
"""
import bz2
import collections
import functools
import gzip
import hashlib
import pathlib
import re
import subprocess
import tarfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
TESTS = ROOT / "app/src/test/java/com/brownllama/continuum/fixes"
DATA = ROOT / "tools/.data"

FREQUENCY_WORDS = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/{0}/{0}_50k.txt"
WORDFREQ = "https://files.pythonhosted.org/packages/4c/cd/9581ff0ea2c581012d0caae4bba024f3ff6b46e030a55ddec1ce545e2caf/wordfreq-3.1.1.tar.gz"
WORDFREQ_SHA256 = "7943098975f25c2a70e1151ee5a62083b14a5f86f6cc5703cc9526f716ceb408"
TATOEBA = "https://downloads.tatoeba.org/exports/per_language/{0}/{0}_sentences.tsv.bz2"
GLOBAL_VOICES = "https://object.pouta.csc.fi/OPUS-GlobalVoices/v2018q4/mono/{0}.txt.gz"
EMOJI_TEST = "https://unicode.org/Public/emoji/16.0/emoji-test.txt"

TATOEBA_CODE = {"en": "eng", "de": "deu"}

FOLD = str.maketrans({"ä": "a", "ö": "o", "ü": "u", "ß": "ss"})


@functools.lru_cache(maxsize=None)
def key(word):
    """The letters a word is typed with, as Dictionary.keyOf in the app."""
    return "".join(c for c in word.lower().translate(FOLD) if "a" <= c <= "z")


def fetch(url, name, sha256=None):
    """The file at [url], downloaded once to tools/.data/[name]."""
    path = DATA / name
    if not path.exists():
        DATA.mkdir(parents=True, exist_ok=True)
        print("downloading", url)
        part = path.with_suffix(path.suffix + ".part")
        with urllib.request.urlopen(url, timeout=60) as r, open(part, "wb") as f:
            while chunk := r.read(1 << 20):
                f.write(chunk)
        part.rename(path)
    if sha256 and hashlib.sha256(path.read_bytes()).hexdigest() != sha256:
        raise SystemExit(f"{path} is not the file expected; delete it and run again")
    return path


def frequency_words(lang):
    """hermitdave/FrequencyWords (OpenSubtitles 2018): word -> count, most frequent first."""
    with open(fetch(FREQUENCY_WORDS.format(lang), f"{lang}_50k.txt"), encoding="utf-8") as f:
        return {w: int(c) for w, c in (line.split() for line in f)}


def _unpack(b):
    """Just enough of MessagePack for wordfreq's files: numbers, strings, lists and maps."""
    at = 0

    def take(n):
        nonlocal at
        at += n
        return b[at - n:at]

    def number(n):
        return int.from_bytes(take(n), "big")

    def value():
        t = number(1)
        if t < 0x80:
            return t
        if t < 0x90:
            return {value(): value() for _ in range(t & 15)}
        if t < 0xA0:
            return [value() for _ in range(t & 15)]
        if t < 0xC0:
            return take(t & 31).decode("utf-8")
        if t in (0xCC, 0xCD, 0xCE):
            return number(1 << (t - 0xCC))
        if t in (0xD9, 0xDA):
            return take(number(1 << (t - 0xD9))).decode("utf-8")
        if t in (0xDC, 0xDD):
            return [value() for _ in range(number(2 << (t - 0xDC)))]
        raise ValueError(f"unexpected MessagePack type {t:#x}")

    return value()


def wordfreq(lang):
    """wordfreq's large list: word -> share of all words. German has ss for every ß."""
    with tarfile.open(fetch(WORDFREQ, "wordfreq-3.1.1.tar.gz", WORDFREQ_SHA256)) as tar:
        packed = tar.extractfile(f"wordfreq-3.1.1/wordfreq/data/large_{lang}.msgpack.gz").read()
    head, *bins = _unpack(gzip.decompress(packed))
    assert head == {"format": "cB", "version": 1}, head
    # Bin n holds the words with a frequency of 10^(-n/100).
    return {w: 10 ** (-n / 100) for n, words in enumerate(bins) for w in words}


def tatoeba(lang):
    """Tatoeba's sentences, without the ones the app's typing tests use."""
    tests = {" ".join(words(s)) for s in test_sentences()}
    path = fetch(TATOEBA.format(TATOEBA_CODE[lang]), f"{TATOEBA_CODE[lang]}_sentences.tsv.bz2")
    with bz2.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) >= 3 and " ".join(words(p[2])) not in tests:
                yield p[2]


def global_voices(lang):
    """Global Voices news stories (OPUS), CC BY 3.0."""
    with gzip.open(fetch(GLOBAL_VOICES.format(lang), f"global_voices_{lang}.txt.gz"), "rt", encoding="utf-8") as f:
        yield from f


def wiktionary_titles():
    """The one-word entries of the German Wiktionary, written as they are inside a sentence: "Stichtag", "stammende"."""
    path = fetch("https://dumps.wikimedia.org/dewiktionary/latest/dewiktionary-latest-all-titles-in-ns0.gz", "dewiktionary-titles.gz")
    with gzip.open(path, "rt", encoding="utf-8") as f:
        return {t for t in (line.rstrip("\n") for line in f) if re.fullmatch(r"[A-Za-zÄÖÜäöüß]+", t)}


def test_sentences():
    """The sentences the app's tests type; no model may be built from them."""
    for path in sorted(TESTS.glob("*sentences*.txt")):
        for line in path.read_text(encoding="utf-8").splitlines():
            if line.strip() and not line.startswith("#"):
                yield line


def words(sentence):
    """A sentence's words as keys."""
    return [k for k in (key(w) for w in re.split(r"[\s\-–—/…]+", sentence.replace("’", "'"))) if k]


def read_words(name):
    """A bundled word list: word -> count."""
    out = collections.OrderedDict()
    for line in (ASSETS / name).read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            w, c = line.split(" ")
            out[w] = int(c)
    return out


def contractions():
    """The keys of the English contractions ("dont"), which are in the app's code, not in its list."""
    code = (ROOT / "app/src/main/java/com/brownllama/continuum/prediction/Dictionary.kt").read_text(encoding="utf-8")
    found = re.findall(r'"([a-z]+)" to \("[^"]*\'[^"]*" to', code.split("val CONTRACTIONS = mapOf(")[1])
    assert len(found) > 60, "Dictionary.kt's contractions were not found"
    return set(found)


def known_words(lang):
    """The keys of every word the app knows in [lang]."""
    keys = {key(w) for w in read_words("words.txt" if lang == "en" else f"words_{lang}.txt")}
    return keys | contractions() if lang == "en" else keys


def from_git(commit, name):
    """A bundled asset as it was in [commit]."""
    return subprocess.run(
        ["git", "show", f"{commit}:app/src/main/assets/{name}"], cwd=ROOT, check=True, capture_output=True,
    ).stdout.decode("utf-8")
