# The app for the iPhone

The same viewfinder as on Android, and the same dialogue with the camera: both are in [shared/](../shared). What is only here is what an iPhone does its own way: the live view, the photos, the position, the other pages.

It is younger than the Android app: see [its status](#status).

## Installing

Apple only lets an app outside its store run on an iPhone when the app is signed with an Apple account, and yours will do, even without paying. The file is not signed, so a program on a computer has to do it.

1. Download `nx-manual-remote-unsigned.ipa` from the [latest release](https://github.com/ahhj93/nx-manual-remote/releases/latest). It needs iOS 16 or later.
2. Install it with [Sideloadly](https://sideloadly.io), on Windows or macOS, and your Apple account.
3. On the iPhone, trust that account in Settings > General > VPN & Device Management, and turn on Developer Mode in Settings > Privacy & Security when it asks.

With a free account, Apple makes the app stop after 7 days: install it again over the old one, nothing is lost. Such an account can have three of these apps at a time.

## Using it

1. On the camera, start *Remote Viewfinder* or *MobileLink* in the Wi-Fi menu.
2. On the iPhone, join its network in Settings > Wi-Fi. An app needs a permission of Apple to do that itself.
3. In the app, tap "Connect", and allow the local network when the iPhone asks.

- The photos go to the Photos app, in an album named NX Manual Remote. This needs full access to Photos. What Photos does not take goes to the Files app, On My iPhone > NX Remote.
- The volume keys do not release the shutter: an iPhone keeps them for itself.
- The link ends about 20 seconds after the app leaves the screen, as an iPhone then stops it.

## When the image is choppy

An NX3000 needs about a second to send again what the Wi-Fi lost, and the live view waits for it. An iPhone shares its radio with AirDrop, AirPlay and Bluetooth, and can lose more than another phone. Two things may help:

- In Settings, choose General > AirDrop > "Receiving Off", and turn off Bluetooth. Control Center does not really turn it off.
- Stay near the camera.

The app asks the camera for a sign of life every 20 ms, so that the radio rests less. The journal tells how often it was away.

## Status

**Tried by one user**, with an iPhone on iOS 27.3.1 and a Samsung NX3000: the connection, the live view, touch focus and taking a photo work.

- The live view starts smooth, then often freezes for about a second again and again: after 8 seconds in one session, after 40 in another. **This is not solved.** What version 1.2.0 does about it was not tried on an iPhone yet.
- Photos did not reach the iPhone in the version before, which gave up too early. This is corrected, and was not tried on an iPhone yet either.
- The copy from the card, the GPS position and the options only ran in the simulator of Apple, with a fake camera.

## Building

GitHub builds it on a Mac, after a session with the fake camera and one in the simulator, with screenshots: see [the workflow](../.github/workflows/ios.yml). On a Mac with Xcode, Gradle, ffmpeg and python3:

```bash
sudo ifconfig lo0 alias 127.0.0.2          # where the fake camera is
ios/test.sh                                # the shared code, with the fake camera
gradle -p ios linkDebugExecutableIosSimulatorArm64
ios/simulator.sh screens/                  # the app in the simulator, and its screenshots
gradle -p ios linkReleaseExecutableIosArm64
ios/bundle.sh iphone nx-manual-remote-unsigned.ipa
```

There is no Xcode project: Kotlin makes the program, and `bundle.sh` puts it in an app. The version is that of `app/AndroidManifest.xml`, so that both apps have the same.

## How it is made

| File | Role |
| --- | --- |
| `Main.kt`, `App.kt` | The start of the app, and the first page |
| `Link.kt` | The connection as the pages see it, from the search to the goodbye |
| `Live.kt` | Decodes and shows the live view, and looks for the contours in focus |
| `Screen.kt`, `Paper.kt` | The shared viewfinder on an iPhone, and how it is drawn |
| `Transfer.kt`, `Grid.kt`, `Thumbs.kt` | The page of the photos on the card |
| `Store.kt`, `Viewer.kt` | The photos received |
| `Locator.kt` | Where the phone is |
| `Options.kt`, `Phone.kt` | The options, the journal, what the app asks from the iPhone |
| `Trial.kt` | What `simulator.sh` wants done, as nobody touches the screen there |
