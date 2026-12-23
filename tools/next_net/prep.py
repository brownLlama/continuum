"""Training text for the next-word network: film dialogue (OPUS OpenSubtitles v2018, past the first 30 MB, which the
test sentences come from), Tatoeba's everyday sentences and messages people wrote (common.chat), the messages
[repeat] times over. Words as the keyboard keys them, each line its own sentence.

    python3 next_net/prep.py en 60 30000 3    (language, MB of dialogue, words in the vocabulary, message repeats)

Writes .data/next_net/{train,valid}_<lang><tag>.u16 (an optional fifth argument; for trying settings side by side) (word ids, 1 starts a sentence) and vocab_<lang><tag>.json. Messages kept
out of training go to .data/lab: those of the WRITERS who wrote most (user_<lang>_<n>.txt, oldest first), for
trying out learning from one person, and every HELD_EVERY-th of the rest (chat_held_<lang>.txt).
"""
import array, collections, json, random, sys, urllib.request, zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import common

OUT = Path(__file__).resolve().parent.parent / ".data" / "next_net"
SUBS = "https://object.pouta.csc.fi/OPUS-OpenSubtitles/v2018/mono/{}.txt.gz"
SKIP_MB = 30
LAB = OUT.parent / "lab"
WRITERS = 8
HELD_EVERY = 40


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


def plain(w):
    """Words the typing lab can type: letters a to z only."""
    return all(x.isascii() and x.isalpha() for x in w)


def messages(lang):
    """Sentences of messages: (for training, kept out), the writers kept out each in their own list."""
    by = {}
    for user, text in common.chat(lang):
        by.setdefault(user, []).extend(w for w in (common.words(s) for s in common.message_sentences(text)) if 1 <= len(w) <= 30)
    top = sorted((u for u in by if u != "taskmaster"), key=lambda u: -len(by[u]))[:WRITERS]
    train, held = [], []
    for u, lines in by.items():
        if u not in top:
            for i, w in enumerate(lines):
                (held if i % HELD_EVERY == HELD_EVERY - 1 else train).append(w)
    return train, held, [by[u] for u in top]


def main(lang, mb, size, repeat, tag=""):
    OUT.mkdir(parents=True, exist_ok=True)
    chat, chat_held, writers = messages(lang)
    LAB.mkdir(parents=True, exist_ok=True)
    (LAB / f"chat_held_{lang}.txt").write_text("".join(" ".join(w) + "\n" for w in chat_held if 2 <= len(w) <= 25 and plain(w)))
    for i, lines in enumerate(writers):
        (LAB / f"user_{lang}_{i}.txt").write_text("".join(" ".join(w) + "\n" for w in lines if plain(w)))
    held = {" ".join(common.words(s)) for s in common.test_sentences()}
    for f in (OUT.parent / "lab").glob(f"subs_*_{lang}.txt"):
        held |= {l.strip() for l in open(f)}
    held |= {" ".join(w) for w in chat_held} | {" ".join(w) for lines in writers for w in lines}
    lines = list(dialogue(lang, mb))
    film = len(lines)
    lines += [w for w in (common.words(s) for s in common.tatoeba(lang)) if 1 <= len(w) <= 30]
    lines += chat * repeat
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
        (OUT / f"{name}_{lang}{tag}.u16").write_bytes(a.tobytes())
    (OUT / f"vocab_{lang}{tag}.json").write_text(json.dumps(vocab))
    tokens = sum(len(w) for w in lines)
    unknown = sum(n for w, n in counts.items() if w not in ids)
    print(lang, "dialogue lines", film, "message lines", len(chat), "all", len(lines), "words", tokens, "unknown %.2f%%" % (100 * unknown / tokens))


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), int(sys.argv[4]), *sys.argv[5:6])
