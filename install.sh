#!/usr/bin/env bash
# ==============================================================================
# Install iOS Keyboard on a connected device via adb.
# If an existing copy conflicts (different signing key -> INSTALL_FAILED_UPDATE_INCOMPATIBLE
# / "package conflicts with an existing package"), it is detected, uninstalled and the
# new APK is installed again automatically.
#
#   ./install.sh                      # installs the release APK from app/build
#   ./install.sh path/to/app.apk
# ==============================================================================
set -uo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APK="${1:-$SCRIPT_DIR/app/build/outputs/apk/release/app-release.apk}"

command -v adb >/dev/null 2>&1 || { echo "adb not found (install Android platform-tools)"; exit 1; }
[ -f "$APK" ] || { echo "APK not found: $APK (run ./build.sh first)"; exit 1; }

PKG="org.iosclone.keyboard"
if [[ "$APK" == *debug* ]]; then PKG="org.iosclone.keyboard.debug"; fi

echo "--> Installing $APK"
OUT="$(adb install -r -d "$APK" 2>&1)"; echo "$OUT"
if echo "$OUT" | grep -q "Success"; then
    echo "Installed."
    exit 0
fi

if echo "$OUT" | grep -qE "INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_FAILED_SHARED_USER_INCOMPATIBLE|signatures do not match|conflicts with an existing package|INSTALL_FAILED_VERSION_DOWNGRADE"; then
    echo "--> Existing $PKG conflicts with this APK. Removing it and reinstalling..."
    adb uninstall "$PKG" || adb shell pm uninstall --user 0 "$PKG"
    OUT="$(adb install "$APK" 2>&1)"; echo "$OUT"
    if echo "$OUT" | grep -q "Success"; then
        echo "Reinstalled. Re-enable the keyboard in Settings > System > Keyboard if needed."
        exit 0
    fi
fi

echo "Install failed."
exit 1
