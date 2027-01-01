<div align="center">

<img src="docs/icon.svg" width="120" alt="Continuum icon">

# Continuum

**The one-row keyboard, back again.**
A from-scratch continuation of the discontinued **Minuum** keyboard for Android.

[![Build](https://github.com/brownLlama/continuum/actions/workflows/build.yml/badge.svg)](https://github.com/brownLlama/continuum/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/brownLlama/continuum?label=download&color=88C0D0)](https://github.com/brownLlama/continuum/releases/latest)

[**⬇ Download Continuum.apk**](https://github.com/brownLlama/continuum/releases/latest/download/Continuum.apk)

<img src="docs/screenshots/theme_nord_mini.png" width="45%" alt="Mini mode: every letter in one staggered row">
&nbsp;
<img src="docs/screenshots/theme_nord_full.png" width="45%" alt="Full keyboard in the same style">

</div>

---

## The story

Minuum, by Whirlscape, squeezed the whole keyboard into a **single row of letters**. You tapped roughly where the letters were and it worked out the word, leaving most of the screen for what you were typing. It was clever, fast and great for big thumbs on small screens. Then it was discontinued and slowly stopped working on new Android versions.

**Continuum** is my personal project to bring it back. It isn't a copy of the old app: everything (the keyboard, the word engine, the settings) is written from scratch for current Android. It keeps the idea and the feel, and adds what I missed: a full keyboard in the same style, typo correction, themes, emoji, a clipboard and GIF search.

> This is an independent, non-commercial personal project. It is not affiliated with or endorsed by Whirlscape or the original Minuum.

### Why "Continuum"?

The name works on three levels:

- **It continues Minuum.** *Continuum* literally holds the original's name: con**tinuum** / Mi**nuum**. The project picks up where Minuum left off.
- **The letter row really is a continuum.** In mini mode there are no separate keys to hit. The row is one continuous line, and each tap is just a point along it. Continuum doesn't ask "which key did you press?" but "where on the line did you touch, and which word fits those points best?". That's why rough taps still give the right word.
- **The icon says it too.** An infinity sign, the symbol for something that goes on, sits above mini mode's staggered row of keys: the Minuum row, carried on.

<p align="center"><img src="docs/icon.svg" width="72" alt="Continuum icon: an infinity sign over a staggered row of keys"></p>

## Contents

- [Why "Continuum"?](#why-continuum)
- [Download and install](#download-and-install)
- [Features](#features)
- [Privacy](#privacy)
- [Build it yourself](#build-it-yourself)
- [How releases are made](#how-releases-are-made)
- [How it was built](#how-it-was-built)
- [Credits](#credits)

## Download and install

Continuum isn't on the Play Store. Install the APK straight from this repository:

1. **Download** [`Continuum.apk`](https://github.com/brownLlama/continuum/releases/latest/download/Continuum.apk) on your phone. It's always the latest version; older ones are on the [releases page](https://github.com/brownLlama/continuum/releases).
2. **Open** the downloaded file. Android will ask you to allow installs from your browser or file manager ("Install unknown apps"). Allow it, then tap **Install**.
3. **Open Continuum** from your app drawer. The setup card walks you through the last two steps:
   - **Enable**: turn Continuum on in Android's keyboard settings. Android shows a standard warning that keyboards can read what you type. Continuum keeps everything on your phone (see [Privacy](#privacy)).
   - **Switch to it**: make it your current keyboard.
4. Type in the **Try the keyboard here** field, then read the **Guide** page in the app for every trick.

**Requirements:** Android 8.0 (Oreo) or newer.

**Updating:** download and install the new APK over the old one. Your learned words and settings stay.

<details>
<summary>Check that the download is genuine</summary>

Each release lists the SHA-256 checksum of its APK in `SHA256SUMS.txt`. On a computer:

```sh
shasum -a 256 Continuum.apk   # compare with SHA256SUMS.txt
```

All releases are signed with the same key, so Android only accepts an update that really comes from this project.
</details>

## Features

### ⌨️ Mini mode: the whole keyboard in one row

All 26 letters in **one staggered row** (QWERTZ by default: `Q A Y W S X …`, or QWERTY), with a strip of numbers and symbols above it. Tap roughly where the letters are and Continuum works out the word from three things: where you tapped, how common each word is, and what *you* usually type.

<img src="docs/screenshots/mini_zoom.png" width="60%" align="right" alt="The zoom: hold on the row to magnify five letters">

- **Zoom for exact letters.** Hold on the row to magnify five letters, slide to the one you want and lift. Slide up instead to pick a number or symbol.
- **Space types the best guess.** The middle of the suggestion bar is the word space will type; the others are one tap away.
- **Double space** types a full stop, and the bar then offers `/ : ! ? , .` to swap it for, all in view. So the symbol strip leaves them out and holds the digits and the most used symbols instead (`' - : " ( ) @ / # & _ ; € ∞`); swipe down for number mode, with the rest of the symbols over big keys for `1`–`0 . , :`.
- **Web addresses and emails:** in a browser's address bar the empty bar offers `https://  .com  www.  .de  .org …`, and in an email field `.com  @gmail.com  @outlook.com …`. An ending joins the word before it: `google` + space + `.com` types `google.com`.
- **Capitals:** tap shift once for a capital, twice for caps lock. Auto-capitalisation is optional.
- Nothing flashes while you type, in either keyboard: a tapped letter takes on your theme's accent colour for a moment and eases back. On a swipe right the letters your finger passes do the same, one after the other; on a swipe left they pale a little, as if wiped. The grass leans that way too.

<br clear="right">

### 🔤 Full keyboard, same style

Swipe up to get a normal keyboard drawn the same way: flat keys, one font, line icons. The letters glide from the one row to their keys, and back again.

- **Hold any key** for the small character in its corner (numbers on the top row, symbols on the rest).
- **German letters:** keep holding a, o, u or s and ä, ö, ü or ß shows up next to the key's small character; slide onto it to type it. In mini mode, rest on the letter in the zoom and its German form shows up above it, in the symbol row. A word you type with them is learned as you spell it, and found from its plain letters: "münchen" typed once comes back in mini mode from the taps of "munchen" (and in full mode with autocorrect).
- **Two pages** of numbers and symbols behind `123`, with a keypad-style number layout.
- An **autocorrect switch** in the suggestion bar. On, typos like *teh* become *the*. Off, every letter is typed exactly as tapped, which is handy for names and new words.

### 🌍 English and German

Swipe **up and left** on the keys to switch between English and German (also Settings → Typing → Language). Any diagonal in a wide sector counts, from a fairly flat one to a steep one; flatter is still delete-word and steeper the full keyboard. A small **en / de** label at the bottom right of the mini keys (and on the space bar of the full keyboard) shows which language you're in, and each change plays a short hint: a little pill over the suggestion bar slides a highlight from EN to DE (or back) and names the new language. Each language has its own:

- **word list and next-word model**, so suggestions, corrections and predictions are in the language you're typing: *für*, *über*, *schön* and *weiß* come from the plain letters, as in mini mode, which has no umlauts;
- **learned words and word pairs**, kept apart: what you type in English stays in English and what you type in German stays in German. "Forget learned words" (Settings → Typing) clears both.

**Both at once:** with "German and English together" (Settings → Typing, off at first) both languages read your taps, so you can change in the middle of a sentence without a swipe. The words before decide which one is likelier, the next word can still put the one before right (*due* + *Frau* → *die Frau*), and each word is written and learned in its own language. A new text starts in the language you last typed in that app, or the one chosen here. A single language comes out nearly as well as on its own (a word in three hundred or so is lost).

English-only things (*don't* for *dont*, *thankyou* → *thank you*, *16th*, a capital *I*) are off in German, and German words keep their own spelling. A missed space is two words in both (*ichbin* → *ich bin*). German nouns and names get their capital without shift (*nach Hause*, *der Mann*, *Tom*); words that are only sometimes nouns (*essen*, *morgen*, *sie*) stay lowercase, and the lowercase spelling is always on the bar next to it. A capital you type yourself inside a German sentence is learned (*Sie*, or a noun the list lacks). Your finger-tap habits (*Learn how you tap*) are shared by both.

### 🧠 Word prediction that learns you

- A **probabilistic decoder**: each tap is scored against every possible word, weighted by word frequency and your own history. It answers in a few milliseconds per tap, even with 10,000 learned words.
- **Typo correction** handles missed, extra, doubled and swapped letters (*recieve* → *receive*, *resaurant* → *restaurant*, *quesiton* → *question*), but only takes over when it's clearly better than what you typed. In full mode it also goes by how precisely you tapped the word: when every tap landed near the middle of a key, one slip is likelier than several near misses. A word missing just its last letter is finished by space (*tomorro* → *tomorrow*), and a single letter that isn't a word becomes the one-letter word meant (*u* → *I*, *have s look* → *have a look*); a real word you typed (*thin*, *a*) is changed this way only when another is far likelier there. A name or new word typed with care, and unlike any word it knows, stays as you typed it.
- **Spelled by sound** (English, full mode): not sure how a word is written? Type it the way it sounds, five letters or more, and it is found by its sound: *kwestion* → *question*, *fotografer* → *photographer*, *nolej* → *knowledge*. The bar offers it, and with autocorrect on, space takes it when it is a clear match.
- **The next word fixes the one before.** Once you finish a word, the one before it is read again with it: *the shop us closed* becomes *the shop is closed*, *it way going* becomes *it was going*. In mini mode, where rough taps alone can hardly tell short words apart, it steps in more readily: *well now are* becomes *well how are*, *it you* becomes *if you*; and when the word two back was a close call, the two are read again together: *on I* + *have* becomes *oh I have*. The next-word network reads the whole sentence with each of the closest readings in it (worked out in the background while you type the next word), so *bringen sie sie* becomes *bringen wir sie* and *what a sort hand* becomes *what a soft hand*: in mini mode it gets about one word more in 200 right. In the full keyboard it only tips a close call, so a rare word typed carefully stays. Otherwise only the word right before, only when the new reading is likelier (in the full keyboard, far likelier), and never a word you picked from the bar or a pair of words you have typed that way before. The bar then shows the words as you typed them (*↶ us*): tap it to put them back.
- **Missed spaces:** two words typed as one (*thankyou*, *ofthe*) are offered as two, and typed as two where that is clearly meant. Real words that happen to be two words in a row (*today*, *income*) are left alone, and pairs you type often split more readily.
- **Space-bar slips** (full mode): the space bar sits right under *x c v b n*. A tap meant for one of them that lands on the top edge of space is joined back once the rest of the word is typed (*nu ber* → *number*, with *↶ nu ber* in the bar to undo it), and a letter tapped low over the space bar between two words is read as the space (*thebdog* → *the dog*).
- **Visiting friends:** now and then Alex (dog), Schibu (llama), Schimba (leopard), Nibu (sheep with the bell) or Scheepu (sheep in the green shirt) walks across the keys (through the grass under them, when there is grass, stopping to eat the flowers it comes to), stops to look at you, and leaves. Your taps go through them; pick which ones visit, and how often, in Settings → Appearance.
- **Capitals only when you press shift**: every word is typed in lowercase otherwise ("hey", "london"), except "I" ("I'm", "I'll"), words with a capital inside them ("iPhone", "YouTube", or one you type that way), and in German, nouns and names ("Haus"). A word counts as one word however it is capitalised.
- **It learns your words**, how you spell them, and which words tend to follow which. A brand-new word comes back after you type it once: as the default when your taps clearly spell it, otherwise next to the best guess (so a one-off typo doesn't take over). After the second time, or once you pick it from the bar, it's a normal word; so is a word you spell out in the full keyboard opened for it from mini mode, or whose letters you fix as you type it. Your words count by how often you use them compared with everything you type, so typing a lot never makes the words you haven't typed yet hard to get.
- **It learns from your corrections.** Pick another word from the bar than the one it offered, in place of the same word after the same word before, twice, and next time that one leads there (*how* → *now* at the start of a sentence). A word you type there yourself as often needs more of them.
- **It learns how you tap.** If your thumb tends to land a little left of some letters, or below the keys, it learns that from the words you keep and reads your taps accordingly. It changes slowly, ignores words you corrected, and can be switched off (Settings → Typing → Learn how you tap). In mini mode it also learns whether you aim at the letters' heights (the row is staggered, so Q, A and Y share a column): once your taps show they follow the rows, how high you tap helps tell those letters apart; if you tap the middle whatever the letter, nothing changes. It learns how widely your taps scatter there too: tap precisely and it takes your taps at their word, tap roughly and the sentence counts for more.
- **Fix a word:** backspace right after a word reopens it with its alternatives. Each further backspace takes one letter off the word as you see it ("themes" → "theme"), and space keeps what is left, even a word that isn't in the list. Delete a word completely, or swipe away any finished word, and the bar offers it back with the words it could have been.
- **Go on with a word:** put the cursor right after a word that is already there and type on: the whole word is read, and what was there stays as it is (*wonder* + *ful* → *wonderful*, *schön* + *er* → *schöner*). A next word picked from the bar there gets a space first.
- **Numbers:** right after a number the bar offers its ending (16**th**, 1**st**, 2**nd**, 3**rd**), and words like *someone* or *today* also come as *some1* or *2day*.
- **It knows which words go together.** A built-in model of which words follow which (word pairs from everyday sentences on [Tatoeba](https://tatoeba.org), mixed with word-pair counts from fiction books) helps read your taps: after *let's* the same rough taps give *go*, after *have* they give *to*; after *depends*, *on* rather than *in*. Where it knows the two words before, it goes by both (from Tatoeba's sentences): after *on my*, *way*; after *good night*, *sleep*.
- **It reads the whole sentence.** A small network that runs on the phone (word embeddings and one GRU layer, about 3.9 MB and 30,000 words per language, trained on film dialogue, Tatoeba's sentences and messages people wrote) reads all the words of the sentence so far, not just the last two, and says what is likely next. It helps read your taps and picks the next-word suggestions together with the word pairs. On sentences it never saw, typed roughly in mini mode, it takes words right from 92 to 96 in a hundred (German). It reads the sentence in the background after each word, so typing never waits for it, and nothing it reads leaves the phone.
- **The network learns how you write.** As you type, it is nudged towards the words you use where you use them: a correction to its last layer, about 120 KB per language, kept on the phone. A word is learned only once three more follow it or you leave the field, so a word you delete straight away never is; private, email and web address fields teach it nothing, and *Forget learned words* clears it. The effect is small beside the word pairs it learns from you anyway: typing four people's messages in order, about 2 more words in 1,000 came out right in the later ones.
- **Next-word predictions** after a space, from that model and from the word pairs you actually type. They go by the word before the cursor, so they stay right after you move the cursor or come back to text you wrote earlier. Your own word pairs are mixed with the model's: the more you have typed after a word, the more your habits decide what comes next. It also remembers what you type after two words in a row, so your own phrases come back: type *see you at the gym* a few times, and after *at the* it offers *gym*; the same phrases help read your taps.
- **It follows the conversation.** Words you typed lately in the same app, and the text already in the field (an email you're answering), count more for a while: once *dentist* came up, rough taps find it more easily and it's offered where it fits. Each app keeps its own, older topics fade as you type on, and it is kept in memory only (see [Privacy](#privacy)).
- **Typing statistics** (Settings → Typing statistics) show how often your words are kept as typed, picked from the bar or fixed, per mode, so you can see whether a setting helps you. Counts only, no words, and they stay on the phone.
- **Hold a suggestion** and drag it into the bin to remove it for good (let go anywhere else to keep it).

### 👆 Gestures

| Swipe | Does |
|---|---|
| ← left | Delete the last word (punctuation after it goes first) |
| → right | Space |
| ↑ up (mini mode) | Open the full keyboard |
| ↓ down | Switch between letters and numbers |
| ↓ down from the suggestion bar (full keyboard) | Back to mini mode |
| ↗ up and right | Enter |
| ↖ up and left (anywhere between flat-ish and steep) | Switch between English and German |

How sensitive swipes are (shortest swipe, flick speed, long swipe, straightness) is adjustable, with an explanation for each slider.

### 🌲 One-handed

For typing with one thumb, the keyboard can keep to one side, narrower:

- **Double-tap the pine sapling** at the left of the grass and it moves to the left; **double-tap the mushroom** at the right and it moves to the right. Fog rolls in over the side it leaves, and slowly lifts from the treetops down.
- Out of the fog comes a **dark forest**. It's made from your theme's own colours, and the keyboard fades into it through mist. The trees grow lower and sparser towards the keyboard, and the forest is different each time. Something in there is watching: red eyes blink between the trunks now and then (tap once and they hide).
- **Double-tap the forest** to bring the keyboard back to full width: the trees sink into the grass, and the pine and the mushroom come up again.
- The keyboard remembers its side. How wide it is: Settings → Size & position → *One-handed width* (50–90%).

### 🔄 Checking for updates

Settings → **Check for updates** asks GitHub for the newest release. If it is newer than the installed version it shows the size, and **Download** opens the APK's link in your browser, which downloads it; open the file from there to install it over the current version (Android only accepts it if it is signed with the same key). **What's new** opens the release page. It only runs when you tap the row; nothing is checked in the background.

The app deliberately does not download or install anything itself: that needs Android's "install unknown apps" permission, which Google Play Protect treats as a warning sign (an earlier version asked for it and was flagged as harmful).

### 😀 Emoji, 📋 clipboard and GIFs

<p>
<img src="docs/screenshots/mini_emoji.png" width="49%" alt="Emoji panel">
<img src="docs/screenshots/clipboard_panel.png" width="49%" alt="Clipboard panel">
</p>

- **Emoji panel:** every Unicode emoji, your most-used first, with tabs to jump between groups. Open it from the zoom (☺) or by holding the comma: the emoji pop up in a ripple from there.
- **Clipboard:** your last 30 copies (kept for 7 days, or 1 day or 1 hour if you prefer) as cards, dealt onto the keyboard when you open it from mini mode's symbol row. Tap to paste; hold a card to pin it (it stays, first in the list) or delete just that one, or tap the bin at the top to clear all but the pinned ones. A cleared history stays gone, even while it is still on Android's clipboard. One-time codes and card numbers go by themselves after 10 minutes, unless pinned. Anything copied from a password or private field is skipped, nothing is shown while the phone is locked, and the history can be switched off (Settings → Typing).
- **Your words:** everything the keyboard learned is listed in Settings → Typing → Your words, to look through, correct, add to and delete one by one, and to bring back words you dragged into the bin.
- **Screenshots in the clipboard** (off until you turn it on: Settings → Typing → Clipboard → *Screenshots in clipboard*): every new screenshot shows up in the clipboard panel on its own, so you can send it straight away: take the screenshot, open the clipboard, tap it. Edit it first, from the screenshot toolbar or in the Gallery, and only the edited picture stays: for 30 minutes after a screenshot comes in, one deleted from the photo library leaves the clipboard too, and one edited in place is swapped for its edited version. This needs **access to your photos** (Android asks when you turn it on; choose *Allow all*, as "selected photos" never includes new screenshots). Continuum only looks at the **Screenshots** folder, and the pictures are **not used for anything else**: they're not scanned or learned from, never sent anywhere, and stay on the phone like any other clip, deleted with the clipboard history. It **can always be turned off** again, and the photo access can be taken back any time in Android's app settings.
- **GIF search** with [KLIPY](https://partner.klipy.com): search, tap and the GIF is sent as a real animated GIF (apps that can't take GIFs get the link). It needs your own free KLIPY key, entered in the app. Don't want GIFs? Turn off **Show GIFs** and the GIF tab disappears from the emoji panel.

### 🎨 Themes

<p>
<img src="docs/screenshots/theme_dracula_mini.png" width="49%" alt="Dracula theme">
<img src="docs/screenshots/theme_solarized_light_mini.png" width="49%" alt="Solarized Light theme">
<img src="docs/screenshots/theme_tokyo_night_mini.png" width="49%" alt="Tokyo Night theme">
<img src="docs/screenshots/theme_gruvbox_mini.png" width="49%" alt="Gruvbox theme">
</p>

- **Chameleon** (the default): the keyboard takes on the colour of the app you're typing in, picked from the app's icon, so WhatsApp gets a green keyboard and Instagram a pink one. No two apps share a colour.
- **Random:** a new dark palette each time the keyboard opens, one of 100 after colour combinations in Sanzo Wada's *A Dictionary of Color Combinations*. The background is always a dark, muted tint; the top and bottom rows share one colour, the middle row and the numbers another, and the suggestions, shift and backspace a third. It stays the same while you move between fields.
- Or a fixed theme: **Dark, Light, Nord, Nord Light, Dracula, Gruvbox, Solarized Dark, Solarized Light, Catppuccin, Tokyo Night, One Dark**.
- The home-row letters (A S D F …) are tinted so you can find your place at a glance.

### ⚙️ Settings

<img src="docs/screenshots/settings.png" width="32%" align="right" alt="Settings home page">

The settings are grouped into sections, each on its own rounded card: **Look & feel** (appearance, size & position, animation, seasons & festivals), **Typing** (typing, gestures, text shortcuts), **Extras** (GIFs, typing statistics) and **Help & app** (guide, updates, reset, version).

- **Appearance:** theme and layout (QWERTZ or QWERTY).
- **A tree for the cursor:** a pixel tree stands at the right of the grass, rising over the keys a little see-through, so the letters behind it can be read; touches on its leaves go to the keys under it (taps, holds, swipes), so typing is unaffected. **Double-tap its trunk**, or the grass below and a little beside it, to turn the cursor mode on: night falls (the suggestion bar and keys all but vanish, the tree glows like a lamp and lights the grass and animal near it, stars and fireflies come out), and sliding anywhere moves the cursor, sideways for characters and up or down for lines, with the fireflies swarming round your finger in any direction and leaving sparks behind it Double-tap anywhere on the dimmed keys to select the word at the cursor (the fireflies turn amber), double-tap and slide to stretch the selection from that word (sideways by characters, up and down by lines, the word always stays), triple-tap to select everything; a moment after you let go two glass jars appear, Copy and Cut, with the fireflies hovering between them: tap one: the fireflies pour into it first, its lid clicks shut, the other jar disappears and the day comes back (the cursor mode ends); or tap elsewhere to drop the selection. Double-tap there again to stop; it also stops by itself after a few seconds without a touch, when you leave the keys or hide the keyboard. A single tap only shakes the tree. It stands above Android's gesture bar. It needs the grass (Space below keyboard above 0).
- **Size & position:** separate heights for the mini keyboard, the full keyboard and the suggestion bar, plus the space under the keys: pixel grass grows there from the bottom of the screen up to the keys, as tall as you set it (0 for none), with a few flowers in it. The keys always sit above Android's navigation bar or gesture handle. On Android 16+ you can hide Android's own keyboard buttons to get that space back. The pale gesture line is Android's own and can't be hidden by a keyboard; the keyboard keeps its keys above Android's gesture area instead. The wind in the grass dies down 20 seconds after the last touch, so a keyboard left open costs no battery.
- **Seasons & festivals:** now and then, not every time, the keyboard opens with something of the season or the day, faint and behind the letters.
  - *Winter:* falling snow that settles on the grass and the tree, snow on the letters that a tap shakes off, footprints and tyre tracks, Schibu in a scarf, northern lights over the cursor mode.
  - *Spring:* the tree in blossom, flowers coming up as you type, a butterfly, a lamb behind the sheep.
  - *Summer:* dandelion seeds on a swipe, a bee, a rare shower with a rainbow, Schimba napping in sunglasses.
  - *Autumn:* the tree turning and thinning out over the weeks, gusts of leaves on a swipe, a leaf pile to jump into, more mushrooms.
  - *Dashain, day by day:* the jamara growing from Ghatasthapana on, Fulpati's flowers, Maha Ashtami's bells, the cars blessed on Maha Navami, tika from Vijaya Dashami, Kojagrat's full moon, and kites and a bamboo swing all through.
  - *Tihar, day by day:* the crow, Alex in a garland on Kukur Tihar, lights and fireworks for Laxmi Puja, the cow, the seven-coloured tika of Bhai Tika, and diyas on all five days.
  - *Also* Christmas, New Year, Halloween and Easter.

  Each has its own switch. You also set how often it happens (often, sometimes, rarely), the season (by the date, or a fixed one) and the southern hemisphere, and *Try one now* shows any of them at once. Nothing shows in battery saver, with Android's animations off or in password fields, and everything stands still 20 seconds after your last touch. The days of Dashain and Tihar are worked out from the moon for 2026 to 2050; Nepal's official calendar may put one a day earlier or later.
- **Typing:** words (language, autocorrect, auto-capitalisation), keys & vibration (how long to hold for the zoom, and for a key's small character: longer, so a slow tap still types the key; key vibration on or off and its strength), the clipboard (history, how long copies are kept, *Screenshots in clipboard*), and *Forget learned words*.
- **Gestures:** swipe sensitivity, each slider explained.
- **GIFs:** show or hide the emoji panel's GIF tab, and your KLIPY key.
- **Guide:** everything about using the keyboard, right in the app.
- **Check for updates:** looks for a newer release on GitHub and opens its download link (see below).
- **Save a backup / Restore a backup:** your learned words (both languages, and what the next-word network learned from you), text shortcuts, how you tap, emoji used, typing statistics and settings, in one file locked with a password you choose, saved wherever you like (Downloads, a USB stick, a cloud drive). Restore it here or on a new phone: it replaces what was learned there, and the keyboard starts again. The clipboard is never in it. Without the password the file can't be opened, so keep it safe. The row says when you last saved one, and a month after that (or a month after you first open the settings) a reminder appears at the top of the settings page; *Later* asks again a week on.
- **Reset to defaults:** one tap puts every setting back (learned words and your KLIPY key are kept).

Every slider starts in the middle of its range, so there's as much room to go up as down.

<br clear="right">

## Privacy

A keyboard sees everything you type, so this matters:

- **Nothing you type leaves your phone.** Word prediction, learning and the clipboard all run and stay on the device.
- **The only network use is GIF search and the update check.** When you search, the search words, an anonymous ID and your KLIPY key go to `api.klipy.com` over HTTPS. When you tap *Check for updates*, the app asks `api.github.com` for the latest release, with nothing about you or your phone (only a generic user agent); it never checks on its own. Nothing else is ever sent.
- **No cloud backup:** learned words, settings and your KLIPY key are excluded from Android backup and device-to-device transfer. A backup you save yourself (Settings → Save a backup) goes only where you put it, locked with AES-256-GCM under a key made from your password with PBKDF2-HMAC-SHA256 (600,000 rounds); it holds your KLIPY key too, and never the clipboard.
- **Password and number fields** are never predicted or learned from, and email, web address and private (incognito) fields teach it nothing.
- **What a conversation is about** (the words you typed lately in an app, and the text already in its field) is kept in memory only, never saved, and gone when the keyboard stops; it is never fed from password, number, email, web address or private fields, and stays with the app it came from.
- **Permissions:** Internet, used only for GIFs and *Check for updates*; vibration, used only for the tick on key presses (Settings → Typing → Vibrate on keys); and photos, used only for *Screenshots in clipboard*: Continuum reads only new pictures in the Screenshots folder to put them in the clipboard panel, and uses them for nothing else. That one is off until you turn it on (Settings → Typing → Clipboard), and works without access to any other photo. No contacts, no location.
- **HTTPS only:** plain-HTTP traffic and user-installed certificate authorities are refused.

## Build it yourself

You need [Android Studio](https://developer.android.com/studio) (or JDK 17+ and the Android SDK).

```sh
git clone https://github.com/brownLlama/continuum.git
cd continuum
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or open the folder in Android Studio and press **Run**.

<details>
<summary>Project layout</summary>

All code lives in `app/src/main/java/com/brownllama/continuum/`:

| Package | What's in it |
|---|---|
| *(root)* | `ContinuumIME` (the keyboard service: editing, composing, learning), `SettingsActivity`, `Prefs` |
| `keyboard/` | `KeyboardView`, a single custom view that draws and handles everything; layouts, icons, emoji |
| `prediction/` | `Decoder` (tap → word scoring and typo correction), `Dictionary`, `UserModel` (learned words) |
| `theme/` | `KeyboardTheme` (the presets) and `AppThemes` (Chameleon's per-app colours) |
| `gif/` | KLIPY client and the GIF feed |
| `clipboard/` | Clipboard history |

The word lists hold about 50,000 English and 55,000 German words: the commonest in film subtitles ([hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords)), and the everyday and modern ones subtitles lack ([wordfreq](https://github.com/rspeer/wordfreq)). The scripts that build them are in [`tools/`](tools/README.md).
</details>

## How releases are made

Two GitHub Actions workflows live in `.github/workflows/`:

- **Build** (`build.yml`) builds the app on every push and pull request. The debug APK is attached to each run as an artifact.
- **Release** (`release.yml`) runs when a version tag is pushed, or from the Actions tab (**Run workflow**, with a version such as `0.1.0`), which creates the tag itself. It builds a signed release APK, attaches it (plus checksums) to a new GitHub release with generated release notes, and that release becomes the download link above.

```sh
git tag v1.0.0
git push origin v1.0.0
```

Signing uses four repository secrets: `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`. For local release builds, put the same values in a git-ignored `keystore.properties`.

## How it was built

Continuum is a personal project, made because I missed Minuum. I designed it, decided how it should look and behave, and tested every version on my own phone. The decoder, the learning model and the typo correction were shaped by reading how open-source keyboards such as AOSP LatinIME solve the same problems.

If you find a bug or something that feels off, please [open an issue](https://github.com/brownLlama/continuum/issues).

## Credits

Full licence texts and notices are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

- **Minuum** by Whirlscape, the original one-row keyboard this project continues in spirit.
- Word frequencies from [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords), built from [OpenSubtitles](https://opus.nlpl.eu/OpenSubtitles.php) (word lists under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/); `app/src/main/assets/words.txt` and `words_de.txt` are made from them and stay under the same licence).
- Modern and everyday words from [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer ([CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/)); German capitals and ß also from [Global Voices](https://globalvoices.org) (CC BY 3.0) and the [German Wiktionary](https://de.wiktionary.org) (CC BY-SA 4.0).
- Common misspellings from Wikipedia's [Lists of common misspellings](https://en.wikipedia.org/wiki/Wikipedia:Lists_of_common_misspellings/For_machines) (CC BY-SA 4.0).
- Emoji data from Unicode's [emoji-test.txt](https://unicode.org/Public/emoji/16.0/emoji-test.txt) (Unicode License V3).
- AndroidX, Material Components and the Kotlin standard library (Apache 2.0).
- Colour palettes (colour values only) from [Nord](https://www.nordtheme.com/), [Dracula](https://draculatheme.com/), [Gruvbox](https://github.com/morhetz/gruvbox), [Solarized](https://ethanschoonover.com/solarized/), [Catppuccin](https://catppuccin.com/), [Tokyo Night](https://github.com/enkia/tokyo-night-vscode-theme) and [One Dark](https://github.com/atom/atom/tree/master/packages/one-dark-ui).
- GIF search by [KLIPY](https://klipy.com).
