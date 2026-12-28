---
title: Help
description: What to do when the camera is not found, when the image freezes or when the link is lost.
---
# Help

## The camera is not found

1. Check that *Remote Viewfinder* or *MobileLink* is open on the camera. Start it again if in doubt.
2. On Android, turn on the Wi-Fi and the location of the phone: Android does not list the Wi-Fi networks without it. The app does not read your position, unless you choose to put it in the photos.
3. On an iPhone, check that you joined the Wi-Fi of the camera, and that the app may use the local network.
4. Check that no other phone is connected to the camera.

If the camera shows a password, enter it when the app or the phone asks.

## The camera leaves while it focuses

An NX3000 sometimes closes the link while it focuses, most of all when the focus lasts about two seconds. The cause is not known, and **this is not solved**.

- The app looks for the camera for about three minutes and connects again. You often have to start *Remote Viewfinder* again on the camera.
- Focusing by hand should avoid it.

## There is no image

Start *Remote Viewfinder* again on the camera. After it closed the link by itself, an NX3000 can stay without images until then.

## The image freezes on an iPhone

The iPhone shares its radio with AirDrop, AirPlay and Bluetooth, and can lose pieces of the live view. **This is not solved** either, but two things may help:

- In Settings, choose General > AirDrop > "Receiving Off", and turn off Bluetooth. Control Center does not really turn it off.
- Stay near the camera.

## The link ends when I leave the app

On an iPhone, it ends about 20 seconds after the app leaves the screen, as the iPhone then stops it. Connect again when you come back.

## My RAW photo does not arrive

The camera refuses to send RAW files. The photo is on the card. Choose "RAW + JPEG" on the Quality tile to get the JPEG on the phone.

## A new version does not install on Android

Android only installs an app over another one signed with the same key. An APK you built yourself, or the one of a pull request, does not have the key of the released app: remove the installed app first.

## Send the journal

To help find problems, the app notes what it and the camera say. In the options, tap "Share the journal", and join the file to an [issue](https://github.com/ahhj93/nx-manual-remote/issues) with:

- the model and the firmware version of your camera
- the model of your phone and its system version
- what you did, what you expected and what happened

Nothing is sent until you share it. The journal never holds your position nor a password, but it names the network of the camera. Read it before you share it.
