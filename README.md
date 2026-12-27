# Novel Voice

An Android app that turns English web novels into audio files you can play without
internet. It reads a backup made by [LNReader](https://github.com/LNReader/lnreader)
or an `.epub` file, and uses any voice app installed on the phone.

Reading aloud inside a reader app pauses between sentences, because it asks for the
voice one sentence at a time. A finished file has no such pauses.

## Use

1. In LNReader, download some chapters. Make a **Local Backup** with only
   **Library data** and **Downloaded chapters**.
2. In Novel Voice, press **Open a backup or EPUB** and choose the novel.
3. Choose the voice and the speed in **Voice and speed**, and press **Try it**.
4. Select episodes and press **Make audio**. You can close the app or turn off the screen.
5. The files are in **Music / Novel Voice**, or in the folder you chose with **Folder**.
   Each novel has its own folder there.

**Preview** shows every chapter before you make audio, with its length. Take away the check
mark of a page that isn't story, such as contents or credits, or open the chapter and tap
the paragraphs to leave out. Pages with only pictures are left out by themselves.

Hold a paragraph there to leave that line out of **every** chapter, or to open **Word
fixes** (also in the menu of the novel): write a name the way it sounds, and the voice says
that. The text on the screen stays the same.

**Voice and speed** can use a second voice for dialogue. It takes longer, because every
change of voice is a recording of its own.

In the player, **Bookmark** saves a moment. **Places** lists the bookmarks, and the last 10
places where you stopped or jumped away. **Search** finds text in the whole novel and plays
from there. The menu also has the text size, and light or dark colors.

**Previous** and **Next** go from chapter to chapter, also with the buttons of headphones and
the car. A tap on the chapter's name between them shows the list.

**Backup**, in the menu of the main screen, saves the novels, positions, bookmarks, word
fixes and settings in one zip, but not the audio. It can do that by itself, from every 6
hours to every week, and keeps as many as you choose. The backups go into `backup` inside
the audio folder, or into any folder you choose. After a restore on another phone, choose
the audio folder, and the app finds the files by their names.

To delete audio, select episodes and press **Delete**. The menu of a novel can also delete
everything you heard, once or always. The text stays. Tap an episode that is waiting or
recording to cancel only that one.

The voice is made about as loud as music, because voice apps record quietly.

Tap a finished episode to play it. The text follows the voice, a tap on a paragraph jumps
there, and it remembers where you stopped. After a long break it goes back a few seconds. It has a speed setting and a sleep timer, and it
works with the screen off, with headphone buttons and in the car. The files also play in any
other player.

**Find a novel** writes a question for an AI app that can search the web, from a link, a
title, a description, or a video file. In a video app or the gallery you can also press Share
and choose it. The video goes to the AI app together with the question.

Some books put a whole part, or everything, in one page. The app cuts it at the places in
the table of contents, at lines such as "Chapter 5", or at headings. What is still much
longer than an episode is cut by size.

A zip with several EPUBs works too: join them into one novel, for the volumes of a series,
or add them one by one.

A newer backup of the same novel adds only the new chapters.

Phones end long work to save battery. The first time you make audio, the app asks to go on
while the screen is off. Allow it, and set the battery use of the voice app to unrestricted
too. If the work is ended anyway, it starts again within about 10 minutes, or when you open
the app, and continues where it was.

## Build

Open the folder in Android Studio, or run `./gradlew assembleDebug`. The app itself uses
no libraries, only Android (10 or newer).

To update an app that is already installed, it must be signed with the same key. Put
`novel-voice.jks` and `keystore.properties` in this folder. They are not in git. Without
them Android Studio uses its own key, and you must uninstall the old app first. The audio
files stay.

### Build on GitHub

After every push to `main`, GitHub runs the tests and builds the APK (**Actions**). When
`versionCode` and `versionName` in `app/build.gradle` are new, it also publishes the APK
under **Releases**, where the phone can download it.

It needs the signing key once. In the folder with the two key files, make the text of the
key with `base64 -w0 novel-voice.jks`. Then, on GitHub, under **Settings, Secrets and
variables, Actions**, add two repository secrets:

| Name | Value |
|---|---|
| `SIGNING_KEY` | that long text |
| `SIGNING_PROPERTIES` | everything in `keystore.properties` |

## How it works

| Part | What it does |
|---|---|
| `book/BookFile` | Finds the novels in a backup or EPUB, and reads their chapters |
| `book/Html` | Gets the text out of a page, even when its HTML has mistakes |
| `book/ChapterFinder` | Finds the chapters inside a page that has many |
| `book/Cleaner` | Removes notes that aren't story, and repeated titles |
| `audio/Loudness` | Makes the voice as loud as music |
| `Backup` | Everything but the audio in one zip, and back |
| `BackupFolder`, `BackupJob` | Where the backups are, and the automatic ones |
| `book/Place` | A bookmark, or where you stopped |
| `book/Fixes` | How words are said, and lines to leave out everywhere |
| `book/Dialogue` | Finds what characters say, by the quotation marks |
| `book/Library` | Saves novels, episodes and the queue as JSON files |
| `book/TextSplitter` | Cuts text into pieces of up to 700 letters, after a sentence |
| `audio/Speaker` | Asks a voice app to save a piece, and waits |
| `audio/EpisodeMaker` | Records every piece, tries again after errors, and joins them |
| `audio/Wav`, `AacFile` | Trims silence, and writes the `.m4a` file |
| `SaveFolder` | Saves files in Music, or in the folder you chose |
| `book/FindPrompt` | Writes the question for finding a novel |
| `Background` | Asks to work with the screen off, and starts ended work again |
| `MakerService` | Works through the queue in the background, with a notification |
| `player/PlayerService` | Plays episodes in the background, with buttons on the lock screen |
| `book/Line` | A paragraph and the second when it is read |
| `ui/` | The screens |

**Why no voice inside the app?** Android gives every voice app the same interface
(`TextToSpeech.synthesizeToFile`). So this works with online and offline voices, it has no
internet permission, and nothing here breaks when a voice service changes.

**Why `.m4a` and not `.mp3`?** Android can't write MP3 without extra libraries. M4A plays
in the same players.

**Why keep the pieces?** They stay in the cache until the episode is finished. After a stop,
a crash or a restart it continues with the next piece.

## Tests

`app/src/androidTest` runs on an emulator, not on your own phone, because it empties the
list of novels. It has its own voice app that "speaks" tones. See `TestRunner`. GitHub runs
all of them after every push, and publishes a new version only when they pass.

## How it was made

I chose the features and tested each version on my own phone and tablet. Claude, an AI
assistant, wrote most of the code.
