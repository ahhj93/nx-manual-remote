# NX Manual Remote

A DSLR-style manual exposure interface for the Remote Viewfinder of the old Samsung Smart Camera App for Android (version 1.4.0_180703).

> Unofficial project, not affiliated with Samsung or any other camera maker. All trademarks belong to their respective owners.

**This repository contains neither the original app nor the modified app.** It contains the code of the new interface and the scripts that add it to your own copy of the APK.

## What it changes

- Mode, shutter speed, aperture, −3…+3 exposure scale and ISO are always on screen.
- Touch dial: tap a value, then swipe or use the arrows. The setting is sent to the camera when you stop.
- Flash, white balance, metering, drive, AF, quality, size, movie, stream and storage sit in tiles around the image.
- Separate layouts for portrait and landscape.
- The new labels are in French when the phone is set to French, and in English otherwise.

## Project status

The interface was tested in a home-made simulator, and the code of the resulting APK was verified. **It has not been tested yet on a real phone connected to a camera.** Feedback is welcome in the issues.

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
| `src/.../ReflexHud.java` | The whole new interface: layout, drawing, touch dial |
| `tools/patch.py` | Adds three calls to `ReflexHud` in the decoded app |
| `tools/recolor.py` | Turns the "pressed" icons from blue to orange |
| `build.sh` | Decodes, compiles, assembles and signs |

Communication with the camera, shutter release, autofocus and movie recording are still those of the original app.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).

## License

MIT for the contents of this repository (see [LICENSE](LICENSE)). This license does not cover the original app.
