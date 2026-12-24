# How Tarn works

How the picture is made, where the numbers come from, and how the phone, the watch and the watch face share the work. To install or build it, see the [README](../README.md).

## How it fits together

`core/scene` is pure Kotlin with no Android in it, and draws everything made of pixels.

| File | What it does |
| --- | --- |
| `SceneRenderer.kt` | Paints the landscape in tones from 0 to 3, then an 8x8 Bayer matrix turns those into four inks. Whatever does not move is kept between frames. |
| `Look.kt`, `Palette.kt`, `Weather.kt` | Light, inks, and which hour gets which. |
| `SceneArt.kt`, `Cottage.kt` | The silhouettes, traced from the video of Pixel weather. |
| `Sheet.kt` | Numerals, knobs and icons. |
| `Card.kt` | The card on the widget, tall or `low`, and `Stage`, the same card in two layers for a page that scrolls. |
| `World.kt` | `World` is the scene with room around it, `Spot` the places in it that hold data, `Lens` the watch's camera. |
| `Dial.kt` | The round layout: rim, markers, close-ups, tile. |
| `Rim.kt` | How a card ends: outlined, dissolving or plain. |
| `Vista.kt` | The lake as the background of a watch face, with its four plates. |
| `Director.kt` | Eases between hours: handle, weather, digits, inks. |

`core/forecast` gets the weather. Open-Meteo first, MET Norway if it does not answer. Neither needs a key. Add another by implementing `WeatherProvider`. `Atlas.kt` is the list of places, `Finder.kt` looks them up by name.

`core/shared` is what phone and watch have in common on Android: storage, position, words, the panels, the summary, and `Link`, the line between the two.

`mobile` is the phone app and its widget. `wear` is the watch app and its tile. `face` is the watch face, a separate app without code.

## Where the data lives

| Place | Data |
| --- | --- |
| Sun or moon | UV index by day, moon phase at night |
| Peak | What it feels like, high and low |
| Firs | Humidity and dew point |
| Cottage and its smoke | Wind and gusts. The smoke, the rain and the reeds lean with the real wind |
| Jetty | Sunrise and sunset |
| Boat | Rain or snow |
| Reeds | The week |

`Panels.kt` fills them for both devices. `World.at` says where the camera looks and `World.mark` where a marker goes.

## Places

A place is either saved by name or live, which follows the device. One of them is the default: the widgets, the tile, the watch and the background updates use it. The list, the default and the choice about background updates live in one small file, the `Atlas`, on both devices.

Either device can change it, also while they are apart. Each entry carries the moment it changed, removals included, and the later one wins, so `Atlas.merge` gives the same list on both sides in any order. `Link` leaves the list in the Wearable Data Layer. The system delivers it as soon as the two can reach each other and wakes the other app for it, so nobody polls.

## How the watch gets its forecast

1. The phone shares every new forecast for the default place through the Wearable Data Layer.
2. When that is more than 45 minutes old, or somebody pulls the picture down, the watch asks the phone.
3. If nobody answers in nine seconds, the watch fetches its own, over Bluetooth, Wi-Fi or LTE.

So it works without the phone app, and without the phone. `WatchKeeper.kt` holds the rules.

## In the background

`Refresh.kt` on the phone and `WatchKeeper.kt` on the watch hold all of it. There is no service of our own, no alarm and no wake lock.

* With the widget on the home screen, WorkManager moves it along once an hour and fetches in the same go. Without it, every three hours, and only when there is a network and the battery is not low.
* Position in the background is the last one the system knows, or a new one from the fused or network provider at low power. The GPS provider is never asked.
* No fetching with battery saver on until the data is three hours old, and none on a metered network with data saver on.
* When the choice is no, the widget still moves along the hours it already has.
* The app only mentions battery settings when Android reports that it has restricted the app.

## Speed

The picture is the same as ever, only the work is not repeated. What the light does not touch is kept between frames, rows are shared between cores by threads with display priority, and the handle is drawn in the frame in which the finger moves. `PerformanceHintManager` tells the system how long a picture took. When changing `SceneRenderer.kt`, compare pictures before and after: the grain is easy to lose.

## The crown

`Lens` has three stops, at 2, 3 and 5 screen pixels per art pixel on a 456 pixel screen, so the picture is always sharp at rest. `TURN` in `Face.kt` sets how far to turn between stops, and the sign in front of `verticalScrollPixels` there sets the direction. The crown first goes to the lake when rain is likely within six hours, otherwise to the peak.

## The summary

The app puts a sentence together from the numbers. On phones with Gemini Nano, ML Kit may write a better one while the app is open. It only gets the forecast, stays on the phone, and is thrown away when it is too long or uses a number that is not in the forecast. The watch's tile shows it too.

## The home screen widget

It is made for five columns by two rows. `CardLayout.low` is that card: lettering at the size it has on the full card, a flatter timeline, and the bank raised in front of the lake so there is still a view in between. Any widget wider than it is high uses it. Higher ones use the full painted card.

On a low card the sky is squeezed into what is left of it, and the sun and the moon step out from behind the lettering. Everything on the ground keeps its shape.

How it ends against the wallpaper is a choice (`Edge`, cut out by `Rim`): a black outline two art pixels wide, an edge that dissolves in the same 8x8 pattern the shades are made of, or nothing but the launcher's round corners. The first two step along the grid of the picture, so the widget brings a tiny corner radius of its own to keep the launcher from cutting across them. `EdgeActivity` shows all three on the wallpaper itself. Launchers open it from the pencil on a held widget, and the app has it in its menu.

### The film

An app cannot draw on the home screen, it can only hand things to the launcher. On Android 16 and later `Film` hands over a whole film: the scene painted 40 times, eight pictures for each of five seconds, with `loop` so that the end meets the beginning. Android's Remote Compose player shows them inside the launcher, without waking the app. The document has the still art, one sheet with only the pixels that move, the lettering as separate pictures at full resolution, and a few sums that turn the second of the hour into a place on the sheet. That is between 60 and 490 KB.

* Newer builds of Android 17 refuse a document inside ordinary views, so the document is the whole widget. The clock is put together from pictures of the digits, chosen by sums on the minutes since midnight, and every place to tap is a click area whose id leads to a `PendingIntent`. The areas may not overlap, because the player keeps them in no order.
* A widget has a version for every size the launcher asks for. Android does not let documents and ordinary views mix in there either, so it is all of one kind or all of the other.
* `Document` writes the format itself, in the version that Android 16 reads. A test compares it byte for byte with Google's library, which is still an alpha and only used for that.
* After a tap the same document goes ahead with a picture that stands still, because the film takes a moment to make.
* If the film is refused anywhere on its way, the widget goes back to ordinary views (`TarnWidget.still`), and the widget settings say what Android had against it.
* Android 17 shows nothing with more than 20 MB of pictures, so a very large widget gets a shorter round.
* The player looks which picture is due at most 20 times a second. Android 16 has no such limit in its format. It stops when the home screen is out of sight.
* There is no film while the phone saves battery or animations are turned off, checked at every update, nor with the switch in the widget settings turned off.
* `FilmTest` plays it in the players of Android 16 and 17, inside the view launchers use, and compares the picture with the renderer and the clock with Android's own.

## The watch widget

A Pixel Watch shows full screen tiles and lists them as widgets, so `LakeTile` is all there is. The partial height cards of Glance for Wear are only shown on watches that support them, and a second service in the same group can keep the tile off the list.

## The watch face

Wear OS no longer runs faces with code in them. A face is a document in the Watch Face Format, and its app may hold nothing but resources. So the work is shared:

- `FacePicture` in `wear` is a complication data source that hands out one full screen picture: the lake, painted by the same renderer, with the city and the temperature. It gives this hour and the next three at once, so the picture changes on the hour without waking the app. `FaceAlbum` keeps them until the forecast changes. When even this hour is missing it goes out alone, to be quick, and the others follow. `WatchKeeper.redraw` asks for a new picture when there is a new forecast. The sample the watch shows meanwhile is transparent, so the pictures below stand in for it.
- `face` shows that picture and draws the time, the date and four slots over it. Until the picture is there, or without the app, it shows one of eight pictures of its own.

The lake moves. What `FacePicture` hands over is a sheet of 40 pictures, eight for each of five seconds, and the face slides it along with the clock (`Film`). For that `SceneRenderer.loop` fits every wave, drop, flake and flap of a wing into five seconds, so the end meets the beginning. Clouds hardly move in that time and stand still. `IndexedPng` keeps a film to 90 to 230 KB, small enough to hand over. While the watch rests nothing moves and nothing is painted. Version 1.0 of the face shows a picture that stands still, and still gets one.

The slots start with heart rate and steps, and two empty ones. The makers' other numbers have no public names, so those are chosen on the watch: hold the face and edit it. A slot takes a picture and a short text, and draws a ring for anything with a range or a goal. At rest there is only the outline of the time and a little light on the lake, about a tenth of the pixels.

The sun and the moon stay in the valley between the mountain and the cottage here (`SceneRenderer.valley`), because the time takes up the sky.

Nothing in `face/src/main/res/raw` or `drawable-nodpi` is made by hand. After a change to the scene, `Vista` or `FaceDocument`, run `tools/face/update.sh`. A test fails when the document is out of date. `tools/face/render.py` draws the face from its document, to look at it without a watch.

To change where a slot gets its number from by default, also give the slot a new `slotId`: the watch only looks at the default the first time it sees one. Slot 0 is the lake, and `SAFE_WATCH_FACES` in the watch app's manifest lets the face have it without asking.

## Limits

Android sends widgets taps, not drags. The clock on a still widget is a `TextClock`, which the system updates every minute, and launchers do not load an app's own fonts in it.

The scene was painted for a day with sunrise at 6:15 and sunset at 20:02. `SunClock` stretches the real day onto that one, so a short winter afternoon still passes through gold, sunset and dusk.

Coordinates are rounded to two decimals, about a kilometre, before they leave the device.
