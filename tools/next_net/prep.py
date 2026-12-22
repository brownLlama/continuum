"""Training text for the next-word network: film dialogue (OPUS OpenSubtitles v2018, past the first 30 MB, which the
test sentences come from) and Tatoeba's everyday sentences. Words as the keyboard keys them, each line its own sentence.

    python3 next_net/prep.py en 60 20000    (language, MB of dialogue to read, words in the vocabulary)

Writes .data/next_net/{train,valid}_<lang>.u16 (word ids, 1 starts a sentence) and vocab_<lang>.json.
"""
import array, collections, json, random, sys, urllib.request, zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import common

OUT = Path(__file__).resolve().parent.parent / ".data" / "next_net"
SUBS = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/{}.txt.gz"
SKIP_MB = 30


def dialogue(lang, mb):
    """Lines of film dialogue, as word keys, from the MBs after the first SKIP_MB."""
    r = urllib.request.urlopen(urllib.request.Request(SUBS.format(lang), headers={"User-Agent": "python"}))
    d, got, tail, last = zlib.decompressobj(31), 0, b"", None
    while got < (SKIP_MB + mb) << 20:
        b = r.read(1 << 20)
        if not b:
            break
        got += len(b)
        parts = (tail + d.decompress(b)).split(b"\n")
        tail = parts.pop()
        if got < SKIP_MB << 20:
            continue
        for raw in parts:
            s = raw.decode("utf-8", "ignore").strip().lstrip("-– ")
            # Titles are in capitals; the same line twice in a row is a copy.
            if not s or s == last or s.isupper():
                continue
            last = s
            w = common.words(s)
            if 1 <= len(w) <= 30:
                yield w


def main(lang, mb, size):
    OUT.mkdir(parents=True, exist_ok=True)
    held = {" ".join(common.words(s)) for s in common.test_sentences()}
    for f in (OUT.parent / "lab").glob(f"subs_*_{lang}.txt"):
        held |= {l.strip() for l in open(f)}
    lines = list(dialogue(lang, mb))
    film = len(lines)
    lines += [w for w in (common.words(s) for s in common.tatoeba(lang)) if 1 <= len(w) <= 30]
    lines = [w for w in lines if " ".join(w) not in held]
    known = common.known_words(lang)
    counts = collections.Counter(x for w in lines for x in w)
    vocab = ["<unk>", "<s>"] + [w for w, _ in counts.most_common() if w in known][: size - 2]
    ids = {w: i for i, w in enumerate(vocab)}
    random.Random(1).shuffle(lines)
    nv = max(2000, len(lines) // 100)
    for name, part in (("valid", lines[:nv]), ("train", lines[nv:])):
        a = array.array("H")
        for w in part:
            a.append(1)
            a.extend(ids.get(x, 0) for x in w)
        (OUT / f"{name}_{lang}.u16").write_bytes(a.tobytes())
    (OUT / f"vocab_{lang}.json").write_text(json.dumps(vocab))
    tokens = sum(len(w) for w in lines)
    unknown = sum(n for w, n in counts.items() if w not in ids)
    print(lang, "dialogue lines", film, "all", len(lines), "words", tokens, "unknown %.2f%%" % (100 * unknown / tokens))


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]), int(sys.argv[3]))
