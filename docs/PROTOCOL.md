# How the camera talks

What the app in `app/` knows about the *Remote Viewfinder* mode of the Samsung NX cameras, in our own words. The code of the app is written from these notes, not from the code of another app.

## Where this comes from

- The published notes of the [samsung-nx-hacks wiki](https://github.com/ge0rg/samsung-nx-hacks/wiki) and the two XML files an NX3000 publishes about itself (`xml/Remote-ViewFinder` in the same repository).
- The [protocol notes of SamsungCameraServer](https://github.com/PhilippMundhenk/SamsungCameraServer/blob/main/docs/PROTOCOL.md) by Philipp Mundhenk (MIT).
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
HOST-Mac : <id>
HOST-Address : <address of the phone>
HOST-port : 7788
HOST-PNumber : none
CALLBACK: <http://<address of the phone>:7789/eventCallback>
```

`<id>` looks like a MAC address. The camera remembers the ids it was told to allow.

The camera answers after about a second with `Operation-Mode: RVF` and `Default-URL: unavailable` (seen). A moment later it calls back (seen):

```
NOTIFY /eventCallback HTTP/1.1         to port 7789 of the phone
<e:propertyset><e:property><CurrentMode>RVF</CurrentMode></e:property>
<e:property><DescriptionURL>http://192.168.107.1:7676/smp_2_</DescriptionURL></e:property></e:propertyset>
```

`CurrentMode` becomes `IDLE` when the camera leaves the mode (seen). The same `HEAD` with `NTS : byebye` says goodbye.

## Description and commands

- `GET /smp_2_` with `User-Agent: SEC_RVF_ML_<id>` and `Access-Method: manual` is the pairing: the camera asks its owner the first time. 401 means refused, 503 that another phone is connected. The answer names the other addresses.
- `GET /smp_3_` lists the actions of this model with their arguments. Send only these actions, with all their arguments.
- `POST /smp_4_` runs an action, with a usual SOAP envelope and `SOAPACTION: "urn:schemas-upnp-org:service:ContentDirectory:1#<action>"` (seen).
- `SUBSCRIBE /smp_5_` gives events, as usual with UPnP. The first one holds every variable, `NULL` for most (seen). The answer says how long the subscription lasts; ask again with its `SID` before the end.
- Error 501, "Action Failed": the camera could not do it (seen). In the dark, a failed focus also makes the camera leave the mode (seen three times).
- Every other request is answered with 404 once the camera has left the mode (seen).

## State

`GetInfomation` (so spelled) with `GPSINFO` = `UNKNOWN` returns everything (seen). `SetDialMode` returns the same block again.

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

An action can also return the values it changed, such as `ApertureValue`, `AVAILSHOTS` or `RatioChangeStatus`. `RatioChangeStatus` = `1` means that the live view must be opened again.

Events carry the same values: `RVF_SHUTTER_SPEED_SETUP_VALUE`, `RVF_APERTURE_SETUP_VALUE`, `RVF_EV_SETUP_VALUE` (seen), `RVF_REMAIN_SHOT_COUNT_VALUE`, `RVF_REMAIN_REC_TIME_VALUE`, and so on. `RVF_ROTATION_STATUS` is `D` when the camera is level, `L` or `R` when it is on its side (`D` and `L` seen), `U` when it is upside down. The stream keeps sending what the sensor sees: turn it by 270 degrees for `L`, 90 for `R` and 180 for `U` to see it upright.

## Live view

`GET /livestream.avi` on port 7679 answers 200 or 206 with an AVI file that never ends: H.264, Main profile, 640x480, about 30 images per second (seen), or 320x240 with `/qvga_livestream.avi` (seen). The sizes of the `RIFF` and `LIST` blocks are 0, so only those of the innermost blocks count. One reader at a time.

The image has black bars when the photo is not 4:3. `RatioOffset` gives their size for each ratio, 28 lines at the top and at the bottom for 3:2 (seen).

After the first image, `ReleaseSelfTimer` with `RELEASETIMER` = `0`.

Do not open or close the stream while the camera takes a photo: it blocks an NX1000. The camera may end the stream, or pause it and go on in the same connection with a new AVI header. A client should cope with both, and open it again only once `Shot` has been answered.

## Focus and photos

- `touchAF` with `AFPOSITION` = `62x45`: focuses there, in percent of the photo, without the bars. Answers `AFOK` (seen) or a failure after 0.7 s or so.
- `touchAFPoint`: the same without focusing, for the option `AF Point`.
- `MULTIAF`: the camera chooses. Answers `AFEXTEND_OK` (seen), a list of zones, or `AFFAIL`.
- `ReleaseSelfTimer` = `0` lets go of the focus (seen after each of them).
- `Shot` takes the photo. It answers with its address in `AFSHOTRESULT`, for example `http://192.168.107.1:7679/DCIM/101PHOTO/SAM_8842.JPG`, and with the number of photos left. The address of a RAW file is always refused with 400 (seen).
- Burst: `StartShot` once in focus, `StopShot` when the button is let go. The argument `DriveValue` stays empty.
- Self-timer: the phone counts, then sends `Shot`.
- Movie: `StartRecord` and `StopRecord`. The existing client first sends `ReleaseSelfTimer` and `SetStreamQuality`, and opens the live view again.
- Zoom, for power zoom lenses only (`ZoomInfo/MaxZoom` above 0): `StartZoom` and `StopZoom` with `ZoomDirection` = `Tele` or `Wide`.
