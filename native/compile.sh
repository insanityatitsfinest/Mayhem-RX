#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
rtl="$1"
out="$2"
src=("$here/bridge.c" "$rtl"/src/{abuf,bit_util,bitbuffer,data,decoder_util}.c
     "$rtl"/src/devices/{power_smart,baylan_um1,malibu_surfband,vion_c6500,tpms_schrader_fsk,firstalert_onelink,tpms_valvecap_solar,typhur_sync_gold,davis_vantage,davis_vp1,nexus,schou_72543_rain,tpms_careud,telco_remote}.c)
build() {
  local dest="$1" compiler="$2"
  shift 2
  mkdir -p "$dest"
  "$compiler" -std=gnu11 -O2 -fPIC -fvisibility=hidden -shared -I"$rtl/include" "$@" "${src[@]}" -lm \
    -Wl,-z,defs,-z,relro,-z,now,-z,max-page-size=16384 -o "$dest/librxsensors.so"
}
if [[ ${3:-} == host ]]; then
  jdk=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
  build "$out" gcc -I"$jdk/include" -I"$jdk/include/linux"
else
  ndk=${ANDROID_NDK_HOME:-$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)}
  bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
  build "$out/arm64-v8a" "$bin/aarch64-linux-android26-clang"
  build "$out/armeabi-v7a" "$bin/armv7a-linux-androideabi26-clang"
  build "$out/x86_64" "$bin/x86_64-linux-android26-clang"
  build "$out/x86" "$bin/i686-linux-android26-clang"
fi
