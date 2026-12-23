# UxPlay's library, its libplist and a prebuilt OpenSSL libcrypto, linked into one JNI library.
set(OPENSSL_CRYPTO "${CMAKE_CURRENT_SOURCE_DIR}/openssl/${ANDROID_ABI}/libcrypto.a")
if(NOT EXISTS "${OPENSSL_CRYPTO}")
    message(FATAL_ERROR "Missing ${OPENSSL_CRYPTO}; see airplay/README.md")
endif()

file(GLOB PLIST_SOURCES libplist/src/*.c libplist/libcnary/*.c)
file(GLOB UXPLAY_SOURCES uxplay/*.c uxplay/llhttp/*.c uxplay/playfair/*.c uxplay/fairplay_v2/*.c uxplay/mdnsd/*.c)

# Android's gethostname() answers "localhost", which would be advertised to the iPhone.
set_source_files_properties(uxplay/mdnsd/dnssd_mdnsd.c PROPERTIES
    COMPILE_DEFINITIONS "gethostname=drivxfnx_gethostname")

add_library(drivxfnx_airplay SHARED airplay_bridge.cpp ${UXPLAY_SOURCES} ${PLIST_SOURCES})
target_compile_features(drivxfnx_airplay PRIVATE cxx_std_17 c_std_11)
target_include_directories(drivxfnx_airplay PRIVATE
    uxplay uxplay/llhttp uxplay/playfair uxplay/fairplay_v2
    libplist/include libplist/src libplist/libcnary/include
    openssl/include openssl/${ANDROID_ABI}/include)
target_compile_definitions(drivxfnx_airplay PRIVATE
    _GNU_SOURCE HAVE_STRNDUP PLIST_210 PLIST_230 NOHOLD TARGET_RT_LITTLE_ENDIAN=1
    __STDC_CONSTANT_MACROS __STDC_LIMIT_MACROS PACKAGE_VERSION="2.7.0")
target_compile_options(drivxfnx_airplay PRIVATE -O2 -fvisibility=hidden -w)
# The library needs Android 7 (getifaddrs) and is loaded only there, while the app itself goes lower.
string(REGEX REPLACE "[0-9]+$" "24" AIRPLAY_TARGET "${CMAKE_C_COMPILER_TARGET}")
target_compile_options(drivxfnx_airplay PRIVATE --target=${AIRPLAY_TARGET})
target_link_options(drivxfnx_airplay PRIVATE --target=${AIRPLAY_TARGET})
target_link_options(drivxfnx_airplay PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections)
target_link_libraries(drivxfnx_airplay PRIVATE "${OPENSSL_CRYPTO}" log m)
