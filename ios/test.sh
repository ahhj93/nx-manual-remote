#!/bin/sh
# Runs the shared code on a Mac, with the fake camera. Needs Xcode, Gradle, ffmpeg and python3.
# The camera is 127.0.0.2, which a Mac only knows after: sudo ifconfig lo0 alias 127.0.0.2
set -eu
cd "$(dirname "$0")"
B=build/camera
../app/test/images.sh $B
CAMERA=
trap '[ -z "$CAMERA" ] || kill $CAMERA' EXIT
run() {
    tests=$1
    shift
    python3 ../app/test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log $B/camera.log "$@" &
    CAMERA=$!
    sleep 2
    gradle --console=plain macosArm64Test --rerun --tests "$tests"
    kill $CAMERA
    CAMERA=
    if grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' $B/camera.log; then exit 1; fi
}
# before the camera starts, so that it does not wait for the compiler
gradle --console=plain macosArm64TestBinaries
run '*.cam.*'
run '*.app.*'
run '*.page.*'
run '*.screen.*'
run '*SessionTest.session' --mode MobileLink
