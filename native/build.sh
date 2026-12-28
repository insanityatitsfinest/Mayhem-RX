#!/usr/bin/env bash
set -euo pipefail
root=$1
rtl="$root/rtl"
git init -q "$rtl"
git -C "$rtl" fetch --depth=1 https://github.com/merbanan/rtl_433.git 72016d76502fa34155f5e4b021cefc83ebc789ef
git -C "$rtl" checkout -q --detach FETCH_HEAD
bash native/compile.sh "$rtl" "$root/host" host
javac -d "$root/host" native/RxSensors.java checks/NativeCheck.java
java -Xcheck:jni -Djava.library.path="$root/host" -cp "$root/host" NativeCheck
if [[ ${2:-} == android ]]; then
  src="$root/mobile/app/src/main"
  cp native/{Published.kt,RxSensors.java} "$src/java/com/rocketgod/mayhem/core/r433/"
  bash native/compile.sh "$rtl" "$src/jniLibs"
  echo '-keep class com.rocketgod.mayhem.core.r433.RxSensors { *; }' >> "$root/mobile/app/proguard-rules.pro"
fi
