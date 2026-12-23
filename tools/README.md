# Tools

These scripts build the data files in `app/src/main/assets`. The app doesn't need them to be built; they are here so that the
files can be changed. They need Python 3.11 or later and nothing else, and download their sources once to `tools/.data`
(about 100 MB; not in git).

| Script | Builds | Time |
|---|---|---|
| `python3 tools/words/build.py` | `words.txt`, `words_de.txt` | half a minute |
| `python3 tools/next_words/build.py` | `next_words.tsv`, `next_words_de.tsv` | a minute |
| `python3 tools/next_words/build_triples.py` | `next_words3.tsv`, `next_words3_de.tsv` | a minute |
| `python3 tools/make_emoji_asset.py` | `emoji.tsv` | at once |
| `python3 tools/next_net/prep.py en 60 30000 3`, then `.data/venv/bin/python tools/next_net/train.py en 96 320 1 app/src/main/assets/next_net.bin` (for German `de 60 30000 5`, `de 96 320 1` and `next_net_de.bin`) | the next-word networks | 3 minutes, then about an hour and a half on an Apple M2 |

**To add a word:** put it in `tools/words/extra_en.txt` or `extra_de.txt`, written as it should be shown, and run the four
scripts from the top (the next-word files hold only words of the lists). Then run `./gradlew testDebugUnitTest`:
`TypingBenchmarkTest` writes how well the keyboard types to `app/build/typing-benchmark.txt` and fails if it got worse.

**Good to know**

- `next_words*.tsv` start from the Google Books rows of the files' first versions, which the script reads from this
  repository's history: it needs a full clone, not a shallow one.
- The sentences the tests type (`app/src/test/.../fixes/*sentences*.txt`) are left out of the sources, so the benchmark
  measures sentences the keyboard hasn't seen.
- The networks need [MLX](https://github.com/ml-explore/mlx) (Apple silicon only): `python3 -m venv tools/.data/venv && tools/.data/venv/bin/pip install mlx numpy`. `tools/next_net/check.py` reads one back as the app does and prints what it expects after a few words; `NextWordNetTest` checks the app's copy. Training reads its text from the internet, not the test sentences.
- `misspellings.txt` and `emoji_keywords*.tsv` have no script: they were made once, partly by hand.
- Sources and licences are in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
