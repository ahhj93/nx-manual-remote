#!/bin/sh
# Runs a whole session against the fake camera, without Android. Needs ffmpeg, python3, a JDK and the Kotlin compiler.
# The camera is 127.0.0.2, so nothing has to be set up on the network. VERBOSE=1 shows the dialogue.
set -eu
cd "$(dirname "$0")/.."
B=build/test
test/images.sh $B
ANDROID=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
KOTLIN=$(../shared/build.sh -stdlib)
# only once for several runs
if [ ! -f $B/shared.done ] || [ -n "$(find ../shared -newer $B/shared.done -name '*.kt')" ]; then
    rm -rf $B/shared $B/shared.done
    ../shared/build.sh $B/shared "$ANDROID"
    touch $B/shared.done
fi
rm -rf $B/session
mkdir $B/session
javac -encoding UTF-8 --release 8 -Xlint:-options -cp "$B/shared:$KOTLIN" -d $B/session test/SessionTest.java
python3 test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log $B/camera.log "$@" &
CAMERA=$!
trap 'kill $CAMERA' EXIT
sleep 1
java -cp "$B/session:$B/shared:$KOTLIN" SessionTest 127.0.0.2 127.0.0.1 "$@"
if grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' $B/camera.log; then exit 1; fi
