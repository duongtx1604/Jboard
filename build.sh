#!/usr/bin/env bash
# ==============================================================================
# Automated Build Script for Jboard for Android
# Builds both Debug and Release APKs out-of-the-box
# ==============================================================================

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

echo "========================================================"
echo "  Jboard for Android - Automated Build Script"
echo "========================================================"

chmod +x ./gradlew

if command -v cargo-ndk >/dev/null 2>&1; then
    echo "--> Building Rust native core (arm64-v8a)..."
    (cd rust/jboard-core && cargo ndk -t arm64-v8a -o ../../app/src/main/jniLibs build --release)
elif [ -f app/src/main/jniLibs/arm64-v8a/libjboard_core.so ]; then
    echo "--> cargo-ndk not found; using the previously built app/src/main/jniLibs/arm64-v8a/libjboard_core.so."
else
    echo "ERROR: cargo-ndk not found and no libjboard_core.so built yet."
    echo "       Install it: rustup target add aarch64-linux-android && cargo install cargo-ndk"
    exit 1
fi

BUILD_TYPE="${1:-all}"

case "$BUILD_TYPE" in
    debug)
        echo "--> Building Debug APK..."
        ./gradlew assembleDebug --stacktrace
        echo ""
        echo "SUCCESS: Debug APK built at:"
        echo "  $SCRIPT_DIR/app/build/outputs/apk/debug/app-debug.apk"
        ;;
    release)
        echo "--> Building Release APK..."
        ./gradlew assembleRelease --stacktrace
        echo ""
        echo "SUCCESS: Release APK built at:"
        echo "  $SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk"
        ;;
    all|*)
        echo "--> Building both Debug and Release APKs..."
        ./gradlew assembleDebug assembleRelease --stacktrace
        echo ""
        echo "SUCCESS: APKs built successfully at:"
        echo "  Debug:   $SCRIPT_DIR/app/build/outputs/apk/debug/app-debug.apk"
        echo "  Release: $SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk"
        ;;
esac

echo ""
echo "To install via adb (auto-fixes package conflicts), run:"
echo "  ./install.sh                # release APK"
echo "  ./install.sh app/build/outputs/apk/debug/app-debug.apk"
echo "========================================================"
