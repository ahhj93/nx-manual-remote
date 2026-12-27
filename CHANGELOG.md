# Changelog

What changes for the people who use the app, newest version first. The text of a version is also shown on its page in the [releases](https://github.com/ahhj93/nx-manual-remote/releases).

## 1.1.1

Nothing changes on the screen. The part of the app that talks to the camera was rewritten in Kotlin, so that a version for the iPhone can use it too. The app takes 0.28 MB instead of 0.22.

The known problems of 1.1.0 are still there.

## 1.1.0

### New

- **Focus peaking**: what is in focus is outlined in red over the live view, with three levels to choose from.
- **Magnifier**: the live view can be enlarged two or four times to focus by hand, with its tile or with two fingers.
- **GPS position**: the position of the phone can be written into the copies of the photos. It is off until you turn it on in the options.
- **The link comes back by itself**: when the camera closes it, the app looks for the camera for about three minutes, connects again and puts back the settings chosen on the phone.
- The flash shows as off when none is on the camera.
- A warning comes before a focus where the live view is too dark or too plain, since an NX3000 sometimes closes the link there. A second touch focuses anyway. Needs Android 7.

### Better

- The live view is less late: 20 to 33 ms in the phone it was measured with, instead of 80 to 96.
- The app follows the switch of the lens to manual focus, and only offers the shutter speeds that the flash allows.

### Fixed

- In Auto, the screen shows AUTO instead of a shutter speed, an aperture and an ISO that were wrong.
- The review of a photo shows the settings written in the photo itself.

### Known problems

- An NX3000 still closes the link during some focuses, most of all the long ones. The cause is not known. Focusing by hand should avoid it.
- After that, the live view can stay without images until *Remote Viewfinder* is started again on the camera.
- The GPS position was only checked with test photos so far.

## 1.0.0

The first version, written from scratch.

- Remote viewfinder with manual controls: mode, shutter speed, aperture, exposure, ISO, white balance, metering, drive, quality, size, flash, AF and storage.
- Touch focus, photos, bursts, self-timer, movies and power zoom, with each photo shown after it is taken.
- Copy of photos and movies from the card, chosen on the phone or on the camera.
- A button that goes from the viewfinder to the photos on the card and back, on the cameras that can do it.
- French and English, from Android 5.
