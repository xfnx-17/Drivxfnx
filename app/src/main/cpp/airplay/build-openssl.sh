#!/bin/sh
# Builds the static libcrypto that the AirPlay receiver links, for its three processors.
# usage: build-openssl.sh <unpacked OpenSSL source> <Android NDK>
set -e
SRC=$(cd "$1" && pwd)
export ANDROID_NDK_ROOT=$(cd "$2" && pwd)
OUT=$(cd "$(dirname "$0")" && pwd)/openssl
export PATH="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/linux-x86_64/bin:$PATH"
OPTIONS="no-shared no-tests no-apps no-docs no-dso no-module no-async no-ui-console no-legacy no-cmp
no-cms no-ct no-ocsp no-ts no-srp no-quic no-dtls no-tls no-ssl no-ml-kem no-ml-dsa no-slh-dsa no-sm2
no-sm3 no-sm4 no-rc2 no-rc4 no-idea no-seed no-camellia no-aria no-bf no-cast no-whirlpool no-md4
no-mdc2 no-rmd160 no-gost"

for pair in android-arm64:arm64-v8a android-arm:armeabi-v7a android-x86_64:x86_64; do
    target=${pair%%:*} abi=${pair##*:}
    build=$(mktemp -d)
    # x86_64 is only for emulators, which do not need the assembler code.
    [ "$abi" = x86_64 ] && asm=no-asm || asm=
    # shellcheck disable=SC2086
    (cd "$build" && perl "$SRC/Configure" "$target" -D__ANDROID_API__=24 $asm $OPTIONS \
        && make -j"${JOBS:-4}" build_generated && make -j"${JOBS:-4}" libcrypto.a)
    mkdir -p "$OUT/$abi/include/openssl" "$OUT/include"
    llvm-strip --strip-debug "$build/libcrypto.a" -o "$OUT/$abi/libcrypto.a"
    cp -r "$SRC/include/openssl" "$build/include/openssl" "$OUT/include/"
    # The one header that differs between processors.
    mv "$OUT/include/openssl/configuration.h" "$OUT/$abi/include/openssl/"
    rm -rf "$build"
done
find "$OUT/include" ! -name '*.h' -type f -delete
cp "$SRC/LICENSE.txt" "$OUT/"
