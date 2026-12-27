#!/bin/sh
# Builds dist/SymbianGemini-<version>.jar, .jad and a .zip with both. Needs a JDK, curl and zip.
set -e
cd "$(dirname "$0")"
VERSION=1.4.5
NAME=SymbianGemini-$VERSION
M=${M:-https://repo1.maven.org/maven2}
mkdir -p lib build dist

fetch() {
    [ -s "lib/$1" ] || curl -fsS --retry 5 --retry-delay 5 -o "lib/$1" "$M/$2"
}
fetch ecj.jar org/eclipse/jdt/core/compiler/ecj/4.6.1/ecj-4.6.1.jar
fetch proguard-base.jar com/guardsquare/proguard-base/7.4.2/proguard-base-7.4.2.jar
fetch proguard-core.jar com/guardsquare/proguard-core/9.1.1/proguard-core-9.1.1.jar
fetch log4j-api.jar org/apache/logging/log4j/log4j-api/2.20.0/log4j-api-2.20.0.jar
fetch log4j-core.jar org/apache/logging/log4j/log4j-core/2.20.0/log4j-core-2.20.0.jar
fetch kotlin-stdlib.jar org/jetbrains/kotlin/kotlin-stdlib/1.8.22/kotlin-stdlib-1.8.22.jar
fetch gson.jar com/google/code/gson/gson/2.10.1/gson-2.10.1.jar
fetch json.jar org/json/json/20231013/json-20231013.jar
fetch cldc.jar org/microemu/cldcapi11/2.0.4/cldcapi11-2.0.4.jar
fetch jsr75.jar org/microemu/microemu-jsr-75/2.0.4/microemu-jsr-75-2.0.4.jar
fetch midp.jar org/microemu/midpapi20/2.0.4/midpapi20-2.0.4.jar

rm -rf build/classes
mkdir -p build/classes
# cldc1.1 keeps method references in the old form that Nokia's VM needs.
java -jar lib/ecj.jar -source 1.3 -target cldc1.1 -encoding UTF-8 -nowarn \
    -bootclasspath lib/cldc.jar:lib/midp.jar:lib/jsr75.jar -sourcepath src \
    -d build/classes src/gem > build/ecj.log 2>&1 || { cat build/ecj.log; exit 1; }

# The phone knows an app by its name and vendor. With another vendor, an update would become a second
# app without the chats, so the vendor keeps the old name of the project.
cat > build/manifest.mf <<EOF
MIDlet-Name: Gemini
MIDlet-Version: $VERSION
MIDlet-Vendor: NokiaGemini
MIDlet-Description: Unofficial chat app for Google Gemini
MIDlet-1: Gemini,/icon.png,gem.GeminiMidlet
MIDlet-Icon: /icon.png
MicroEdition-Configuration: CLDC-1.1
MicroEdition-Profile: MIDP-2.0
MIDlet-Permissions-Opt: javax.microedition.io.Connector.https, javax.microedition.io.Connector.file.read
EOF

rm -f build/in.jar build/out.jar dist/SymbianGemini*
# The licences of the dictionary ask for their texts to come with every copy.
rm -rf build/notices
mkdir -p build/notices
cp -r LICENSE THIRD-PARTY.md licenses build/notices/
jar cfm build/in.jar build/manifest.mf -C build/classes . -C res . -C build/notices .
# Shrinks the app and adds the preverification data that phones need.
java -cp "lib/proguard-base.jar:lib/proguard-core.jar:lib/log4j-api.jar:lib/log4j-core.jar:lib/kotlin-stdlib.jar:lib/gson.jar:lib/json.jar" \
    proguard.ProGuard @proguard.pro > build/proguard.log 2>&1 || { cat build/proguard.log; exit 1; }

cp build/out.jar "dist/$NAME.jar"
{
    grep -v '^$' build/manifest.mf
    echo "MIDlet-Jar-URL: $NAME.jar"
    echo "MIDlet-Jar-Size: $(wc -c < "dist/$NAME.jar" | tr -d ' ')"
} > "dist/$NAME.jad"
zip -qj "dist/$NAME.zip" "dist/$NAME.jar" "dist/$NAME.jad"
zip -qr "dist/$NAME.zip" README.md LICENSE THIRD-PARTY.md licenses
ls -l dist
