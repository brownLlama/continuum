"""Reads a network as the keyboard does (NextWordNet.kt) and prints its lifts after a sentence, to compare with the app's.

    .data/venv/bin/python next_net/check.py .data/next_net/next_net_de.bin ich habe
"""
import struct, sys
import numpy as np


def read(path):
    b = open(path, "rb").read()
    assert b[:4] == b"CNXT"
    ver, v, e, h = struct.unpack(">4i", b[4:20])
    n = struct.unpack(">i", b[20:24])[0]
    vocab = b[24:24 + n].decode().split("\n")
    o = 24 + n

    def matrix(rows, cols):
        nonlocal o
        scale = np.frombuffer(b, ">f4", rows, o).astype(np.float32)
        o += 4 * rows
        q = np.frombuffer(b, np.int8, rows * cols, o).reshape(rows, cols).astype(np.float32)
        o += rows * cols
        return q * scale[:, None]

    def floats(k):
        nonlocal o
        x = np.frombuffer(b, ">f4", k, o).astype(np.float32)
        o += 4 * k
        return x
    m = dict(emb=matrix(v, e), wx=matrix(3 * h, e), wh=matrix(3 * h, h), proj=matrix(e, h))
    m.update(wxb=floats(3 * h), bn=floats(h), pb=floats(e), bias=floats(v), uni=floats(v))
    assert o == len(b)
    return vocab, h, m


def lifts(vocab, h, m, words):
    ids = {w: i for i, w in enumerate(vocab)}
    s = np.zeros(h, np.float32)
    sig = lambda x: 1 / (1 + np.exp(-x))
    for i in [1] + [ids.get(w, 0) for w in words]:
        g = m["wx"] @ m["emb"][i] + m["wxb"]
        gh = m["wh"] @ s
        r, z = sig(g[:h] + gh[:h]), sig(g[h:2 * h] + gh[h:2 * h])
        n = np.tanh(g[2 * h:] + r * (gh[2 * h:] + m["bn"]))
        s = (1 - z) * n + z * s
    x = m["emb"] @ (m["proj"] @ s + m["pb"]) + m["bias"]
    x = x - x.max()
    return x - np.log(np.exp(x).sum()) - m["uni"]


if __name__ == "__main__":
    vocab, h, m = read(sys.argv[1])
    l = lifts(vocab, h, m, sys.argv[2:])
    for i in np.argsort(-(l + m["uni"]))[:12]:
        print(vocab[i], "%.4f" % l[i])
