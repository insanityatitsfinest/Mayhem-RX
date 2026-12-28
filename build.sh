#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" ExtraRx.java Check.java PagerText.java Ambient.java PagerCipher.java PagerPayload.java PagerCheck.java
java -cp "$tmp" Check
java -cp "$tmp" PagerCheck
git init -q "$tmp/mobile"
git -C "$tmp/mobile" fetch --depth=1 https://github.com/RocketGod-git/mayhem-mobile.git 62962dcb16894976fddf66e43e3dd9d6513c1195
git -C "$tmp/mobile" checkout -q --detach FETCH_HEAD
git -C "$tmp/mobile" apply --whitespace=nowarn "$PWD/audio.patch"
git -C "$tmp/mobile" apply --whitespace=nowarn "$PWD/pager.patch"
git -C "$tmp/mobile" apply --whitespace=nowarn "$PWD/devices.patch"
bash native/build.sh "$tmp" android
cp SensorExtras.kt "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/core/r433/"
cp PagerText.java Ambient.java PagerCipher.java PagerPayload.java "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/core/pager/"
cp PagerTrace.kt PagerClip.kt RxTraceRadio.kt "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/core/pager/"
cp PagerLogUi.kt "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/ui/"
cmp ExtraRx.java "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/core/ExtraRx.java"
cmp RxPreview.kt "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/ui/RxPreview.kt"
cmp RxFinder.kt "$tmp/mobile/app/src/main/java/com/rocketgod/mayhem/ui/RxFinder.kt"
out="$PWD"
cd "$tmp/mobile"
# Independent Android identity, side by side with Mayhem Test and the upstream build.
sed -i 's/applicationIdSuffix = ".test"/applicationIdSuffix = ".rx"/; s/versionNameSuffix = "-test"/versionNameSuffix = "-rx"/; s/versionName = "0.9.107"/versionName = "0.25"/' app/build.gradle.kts
sed -i 's/Mayhem Test/Mayhem RX/' app/src/qa/res/values/strings.xml
sed -i '/AppUpdates.check(this)/d' app/src/main/java/com/rocketgod/mayhem/MainActivity.kt
export VERSION_CODE=125
bash gradlew --no-daemon -PincludeTroll=false :app:assembleQa
cp app/build/outputs/apk/qa/*.apk "$out/Mayhem-RX-0.25.apk"
for abi in arm64-v8a armeabi-v7a x86_64 x86; do unzip -Z1 "$out/Mayhem-RX-0.25.apk" | grep -Fx "lib/$abi/librxsensors.so"; done
