#!/bin/sh
# Runs a whole session against the fake camera, without Android. Needs ffmpeg, python3 and a JDK.
# The camera is 127.0.0.2, so nothing has to be set up on the network. VERBOSE=1 shows the dialogue.
set -eu
cd "$(dirname "$0")/.."
B=build/test
mkdir -p $B
[ -f $B/live.h264 ] || ffmpeg -v error -f lavfi -i testsrc2=s=640x424:r=30 -t 10 -vf pad=640:480:0:28,format=yuv420p -c:v libx264 \
    -profile:v main -tune zerolatency -g 30 -x264-params aud=1:repeat-headers=1 $B/live.h264
[ -f $B/photo.jpg ] || ffmpeg -v error -f lavfi -i testsrc2=s=3000x2000 -frames:v 1 $B/photo.jpg
javac -encoding UTF-8 --release 8 -Xlint:-options -d $B $(find src -path '*/cam/*.java') test/SessionTest.java
python3 test/fake_camera.py --host 127.0.0.2 --video $B/live.h264 --photo $B/photo.jpg --log $B/camera.log "$@" &
CAMERA=$!
trap 'kill $CAMERA' EXIT
sleep 1
java -cp $B SessionTest 127.0.0.2 127.0.0.1 "$@"
if grep 'BAD ARGUMENTS\|DURING\|NOT IN THIS' $B/camera.log; then exit 1; fi
