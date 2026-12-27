#!/usr/bin/env python3
"""Makes res/en.dic, the English T9 dictionary.

Usage: makedict.py en_full.txt words.txt bigrams.txt out.dic spelling-list...
  en_full.txt     content/2018/en in FrequencyWords by Hermit Dave: words in film subtitles
  words.txt       frequency_dictionary_en_82_765.txt from SymSpell: words in books
  bigrams.txt     frequency_bigramdictionary_en_243_342.txt from SymSpell
  spelling lists  american-english-large and british-english-large (Debian, from SCOWL)

File, numbers with the high byte first: 4 bytes length of the words, the words, 4 bytes number of
pairs, the pairs. A word is its number of codes (plus 32 for a capital first letter or 64 for all
capitals), its rank, and one code per letter, 26 for an apostrophe. Words are sorted by their keys,
then by falling rank. A pair is the hash of "word1 word2", where word2 comes first after word1
although another word with the same keys is more usual. They are sorted as signed numbers.
"""
import math
import re
import sys
from collections import defaultdict

WORDS = 65000
ALPHA = "abcdefghijklmnopqrstuvwxyz'"
KEYS = "22233344455566677778889999"
SINGLE = set("aiour")
# The subtitle list has "don't" as "don" and "'t". These are the words before each ending.
ENDINGS = {
    "'m": "i",
    "'re": "you we they who what",
    "'ll": "i you he she it we they that there who",
    "'ve": "i you we they could should would might must",
    "'d": "i you he she it we they who there",
    "'s": "it that he she what there let here who where how when everything everyone someone"
          " something nothing everybody somebody nobody one",
}
NOT = "don didn doesn isn wasn won wouldn couldn shouldn haven hasn hadn aren weren ain mustn needn"


def keys(word):
    return "".join(KEYS[ord(c) - 97] for c in word if c != "'")


def java_hash(s):
    h = 0
    for c in s:
        h = (h * 31 + ord(c)) & 0xFFFFFFFF
    return h - (1 << 32) if h >> 31 else h


def contractions(counts, zipf, forms, total):
    """Adds the words with an apostrophe, whose parts the subtitle list counts separately."""
    def add(word, n):
        zipf[word] = math.log10(max(n, 0.5) / total * 1e9)

    rest = counts["'t"]
    for stem in NOT.split():
        n = counts.get(stem, 0)
        # "won" is a word of its own too.
        n = n * 0.85 if stem == "won" else n
        add(stem + "'t", n)
        zipf.pop(stem, None) if stem != "won" else add(stem, n * 0.15)
        rest -= n
    add("can't", rest)
    for ending, stems in ENDINGS.items():
        stems = stems.split()
        all_stems = sum(counts[s] for s in stems)
        for stem in stems:
            add(stem + ending, counts[ending] * counts[stem] / all_stems)
    for w in forms:                          # my mum's
        if w.endswith("'s") and w not in zipf and w[:-2] in counts:
            add(w, counts[w[:-2]] * 0.02)


SPOKEN = 0.5            # weight of the subtitles against the books
UNKNOWN = 0.3           # less for words that are not in books
# Everyday words that films and old books hardly have.
MODERN = """ai android app apps autocorrect blog bluetooth brb btw browser chatbot css download emoji
    email emails facebook gemini google gps html http https idk imo inbox instagram iphone javascript
    laptop lmao login lol nokia offline omg online password pc playlist plugin podcast pls popup
    screenshot selfie sim smartphone software spam symbian thx touchscreen ui update upload url usb
    username website websites webcam wifi wikipedia www youtube""".split()


def main():
    counts = {}
    for line in open(sys.argv[1], encoding="utf-8"):
        w, n = line.split()
        counts[w] = int(n)
    books = {}
    for line in open(sys.argv[2], encoding="utf-8-sig"):
        w, n = line.split()
        books[w] = int(n)
    total = sum(counts.values())
    in_books = sum(books.values())
    zipf = {}
    for w in set(counts) | set(books):
        if "'" not in w:
            spoken = math.log10(max(counts.get(w, 0), 0.5) / total * 1e9)
            written = math.log10(max(books.get(w, 0), 3000) / in_books * 1e9)
            # Chats are closer to film subtitles than to books.
            zipf[w] = max(spoken, SPOKEN * spoken + (1 - SPOKEN) * written) if w in books else spoken - UNKNOWN
    forms = defaultdict(set)
    for name in sys.argv[5:]:
        for line in open(name, encoding="utf-8"):
            forms[line.strip().lower()].add(line.strip())
    contractions(counts, zipf, forms, total)
    for w in MODERN:
        zipf[w] = max(zipf.get(w, 0), 3.7)
    good = []
    for w, z in zipf.items():
        if not re.fullmatch(r"[a-z]+('[a-z]+)?", w) or len(w) > 24 or len(w) == 1 and w not in SINGLE:
            continue
        if z < (3.6 if "'" in w else 0 if w in forms else 3.2):
            continue
        good.append((z, w))
    good = sorted(good, key=lambda t: (-t[0], t[1]))[:WORDS]
    rank = {w: max(1, min(255, round(z * 30))) for z, w in good}

    def case(w):
        f = forms.get(w, ())
        if w == "i" or w.startswith("i'"):
            return 32
        if not f or w in f:
            return 0
        return 64 if all(x.isupper() for x in f) else 32

    out = b"".join(bytes([len(w) + case(w), rank[w]] + [ALPHA.index(c) for c in w])
                   for w in sorted(rank, key=lambda w: (keys(w), -rank[w], w)))

    groups = defaultdict(list)
    for w in sorted(rank, key=lambda w: (-rank[w], w)):
        groups[keys(w)].append(w)
    pairs = defaultdict(dict)
    least = 1 << 60
    for line in open(sys.argv[3], encoding="utf-8-sig"):
        a, b, n = line.split()
        least = min(least, int(n))
        if a in rank and b in rank:
            pairs[a, keys(b)][b] = int(n)
    # At the start of a message the word before is "".
    hashes = {java_hash(" " + w) for w in ("i'm", "no", "if")}
    for (a, k), counts in pairs.items():
        top = groups[k][0]
        best = max(counts, key=counts.get)
        if best != top and "'" not in top and counts[best] > 2 * counts.get(top, least):
            hashes.add(java_hash(a + " " + best))
    with open(sys.argv[4], "wb") as f:
        f.write(len(out).to_bytes(4, "big") + out + len(hashes).to_bytes(4, "big"))
        for h in sorted(hashes):
            f.write(h.to_bytes(4, "big", signed=True))
    print(len(rank), "words,", len(out), "bytes,", len(hashes), "pairs")


main()
