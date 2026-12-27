#!/bin/sh
# Builds the app without Gradle. Needs aapt2, javac, dx, zipalign, apksigner and proguard:
#   apt install aapt dalvik-exchange zipalign apksigner proguard-cli openjdk-17-jdk-headless libandroid-23-java librsvg2-bin zip
# and the Kotlin compiler: see ../shared/build.sh
#
#   ./build.sh [output.apk]
#
# Signed with a throwaway key, unless these are set:
#   NXMR_KEYSTORE   file of the key, never in this repository
#   NXMR_PASSWORD   its password
set -eu
cd "$(dirname "$0")"
OUT=${1:-build/nx-manual-remote.apk}
case $OUT in /*) ;; *) OUT=$PWD/$OUT ;; esac
B=build
ANDROID=${ANDROID_JAR:-}
for f in /usr/lib/android-sdk/platforms/android-23/android.jar "${ANDROID_HOME:-/none}"/platforms/android-23/android.jar; do
    [ -n "$ANDROID" ] || [ ! -f "$f" ] || ANDROID=$f
done
[ -n "$ANDROID" ] || { echo "android.jar of Android 6 not found, set ANDROID_JAR" >&2; exit 1; }
DX=$(command -v dalvik-exchange || command -v dx)

rm -rf $B/work
mkdir -p $B/work/res $B/work/gen $B/work/classes "$(dirname "$OUT")"

# icons, drawn from icon.svg
for s in mdpi:48 hdpi:72 xhdpi:96 xxhdpi:144 xxxhdpi:192; do
    dir=$B/work/icons/mipmap-${s%:*}
    n=${s#*:}
    mkdir -p $dir
    # Android 8 and later cut the shape themselves: 108 units, 72 of them visible
    rsvg-convert -w $((n * 108 / 48)) -h $((n * 108 / 48)) icon.svg -o $dir/icon_front.png
    sed -e 's|viewBox="0 0 108 108">|viewBox="15 15 78 78"><rect x="18" y="18" width="72" height="72" rx="16" fill="#0E0E10"/>|' icon.svg \
        | rsvg-convert -w $n -h $n -o $dir/icon.png
done

aapt2 compile --dir res -o $B/work/res/values.zip
aapt2 compile --dir $B/work/icons -o $B/work/res/icons.zip
aapt2 link -I "$ANDROID" --manifest AndroidManifest.xml --java $B/work/gen --auto-add-overlay \
    -o $B/work/app.apk $B/work/res/values.zip $B/work/res/icons.zip

../shared/build.sh $B/work/shared "$ANDROID"
KOTLIN=$(../shared/build.sh -stdlib)
find src $B/work/gen -name '*.java' > $B/work/sources
javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath "$ANDROID" -cp "$B/work/shared:$KOTLIN" -d $B/work/classes @$B/work/sources 2>&1 \
    | grep -v '^Picked\|^Note\|^warning\|^[0-9]* warning' || true
[ -f $B/work/classes/io/github/ahhj93/nxmanualremote/Home.class ]
proguard @shrink.pro -injars "$B/work/classes:$B/work/shared(**.class):$KOTLIN(!META-INF/**,**.class)" -outjars $B/work/all.jar \
    -libraryjars "$ANDROID" > $B/work/shrink.txt 2>&1 || { cat $B/work/shrink.txt >&2; exit 1; }
$DX --dex --min-sdk-version=21 --output=$B/work/classes.dex $B/work/all.jar
(cd $B/work && zip -q -j app.apk classes.dex)
# Android 11 and later want the resources aligned and not compressed
zipalign -f -p 4 $B/work/app.apk $B/work/aligned.apk

if [ -n "${NXMR_KEYSTORE:-}" ]; then
    KEY=$NXMR_KEYSTORE
    export NXMR_PASSWORD
else
    KEY=$B/throwaway.p12
    NXMR_PASSWORD=throwaway
    export NXMR_PASSWORD
    [ -f $KEY ] || keytool -genkeypair -keystore $KEY -storetype PKCS12 -storepass throwaway -alias key -keyalg RSA -keysize 2048 \
        -validity 10000 -dname "CN=Throwaway" 2>/dev/null
fi
apksigner sign --ks "$KEY" --ks-pass env:NXMR_PASSWORD --min-sdk-version 21 --v1-signing-enabled true --v2-signing-enabled true \
    --out "$OUT" $B/work/aligned.apk
rm -f "$OUT.idsig"
echo "$OUT"
