# The app for Android

The one for the iPhone has [its own page](../ios/README.md). This one talks to the camera itself and holds nothing from the apps of Samsung. It is written from [docs/PROTOCOL.md](../docs/PROTOCOL.md).

## What it does

One button connects, and the app opens the screen for the mode chosen on the camera: the viewfinder for *Remote Viewfinder*, the copy of photos for *MobileLink*.

- Finds the camera's Wi-Fi, joins it and stays on it, although it has no internet access. Since Android 10 the phone shows its own panel for this.
- Sees when the flash is taken off the camera or put back: without one, the flash shows as off and cannot be chosen.
- Warns before it focuses where the live view is too dark or too plain, since an NX3000 sometimes closes the link while it searches there. A second touch focuses anyway. Needs Android 7.
- When the camera closes the link by itself, as an NX3000 sometimes does while it focuses, the app looks for it for about three minutes, connects again and puts back the settings chosen on the phone. "Remote Viewfinder" may have to be started again on the camera. When no image comes after that, the app starts the viewfinder of the camera once more by itself.
- Live view decoded by the phone, with as little delay as possible: only the newest image is drawn, and when the decoder of the phone keeps images back, the one of Android takes its place. That one keeps two images too, unless it is given empty ones in between, which the app does.
- Mode, shutter speed, aperture, compensation or exposure level, ISO, white balance, metering, drive, quality, size, flash, AF and storage.
- When the camera chooses the speed, the aperture or the ISO without saying which one, as an NX3000 does in Auto, the screen shows AUTO rather than a wrong value.
- Touch focus, photo, burst, self-timer with a countdown on the phone, movies, power zoom. The volume keys also work as a release button.
- Focus peaking: the contours in focus are drawn in red over the live view, more or less of them as chosen on the Peaking tile. It helps to focus by hand, and shows where the autofocus went.
- Magnifier: the Magnify tile enlarges the live view two or four times, around the focus point. Two fingers do the same, one finger moves the image. With the lens in manual focus, a tap enlarges what it touches and another one goes back. The release button shows the whole image again.
- Shows each photo after it is taken: a small image at once, while the photo arrives, then the photo itself, with the speed, the aperture and the ISO that the photo itself gives. With the Storage tile on "Phone and camera" it is also saved in `Pictures/NX Manual Remote`.
- Copies photos and movies from the card: choose them on the phone, all at once or only the new ones, or on the camera, which then sends them. What is already on the phone is marked.
- GPS position in the photos, when it is turned on in the options: [how it works](#gps-position).
- Goes from the viewfinder to the photos on the card and back with a button, without touching the camera, when the camera knows how to change its mode.
- French or English, Android 5 and later.

RAW files stay in the camera, which refuses to send them. The *AutoShare* mode is not known.

## Which cameras

The app asks the camera what it can do, and only shows that.

| Cameras | Viewfinder | Copy | From one to the other |
| --- | --- | --- | --- |
| NX3000, NX mini, NX3300 and other recent NX | every setting they declare | yes | with a button |
| NX20, NX210, NX1000, NX1100 | photo, size, flash, self-timer; the camera only sends a small copy of each photo | yes | on the camera |
| Compacts with Wi-Fi (WB, ST, DV, EX...) | the same, with the zoom | yes | on the camera |

This table says what the app expects, from the notes. See the status below.

## Status

**Tried by one user**, with a Samsung NX3000 and an Energizer Power Max P600S (Android 7.1.1): the connection, the live view at 28 images per second, touch focus, the mode, the flash, photos in RAW + JPEG and their copy to the phone, a live view that stays smooth after a photo, the copy of photos from the card, and the button that goes from one screen to the other.

New in version 1.1.0, on the same phone and camera:

- The live view needs 20 to 33 ms from its reception to the screen, instead of 80 to 96.
- An NX3000 sometimes closes the link while it focuses, which was also seen with another app: 13 times in 115 here, most of all when the focus lasts about two seconds. **This is not solved**, and the cause is not known. The warning in dark or plain places only avoids some of them. Focusing by hand should avoid them all.
- The app then connected again by itself four times, once "Remote Viewfinder" was started again on the camera. In three of them no image came, and the mode had to be started once more. What the app does about that works with a fake camera; the only time it was tried with this one, the camera left instead.
- The app saw the flash being taken off and put back.
- Focus peaking runs. Its owner has not said yet how well it and the magnifier help. The live view has 640 x 480 pixels: a contour can look sharp there and be slightly out of focus in the photo. The camera has no command to enlarge it, so the magnifier shows the same pixels larger, without more detail.
- The GPS position was not seen in a real photo yet. The photos it is written in were checked with ExifTool, on photos made for the test.

New in version 1.2.0, on the same phone and camera: the viewfinder that comes from the code shared with the iPhone works, at 30 images per second, with touch focus. Two photos of 8 MB in RAW + JPEG arrived in 9 seconds each, with their small image at once, and were saved with their position.

Version 1.2.1, where the rest of the app was written again in Kotlin, was tried once on the same phone and camera, for 80 seconds. The connection, the live view, the focus before a photo, the mode and two photos of 8 MB worked, in 9 and 10 seconds. The first was saved with its position, and the second only shown, as chosen. A file of 8 MB was copied from the card in 6 seconds. The live view froze twice for a second. The camera closed the link right after the copy; whether its owner turned it off is not known. Touch focus and the way back to the viewfinder were not tried in this version.

Version 1.3.0, with the pages that both apps share, was tried on the same phone and camera: its owner says that everything seems to work. No journal of it was read.

The rest was tried in a home-made simulator, against fake cameras that follow the notes: an NX3000, an NX1000 and a WB250F, and an NX300 for the copy. What an old camera really does is the least certain. Reports are welcome in the issues, with the journal of the app.

## GPS position

The cameras have no GPS, so the app takes the position of the phone. It is off until you tick "GPS position in the photos" in the options, and only used while the viewfinder is connected.

- "GPS" appears at the top of the viewfinder: grey while the phone looks for its position, white when it knows it. This can take a minute or more, and may not work indoors.
- A photo saved on the phone as it is taken gets the position at once. For a photo that is only on the card, the app remembers where it was taken, for two months, and writes the position when the photo is copied.
- When the position is found in the three minutes after a photo, it counts for a later copy from the card.
- Only photos taken with the app have a position. The name and the date must both fit, as a camera uses its names again.
- The image is not compressed again, and everything else that the photo says stays.
- The camera is told where the phone is too, to about 30 m: when it connects, then when the phone has moved by 40 m. An NX3000 writes that in the JPEG on its card, which was seen once, with the iPhone app. It writes nothing in the RAW, and no other camera was tried. When the first photo that comes back does not have it, the app tries another command with the next one, then gives up. "place:" in the journal says what it found, never where.

The positions stay on the phone, in the private storage of the app, and in the camera and the photos. A photo you share takes its position with it, also when it comes from the card.

## Build and test

```bash
sudo apt install aapt dalvik-exchange zipalign apksigner proguard-cli default-jre-headless libandroid-23-java librsvg2-bin zip
# and the Kotlin compiler: https://kotlinlang.org/docs/command-line.html
./build.sh          # build/nx-manual-remote.apk, signed with a throwaway key
./test/test.sh      # what the app and the camera say to each other, with the fake camera, on a computer (needs ffmpeg and python3)
./test/test.sh app  # the whole app as a finger uses it, from the search to the goodbye
./test/test.sh screen  # its viewfinder, on a screen that only exists there
```

`test/test.sh` also takes the options of the fake camera: `--model NX1000 --turn L`, `--model WB250F --turn L`, `--mode MobileLink`, `--mode SelectivePush`, `--model NX300 --mode MobileLink`. `--live keep` and `--live stall` try the other ways a camera can treat the live view during a photo, and `--switch restart`, `tell`, `silent`, `refuse` and `stay` what it can do when it is asked for its other mode.

GitHub does the same after each change of `app/`: open the last run of [Build the app](https://github.com/ahhj93/nx-manual-remote/actions/workflows/app.yml), the APK is at the bottom of its page (GitHub asks to sign in). The APK of a pull request, named `nx-manual-remote-test.apk`, is signed with a throwaway key: Android only installs it after the released app is removed.

To release a version, set it in `AndroidManifest.xml` on `main`, with a higher `versionCode`, and write what changes in [CHANGELOG.md](../CHANGELOG.md) under a line with the same number, such as `## 1.1.0`. Then open [Build the app](https://github.com/ahhj93/nx-manual-remote/actions/workflows/app.yml), choose "Run workflow" and tick "Publish this version as a release". The page of the release gets the text of the changelog by itself, and the app for the iPhone, which GitHub builds meanwhile: it takes about half an hour. This needs the key of the app in the secrets of the repository, as [the workflow](../.github/workflows/app.yml) says.

## How it is made

| File | Role |
| --- | --- |
| `cam/Contact.kt`, `cam/Search.kt` | The first exchange: mode, permission, what the camera can do. Where it is, when it is not at the usual address |
| `cam/Camera.kt` | The viewfinder session: commands, events, release button |
| `cam/Album.kt`, `cam/Push.kt` | Photos on the card, chosen on the phone or on the camera |
| `cam/State.kt`, `cam/Setting.kt` | What the camera says about itself |
| `cam/AviReader.kt`, `cam/H264.kt` | Take the images out of the live view, and promise the decoder that none has to wait |
| `cam/Nudge.kt`, `cam/Late.kt` | Empty images that make the decoder give the others out at once, and how far the live view is behind |
| `cam/Photo.kt`, `cam/Exif.kt`, `cam/Http.kt`, `cam/Callback.kt`, `cam/Xml.kt` | Photos, requests, events |
| `cam/Gps.kt`, `cam/Tagger.kt` | Write a position into a photo, whole or while it is copied |
| `cam/Stamp.kt` | Tells the camera where the photo is taken, and finds out whether it writes it |
| `cam/Copier.kt`, `cam/Places.kt` | The copy of photos, and where each one was taken |
| `cam/Peaks.kt`, `cam/Aim.kt` | The contours in focus, and whether there is something to focus on |
| `screen/Viewfinder.kt`, `screen/Stage.kt` | The viewfinder: where everything is, what the fingers do, its buttons and messages; and what its parts share |
| `screen/ExposureBar.kt`, `screen/Dial.kt`, `screen/Tile.kt`, `screen/Strip.kt` | Its settings: the exposure and the dial, the tiles and their values |
| `screen/Magnifier.kt`, `screen/FocusFrame.kt`, `screen/ReviewPane.kt` | What lies over its image: the zoom, where the camera focuses, the photo just taken |
| `screen/Pen.kt`, `screen/Marks.kt`, `screen/Glyph.kt`, `screen/Choice.kt`, `screen/Labels.kt` | What it draws with, the drawings, and how each value is shown |
| `screen/Card.kt`, `screen/Cell.kt` | What the page of the photos on the card says and does, and a photo in it |
| `app/Link.kt`, `app/Network.kt`, `app/Device.kt` | The connection as the pages see it, from the search to the goodbye, and what it asks from the phone |
| `app/Stream.kt` | Receives the live view, and opens it again when that is needed |
| `app/Transfer.kt`, `app/Panel.kt`, `app/Pages.kt` | What is behind the pages: the photos on the card, the first page, the photos received |
| `app/Whereabouts.kt`, `app/Option.kt`, `app/Loader.kt`, `app/Line.kt` | The position, the options, the small images, the photos sorted by day |
| `page/Front.kt`, `page/Page.kt` | Which page is on the screen, and what each of them does |
| `page/HomePage.kt`, `page/CardPage.kt`, `page/OptionsPage.kt`, `page/ViewerPage.kt` | The first page, the photos on the card, the options, the photos received |
| `page/FinderPage.kt`, `page/Scene.kt` | The page of the viewfinder, and what links it to the camera and the live view |
| `page/Sheet.kt`, `page/Builder.kt`, `page/Photos.kt` | A page that scrolls, its words and buttons, the photos in rows |
| `App.kt`, `Phone.kt` | What lasts as long as the app, what it asks from Android |
| `Home.kt` | The only screen: it shows the pages, and does for them what only Android can do |
| `PageView.kt`, `Paper.kt` | Draws the pages, gives them the fingers, and tells TalkBack what is on them |
| `Wifi.kt` | Finds and joins the network of the camera |
| `Locator.kt` | Asks Android where the phone is |
| `LiveView.kt`, `LivePlayer.kt` | Where the live view is, and what decodes and draws it |
| `Peaking.kt`, `PeakingView.kt`, `Glimpse.kt` | Decode it a second time to look for the contours in focus, and draw them. The live view does not wait for them. And a small image of it, to look at before a focus |
| `Store.kt` | The photos received |
| `Goodbye.kt` | Says goodbye to the camera when the app is swiped away |
| `Journal.kt` | What the app and the camera said, kept on the phone until its owner shares it |

Everything is in Kotlin. `cam/`, `screen/`, `app/` and `page/` are in [shared/](../shared) and know nothing of Android: [the app for the iPhone](../ios) uses the same code, and it can be tested on a computer. The rest is here: what only Android can do. All that `cam/` asks from the system is in `System.kt`, with `System.jvm.kt` for Android.

## Journal

Options, then "Share the journal": it goes to the Downloads folder as `nx-manual-remote-journal.txt`. Hardware addresses are masked and passwords are never written. Neither is your position, only whether it is known. It names the camera's network.
