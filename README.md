![Cheppandi: talk to your Android TV in Telugu](docs/cover.jpg)

# Cheppandi (చెప్పండి)

A voice helper for Android TV, made for parents who find a smart TV difficult. They press one button on the
remote and talk in Telugu. The TV speaks first, tells them which movies it has, and plays the one they choose.

> **TV:** చెప్పండి, సినిమా పెట్టమంటారా?
> **Parent:** అవును, పెట్టు
> **TV:** tells them the movies in its storage, and asks which one to play
> **Parent:** రెండోది పెట్టు
> **TV:** plays the second movie

**[Try the talk in your browser](https://dineshkrishna9999.github.io/#tv)**. It is a scripted demo, so it needs no install and no key.

It uses the [Gemini Live API](https://ai.google.dev/gemini-api/docs/live) with your own key. Tested on one TV:
a TCL Smart TV Pro (G09, Android 12). It is an early version.

## Screenshots

| The TV speaks first | Choose by voice or with the remote |
|---|---|
| ![The TV asks if it should play a movie](docs/speaking.jpg) | ![A movie card selected with the remote](docs/choose.jpg) |

![A movie playing](docs/player.jpg)

These are real screens of the app on an Android TV emulator. The four movies are invented samples, and their
pictures were made with an AI image generator.

## What it does

- Plays movies from the TV storage or a USB drive. New files appear by themselves.
- Searches YouTube for songs, news or anything else.
- Goes back to the dish box, by voice or with its own remote button.
- Shows every movie as a card, so the remote works too, also without internet.
- Continues a movie where it was left.
- Changes the sound track by itself when a movie gets stuck on a Dolby track.

## Privacy and cost

- The microphone is on only while the talk screen is open. There is no wake word.
- While the TV listens, your voice goes to Google. The names of your movies go to Google too.
  On the free tier, Google may use this data. Read the [Gemini API terms](https://ai.google.dev/gemini-api/terms).
- The button service sees key presses only to catch the talk and dish buttons. It cannot read the screen.
- There are no ads or analytics.
- The free tier has a limit. After that, the TV says that it cannot talk, and the cards still work.
  Google sets the [prices](https://ai.google.dev/gemini-api/docs/pricing) for paid use.

## Set it up

You need ADB, and a TV with Android 8.1 or later and a microphone that apps can use.

**Without a build:** download the APK from the [latest release](https://github.com/dineshkrishna9999/cheppandi/releases/latest).
Do step 1, then install the APK with these commands in place of step 2, and continue from step 3:

```bash
adb connect <tv-ip>:5555
adb install -g cheppandi-v0.1.apk
```

**With your own build:** you also need JDK 17 and the Android SDK (platform 34). Do all the steps.

1. Get a key from [Google AI Studio](https://aistudio.google.com/apikey). Save it as `private/gemini-key.txt`.
   Git ignores the `private` folder.
2. Build and install:
   ```bash
   ./gradlew assembleRelease
   adb connect <tv-ip>:5555
   adb install -r -g build/outputs/apk/release/cheppandi-release.apk
   ```
3. Open **Cheppandi** once on the TV, then copy the key:
   ```bash
   adb push private/gemini-key.txt /sdcard/Android/data/com.dinesh.cheppandi/files/gemini-key.txt
   ```
   The next talk moves the key to the app's private storage and deletes this copy.
4. On the TV, open Settings > Accessibility and turn on **Cheppandi talk button**.
5. Press the talk button. On TCL remotes it is the Sony LIV button.
6. Turn off USB and network debugging on the TV when you finish.

## Settings for your TV

The defaults are in `src/main/res/values/config.xml`. To change one, put it in
`src/release/res/values/my-tv.xml`. Git ignores that file.

```xml
<resources>
    <!-- The Android key code. A key test app shows it. "getevent" shows a different number, the scan code. -->
    <integer name="talk_key_code">4166</integer>
    <!-- Opens the dish box at once. 4020 is the TCL Channel button on our remote. Off by default. -->
    <integer name="dish_key_code">4020</integer>
    <string name="dish_input" translatable="false">com.tcl.tvinput/.TvPassThroughService/HW16</string>
</resources>
```

`adb shell dumpsys tv_input` lists the inputs of your TV. If your TV has a different Live TV app, change
`live_tv_package` and the same package name in `AndroidManifest.xml`.

## Code

| File | Job |
|---|---|
| `TalkButtonService` | Catches the talk button and the dish button |
| `DishBox` | Opens the input of the dish box |
| `TalkActivity` | The talk screen: greeting, turns, cards and actions |
| `LiveTalk` | The connection to Gemini Live |
| `Mic`, `Speaker` | Sound in and out |
| `Movies`, `MovieName`, `MoviePictures` | The movies, their spoken names and their pictures |
| `PlayerActivity` | The movie player |
| `GeminiKey` | Moves the key to private storage |
| `assets/prompt.txt`, `assets/tools.json` | What Gemini is told, and what it can do |

`tools/talk_test.py` tests the conversation from a Mac without any sound. `tools/make_clips.py` records the
two sentences that the TV says without internet. Both need `pip install websockets`.

## Licence

[MIT](LICENSE). It uses [OkHttp](https://github.com/square/okhttp) and
[AndroidX Media3](https://github.com/androidx/media), both Apache 2.0. This project is not connected to Google,
TCL or Sony. See also [OG TV Launcher](https://github.com/dineshkrishna9999/og-tv-launcher), a home screen for the TV.
