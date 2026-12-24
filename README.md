# Tarn

A pixel art weather app for Android phones, their home screens and Wear OS. One lake, every hour of the day, every kind of weather, four inks at a time.

The picture comes from [Pixel weather](https://chatcn.dev/docs/components/pixel-weather), a web component designed by [Aaditya Chowdhury](https://x.com/AadiChowdhury7) for [chatcn](https://chatcn.dev). Tarn redraws that scene in Kotlin and takes it to the phone and the wrist.

<p align="center">
  <img src="docs/media/phone.webp" width="320" alt="Dragging through the day in the phone app: mist at 7, sun at noon, rain at 3, sunset at 7 and a full moon at 10">
  &nbsp;&nbsp;
  <img src="docs/media/watch.webp" width="320" alt="The watch app: the crown moves in on the lake, a tap opens wind, rain, the moon and the week">
</p>

<p align="center">Full quality: <a href="docs/media/phone.mp4">phone.mp4</a> · <a href="docs/media/watch.mp4">watch.mp4</a> · <a href="docs/media/face.mp4">face.mp4</a></p>

## What is in it

| Folder | What it is | Needs |
| --- | --- | --- |
| [`mobile`](mobile) | The phone app and its home screen widget | Android 12 |
| [`wear`](wear) | The watch app and its tile. Works without the phone | Wear OS 6 |
| [`face`](face) | The watch face, a separate app without code | Wear OS 6 |
| [`core`](core) | What they share: `scene` paints the lake, `forecast` gets the weather, `shared` holds places, storage and the line between phone and watch | |
| [`tools`](tools) | Draws the pictures of the watch face again after a change to the scene | |

How it all works is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### Phone

Drag along the hours and the light, the weather and the colours follow. Below the lake are the week and a card for each number. Places can be saved by name or follow the device, and the watch gets the same list. English and Spanish.

<p align="center"><img src="docs/media/phone-screens.png" width="860" alt="A snowy day, the cards with wind, humidity and sunset, the list of places, and the three edges of the widget"></p>

### Home screen widget

Made for five columns by two rows, and it stretches from there. It moves along with the day, a tap on an hour shows that hour, and a tap on the clock opens the clock app.

On Android 16 and later the picture moves too: the lake, the rain, the snow, the stars. Android plays it without waking the app, and it stands still while the phone saves battery.

<p align="center"><img src="docs/media/widget-moving.webp" width="860" alt="The widget at noon, in the rain, at sunset and at night, with the lake and the weather moving"></p>

Its edge against the wallpaper is a choice: a black outline, a dissolving edge or none. Hold the widget and tap the pencil, or use the menu in the app. The switch for the movement is there as well.

<p align="center"><img src="docs/media/widget.webp" width="860" alt="The widget with a black outline and with a dissolving edge, on a light, a dark and a colourful wallpaper"></p>

### Watch

The crown moves in on the lake, where every number has its place: wind at the cottage, sunset at the jetty, rain at the boat, the week in the reeds. There is a tile too.

<p align="center"><img src="docs/media/watch-details.png" width="860" alt="UV index, feels like, humidity, wind, sunset, rain and the week on the watch, and the tile"></p>

### Watch face

The lake as it is right now where you are, moving, with four slots for heart rate, steps or whatever else the watch offers.

<p align="center"><img src="docs/media/face.webp" width="560" alt="The watch face at sunset, in the rain, at night and in the snow, with the water moving"></p>

## Download

The [latest release](https://github.com/Caballosanex/Tarn/releases/latest) has three APKs:

| File | Goes on |
| --- | --- |
| `Tarn-phone-1.2.0.apk` | The phone |
| `Tarn-watch-1.1.0.apk` | The watch |
| `Tarn-face-1.1.apk` | The watch. Install the watch app too, or the face only has its built-in pictures |

You need `adb`, which is part of the [Android platform tools](https://developer.android.com/tools/releases/platform-tools).

### Phone

Open the APK on the phone, or with USB debugging on:

```sh
adb install -r Tarn-phone-1.2.0.apk
```

### Watch

1. On the watch, open Settings > System > About > Versions and tap Build number seven times.
2. In Settings > Developer options, turn on ADB debugging and Wireless debugging, on the same Wi-Fi as the computer.
3. Tap Pair new device. It shows an address and a code, only for pairing:

   ```sh
   adb pair <address>:<pairing port>
   ```

4. Go back one screen. The address there has another port, and that is the one to connect to:

   ```sh
   adb connect <address>:<port>
   ```

5. Install both:

   ```sh
   adb -s <address>:<port> install -r Tarn-watch-1.1.0.apk
   adb -s <address>:<port> install -r Tarn-face-1.1.apk
   ```

6. Open Tarn on the watch once, so it has a place and a forecast.
7. Hold the current watch face and choose Tarn, or pick it in the Pixel Watch app. To change what the four slots show, hold it again and edit it.
8. Turn Wireless debugging off again. It uses battery.

If the watch does not offer the face or the tile, these two commands put them there:

```sh
adb -s <address>:<port> shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation set-watchface --es watchFaceId dev.asanchezbl.tarn.face
adb -s <address>:<port> shell am broadcast -a com.google.android.wearable.app.DEBUG_SURFACE --es operation add-tile --ecn component dev.asanchezbl.tarn/dev.asanchezbl.tarn.watch.LakeTile
```

## Build it yourself

You need JDK 21 and the Android SDK with platform 37.2. Android Studio brings both: open the folder and pick `mobile`, `wear` or `face`. From a terminal, set `ANDROID_HOME` to the SDK and run:

```sh
git clone https://github.com/Caballosanex/Tarn.git
cd Tarn
./gradlew :mobile:assembleRelease :wear:assembleRelease :face:assembleRelease
```

The APKs end up here:

```
mobile/build/outputs/apk/release/mobile-release.apk
wear/build/outputs/apk/release/wear-release.apk
face/build/outputs/apk/release/face-release.apk
```

To build and install in one go, with one device connected: `./gradlew :mobile:installRelease`, and the same for `wear` and `face`. No API key is needed.

### Signing

Release builds are signed with the debug key of the computer that builds them, which is fine for installing them yourself. Two things follow from that. The phone and the watch only talk to each other when both apps have the same signature, so build both on the same computer. And Android refuses an update with another signature, so before you install your own build over the APKs from the release, uninstall those, or sign with the same key:

```properties
# ~/.gradle/gradle.properties
tarn.keystore=/path/to/debug.keystore
```

### Tests

```sh
./gradlew test
./gradlew :mobile:testDebugUnitTest :wear:testDebugUnitTest -Ptarn.shots=/tmp/shots   # also saves what the screens draw
```

The two walks at the top of this page are drawn by the tests as well, frame by frame:

```sh
./gradlew :mobile:testDebugUnitTest --tests '*ReelTest*' -Ptarn.reel=/tmp/phone
./gradlew :wear:testDebugUnitTest --tests '*ReelTest*' -Ptarn.reel=/tmp/watch
```

And so is the moving widget, by Android's own player: `--tests '*FilmOnNextAndroidTest.reel' -Ptarn.reel=/tmp/widget`.

## Credits

The scene, its palettes and the timeline are the design of [Aaditya Chowdhury](https://www.heyaadi.com) ([@AadiChowdhury7](https://x.com/AadiChowdhury7)), from [Pixel weather](https://chatcn.dev/docs/components/pixel-weather) in [chatcn](https://chatcn.dev). Tarn has none of the component's code: the picture was redrawn from its video, and then extended with more weather, a wider view and the layouts for the watch. Tarn is not affiliated with chatcn. What you may do with the original is in the [chatcn license](https://chatcn.dev/docs/license).

Weather by [Open-Meteo](https://open-meteo.com) (CC BY 4.0) and [MET Norway](https://www.met.no/en) (CC BY 4.0). Place names © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors. Lettering is a renamed subset of Instrument Sans, under the [SIL Open Font License](licenses/OFL.txt).
