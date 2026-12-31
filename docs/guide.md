---
title: Guide
description: How to connect the camera, set the exposure, focus, take photos and copy them.
---
# Guide

The app only shows what your camera says it can do. If something of this page is missing on your screen, the camera does not offer it: see [Cameras](cameras.md).

## Connect the camera

On the camera, open the Wi-Fi menu and start one of these modes:

- *Remote Viewfinder*, to control the camera
- *MobileLink*, to copy its photos

Then, on **Android**, tap "Connect" in the app. It looks for the Wi-Fi of the camera and joins it. Since Android 10, the phone shows its own panel for this.

On an **iPhone**, first join the Wi-Fi of the camera in Settings > Wi-Fi. Then tap "Connect" in the app, and allow the local network when the iPhone asks.

The first time, the camera asks whether to allow the phone: accept on its screen. The app then opens the viewfinder or the photos of the card, depending on the mode.

The Wi-Fi of the camera gives no internet access: this is normal.

## Find your way in the viewfinder

![Viewfinder in landscape: the settings lie over the live image, with the exposure at the bottom](images/landscape.png)

- **At the top:** the mode, the number of photos left on the card, the button to the photos of the card, and AF or MF.
- **At the bottom:** the speed, the aperture, the exposure scale and the ISO.
- **On the sides:** a tile for each other setting. Upright, the tiles are under the image, with their names.
- **Beside the image:** the last photo, the release button and the movie button.

With the phone on its side, INFO hides the tiles, then everything that lies over the image, then shows it all again.

A setting is grey when the camera sets it by itself, or cannot change it now. AUTO instead of a value means that the camera chooses it without saying which one.

## Set the exposure

![Shutter speeds on a dial above the exposure bar](images/landscape-dial.png)

1. Tap the mode, the speed, the aperture, the scale or the ISO.
2. Turn the dial with a finger, or tap a value or an arrow.
3. Tap the image to close the dial. It also closes by itself.

For the other settings, tap a tile, then a value:

![White balance choices at the bottom of the screen](images/landscape-choices.png)

| Tile | What it does |
| --- | --- |
| AF area | Where the camera looks for the focus |
| Touch AF | What a touch on the image does |
| Peaking | Outlines what is in focus |
| Magnify | Enlarges the live view |
| Drive | Single photo, burst or self-timer |
| Metering | How the camera measures the light |
| Quality | JPEG, RAW, or both |
| Size | Size and shape of the photos |
| White bal. | White balance |
| Flash | Flash mode, when a flash is on the camera |
| Movie | Size of the movies |
| Stream | Size of the live view |
| Storage | Keeps the photos you take on the card only, or on the phone too |
| Review | Shows each photo after it is taken, or not |

## Focus

**With a touch.** Touch the image, and the camera focuses there. With the Touch AF tile, a touch can also only place the focus point, take the photo at once, or do nothing.

The app can warn that a place is too dark or too plain, because an NX3000 sometimes closes the link while it searches there. Touch again to focus anyway. On Android, this needs version 7.

**By hand.** Switch the lens to manual focus. Two tiles help:

- **Peaking** outlines in red what is in focus. Choose Low, Normal or High to see fewer or more contours.
- **Magnify** enlarges the live view two times, four times, then shows it whole again. Two fingers do the same, and one finger moves the image. In manual focus, a tap enlarges what it touches, and another tap goes back.

![The same flower twice as large, with a small map of the part that is seen](images/landscape-magnifier.png)

The live view has 640 × 480 pixels. A contour can look sharp there and be slightly out of focus in the photo.

## Take photos and movies

**A photo.** Hold the release button to focus, and let go to take the photo. Slide your finger away from the button to give up. On Android, the volume keys do the same.

**A burst.** Choose "Continuous" on the Drive tile, and hold the button.

**The self-timer.** Choose a timer on the Drive tile. The phone counts down. Press the release button again to cancel.

**A movie.** Tap the red button to start and to stop. The release button also stops it.

**Zoom.** With a power zoom lens, two buttons appear to zoom.

Each photo is shown for a few seconds after it is taken. Hold it to keep it on the screen, tap it to close it.

### Keep the photos on the phone

Set the Storage tile to "Phone and camera". The photos you take then go to:

- **Android:** `Pictures/NX Manual Remote`
- **iPhone:** the NX Manual Remote album of the Photos app, which needs full access to Photos

The camera does not send RAW files. Set the Quality tile to "RAW + JPEG" to get the JPEG on the phone and keep the RAW on the card.

## Copy from the card

![Five photos of the card are chosen, with a button to copy them](images/copy.png){ width="300" }

Start *MobileLink* on the camera and connect. With a recent camera, you can also tap "Photos" in the viewfinder.

1. Tap the photos and movies to copy, or tap "New ones" or "All". What is already on the phone is marked.
2. Tap "Copy".

The copies go to the same place as the photos you take. On an iPhone, what the Photos app does not take goes to the Files app, in On My iPhone > NX Remote.

You can also choose the photos on the camera and send them from there: connect, and the app receives them.

## Put the GPS position in the photos

The cameras have no GPS, so the app can use the position of the phone. This is off until you turn on "GPS position in the photos" in the options.

- "GPS" at the top of the viewfinder is grey while the phone looks for its position, and white when it knows it. This can take a minute or more, and may not work indoors.
- Only the photos taken with the app get a position. It is written in the copies on the phone, also when you copy them from the card later, for two months.
- The app also tells the camera where the phone is, to about 30 m. An NX3000 then writes it in the JPEG on its card too. No other camera was tried.
- It does not write it in the RAW. With RAW + JPEG, [ExifTool](https://exiftool.org) can copy it on a computer from each JPEG to the RAW of the same name, and keeps the first file next to it: `exiftool -ext SRW -tagsfromfile %d%f.JPG -gps:all FOLDER`

The positions stay on the phone, in the camera and in the photos. **A photo you share takes its position with it**, also when you take it from the card.

## Options

Tap "Options" on the first screen.

| Option | At the start |
| --- | --- |
| Show the photo after it is taken | on |
| Rule of thirds grid | off |
| Volume keys = release button (Android only) | on |
| GPS position in the photos | off |

"Share the journal" is there too: see [Help](help.md#send-the-journal).
