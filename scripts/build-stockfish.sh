#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SF_VERSION="${SF_VERSION:-sf_11}"
SF_DIR="${SF_DIR:-$ROOT/.build/stockfish}"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/usr/local/lib/android/sdk}}"
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}"

if [ -z "${NDK}" ] || [ ! -d "${NDK}" ]; then
    NDK="$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n1 || true)"
fi
if [ -z "${NDK}" ] || [ ! -d "${NDK}" ]; then
    echo "ERROR: Android NDK tidak ditemukan (set ANDROID_NDK_HOME)." >&2
    exit 1
fi

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [ ! -d "$TOOLCHAIN" ]; then
    TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin"
fi
if [ ! -d "$TOOLCHAIN" ]; then
    echo "ERROR: toolchain NDK tidak ditemukan di $NDK" >&2
    exit 1
fi

if [ ! -d "$SF_DIR/.git" ]; then
    mkdir -p "$(dirname "$SF_DIR")"
    git clone --depth 1 --branch "$SF_VERSION" \
        https://github.com/official-stockfish/Stockfish.git "$SF_DIR"
fi

build_abi() {
    local abi="$1"
    local target="$2"
    local out="$ROOT/app/src/main/jniLibs/$abi"
    local cxx="$TOOLCHAIN/${target}30-clang++"

    if [ ! -x "$cxx" ]; then
        echo "ERROR: compiler tidak ditemukan: $cxx" >&2
        exit 1
    fi

    mkdir -p "$out"
    echo "==> Build Stockfish ($SF_VERSION) untuk $abi"

    (
        cd "$SF_DIR/src"
        "$cxx" \
            -O3 -DNDEBUG -DIS_64BIT -std=c++17 \
            -fPIE -pie -pthread -static-libstdc++ \
            -Wl,-z,max-page-size=16384 \
            -I. \
            *.cpp syzygy/*.cpp \
            -o "$out/libstockfish.so"
    )

    file "$out/libstockfish.so"
    chmod +x "$out/libstockfish.so"

    if readelf -d "$out/libstockfish.so" 2>/dev/null | grep -q "libc++_shared"; then
        echo "ERROR: binary masih membutuhkan libc++_shared.so" >&2
        exit 1
    fi
}

build_abi "arm64-v8a" "aarch64-linux-android"
build_abi "x86_64" "x86_64-linux-android"

echo "==> Selesai"
ls -lh "$ROOT/app/src/main/jniLibs"/*/libstockfish.so
