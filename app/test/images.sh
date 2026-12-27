#!/bin/sh
# Makes the live view and the photo of the fake camera, with its small image, once: app/test/images.sh folder/
set -eu
mkdir -p "$1"
[ -f "$1/live.h264" ] || ffmpeg -v error -f lavfi -i testsrc2=s=640x424:r=30 -t 10 -vf pad=640:480:0:28,format=yuv420p -c:v libx264 \
    -profile:v main -tune zerolatency -g 30 -x264-params aud=1:repeat-headers=1 "$1/live.h264"
[ -f "$1/photo.jpg" ] || ffmpeg -v error -f lavfi -i testsrc2=s=3000x2000 -frames:v 1 "$1/photo.jpg"
[ -f "$1/thumb.jpg" ] || ffmpeg -v error -i "$1/photo.jpg" -vf scale=160:-2 "$1/thumb.jpg"
