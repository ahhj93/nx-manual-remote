---
title: Cameras
description: Which Samsung cameras the app should work with, and what was tried for real.
---
# Cameras

**Only the Samsung NX3000 was tried for real.** For the others, this table says what the app expects, from published notes.

| Cameras | Viewfinder | Copy from the card | From one to the other |
| --- | --- | --- | --- |
| NX3000, NX mini, NX3300 and other recent NX | every setting they declare | yes | with a button |
| NX20, NX210, NX1000, NX1100 | photo, size, flash, self-timer; the camera only sends a small copy of each photo | yes | on the camera |
| Compacts with Wi-Fi (WB, ST, DV, EX...) | the same, with the zoom | yes | on the camera |

## What was tried

With a Samsung NX3000:

- **On Android** (Energizer Power Max P600S, Android 7.1.1), the viewfinder, the photos in RAW + JPEG and the copy from the card work. This was version 1.1.1.
- **On an iPhone** (iOS 27.3.1), the viewfinder and the photos work, but the image freezes for a second now and then. The copy from the card still has to be tried.

The rest was tried in simulators, against fake cameras. The pages of the apps give the details: [Android](https://github.com/ahhj93/nx-manual-remote/blob/main/app/README.md#status), [iPhone](https://github.com/ahhj93/nx-manual-remote/blob/main/ios/README.md#status).

## What the cameras do not allow

- They refuse to send RAW files.
- The *AutoShare* and *GroupShare* modes are not supported by the app.

## Tell how it works with yours

[Open an issue](https://github.com/ahhj93/nx-manual-remote/issues) with the model of your camera and of your phone, also when everything works. It is just as useful.
