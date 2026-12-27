#!/bin/sh
# Runs the app in the simulator with the fake camera, and takes screenshots: ios/simulator.sh folder/
# As for ios/test.sh, the Mac has to know 127.0.0.2.
set -eu
mkdir -p "$1"
OUT=$(cd "$1" && pwd)
cd "$(dirname "$0")"
B=build/camera
ID=io.github.ahhj93.nxmanualremote
../app/test/images.sh $B
./bundle.sh simulator build/simulator
PHONE=$(xcrun simctl list devices available | sed -n 's/^ *iPhone.*(\([0-9A-F-]\{36\}\)).*/\1/p' | head -1)
xcrun simctl list devices available | grep "$PHONE"
xcrun simctl boot "$PHONE" || true
xcrun simctl bootstatus "$PHONE" -b > /dev/null
xcrun simctl install "$PHONE" build/simulator/NXManualRemote.app
python3 ../app/test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log "$OUT/camera.log" &
CAMERA=$!
trap 'kill $CAMERA' EXIT
STEPS="wait 4000;shot home;connect;wait 6000;shot viewfinder;open ISO;shot iso;set ISO 1600;open ISO;focus 30 60;wait 3000;shot focus"
STEPS="$STEPS;shoot;wait 6000;review;shot photo;review;open WB;shot wb;open WB;wait 500;quit;wait 2000;shot end;end"
SIMCTL_CHILD_NXMR_PHONE=127.0.0.1 SIMCTL_CHILD_NXMR_CAMERA=127.0.0.2 SIMCTL_CHILD_NXMR_TRY="$STEPS" \
    xcrun simctl launch --console-pty "$PHONE" $ID -AppleLanguages '(fr)' > "$OUT/app.log" 2>&1 &
taken=0
for i in $(seq 1 600); do
    if [ "$(grep -c '^try: shot' "$OUT/app.log" || true)" -gt $taken ]; then
        taken=$((taken + 1))
        name=$(grep '^try: shot' "$OUT/app.log" | sed -n ${taken}p | cut -d' ' -f3 | tr -cd 'a-z')
        xcrun simctl io "$PHONE" screenshot "$OUT/$taken-$name.png" > /dev/null 2>&1 || true
    fi
    if grep -q '^try: end' "$OUT/app.log"; then break; fi
    sleep 0.5
done
xcrun simctl terminate "$PHONE" $ID || true
echo "----- app"
cut -c1-300 "$OUT/app.log"
# all the screens in one small image, also in the log for who can only read that
ffmpeg -v error -y -pattern_type glob -i "$OUT/*.png" -vf scale=420:-2,tile=4x2:padding=8:color=gray -frames:v 1 -q:v 4 "$OUT/all.jpg"
if [ -n "${CI:-}" ]; then
    echo "----- all.jpg"
    base64 -b 2000 -i "$OUT/all.jpg"
    echo "----- end"
fi
grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' "$OUT/camera.log" && exit 1
grep LATE "$OUT/camera.log" || true
grep -q '^try: end' "$OUT/app.log" # it went on until the end
