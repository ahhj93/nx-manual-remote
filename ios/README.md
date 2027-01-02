# The app for the iPhone

The same pages and the same viewfinder as on Android, the same dialogue with the camera and the same connection: they are in [shared/](../shared). What is only here is what an iPhone does its own way: how the images are shown, the photos, the position.

It is younger than the Android app: see [its status](#status).

| Viewfinder in landscape | Touch dial |
| --- | --- |
| ![The settings are beside the live image, with the exposure at the bottom](../docs/images/iphone-landscape.png) | ![Shutter speeds on a dial above the exposure bar](../docs/images/iphone-dial.png) |

_Version 1.3.0 in the simulator of Apple, with a fake camera. The landscape is drawn. More pictures are on [the site](https://ahhj93.github.io/nx-manual-remote/)._

## Installing

Apple only lets an app outside its store run on an iPhone when the app is signed with an Apple account, and yours will do, even without paying. The file is not signed, so a program on a computer has to do it.

1. Download `nx-manual-remote-unsigned.ipa` from the [latest release](https://github.com/ahhj93/nx-manual-remote/releases/latest). It needs iOS 16 or later.
2. Install it with [Sideloadly](https://sideloadly.io), on Windows or macOS, and your Apple account.
3. On the iPhone, trust that account in Settings > General > VPN & Device Management, and turn on Developer Mode in Settings > Privacy & Security when it asks.

With a free account, Apple makes the app stop after 7 days: install it again over the old one, nothing is lost. Such an account can have three of these apps at a time.

## Using it

1. On the camera, start *Remote Viewfinder* or *MobileLink* in the Wi-Fi menu.
2. On the iPhone, join its network in Settings > Wi-Fi. An app needs a permission of Apple to do that itself.
3. In the app, tap "Connect", and allow the local network when the iPhone asks. When you go to Settings during the search, it goes on when you come back.

- The photos go to the Photos app, in an album named NX Manual Remote. This needs full access to Photos. What Photos does not take goes to the Files app, On My iPhone > NX Remote.
- The volume keys do not release the shutter: an iPhone keeps them for itself.
- The link ends about 20 seconds after the app leaves the screen, as an iPhone then stops it.

## When the image is choppy

An NX3000 needs about a second to send again what the Wi-Fi lost, and the live view waits for it. An iPhone shares its radio with AirDrop, AirPlay and Bluetooth, and can lose more than another phone. Two things may help:

- In Settings, choose General > AirDrop > "Receiving Off", and turn off Bluetooth. Control Center does not really turn it off.
- Stay near the camera.

The app asks the camera for a sign of life every 20 ms, so that the radio rests less. The journal tells how often it was away.

## Status

**Tried by one user**, with an iPhone 15 on iOS 27.3.1 and a Samsung NX3000: the connection, the live view, touch focus, the photos and the copy from the card work.

- The live view still freezes for up to a second now and then: 7 times in 97 seconds in one session of version 1.2.0, never in another of 35 seconds. It was frozen half of the time before. **This is not solved**: the Wi-Fi loses a piece, and the camera takes that long to send it again.
- A photo of 8 MB arrived in 11 seconds, and was saved in Photos.
- Version 1.2.1 was tried twice, before its last correction. In the first session, the connection, 6 touch focuses and 3 photos of 6 to 8 MB worked, in 9 to 16 seconds each. The live view was bad for the first 20 seconds, then froze 7 times in two minutes.
- In that first session the live view also stayed without an image for 21 seconds: the app had opened it again after two freezes, which makes an NX3000 silent. The app started the viewfinder of the camera again by itself. It does not open the live view again for this any more, which was not tried on an iPhone yet.
- In the second session, of 80 seconds, the live view froze once, for half a second. The search went on during a visit to Settings and found the camera by itself. The app went to the photos on the card in 2 seconds, listed 28 files, copied one of 7 MB in 6 seconds, and the live view was back 3 seconds after "Live" was tapped.
- Version 1.3.0, with the pages that both apps share, was tried on the same iPhone and camera: its owner says that everything seems to work. No journal of it was read.
- Version 1.4.0 was tried for a minute and a half with the GPS position, indoors. The iPhone knew it at once, to 11 m, and the camera wrote it in its own JPEG. Two photos of 8 MB arrived in 13 and 15 seconds, and the one to keep was saved with its position. The live view froze three times, for a second at most.
- In a later session of 110 seconds, with a version made for a test, the live view froze 14 times, for 1.6 seconds at worst, and the two photos took 29 and 15 seconds: the Wi-Fi was worse than in the others.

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
| `Main.kt` | The start of the app |
| `Home.kt` | Shows the pages, and does for them what only an iPhone can do. What happens when the app leaves the screen |
| `App.kt`, `Paper.kt` | Draws the pages, gives them the fingers, and tells VoiceOver what is on them |
| `Wifi.kt` | Looks for the camera on the network the iPhone is on |
| `LiveView.kt`, `Live.kt` | Where the live view is, and what decodes it and looks for the contours in focus |
| `Store.kt` | The photos received |
| `Locator.kt` | Asks the iPhone where it is |
| `Phone.kt` | What the app asks from the iPhone, and the journal |
| `Trial.kt` | What `simulator.sh` wants done, as nobody touches the screen there |

[The page of the Android app](../app/README.md#how-it-is-made) says what each file of `shared/` does.
