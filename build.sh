#!/usr/bin/env bash
# Fabrique l'APK modifié à partir de VOTRE copie de l'APK d'origine.
# Usage : ./build.sh chemin/vers/original.apk
set -euo pipefail

if [ $# -ne 1 ] || [ ! -f "$1" ]; then
    echo "Usage : $0 chemin/vers/original.apk" >&2
    exit 1
fi
APK=$(realpath "$1")
cd "$(dirname "$(realpath "$0")")"

PKG=com/samsungimaging/connectionmanager/app/pullservice/demo/rvf
ANDROID_JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
EXPECTED=ee64e1a658f93970207cd88f8cf2b2ebeae2d847fcc7e937d7757a41b3e78aaf
B=$PWD/build
T=$B/tools

for cmd in java javac dalvik-exchange curl unzip python3 sha256sum; do
    command -v "$cmd" >/dev/null || { echo "Il manque la commande : $cmd (voir README)" >&2; exit 1; }
done
[ -f "$ANDROID_JAR" ] || { echo "android.jar introuvable : $ANDROID_JAR" >&2; exit 1; }
if [ "$(sha256sum "$APK" | cut -d' ' -f1)" != "$EXPECTED" ]; then
    echo "Ce n'est pas l'APK attendu (version 1.4.0_180703, armeabi-v7a)." >&2
    exit 1
fi

fetch() { # url fichier sha256
    if ! echo "$3  $T/$2" | sha256sum -c --status 2>/dev/null; then
        echo "Téléchargement de $2"
        curl -fsSL -o "$T/$2" "$1"
        echo "$3  $T/$2" | sha256sum -c --status || { echo "Somme de contrôle incorrecte : $2" >&2; exit 1; }
    fi
}
mkdir -p "$T"
fetch https://github.com/iBotPeaches/Apktool/releases/download/v2.9.3/apktool_2.9.3.jar apktool.jar \
    7956eb04194300ce0d0a84ad18771eebc94b89fb8d1ddcce8ea4c056818646f4
fetch https://github.com/patrickfav/uber-apk-signer/releases/download/v1.3.0/uber-apk-signer-1.3.0.jar signer.jar \
    e1299fd6fcf4da527dd53735b56127e8ea922a321128123b9c32d619bba1d835
fetch https://github.com/pxb1988/dex2jar/releases/download/v2.4/dex-tools-v2.4.zip dex2jar.zip \
    ee7c45eb3c1d2474a6145d8d447e651a736a22d9664b6d3d3be5a5a817dda23a
[ -d "$T/dex-tools-v2.4" ] || unzip -q "$T/dex2jar.zip" -d "$T"
APKTOOL=(java -jar "$T/apktool.jar")

W=$B/work
rm -rf "$W" dist
mkdir -p "$W/classes" "$W/hud" dist

echo "1/5 Décodage de l'APK d'origine"
"${APKTOOL[@]}" d -q -r -f -o "$W/app" "$APK"

echo "2/5 Ajout des points d'accroche"
python3 tools/patch.py "$W/app"
python3 tools/recolor.py "$W/app"

echo "3/5 Compilation de l'interface"
"${APKTOOL[@]}" b -q -o "$W/stub.apk" "$W/app"
unzip -q -o "$W/stub.apk" classes.dex -d "$W"
sh "$T/dex-tools-v2.4/d2j-dex2jar.sh" -f -o "$W/stub.jar" "$W/classes.dex" >/dev/null 2>&1
javac --release 8 -encoding UTF-8 -nowarn -Xlint:-options -cp "$W/stub.jar:$ANDROID_JAR" \
    -d "$W/classes" "src/$PKG/ReflexHud.java"
dalvik-exchange --dex --min-sdk-version=17 --output="$W/hud/classes.dex" "$W/classes"

echo "4/5 Insertion dans l'application"
# apktool a besoin d'un manifeste pour décoder un fichier .dex
python3 - "$APK" "$W/hud/classes.dex" "$W/hud.apk" <<'PY'
import sys, zipfile
src, dex, out = sys.argv[1:]
with zipfile.ZipFile(src) as a, zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as b:
    for name in ('AndroidManifest.xml', 'resources.arsc'):
        b.writestr(name, a.read(name))
    b.write(dex, 'classes.dex')
PY
"${APKTOOL[@]}" d -q -r -f -o "$W/hud_smali" "$W/hud.apk"
cp "$W/hud_smali/smali/$PKG/"ReflexHud*.smali "$W/app/smali/$PKG/"

echo "5/5 Assemblage et signature"
rm -rf "$W/app/build"
"${APKTOOL[@]}" b -q -o "$W/unsigned.apk" "$W/app"
java -jar "$T/signer.jar" -a "$W/unsigned.apk" -o "$W/signed" >/dev/null
cp "$W/signed/"*-aligned-debugSigned.apk dist/reflex-viewfinder.apk
echo "Terminé : dist/reflex-viewfinder.apk"
