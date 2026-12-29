#!/bin/sh
# Compiles the shared code for Android and for the tests, with the code that uses it. Needs the Kotlin compiler, version 2.2 or later:
# https://kotlinlang.org/docs/command-line.html
#
#   shared/build.sh classes/ classpath [folder or file.kt...]
#
# KOTLINC is the compiler, when it is not in the PATH. With "-stdlib" it only says where its library is.
set -eu
KOTLINC=$(command -v "${KOTLINC:-kotlinc}") || { echo "kotlinc not found: install Kotlin, or set KOTLINC" >&2; exit 1; }
LIBRARY=$(dirname "$(dirname "$(readlink -f "$KOTLINC")")")/lib/kotlin-stdlib.jar
[ -f "$LIBRARY" ] || { echo "$LIBRARY not found" >&2; exit 1; }
if [ "$1" = -stdlib ]; then
    echo "$LIBRARY"
    exit
fi
mkdir -p "$1"
OUT=$(cd "$1" && pwd)
CP=$2
shift 2
MORE=
for f in "$@"; do
    MORE="$MORE $(cd "$(dirname "$f")" && pwd)/$(basename "$f")"
done
cd "$(dirname "$0")"
FRAGMENTS=
FILES=
for f in $(find "$PWD/src/commonMain" -name '*.kt' | sort); do
    FRAGMENTS=$FRAGMENTS,common:$f
    FILES="$FILES $f"
done
for f in $(find "$PWD/src/jvmMain" $MORE -name '*.kt' | sort); do
    FRAGMENTS=$FRAGMENTS,jvm:$f
    FILES="$FILES $f"
done
# old Android versions know no invokedynamic, nor methods in interfaces: every lambda becomes a class
"$KOTLINC" -no-stdlib -no-reflect -no-jdk -cp "$LIBRARY:$CP" -jvm-target 1.8 -Xlambdas=class -Xsam-conversions=class -jvm-default=disable \
    -Xexpect-actual-classes -Xmulti-platform -Xfragments=common,jvm -Xfragment-refines=jvm:common -Xfragment-sources="${FRAGMENTS#,}" \
    -module-name shared -d "$OUT" $FILES
