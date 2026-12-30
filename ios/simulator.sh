#!/bin/sh
# Runs the app in the simulator with the fake camera, and takes screenshots: ios/simulator.sh folder/
# With PICTURES=1 it only takes the pictures of the README, in English and with drawn landscapes.
# As for ios/test.sh, the Mac has to know 127.0.0.2.
set -eu
mkdir -p "$1"
OUT=$(cd "$1" && pwd)
cd "$(dirname "$0")"
B=build/camera
LANGUAGE=fr
PLACE=fr_FR
ID=io.github.ahhj93.nxmanualremote
if [ -n "${PICTURES:-}" ]; then
    B=build/scenes
    LANGUAGE=en
    PLACE=en_US
    python3 ../tools/scenes.py $B
else
    ../app/test/images.sh $B
fi
./bundle.sh simulator build/simulator
PHONE=$(xcrun simctl list devices available | sed -n 's/^ *iPhone.*(\([0-9A-F-]\{36\}\)).*/\1/p' | head -1)
xcrun simctl list devices available | grep "$PHONE"
if [ -n "${PICTURES:-}" ]; then # without the photos of the tests
    xcrun simctl shutdown "$PHONE" || true
    xcrun simctl erase "$PHONE"
fi
xcrun simctl boot "$PHONE" || true
xcrun simctl bootstatus "$PHONE" -b > /dev/null
xcrun simctl install "$PHONE" build/simulator/NXManualRemote.app
xcrun simctl privacy "$PHONE" grant photos $ID
# to iOS 14 and later, that is an old answer, and the person is asked again
TCC="$HOME/Library/Developer/CoreSimulator/Devices/$PHONE/data/Library/TCC/TCC.db"
sqlite3 "$TCC" "update access set auth_value = 2, auth_version = 2 where service = 'kTCCServicePhotos' and client = '$ID'; select service, client, auth_value, auth_version from access" || true
xcrun simctl privacy "$PHONE" grant location $ID
xcrun simctl location "$PHONE" set 48.8584,2.2945
CAMERA=
trap '[ -z "$CAMERA" ] || kill $CAMERA' EXIT
LOG=$OUT/app.log
CAMERA_LOG=$OUT/camera.log
: > "$LOG"
: > "$CAMERA_LOG"
taken=0
DONE=$PWD/build/done
rm -rf "$DONE"
mkdir -p "$DONE"

# steps, then the options of the fake camera
session() {
    steps=$1
    shift
    python3 ../app/test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log "$OUT/one.log" "$@" &
    CAMERA=$!
    sleep 2
    ends=$(grep -c '^try: end' "$LOG" || true)
    SIMCTL_CHILD_NXMR_PHONE=127.0.0.1 SIMCTL_CHILD_NXMR_CAMERA=127.0.0.2 SIMCTL_CHILD_NXMR_TRY="$steps;end" SIMCTL_CHILD_NXMR_DONE="$DONE" \
        xcrun simctl launch --console-pty "$PHONE" $ID -AppleLanguages "($LANGUAGE)" -AppleLocale $PLACE >> "$LOG" 2>&1 &
    for i in $(seq 1 900); do
        if [ "$(grep -c '^try: shot' "$LOG" || true)" -gt $taken ]; then
            taken=$((taken + 1))
            name=$(grep '^try: shot' "$LOG" | sed -n ${taken}p | cut -d' ' -f3 | tr -cd 'a-z')
            xcrun simctl io "$PHONE" screenshot "$OUT/$(printf %02d $taken)-$name.png" > /dev/null 2>&1 || true
            touch "$DONE/$name" # the app goes on
        fi
        if [ "$(grep -c '^try: end' "$LOG" || true)" -gt "$ends" ]; then break; fi
        sleep 0.5
    done
    xcrun simctl terminate "$PHONE" $ID || true
    kill $CAMERA
    CAMERA=
    cat "$OUT/one.log" >> "$CAMERA_LOG"
    rm "$OUT/one.log"
}

if [ -n "${PICTURES:-}" ]; then
    xcrun simctl status_bar "$PHONE" override --time 9:41 --batteryState discharging --batteryLevel 100 --wifiBars 3 --cellularMode notSupported
    session "connect;wait 5000;pick 5;wait 1500;shot card;press;wait 8000;words;finder;wait 7000;tap shutter;wait 8000;focus 42 56;wait 900;shot upright\
;wait 3000;tap WB;wait 500;shot choices;tap WB;turn landscape;wait 4000;focus 42 56;wait 900;shot side;wait 3000;tap SHUTTER;wait 500;shot dial;tap SHUTTER\
;turn portrait;wait 2000;tap end;wait 3000;shot home" --mode MobileLink --files 28 --card $B/card --default FileSaveValue=Smartphone+Camera
    cut -c1-300 "$LOG"
    for p in "$OUT"/*.png; do
        case $p in
            *-side.png | *-dial.png) ffmpeg -v error -y -i "$p" -vf transpose=2,scale=1200:-2 "$p.small.png" ;;
            *) ffmpeg -v error -y -i "$p" -vf scale=600:-2 "$p.small.png" ;;
        esac
        mv "$p.small.png" "$p"
        if [ -n "${CI:-}" ]; then # in the log too, for who can only read that
            echo "----- $(basename "$p")"
            base64 -b 2000 -i "$p"
            echo "----- end"
        fi
    done
    [ $taken = 6 ]
    exit
fi

session "wait 1500;options;wait 500;option place on;option grid on;wait 1000;shot options;option grid off;shut;connect;wait 6000;shot upright;tap ISO;wait 500;shot dial;tap ISO;tap WB;wait 500;shot choices;tap WB;focus 30 60;wait 3000\
;tap shutter;wait 2500;shot photo;turn landscape;wait 4000;peaking 2;wait 1500;shot side;peaking 0;tap magnifier;wait 500;shot larger;tap magnifier;tap magnifier\
;tap DRIVE;wait 500;shot drive;tap DRIVE;turn portrait;wait 2000;tap end;wait 1500" --default FileSaveValue=Smartphone+Camera
# a photo that takes long, and is cut: its small image is shown meanwhile
session "connect;wait 5000;tap shutter;wait 2500;shot coming;wait 14000;shot there;wait 1000;tap end;wait 1500" --photo-speed 14 --photo-cut 150 --range
# the camera leaves during a focus, and comes back with its first settings
session "connect;wait 6000;focus 20 60;wait 4000;shot away;wait 14000;shot back;wait 8000;tap end;wait 1500" --dark --back 9
# from now on as if VoiceOver was on
export SIMCTL_CHILD_NXMR_READ=1
# the photos on the card: some are copied, then the viewfinder, and back
session "connect;wait 4000;pick 9;wait 1500;words;shot card;press;wait 700;shot copying;wait 6000;words;look 0;wait 3000;shot viewer;shut;finder;wait 7000;shot finder\
;tap card;wait 5000;new;wait 1000;words;shot again;quit;wait 1500;say;shot home;scroll;wait 1500;shot lower" --mode MobileLink --files 30
# two photos and a movie that the camera sends by itself
session "connect;wait 9000;words;shot sent;press;wait 1500;words" --mode SelectivePush

echo "----- app"
cut -c1-300 "$LOG"
# all the screens in one small image, also in the log for who can only read that
ffmpeg -v error -y -pattern_type glob -i "$OUT/*.png" -vf scale=420:-2,tile=5x4:padding=8:color=gray -frames:v 1 -q:v 4 "$OUT/all.jpg"
if [ -n "${CI:-}" ]; then
    echo "----- all.jpg"
    base64 -b 2000 -i "$OUT/all.jpg"
    echo "----- end"
fi
grep LATE "$CAMERA_LOG" | tail -3
if grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' "$CAMERA_LOG"; then exit 1; fi
[ "$(grep -c '^try: end' "$LOG")" = 5 ] # all went on until the end
grep -q 'back: after' "$LOG"
grep -q 'with its position' "$LOG"
grep -q 'goes on after' "$LOG"
grep -q 'copy: 9 of 9, 0 failed' "$LOG"
grep -q "a tout envoyé. | 3 fichiers" "$LOG"
