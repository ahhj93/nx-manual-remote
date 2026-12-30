#!/bin/sh
# Runs a whole session against the fake camera, without Android. Needs ffmpeg, python3, a JRE and the Kotlin compiler.
# The camera is 127.0.0.2, so nothing has to be set up on the network. VERBOSE=1 shows the dialogue.
#
#   app/test/test.sh [options of fake_camera.py]        what the camera and the app say to each other: SessionTest.kt
#   app/test/test.sh app [options of fake_camera.py]    the whole app, as a finger uses it: Rehearsal.kt in ../../shared
#   app/test/test.sh screen [options of fake_camera.py] what its viewfinder shows, and what a finger does there: Sitting.kt
set -eu
cd "$(dirname "$0")/.."
B=build/test
test/images.sh $B
ANDROID=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
KOTLIN=$(../shared/build.sh -stdlib)
SHARED=../shared/src/commonTest/kotlin/io/github/ahhj93/nxmanualremote
# only once for several runs
if [ ! -f $B/classes.done ] || [ -n "$(find ../shared test -newer $B/classes.done \( -name '*.kt' -o -name build.sh \))" ]; then
    rm -rf $B/classes $B/classes.done
    ../shared/build.sh $B/classes "$ANDROID" test $SHARED/page/FakePhone.kt $SHARED/page/Rehearsal.kt $SHARED/screen/FakeScreen.kt $SHARED/screen/Sitting.kt
    touch $B/classes.done
fi
MAIN=SessionTestKt
WHAT=
case "${1:-}" in
    app | screen)
        MAIN=AppTestKt
        WHAT=$1
        shift
        ;;
esac
python3 test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log $B/camera.log "$@" &
CAMERA=$!
trap 'kill $CAMERA' EXIT
sleep 1
java -cp "$B/classes:$KOTLIN" $MAIN 127.0.0.2 127.0.0.1 $WHAT "$@"
if grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' $B/camera.log; then exit 1; fi
