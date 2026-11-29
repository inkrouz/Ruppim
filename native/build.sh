#!/usr/bin/env bash
# Builds the native core into src/main/resources/native so that it ends up inside the jar.
# Without it the server still works: the same code runs in Java.
set -e
cd "$(dirname "$0")/.."
JH="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(which javac)")")")}"
OUT=src/main/resources/native
mkdir -p "$OUT"
g++ -O2 -std=c++17 -shared -fPIC -I"$JH/include" -I"$JH/include/linux" \
    native/ruppim_native.cpp -o "$OUT/ruppim-linux-x86_64.so"
if command -v aarch64-linux-gnu-g++ >/dev/null 2>&1 || (sudo apt-get install -y g++-aarch64-linux-gnu >/dev/null 2>&1); then
    aarch64-linux-gnu-g++ -O2 -std=c++17 -shared -fPIC -I"$JH/include" -I"$JH/include/linux" \
        native/ruppim_native.cpp -o "$OUT/ruppim-linux-arm64.so" || echo "arm64 native core skipped"
fi
ls -l "$OUT"
