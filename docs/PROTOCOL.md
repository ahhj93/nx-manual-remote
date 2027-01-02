# How the camera talks

What the app in `app/` knows about the *Remote Viewfinder* and *MobileLink* modes of the Samsung cameras with Wi-Fi, in our own words. The code of the app is written from these notes, not from the code of another app.

## Where this comes from

- The published notes of the [samsung-nx-hacks wiki](https://github.com/ge0rg/samsung-nx-hacks/wiki) and the two XML files an NX3000 publishes about itself (`xml/Remote-ViewFinder` in the same repository).
- The [protocol notes of SamsungCameraServer](https://github.com/PhilippMundhenk/SamsungCameraServer/blob/main/docs/PROTOCOL.md) by Philipp Mundhenk (MIT).
- The [protocol notes of finderscope](https://github.com/PhilippMundhenk/finderscope/blob/main/docs/PROTOCOL.md) by the same author (MIT), for the cameras of 2012 and 2013.
- What [NX Link](https://github.com/blaifm/nxlink) says and shows of the two ways to copy photos. Only facts were taken: it has no licence, so none of its code is here.
- The network traffic of an NX3000 with an Android 7.1.1 phone, recorded by its owner.
- The requests that an existing client sends to a fake camera of ours, watched from the camera's side.

**(seen)** marks what was recorded with the real NX3000. The rest comes from the published notes or from the fake camera, and still has to be confirmed.

## Network

The camera opens the access point `AP_SSC_<MODEL>_<n>-XX:XX:XX` and is `192.168.107.1` on it. The phone gets `192.168.107.11` (seen). There is no internet access behind it, so Android must be told to keep using it.

| Port of the camera | Use |
| --- | --- |
| 7788 | which mode the camera is in |
| 7676 | UPnP: description, commands, events |
| 7679 | live view and photos |

One request per connection, answered with `Connection: close`.

## Saying hello

```
HEAD /mode/control HTTP/1.1            to port 7788
User-Agent: SEC_MODE_<id>
Connection: Close
NTS : alive
Content-Length: 0
HOST-Mac : <id>
HOST-Address : <address of the phone>
HOST-port : 7788
HOST-PNumber : none
Access-Method : manual
CALLBACK: <http://<address of the phone>:7789/eventCallback>
```

`<id>` looks like a MAC address. The camera remembers the ids it was told to allow.

The camera answers after about a second with `Operation-Mode: RVF` and `Default-URL: unavailable` (seen). A moment later it calls back (seen):

```
NOTIFY /eventCallback HTTP/1.1         to port 7789 of the phone
<e:propertyset><e:property><CurrentMode>RVF</CurrentMode></e:property>
<e:property><DescriptionURL>http://192.168.107.1:7676/smp_2_</DescriptionURL></e:property></e:propertyset>
```

The other modes are `mobilelink` (the phone chooses the photos), `selectivepush` (they are chosen on the camera), and `autoshare` and `GroupShare` (seen), which the app does not know.

`CurrentMode` becomes `IDLE` when the camera leaves the mode (seen), and so does `Operation-Mode` for a moment before the mode starts again (seen). The same `HEAD` with `NTS : byebye` says goodbye.

Greet the camera once, and say goodbye. An NX3000 that was greeted twice in a few seconds, by an attempt that nobody had stopped, answered `IDLE` once, and another time no longer answered and closed its network (seen).

## Description and commands

- `GET /smp_2_` with `User-Agent: SEC_RVF_ML_<id>` and `Access-Method: manual` is the pairing: the camera asks its owner the first time. 401 means refused, 503 that another phone is connected. The answer names the other addresses.
- `GET /smp_3_` lists the actions of this model with their arguments. Send only these actions, with all their arguments.
- `POST /smp_4_` runs an action, with a usual SOAP envelope and `SOAPACTION: "urn:schemas-upnp-org:service:ContentDirectory:1#<action>"` (seen).
- `SUBSCRIBE /smp_5_` gives events, as usual with UPnP. The first one holds every variable, `NULL` for most (seen). The answer says how long the subscription lasts; ask again with its `SID` before the end.
- Error 501, "Action Failed": the camera could not do it (seen).
- An NX3000 can leave during a focus, or up to 0.3 s after it (seen sixteen times, three of them with the existing app). With this app it did so after 13 of 115 focuses. The long ones are the worst: 6 of the 7 that took between 1.9 and 3 s ended that way, whether it found the focus or not, and 7 of the 107 shorter ones. Away from a focus it hardly ever left. Why is not known. The Wi-Fi was strong, its AF lamp was turned off, it also happened without a flash, and twice in bright places full of contrast. It may have to do with the zoom, a lens of 3.5 to 5.6 turned by hand: 3 of 23 focuses ended that way fully zoomed in, none of 41 otherwise. For the other 51, with ten more of them, the zoom is not known.
- Letting go of a focus that lasts does not prevent it. `ReleaseSelfTimer` was sent twice after 1.5 s, while `touchAF` was not answered yet: once it was only answered 0.7 s later, with 404, as the camera had left; the other time the goodbye came 0.1 s after it (seen). It says `ssdp:byebye`, and its services answer 404 at once. It tells `CurrentMode` = `IDLE` 1 to 2 s later, does not answer any more after 3 s, and its screen says that the device is disconnected (told by its owner). The phone only notices 4 to 15 s after the goodbye that the network is closed (seen).
- It cannot be asked to stay: greeted at once, with every connection left open, its server for the modes still answers `RVF` for a second, but its services never come back (tried three times). A client can leave the network, look for it until the mode is started again, greet the camera and choose the same settings, as it starts with its first ones (seen, twice).
- After it left this way, its live view can stay broken: three times, in the next session, the connection was accepted and no image ever came, although everything else worked. The session after that was fine (seen). An app can start the viewfinder again with `changeToML` and `changeToRVF`. Tried twice. The first time the camera accepted both, but no image came in 1.5 s, then it said goodbye: its owner may have turned it off. The second time, the first connection after it was silent for 5 s. The app sent `SetStreamQuality` and opened another one, and the images came 7 s later, just after a photo (seen).
- Its manual gives other reasons to leave: a weak Wi-Fi, a call on the phone, or about 3 minutes without doing anything.
- With an iPhone it did the same after 2 of 12 focuses, of 1.6 s both (seen). One evening, when the live view had gaps of about a second all the time and a photo came at half the usual speed, it also left three times away from a focus: 6 s after the start, after 11 s without an image, and while a photo was read (seen). Each time it was back at its menu, and its owner had to start Remote Viewfinder again (told by its owner).
- Every other request is answered with 404 once the camera has left the mode (seen).

## State

`GetInfomation` (so spelled) with `GPSINFO` = `UNKNOWN` returns everything (seen). Instead of `UNKNOWN`, it can say [where the phone is](#where-a-photo-is-taken). An NX3000 says nothing about its battery there (seen). `SetDialMode` returns the same block again.

```xml
<GETINFORMATIONRESULT>
  <Version>CSC_1.0</Version>
  <ISOValue>
    <Supports><S>Auto</S><S>100</S>...</Supports>      also <Support>...; <Supports>NA</Supports> when the mode has no such setting
    <Default>Auto</Default>                            the current value
    <Disable><Drive>Continuous</Drive>...</Disable>    the setting is not available with these values of other settings
  </ISOValue>
  ...
</GETINFORMATIONRESULT>
<StreamUrl><QualityHighUrl>...</QualityHighUrl><QualityLowUrl>...</QualityLowUrl></StreamUrl>
```

| Setting | Block | Action | Argument |
| --- | --- | --- | --- |
| Mode | `DialModeValue` | `SetDialMode` | `DialModeValue` |
| Shutter speed | `ShutterSpeedValue` | `SetShutterSpeed` | `ShutterSpeedValue` |
| Aperture | `ApertureValue` | `SetAperture` | `ApertureValue` |
| Exposure compensation | `EVValue` | `SetEV` | `EVValue` |
| ISO | `ISOValue` | `SetISO` | `ISOValue` |
| White balance | `WBValue` | `SetWB` | `WBValue` |
| Metering | `MeteringValue` | `SetMetering` | `MeteringValue` |
| Drive | `DriveValue` | `SetDrive` | `DriveValue` |
| Quality | `QualityValue` | `SetQuality` | `QualityValue` |
| Photo size | `Resolutions` | `SetResolution` | `RESOLUTION` |
| Movie size | `MovieResolutionValue` | `SetMovieResolution` | `MovieResolutionValue` |
| Flash | `Flash` | `SetFlash` | `FLASHMODE` |
| Touch AF | `TouchAF` | `setTouchAFOption` | `TOUCH_AF_OPTION` |
| AF area | `AFAreaValue` | `SetAFArea` | `AFAreaValue` |
| Storage | `FileSaveValue` | `SetFileSave` | `FileSaveValue` |
| Live view size | `StreamQuality` | `SetStreamQuality` | `Quality` |

In `Auto`, an NX3000 gives a speed and an aperture that are not those of the moment: 13 s, 3 s or 1/8 when the session starts, before the live view is open (seen). It gives no ISO nor compensation (`NA`), and sent no event with a speed or an aperture in that mode, in nearly three minutes over seven sessions (seen). In `M`, events do follow the exposure (seen). Asking `GetInfomation` again does not help: eight times in 27 seconds, with the live view open, it still said 13 s and F3.5 (seen). The photo itself says how it was taken, in its EXIF block.

`RVF_FOCUS_STATUS` is `1` when the lens is switched to manual focus and `0` when it is back (seen). In the first event it is `0` in any case; `DefaultFocusState` tells at the start. In manual focus, `touchAF` answers `AF_MF` (seen).

`RVF_SHUTTER_SPEED_LIST` gives the speeds again when the flash mode changes: down to 1/180 with a flash, 1/4000 without (seen).

`FlashStrobeStatus` says whether a flash is on the camera, `ATTACHED` or `DETACHED`, and an event gives it again when that changes: `RVF_FLASH_STROBE_STATUS` (seen). `CurrentFlashDisplay`, in `FlashDisplay` and in the answer to `SetFlash`, is what the camera really uses. Without a flash, an NX3000 accepts `1st_Curtain` but answers `Off` (seen). No event tells the flash mode it has once the flash is put back: ask with `GetInfomation`.

An action can also return the values it changed, such as `ApertureValue`, `AVAILSHOTS` or `RatioChangeStatus`. `RatioChangeStatus` = `1` means that the live view must be opened again.

Events carry the same values: `RVF_SHUTTER_SPEED_SETUP_VALUE`, `RVF_APERTURE_SETUP_VALUE`, `RVF_EV_SETUP_VALUE` (seen), `RVF_REMAIN_SHOT_COUNT_VALUE`, `RVF_REMAIN_REC_TIME_VALUE`, and so on. `RVF_ROTATION_STATUS` is `D` when the camera is level, `L` or `R` when it is on its side (`D` and `L` seen), `U` when it is upside down. The stream keeps sending what the sensor sees: turn it by 270 degrees for `L`, 90 for `R` and 180 for `U` to see it upright.

## Live view

`GET /livestream.avi` on port 7679 answers 200 or 206 with an AVI file that never ends: H.264, Main profile, 640x480, about 30 images per second (seen), or 320x240 with `/qvga_livestream.avi` (seen). The sizes of the `RIFF` and `LIST` blocks are 0, so only those of the innermost blocks count. One reader at a time.

The first image has its headers twice: units 7, 8, 7, 8, 5 (seen). A decoder believes the last ones, so a change has to be made in both.

The software decoder of Android 7 always keeps two images, 67 ms, and that of recent versions one, whatever the headers promise (measured with their source code). It gives an image out once two more pictures came. A picture that copies the last one, that no other refers to, and that is 18 bytes long does as well. The decoder then needs more memory: it takes it from the number of reference frames in the header.

The image has black bars when the photo is not 4:3. `RatioOffset` gives their size for each ratio, 28 lines at the top and at the bottom for 3:2 (seen).

After the first image, `ReleaseSelfTimer` with `RELEASETIMER` = `0`. An NX3000 answers 501, as there is nothing to release (seen).

Do not open or close the stream while the camera takes a photo: it blocks an NX1000. The camera may end the stream, or pause it and go on in the same connection with a new AVI header. A client should cope with both, and open it again only once `Shot` has been answered. An NX3000 goes on in the same connection, but after the first photo only about 20 images per second arrive instead of 28, with gaps of one to two seconds (seen). These may be lost pieces of the connection, which take as long to come again: see the photos below.

Do not open the live view again because of such gaps. An app did it twice, with an iPhone, and the new connection stayed silent both times: for 15 s, until the session ended, and for 5 s, until the viewfinder was started again (seen).

## Focus and photos

- `touchAF` with `AFPOSITION` = `62x45`: focuses there, in percent of the photo, without the bars. Answers `AFOK` (seen) or a failure after 0.7 s or so.
- `touchAFPoint`: the same without focusing, for the option `AF Point`.
- `MULTIAF`: the camera chooses. Answers `AFEXTEND_OK` (seen), a list of zones, or `AFFAIL`.
- `ReleaseSelfTimer` = `0` lets go of the focus (seen after each of them).
- `Shot` takes the photo. It answers with its address in `AFSHOTRESULT`, for example `http://192.168.107.1:7679/DCIM/101PHOTO/SAM_8842.JPG`, and with the number of photos left. The address of a RAW file is always refused with 400 (seen). So is `_SM` after the name, on an NX3000 (seen): it makes no small copy.
- The camera only sends a lost piece of a connection again after 0.7 to 1.1 s, or 2 s when it is lost again, whatever the phone received after it (seen with an iPhone, for the live view and for photos). One lost piece freezes the live view that long. Over a Wi-Fi that loses some all the time, a photo of 8 MB takes more than 25 s instead of 8.
- `ShotWithGPS` is declared too by an NX3000, with `GPSINFO` as its argument (seen), a free text without any rule in `/smp_3_` (seen). It takes a photo as `Shot` does, but [does nothing with the position](#where-a-photo-is-taken). Neither app uses it.
- Burst: `StartShot` once in focus, `StopShot` when the button is let go. The argument `DriveValue` stays empty.
- Self-timer: the phone counts, then sends `Shot`.
- Movie: `StartRecord` and `StopRecord`. The existing client first sends `ReleaseSelfTimer` and `SetStreamQuality`, and opens the live view again.
- Zoom, for power zoom lenses only (`ZoomInfo/MaxZoom` above 0): `StartZoom` and `StopZoom` with `ZoomDirection` = `Tele` or `Wide`.

## Where a photo is taken

The cameras have no GPS. The existing app tells them where the phone is, in the `GPSINFO` of `GetInfomation`. How it writes it was watched with a fake camera and a phone whose position was chosen.

| Position | `GPSINFO` |
| --- | --- |
| 48.8583736, -2.2944813 | `N175890XW8260` |
| -33.8567844, 151.2152967 | `S121884XE544375` |
| 0, 0 | `N0XE0` |
| not known | `UNKNOWN` |

- `N` or `S`, the latitude in whole seconds of an arc (degrees x 3600), `X`, `E` or `W`, and the longitude in the same way. A second is about 30 m.
- The existing app says it when it connects, with the last position that the phone knows, and not with each photo: its `Shot` has `REQUESTIMAGE` only.
- An NX3000 that was told so when the app connected wrote it in the JPEG of a photo taken with `Shot` half a minute later, 10 m from where the phone was (seen). The camera had written it itself, in the file that it sends.
- On its card, in RAW + JPEG, the JPEG has the position in whole seconds, with the date and the time in UTC. The RAW of the same photo has nothing of it (seen in both files). No other camera was tried.
- `ShotWithGPS` with the same text does not do better on an NX3000 (seen). It answers 200 and takes the photo, whose JPEG has no position when `GetInfomation` said `UNKNOWN`. When each of the two commands gives another place, the JPEG has the one of `GetInfomation`. The RAW of these photos has nothing either. Another form of the text was not tried.

## Older cameras

None of this was tried with a real one: it comes from the published notes.

- The cameras of 2012 and 2013 have no server on port 7788. The description is at the same address, or at the one they give to a UPnP search (`M-SEARCH`, port 1900, or 1901 to share photos). Their server can need up to a minute to start.
- They want another greeting in `User-Agent`: `SEC_RVF_<id>` for Remote Viewfinder and `SEC_DSC_<id>` to share photos. With the wrong one they answer 401 at once. When the owner refuses, 401 comes later.
- Their network can be called `NX1000_...` without `AP_SSC_`, and they can be `192.168.102.1`.
- They only know a few actions: photo size, flash, focus where they want (`MULTIAF` or `AF`), photo, and `ZoomIN` and `ZoomOUT`, one step at a time. The lenses of the NX20, NX210, NX1000 and NX1100 are zoomed by hand, although these cameras declare the actions.
- `GETIPRESULT` can hold the address of the live view. `Defaultflash` holds the current flash mode.
- Without `Version`, the whole photo is not sent, only a small copy, at the same address followed by `_SM`.
- They tell how they are held in a UPnP announcement (`NTS: ssdp:rotationL`), and that they leave with `ssdp:byebye`. `ROTATION` in the state counts from 1: `D`, `L`, `U`, `R`. On the WB850F it counts from 0: `D`, `R`, `U`, `L`.
- An NX1000 blocks when its live view is opened or closed during a photo. After each photo it goes on in the same connection, with a new AVI header.
- A compact takes the photo even when it is not sharp. An NX does not.

## Photos on the card: MobileLink

The camera is a usual UPnP media server.

- `Browse` with `ObjectID` = `0`, `BrowseFlag` = `BrowseDirectChildren`, `Filter` = `*` and an empty `SortCriteria` gives folders and files, 100 at a time. The same file can be in several folders.
- Each file has several `res`: the file itself, which is the largest, and reduced versions, marked `JPEG_TN`, `JPEG_SM` or `DLNA.ORG_CI=1`.
- `SetTotalCopyItems` with `TotalNumber` tells the camera how many files will be copied, where it declares this action.

## From one mode to the other

The recent cameras declare `SetOperationState`, with `StateEvent`. The existing app sends it to go from the viewfinder to the photos on the card and back, once the live view is closed: `changeToML` or `changeToRVF`.

An NX3000 answers after 0.8 s, then sends an event a second later (seen from the viewfinder to the photos):

```
<e:property><OperationState>TransitionToML</OperationState></e:property>
```

From then on it is in the other mode, at the same addresses, and with the same subscription to the events. It says neither goodbye nor its new mode: the answer to the hello stays `RVF`, and the live view opens but sends nothing (seen). After this event the existing app sends `GetDeviceConfiguration` on its way to the photos, or `GetInfomation` on its way back, for which it expects `TransitionToRVF`.

The existing app also goes on when the camera says goodbye (`ssdp:byebye`) and tells its new mode as after a hello. The app in `app/` knows both ways. When nothing comes for five seconds, it tries a request that only works in the other mode. The camera can also refuse, for example to open its viewfinder without a lens: the app then stays where it was.

## Photos chosen on the camera: SelectivePush

The phone is the server, on port 18100. It first says hello, on port 8100 of the camera or one of the next three:

```
HEAD /sp/control HTTP/1.1
Host: <camera>:8100
User-Agent: SEC_SP_<id>
Data-Server : <address of the phone>:18100
Data-Port : 18100
NTS : alive
HOST-PNumber : none
Access-Method : manual
```

The camera then sends each file in a request of its own, with the path of the file in the first line, `Content-Length` and `Expect: 100-continue`. The phone answers `100 Continue`, reads the file, and answers `200 OK` with `Sub-ErrorCode: 0`. A request with `Command: Getout` or `Request: ByeBye` ends the session.
