# Standalone app

NX Manual Remote as an app of its own: it talks to the camera itself and holds nothing from the original app. It is written from [docs/PROTOCOL.md](../docs/PROTOCOL.md). The interface is the one of this project, moved from the modified app.

## What it does

- Finds the camera's Wi-Fi, joins it and stays on it, although it has no internet access. Since Android 10 the phone shows its own panel for this.
- Live view decoded by the phone, with as little delay as possible: only the newest image is drawn, and when the decoder of the phone keeps images back, the one of Android takes its place.
- Mode, shutter speed, aperture, compensation or exposure level, ISO, white balance, metering, drive, quality, size, flash, AF and storage.
- Touch focus, photo, burst, self-timer with a countdown on the phone, movies, power zoom. The volume keys also work as a release button.
- Shows each photo after it is taken. With the Storage tile on "Phone and camera" it is also saved in `Pictures/NX Manual Remote`.
- French or English, Android 5 and later.

It does not copy photos that are already on the card. RAW files stay in the camera, which refuses to send them.

## Status

**Not tried with a real camera yet.** It was tried in a home-made simulator, against a fake camera that follows the notes.

## Build and test

```bash
sudo apt install aapt2 dalvik-exchange zipalign apksigner default-jdk-headless libandroid-23-java librsvg2-bin zip
./build.sh          # build/nx-manual-remote.apk, signed with a throwaway key
./test/test.sh      # a whole session with the fake camera, on a computer (needs ffmpeg and python3)
```

`test/test.sh --live keep` and `--live stall` try the other ways a camera can treat the live view during a photo.

## How it is made

| File | Role |
| --- | --- |
| `cam/Camera.java` | The session: connection, commands, events, release button |
| `cam/State.java`, `cam/Setting.java` | What the camera says about itself |
| `cam/AviReader.java`, `cam/H264.java` | Take the images out of the live view, and promise the decoder that none has to wait |
| `cam/Photo.java`, `cam/Http.java`, `cam/Callback.java`, `cam/Xml.java` | Photos, requests, events |
| `Link.java` | The connection as the screens see it, from the search to the goodbye |
| `Wifi.java` | Finds and joins the network of the camera |
| `LivePlayer.java` | Decodes and draws the live view |
| `Finder.java`, `FinderView.java`, `Glyph.java`, `Choice.java` | The viewfinder |
| `Home.java`, `Viewer.java`, `Store.java` | First screen and received photos |
| `Journal.java` | What the app and the camera said, kept on the phone until its owner shares it |

`cam/` knows nothing of Android, so that it can be tested on a computer.

## Journal

Options, then "Share the journal": it goes to the Downloads folder as `nx-manual-remote-journal.txt`. Hardware addresses are masked and passwords are never written. It names the camera's network.
