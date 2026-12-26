#!/bin/bash
set -e
SDK=/var/tmp/asdk
BT=$SDK/android-14
AJ=$SDK/android-34-ext12/android.jar
cd /home/user/apex_mobile
rm -rf out && mkdir -p out/res out/classes out/dex
echo "-- aapt2 compile res"
$BT/aapt2 compile --dir app/res -o out/res/res.zip
echo "-- aapt2 link"
$BT/aapt2 link -o out/app.unsigned.apk -I $AJ \
  --manifest app/AndroidManifest.xml \
  --java out/gen --min-sdk-version 24 --target-sdk-version 34 \
  -A app/assets out/res/res.zip
echo "-- javac"
mkdir -p out/gen
find app/src out/gen -name "*.java" > out/sources.txt
javac -encoding UTF-8 -source 11 -target 11 -nowarn \
  -classpath $AJ -d out/classes @out/sources.txt
echo "-- d8"
find out/classes -name "*.class" > out/classes.txt
$BT/d8 --min-api 24 --release --lib $AJ --output out/dex @out/classes.txt
echo "-- package"
cp out/app.unsigned.apk out/app.apk
(cd out/dex && zip -q ../app.apk classes.dex)
echo "-- zipalign"
$BT/zipalign -f -p 4 out/app.apk out/app.aligned.apk
echo "-- sign"
if [ ! -f keystore.jks ]; then
  keytool -genkeypair -keystore keystore.jks -alias apex -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass apexdrive -keypass apexdrive -dname "CN=Apex Drive, O=Apex, C=DZ" >/dev/null 2>&1
fi
$BT/apksigner sign --ks keystore.jks --ks-pass pass:apexdrive --key-pass pass:apexdrive \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out out/APEX-DRIVE.apk out/app.aligned.apk
echo "-- verify"
$BT/apksigner verify --verbose out/APEX-DRIVE.apk | head -8
$BT/aapt2 dump badging out/APEX-DRIVE.apk | head -6
ls -lh out/APEX-DRIVE.apk
