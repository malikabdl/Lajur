# Native bridge CustomAdasApp (Agent 2) — Fase 2.
# Hanya armeabi-v7a (abiFilters di app/build.gradle.kts). NDK r25: NEON aktif default di v7a.
cmake_minimum_required(VERSION 3.22.1)
project(customadas_native C CXX)

add_library(customadas-native SHARED native-bridge.cpp)

target_compile_options(customadas-native PRIVATE
        -O3 -Wall -Wextra -Werror=return-type
        -fno-exceptions -fno-rtti
        # Hindari fused-multiply-add implisit: hasil harus identik dengan jalur Kotlin
        -ffp-contract=off)

target_link_libraries(customadas-native PRIVATE log)
# Ukuran: buang simbol yang tidak diekspor (JNI_OnLoad/Java_* tetap terlihat)
target_link_options(customadas-native PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
