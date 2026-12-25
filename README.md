# NX Manual Remote

A DSLR-style manual exposure interface for the Remote Viewfinder of the old Samsung Smart Camera App for Android (version 1.4.0_180703).

> [!NOTE]
> Unofficial project, not affiliated with Samsung or any other camera maker. All trademarks belong to their respective owners.

**This repository contains neither the original app nor the modified app.** It contains the code of the new interface and the scripts that add it to your own copy of the APK.

## Screenshots

![Viewfinder in landscape: the settings lie over the live image, with the exposure at the bottom](docs/images/landscape.png)

| Touch dial | Strip of choices |
| --- | --- |
| ![Shutter speeds on a dial above the exposure bar](docs/images/landscape-dial.png) | ![White balance choices at the bottom of the screen](docs/images/landscape-choices.png) |

| Portrait | Choices in portrait | Camera search | Received photos |
| --- | --- | --- | --- |
| ![Viewfinder in portrait: the settings are under the live image](docs/images/portrait.png) | ![Photo sizes at the bottom of the screen](docs/images/portrait-choices.png) | ![Two cameras found, in a panel at the bottom](docs/images/cameras.png) | ![Home screen with photos sorted by day](docs/images/photos.png) |

Taken in a home-made simulator, not on a phone. The landscapes, the focus frame, the thumbnail and the camera addresses are placeholders.

## What it changes

- Mode, shutter speed, aperture, −3…+3 exposure scale and ISO are always on screen.
- Touch dial: tap a value, then swipe or use the arrows. The values slide under an orange frame, and the setting is sent to the camera when you stop.
- Flash, white balance, metering, drive, AF, quality, size, movie, stream and storage sit in tiles that show the current value. Tap one to get its choices in a strip at the bottom of the screen; tap it again, the cross or the back key to close it.
- In landscape, the live image fills the screen and the tiles lie over it. The INFO button hides the settings, then everything. In portrait, the tiles are under the image.
- Tap the image to focus there. The loading window of the original app no longer covers it: the frame turns green or red when the camera is done. Changing a setting no longer opens that window either.
- The photo is shown for 3 seconds after each shot. Tap to close it, long press to keep it. The Review tile turns this on or off. Cameras such as the NX3000 do not send RAW files to the phone: with RAW quality, a button offers RAW + JPEG, which keeps the RAW file.
- Faster live view in better colours: 32-bit instead of 16-bit, less work per frame, no frames held back by the decoder or the player, and no Wi-Fi power saving. The 640x480 stream is chosen by itself unless you pick the small one. A long press on the Stream tile shows the size, the frame rate and how long a frame stays in the phone, and copies the full figures.
- The app stays on the camera's Wi-Fi even though it has no internet access, and each session starts from a clean state.
- The app no longer asks the camera to focus as soon as the live view starts. In the dark this failed, and the NX3000 then left the remote mode.
- The rest of the app follows the same dark and orange look: a home screen with a button to connect, the cameras found in a panel at the bottom, photos sorted by day in a square grid with sharper thumbnails, a copy button that says how many photos are chosen, and one style for every message, menu and help window.
- The new labels are in French when the phone is set to French, and in English otherwise. The other screens keep the languages of the original app; their shorter texts exist in French and English only.

## Standalone app

[`app/`](app/) holds a second version, written from scratch: an app that talks to the camera itself, without anything from the original one. It is meant for all the Samsung cameras with *Remote Viewfinder* or *MobileLink*, and also copies photos from the card. Its viewfinder works with an NX3000; see [its status](app/README.md#status).

## Project status

Tested by a user on a real phone: the connection with the camera stays up.

| Phone | Android | Camera | Result |
| --- | --- | --- | --- |
| Energizer Power Max P600S | 7.1.1 | Samsung NX3000 | Connects and stays connected, live view at 30 fps in 640x480, photo review with RAW + JPEG |

An earlier version dropped the connection after about 3 seconds on this phone. The layouts were checked in a home-made simulator, but not every setting has been tried with a real camera yet. The version with the new look also runs on this phone, but its screens have not been tried there one by one. The tiles over the image and the strips of choices have been used on this phone too. The user also reports that the sharper icons and the settings without the loading window work there. The live view still runs about half a second late with the NX3000. The phone shows each frame less than 0.1 second after receiving it, so most of this delay comes from before the phone. In very low light (it was metering 13 seconds), the NX3000 closed the connection about 5 seconds after it started, three times out of three: it could not focus and left the remote mode. The app no longer asks for this first focus, and the user reports that the connection now holds. A focus asked by hand in the dark may still end the session. With RAW quality, the NX3000 gives the address of the photo but answers every request for it with an error, as its manual announces. With RAW + JPEG, the photo review works. It does not work in continuous shooting. Feedback with other phones and cameras is welcome in the issues.

## AI contribution stats

The workflow refreshes this table after each push to `main`. It groups commits by the display name in each recognized AI `Co-authored-by` trailer. Line totals cover each commit's complete diff; they do not identify which individual lines were written by AI.

<!-- ai-stats:start -->
| AI co-author | Commits | Lines added | Lines removed |
| --- | ---: | ---: | ---: |
| Claude | 22 | 7088 | 357 |
| Claude Opus 5.6 | 10 | 1419 | 485 |
| GPT-6 Luna | 2 | 179 | 24 |
<!-- ai-stats:end -->

## Journal

To help find problems, the app writes its log to `Download/nx-remote-journal.txt` (the last runs are kept as `-1`, `-2` and `-3`). If the storage permission is refused, the file goes to the app's own folder. Nothing is sent anywhere. Position, passwords, hardware addresses and the names of Wi-Fi networks other than the camera's are masked, but read the file before sharing it.

If a session crashes or ends within 25 seconds, the first screen also offers to copy a short report, masked in the same way. If the camera closed the connection because it could not focus, the first screen says so instead.

## Limits

- The new interface only appears if the camera allows remote exposure control. Otherwise, the original screen stays in place.
- The original app only contains 32-bit native code, so it cannot be installed on 64-bit-only phones.

## Building the APK

You need Ubuntu or Debian (WSL should work too):

```bash
sudo apt install default-jdk-headless dalvik-exchange libandroid-23-java curl unzip python3-pil python3-numpy
```

Get the original APK by your own means (version `1.4.0_180703`, `armeabi-v7a` variant), then run:

```bash
./build.sh path/to/original.apk
```

The script checks the APK, downloads the tools it needs from GitHub and creates `dist/nx-manual-remote.apk`.

## Installing

1. Uninstall the original app: the signature is different, so Android refuses to update it.
2. Install `dist/nx-manual-remote.apk` and allow unknown sources.

The APK is signed with a public debug key. Keep it for personal use and do not redistribute it: it contains Samsung code and images.

## How it works

| File | Role |
| --- | --- |
| `src/.../ReflexHud.java` | The new interface: layout, drawing, touch dial, strips of choices |
| `src/.../Choice.java` | How each value sent by the camera is shown: icon, short text, name |
| `src/.../Glyph.java` | The icons of the settings |
| `src/.../Review.java` | Gets the photo to show after a shot, and says why when there is none |
| `src/.../LiveView.java` | Draws the live view |
| `src/.../LiveDelay.java` | Measures how long a frame stays in the phone |
| `src/.../WifiKeeper.java` | Keeps the app on the camera's Wi-Fi |
| `src/.../StreamReset.java` | Clears what an earlier session left in the video player |
| `src/.../Journal.java` | Writes the journal |
| `src/.../look/` | Finishes the other screens where a layout is not enough: "Today", camera names, search panel |
| `res/` | The layouts, styles, icons and texts of the other screens |
| `tools/patch.py` | Adds the calls to these classes in the decoded app |
| `tools/recolor.py` | Turns the "pressed" icons from blue to orange |
| `tools/theme.py` | Puts `res/` into the decoded app, and stops Android from restarting a screen when the phone rotates |
| `tools/icons.py` | Draws the icons of `res/`; only needed after changing one |
| `build.sh` | Decodes, compiles, assembles and signs |

Communication with the camera, shutter release, autofocus, movie recording and copying are still those of the original app.

The screen of [Aube](https://github.com/ahhj93/aube-camera), a camera app by the same author, inspired the viewfinder, and its icons come from there.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).

## License

MIT for the contents of this repository (see [LICENSE](LICENSE)). This license does not cover the original app.
