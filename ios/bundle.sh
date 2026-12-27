#!/bin/sh
# Makes the app from the program that Gradle linked. Needs a Mac.
#
#   ios/bundle.sh iphone nx-manual-remote.ipa     not signed: Sideloadly and the like do it with the account of the person
#   ios/bundle.sh simulator folder/
set -eu
HERE=$(cd "$(dirname "$0")" && pwd)
case $1 in
    iphone) PROGRAM=$HERE/build/bin/iosArm64/releaseExecutable/NXManualRemote.kexe PLATFORM=iPhoneOS;;
    simulator) PROGRAM=$HERE/build/bin/iosSimulatorArm64/debugExecutable/NXManualRemote.kexe PLATFORM=iPhoneSimulator;;
    *) exit 2;;
esac
mkdir -p "$(dirname "$2")"
OUT=$(cd "$(dirname "$2")" && pwd)/$(basename "$2")
WORK=$HERE/build/bundle/$1
APP=$WORK/Payload/NXManualRemote.app
rm -rf "$WORK"
mkdir -p "$APP/fr.lproj"
cp "$PROGRAM" "$APP/NXManualRemote"
chmod 755 "$APP/NXManualRemote"
cp "$HERE"/bundle/Icon@*.png "$HERE"/bundle/fonts/*.ttf "$APP"
cp "$HERE/bundle/fonts/LICENSE.txt" "$APP/RobotoCondensed-LICENSE.txt"
plutil -convert binary1 -o "$APP/Info.plist" "$HERE/bundle/Info.plist"
plutil -replace CFBundleSupportedPlatforms -json "[\"$PLATFORM\"]" "$APP/Info.plist"
plutil -convert binary1 -o "$APP/fr.lproj/InfoPlist.strings" "$HERE/bundle/fr.lproj/InfoPlist.strings"
printf 'APPL????' > "$APP/PkgInfo"
if [ "$1" = simulator ]; then
    codesign --force --sign - "$APP"
    mkdir -p "$OUT"
    rm -rf "$OUT/NXManualRemote.app"
    cp -R "$APP" "$OUT"
else
    strip -x "$APP/NXManualRemote"
    rm -f "$OUT"
    (cd "$WORK" && zip -qry "$OUT" Payload)
fi
