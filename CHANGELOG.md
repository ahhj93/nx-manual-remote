# Changelog

What changes for the people who use the app, newest version first. The text of a version is also shown on its page in the [releases](https://github.com/ahhj93/nx-manual-remote/releases).

## 1.4.0

### New

- With "GPS position in the photos", the camera can write the position in the files on its own card. The app tells it where the phone is, to about 30 m. It only works for the photos taken with the app.

Tried by one user with a real NX3000 and an iPhone 15: the JPEG that the camera wrote has the position. The RAW was not checked yet, nor other cameras.

## 1.3.0

Both apps now have the same pages, drawn by the same code: the first page, the photos on the card, the options and the photos received. The viewfinder already was.

Tried by one user with a real NX3000 before the release, on an Energizer Power Max P600S and on an iPhone 15: everything seemed to work.

### Better

- On Android, the options are a page instead of a window, and say more about the GPS position. When something is wrong with it, a button opens the right settings.
- On Android, "New ones" and "All" have their own line on the page of the card.
- The app tells TalkBack and VoiceOver what is in the viewfinder and what it does, as on the other pages.

### Fixed

- On a tablet held upright, the top line of the viewfinder went out of the screen by one pixel.

### Known problems

- Nobody tried the app with TalkBack or VoiceOver yet.
- The live view on an iPhone can still freeze for a second now and then, and an NX3000 still closes the link during some focuses: see version 1.2.1.

## 1.2.1

The Android app was written again in Kotlin, and both apps now share most of their code: the connection, the live view, the copy, the first page and the photos received. On Android, almost nothing changes on the screen.

Tried with a real NX3000 on an iPhone: the search that goes on after Settings, the live view, touch focus, the photos and the copy from the card. On an Android phone: the connection, the live view, two photos and the copy from the card.

### Fixed

- After a photo, the live view could stay without an image for twenty seconds when it had just frozen twice. The app opened it again, which makes an NX3000 silent. It now waits for the image.
- On an iPhone, the search goes on when you come back from Settings, where you join the Wi-Fi of the camera. You had to tap "Connect" again. When nothing is found, a button opens Settings.
- On an iPhone, the app starts the viewfinder of the camera again by itself when it connected but no image came, as on Android.
- On an iPhone, each photo came a little late, as the app first asked for a small copy that some cameras do not make. It now asks once.
- On Android, a few small images could be missing on the page of the card.

### Better

- On Android, the button of the last photo shows it again even when it was not kept on the phone, as on the iPhone.

### Known problems

- On an iPhone, the live view can still freeze for a second now and then, when the Wi-Fi loses pieces of it. This is much less than before version 1.2.0. Turning off AirDrop and Bluetooth may help.
- What this version does after the live view froze twice was only tried with a fake camera, and the GPS position was not tried on a real iPhone yet.
- An NX3000 still closes the link during some focuses, and can then stay without images until *Remote Viewfinder* is started again on the camera.

## 1.2.0

### New

- **An app for the iPhone**, with the same viewfinder and the same number as the one for Android: the live view, the settings, touch focus, focus peaking, the magnifier, photos, the copy from the card and the GPS position. It is not signed, so it is installed with a computer: [how](https://github.com/ahhj93/nx-manual-remote/blob/main/ios/README.md#installing).
- While a photo is on its way to the phone, a small image of it is shown at once, with how much of the photo is there. Another one can be taken meanwhile, unless photos are kept on the phone.

### Fixed

- The app no longer gives up on a photo that takes more than 25 seconds to arrive. When the connection ends too soon, it asks for the rest.

### Known problems

- On an iPhone, the live view can freeze for about a second again and again, when the Wi-Fi loses pieces of it. Turning off AirDrop and Bluetooth may help. What this version does about it was not tried on an iPhone yet.
- The copy from the card, the GPS position and the options of the iPhone were only tried in a simulator, with a fake camera.
- On Android, the viewfinder now comes from the code shared with the iPhone. It looks and behaves the same in a simulator, and was not tried on a phone yet.
- An NX3000 still closes the link during some focuses, and can then stay without images until *Remote Viewfinder* is started again on the camera.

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
