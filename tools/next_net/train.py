"""Trains the next-word network and writes it for the keyboard (app/src/main/assets/next_net*.bin, read by NextWordNet.kt):
word embeddings, one GRU layer, and the embeddings again to score every word (tied). Each sentence starts from a zero
state. Needs mlx (Apple silicon):

    python3 -m venv .data/venv && .data/venv/bin/pip install mlx numpy
    .data/venv/bin/python next_net/train.py en 96 320 1 out.bin   (language, embedding, state, passes, file[, data tag])
"""
import json, math, random, struct, sys, time
from functools import partial
from pathlib import Path

import mlx.core as mx
import mlx.nn as nn
import mlx.optimizers as optim
import numpy as np

# Words a training step.
TOKENS = 2048
DATA = Path(__file__).resolve().parent.parent / ".data" / "next_net"


class Net(nn.Module):
    def __init__(self, v, e, h):
        super().__init__()
        self.h = h
        self.emb = nn.Embedding(v, e)
        self.wx = nn.Linear(e, 3 * h)
        self.wh = nn.Linear(h, 3 * h, bias=False)
        self.bn = mx.zeros((h,))
        self.proj = nn.Linear(h, e)
        self.bias = mx.zeros((v,))

    def states(self, x):
        """The GRU's states after each word of x (sentences of word ids, from <s>), as NextWordNet.step works them out."""
        h = self.h
        gx = self.wx(self.emb(x))
        s = mx.zeros((x.shape[0], h))
        out = []
        for t in range(x.shape[1]):
            gh = self.wh(s)
            r = mx.sigmoid(gx[:, t, :h] + gh[:, :h])
            z = mx.sigmoid(gx[:, t, h:2 * h] + gh[:, h:2 * h])
            n = mx.tanh(gx[:, t, 2 * h:] + r * (gh[:, 2 * h:] + self.bn))
            s = (1 - z) * n + z * s
            out.append(s)
        return mx.stack(out, axis=1)

    def __call__(self, x):
        return self.proj(self.states(x)) @ self.emb.weight.T + self.bias


def sentences(name, lang, tag):
    a = np.frombuffer((DATA / f"{name}_{lang}{tag}.u16").read_bytes(), dtype=np.uint16)
    start = np.flatnonzero(a == 1)
    return a, start, np.append(start[1:], len(a))


def batches(data, tokens, shuffle):
    """Sentences of about the same length together, [tokens] words a batch; long ones cut at 33."""
    a, st, en = data
    length = np.minimum(en - st, 33)
    order = np.argsort(length + (np.random.rand(len(length)) if shuffle else 0))
    groups, i = [], 0
    while i < len(order):
        n = max(1, tokens // int(length[order[i]]))
        groups.append(order[i:i + n])
        i += n
    if shuffle:
        random.shuffle(groups)
    for idx in groups:
        # Lengths rounded up to a multiple of 4: fewer shapes to compile.
        ml = min(33, -(-int(length[idx].max()) // 4) * 4 + 1)
        x = np.zeros((len(idx), ml), dtype=np.int32)
        m = np.zeros((len(idx), ml - 1), dtype=np.float32)
        for j, k in enumerate(idx):
            seq = a[st[k]:min(en[k], st[k] + ml)]
            x[j, :len(seq)] = seq
            m[j, :len(seq) - 1] = 1
        yield mx.array(x), mx.array(m)


def loss(net, x, m):
    ce = nn.losses.cross_entropy(net(x[:, :-1]), x[:, 1:], reduction="none")
    return (ce * m).sum() / m.sum()


def perplexity(net, data):
    total = n = 0.0
    for x, m in batches(data, TOKENS, False):
        ce = nn.losses.cross_entropy(net(x[:, :-1]), x[:, 1:], reduction="none")
        total += float((ce * m).sum())
        n += float(m.sum())
    return math.exp(total / n)


def write(net, vocab, unigram, path):
    """Big-endian: CNXT, version, sizes, the words, then int8 matrices (each row's scale first) and float vectors."""
    def int8(w):
        w = np.array(w, dtype=np.float32)
        scale = np.maximum(np.abs(w).max(axis=1), 1e-8) / 127
        return scale.astype(">f4").tobytes() + np.round(w / scale[:, None]).astype(np.int8).tobytes()
    v, e = net.emb.weight.shape
    words = "\n".join(vocab).encode()
    with open(path, "wb") as f:
        f.write(b"CNXT" + struct.pack(">4i", 1, v, e, net.h) + struct.pack(">i", len(words)) + words)
        for w in (net.emb.weight, net.wx.weight, net.wh.weight, net.proj.weight):
            f.write(int8(w))
        for b in (net.wx.bias, net.bn, net.proj.bias, net.bias, unigram):
            f.write(np.array(b, dtype=">f4").tobytes())


def main(lang, e, h, passes, out, tag=""):
    # This runs on 8 GB laptops too: MLX's buffer cache is kept small.
    mx.set_cache_limit(256 << 20)
    mx.random.seed(1)
    random.seed(1)
    np.random.seed(1)
    vocab = json.loads((DATA / f"vocab_{lang}{tag}.json").read_text())
    train, valid = sentences("train", lang, tag), sentences("valid", lang, tag)
    net = Net(len(vocab), e, h)
    mx.eval(net.parameters())
    steps = int(passes * len(train[0]) / TOKENS)
    opt = optim.Adam(learning_rate=optim.cosine_decay(3e-3, steps, 1e-4))
    state = [net.state, opt.state]

    # Compiled once per sentence length: several times faster.
    @partial(mx.compile, inputs=state, outputs=state)
    def step_fn(x, m):
        value, grads = nn.value_and_grad(net, loss)(net, x, m)
        grads, _ = optim.clip_grad_norm(grads, 1.0)
        opt.update(net, grads)
        return value
    t0, step = time.time(), 0
    while step < steps:
        for x, m in batches(train, TOKENS, True):
            value = step_fn(x, m)
            mx.eval(state)
            step += 1
            if step % 2000 == 0:
                print(f"{lang} {step}/{steps} loss {float(value):.3f} {time.time() - t0:.0f}s", flush=True)
            if step >= steps:
                break
    params = sum(v.size for _, v in nn.utils.tree_flatten(net.parameters()))
    print(lang, f"E{e} H{h}", "perplexity %.1f" % perplexity(net, valid), "params %.2fM" % (params / 1e6), "%.0fs" % (time.time() - t0), flush=True)
    counts = np.bincount(train[0], minlength=len(vocab)).astype(np.float64)
    counts[1] = 0
    write(net, vocab, np.log((counts + 1) / (counts.sum() + len(vocab))), out)


if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]), int(sys.argv[3]), float(sys.argv[4]), sys.argv[5], *sys.argv[6:7])
