<img src="docs/assets/icon.svg" alt="" width="96">

# NX Manual Remote

[![Latest release](https://img.shields.io/github/v/release/ahhj93/nx-manual-remote?label=release&color=F08A1D)](https://github.com/ahhj93/nx-manual-remote/releases/latest)
[![Android build](https://img.shields.io/github/actions/workflow/status/ahhj93/nx-manual-remote/app.yml?branch=main&label=Android%20build)](https://github.com/ahhj93/nx-manual-remote/actions/workflows/app.yml)
[![iPhone build](https://img.shields.io/github/actions/workflow/status/ahhj93/nx-manual-remote/ios.yml?branch=main&label=iPhone%20build)](https://github.com/ahhj93/nx-manual-remote/actions/workflows/ios.yml)
[![Android 5 or later](https://img.shields.io/badge/Android-5%2B-F08A1D)](app/README.md)
[![iOS 16 or later](https://img.shields.io/badge/iOS-16%2B-F08A1D)](ios/README.md)
[![MIT license](https://img.shields.io/github/license/ahhj93/nx-manual-remote)](LICENSE)

A remote viewfinder with DSLR-style manual controls for Samsung cameras with Wi-Fi, on Android and on the iPhone. It also copies photos from the card of the camera.

**[Guide and help on the site](https://ahhj93.github.io/nx-manual-remote/)**

> [!NOTE]
> Unofficial project, not affiliated with Samsung or any other camera maker. All trademarks belong to their respective owners.

![Presentation in 25 seconds: the phone connects to the camera over Wi-Fi, a turn of the dial darkens an image that was too bright, a photo is taken, and five photos are copied from the card](docs/images/presentation.webp)

_The presentation is an animation: the camera and the landscapes are drawn, and the viewfinder is redrawn from the code of the app._

With music: [wide](docs/videos/presentation.mp4), [vertical](docs/videos/presentation-vertical.mp4), [square](docs/videos/presentation-square.mp4).

![Viewfinder in landscape: the settings lie over the live image, with the exposure at the bottom](docs/images/landscape.png)

| Touch dial | Strip of choices |
| --- | --- |
| ![Shutter speeds on a dial above the exposure bar](docs/images/landscape-dial.png) | ![White balance choices at the bottom of the screen](docs/images/landscape-choices.png) |

| Focus peaking | Magnifier |
| --- | --- |
| ![The flower in focus is outlined in red, the blurred ones behind it are not](docs/images/landscape-peaking.png) | ![The same flower twice as large, with a small map of the part that is seen](docs/images/landscape-magnifier.png) |

| Android: viewfinder | Choices | Copy from the card | First screen |
| --- | --- | --- | --- |
| ![The settings are under the live image](docs/images/portrait.png) | ![White balance choices at the bottom of the screen](docs/images/portrait-choices.png) | ![Five photos of the card are chosen, with a button to copy them](docs/images/copy.png) | ![A button to connect the camera, and the photos already received](docs/images/home.png) |

| iPhone: viewfinder | Choices | Copy from the card | First screen |
| --- | --- | --- | --- |
| ![The settings are under the live image, as on Android](docs/images/iphone-portrait.png) | ![White balance choices at the bottom of the screen](docs/images/iphone-choices.png) | ![Five photos of the card are chosen, with a button to copy them](docs/images/iphone-copy.png) | ![How to connect the camera, a button to do it, and the photos already received](docs/images/iphone-home.png) |

_Both apps, version 1.3.0, in simulators with a fake camera. The landscapes and the flowers are drawn. The pictures in landscape are from Android; [those of the iPhone](ios/README.md) look nearly the same._

## What it does

- Live view with the mode, shutter speed, aperture, exposure scale and ISO always on screen, and a touch dial to change them.
- White balance, metering, drive, quality, size, flash, AF and storage in tiles, when the camera can set them from the phone.
- To focus by hand: what is in focus is outlined in red (focus peaking), and the live view can be enlarged.
- Touch focus, photos, bursts, self-timer, movies and power zoom. Each photo is shown after it is taken.
- Copies photos and movies from the card, chosen on the phone or on the camera.
- Puts the GPS position of the phone in the copies of the photos it takes, when this option is turned on.
- Goes from the viewfinder to the photos on the card and back with a button, on the cameras that can do it.
- French or English.

The pages of the apps say more, and with which cameras: [Android](app/README.md), [iPhone](ios/README.md). The [changelog](CHANGELOG.md) says what each version brings.

## Installing

On **Android**, version 5 or later:

1. Download `nx-manual-remote.apk` from the [latest release](https://github.com/ahhj93/nx-manual-remote/releases/latest).
2. Open it on the phone, and allow the installation from this source when Android asks.
3. On the camera, start *Remote Viewfinder* or *MobileLink* in the Wi-Fi menu.
4. In the app, tap "Connect".

On an **iPhone**, with iOS 16 or later, `nx-manual-remote-unsigned.ipa` from the same page has to be signed with your Apple account by a program on a computer: [how to install it](ios/README.md#installing).

## Status

| Phone | System | Camera | Result |
| --- | --- | --- | --- |
| Energizer Power Max P600S | Android 7.1.1 | Samsung NX3000 | The viewfinder, the photos in RAW + JPEG and the copy from the card work (version 1.3.0) |
| iPhone 15 | iOS 27.3.1 | Samsung NX3000 | The viewfinder works, with an image that freezes for a second now and then, and so do the photos and the copy from the card (version 1.3.0): [details](ios/README.md#status) |

No other camera was tried for real yet: [details](app/README.md#status). Reports are welcome in the issues, also when everything works.

## Limits

- An NX3000 sometimes closes the link while it focuses, which was also seen with another app. This one then looks for the camera and connects again, but "Remote Viewfinder" often has to be started again on the camera. Focusing by hand should avoid it: [details](app/README.md#status).
- RAW files stay in the camera, which refuses to send them. With RAW + JPEG, the phone gets the JPEG.
- The GPS position is only in the copies on the phone: the files on the card do not change.
- The *AutoShare* and *GroupShare* modes are not supported.

## Journal

To help find problems, the app notes what it and the camera say. It never holds your position. Nothing is sent anywhere: it stays on the phone until you choose "Share the journal" in the options. [What it holds](app/README.md#journal).

## Building

See the pages of the apps: [Android](app/README.md#build-and-test), [iPhone](ios/README.md#building). How the cameras talk is written in [docs/PROTOCOL.md](docs/PROTOCOL.md).

## AI contribution stats

The workflow refreshes this table after each push to `main`. It groups commits by the display name in each recognized AI `Co-authored-by` trailer. Line totals cover each commit's complete diff; they do not identify which individual lines were written by AI.

<!-- ai-stats:start -->
| AI co-author | Commits | Lines added | Lines removed |
| --- | ---: | ---: | ---: |
| Claude | 22 | 7088 | 357 |
| Claude Opus 5.6 | 108 | 50256 | 32149 |
| GPT-6 Luna | 2 | 179 | 24 |
<!-- ai-stats:end -->

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Commit messages follow [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/).

## Credits

The screen of [Aube](https://github.com/ahhj93/aube-camera), a camera app by the same author, inspired the viewfinder, and most of its icons come from there.

## License

The apps and the code: MIT, see [LICENSE](LICENSE). The documentation, which is the texts and the pictures of `docs/`: [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), see [LICENSE-docs](LICENSE-docs).
