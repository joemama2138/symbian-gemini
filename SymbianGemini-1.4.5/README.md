# SymbianGemini

**Unofficial.** This app is not made, approved or supported by Google or Nokia. Gemini is a trademark
of Google LLC. You need your own Gemini API key.

A Google Gemini chat app for the Nokia E66 (S60 3rd Edition FP1, MIDP 2.0). The files are called
SymbianGemini; on the phone the app is called Gemini.

## What the phone needs

The TLS mod from https://nnproject.cc/tls/, installed with its "CA certificates" option. Without the
mod the phone cannot connect to Google. Without the certificates it cannot check that it is really
talking to Google. The phone's date and time must be right.

## Install

Copy `SymbianGemini-1.4.5.jar` to the phone and open it. Installing over an older version keeps your key and
chats if you answer Yes when the phone asks about keeping the app's data. In Settings, enter an API
key from https://aistudio.google.com/apikey.

The `.jad` is optional. Before installing with it, you can add a line `Gemini-Key: your-key`.

To be asked less often: App. manager > Gemini > settings, and set network access and reading user
data to "Ask first time only".

## Photos

Menu > Attach photo, or the same command while writing. The newest photos are shown as tiles;
Menu > Folders opens any other folder. JPEG and PNG work. Big photos are shrunk to 1024 pixels
first. Photos are copied into the app's storage and are deleted together with their chat.

A photo is sent once, with its own message, to Google's file storage. Later questions only name its
address there, so Gemini can still look at it without another upload. The app compares the hash that
Google returns, to notice a photo that was damaged on the way. Google deletes the file after 48
hours; attach the photo again to ask about it later. If Google does not take the file, the photo
goes along inside the question instead, and later questions cannot see it.

### If the connection drops while a photo is sent (native error -36)

With its TLS 1.3 option on, the TLS mod (its source of December 2026, with Mbed TLS 3.4.1) has two
faults that only large uploads hit:

- `mbedtls_ssl_write` with a full 16384 bytes makes a TLS 1.3 record that is over the allowed size
  once it is padded. Servers then close the connection.
- If a session ticket arrives while a piece is being sent, the handshake code marks that piece as
  sent, and `CSendEvent` then sends the same piece again. The server gets a damaged request.

The app writes small pieces and waits three seconds after the first one, so that the tickets can
arrive. It leaves the pause out within a minute of an answer, because the phone then uses the same
connection again; if a photo fails that way, it sends it again with the pause. If the connection still breaks, it tries a 640 pixel photo and then one that fits into a
single record, and remembers the size that worked. Settings > Photo size > Full makes it start
with the full size again. Installing the mod again without TLS 1.3 avoids both faults, because Google also accepts
TLS 1.2.

## Waking the network before you send

The phone may need many seconds to bring up Wi-Fi. So the app sends Google a small request without
any of your text when it opens, and when you type or attach a photo, and keeps that connection open.
Without a key press for two and a half minutes it closes it, to save the battery.

A question itself always goes out whole. Version 1.3.2 tried to send its first character early, but
the E66 ends the request there, and Google answers "Invalid JSON payload received".

The bar under the title counts the bytes of a photo. The phone does not say how far the rest is, so
that part of the bar goes by the time it took before.

## Typing

The box at the bottom takes text from the number keys, with English T9. It knows 65,000 words
and looks at the word before to choose between words with the same keys. After the words of the same
length it offers longer ones, for example "tomorrow" for 866. Apostrophes come by themselves: 3668
gives "don't".

- `*`: next word for the same keys. Without a word: symbols.
- `#`: small and capital letters, numbers. Twice quickly: T9 off or on, to spell a word. The app
  remembers spelled words.
- `0`: space. `1`: punctuation. Hold a key for its number. C: delete.
- Centre: send. With an empty box it opens the phone's own editor, also in Menu > Full editor.
- Up/down: scroll, and choose a message, which gets a blue outline. Menu > Open as text opens that
  message, or the last one when none is chosen. With an empty box the centre key does it too.
- Right softkey: in a chat, Back opens a new chat. There it is Exit. Stop while an answer is coming.
- Left/right: move the cursor, or a page when the box is empty.

## Settings

- Model: "Automatic" starts with the model that suits the Answers setting and
  changes to the next one when a model is busy, over its limit or gone. It leaves such a model
  alone for ten minutes.
- Instructions: what Gemini is told before each chat. "Use default" brings the original text back.
- Photo size: goes down by itself when the connection cannot take larger photos. Set it to Full to
  try again.
- Answers: "Fast" starts the automatic choice with the Flash-Lite models, which hardly think first.
  "Balanced" starts with the best Flash model and asks it to think only a little. "Thorough" lets it
  think as long as it wants. With a model of your own choice, only the thinking changes.

The API key is stored unencrypted in the app's private storage on the phone.

## Licences

The code is under the [MIT licence](LICENSE). It does not cover the T9 dictionary `res/en.dic`,
which is under
[CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). [THIRD-PARTY.md](THIRD-PARTY.md)
names its sources, and `licenses/` has their full licence texts. The app contains both.

## Build

`./build.sh` (JDK 9 or newer, curl and zip) downloads its tools and writes `dist/`.
