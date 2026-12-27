# Material from other projects

The T9 dictionary `res/en.dic` is the only file here that is made from other people's work. It is
also inside the app. It is licensed under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), full text in
[licenses/CC-BY-SA-4.0.txt](licenses/CC-BY-SA-4.0.txt), whatever the licence of the rest is.

| Source | What it is used for | Licence |
|---|---|---|
| [FrequencyWords](https://github.com/hermitdave/FrequencyWords) by Hermit Dave, made from [OpenSubtitles2018](http://opus.nlpl.eu/OpenSubtitles2018.php), which comes from [OpenSubtitles](http://www.opensubtitles.org/) | How often words are used in films | CC BY-SA 4.0 |
| [SymSpell](https://github.com/wolfgarbe/SymSpell), copyright (c) 2018 Wolf Garbe | How often words and word pairs are used in books | MIT, [full text](licenses/SymSpell-MIT.txt) |
| [Google Books Ngram data](http://books.google.com/ngrams), inside SymSpell's lists | The same | [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/) |
| [SCOWL](http://wordlist.aspell.net/), copyright 2000-2011 Kevin Atkinson and others | Spelling and capitals | Its own permissive licence, [full text](licenses/SCOWL.txt) |

Changes: `tools/makedict.py` combined the lists, shortened them to 65,000 words, added some modern
words and contractions, sorted them by phone keys and stored them in a compact form.

## Used, but not included

- `build.sh` downloads the Eclipse compiler, ProGuard with its libraries, and the API jars of
  MicroEmulator. They have their own licences. None of their code goes into the app.
- The phone needs the TLS mod from https://nnproject.cc/tls/, which is a separate program.
- Answers come from the Google Gemini API, under
  [Google's terms](https://ai.google.dev/gemini-api/terms) and with the user's own key.

## Names

Gemini and Google are trademarks of Google LLC. Nokia is a trademark of Nokia
Corporation, and Symbian is a trademark of its owner. This project is not made, approved or supported
by any of them. The icon was made
for this project and is not Google's logo.
