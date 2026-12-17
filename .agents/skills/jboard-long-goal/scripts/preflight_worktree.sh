#!/usr/bin/env bash
# Worktree preflight & anti-hang bootstrap for jboard-long-goal (Android + Rust on T8 HDD).
# Ensures symlinks (local.properties, keystore.properties), HDD build caches
# (ANDROID_HOME, GRADLE_USER_HOME, CARGO_TARGET_DIR), PATH, and required binaries exist
# before launching any Implementer/Reviewer agent.
set -euo pipefail

PRIMARY_REPO="${JBOARD_PRIMARY_REPO:-}"
PRIMARY_EXPLICIT=0
FALLBACK_PRIMARY=""
TARGET_DIR=""

while [ "$#" -gt 0 ]; do
  case "$1" in
    --target)
      if [ "$#" -lt 2 ]; then
        echo "Missing value for --target" >&2
        exit 2
      fi
      TARGET_DIR="$2"
      shift 2
      ;;
    --primary)
      if [ "$#" -lt 2 ]; then
        echo "Missing value for --primary" >&2
        exit 2
      fi
      PRIMARY_REPO="$2"
      PRIMARY_EXPLICIT=1
      shift 2
      ;;
    --fallback-primary)
      if [ "$#" -lt 2 ]; then
        echo "Missing value for --fallback-primary" >&2
        exit 2
      fi
      FALLBACK_PRIMARY="$2"
      shift 2
      ;;
    -h|--help)
      echo "Usage: $0 [--target <worktree-dir>] [--primary <primary-repo>] [--fallback-primary <fallback-repo>]"
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      exit 2
      ;;
  esac
done

export JAVA_HOME="${JAVA_HOME:-/mnt/hdd/jboard-workspace/jdk-17}"
export ANDROID_HOME="${ANDROID_HOME:-/mnt/hdd/jboard-workspace/android-sdk}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.2.12479018}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/mnt/hdd/jboard-workspace/gradle-home}"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-/mnt/hdd/jboard-workspace/cargo-target}"
export PATH="${JAVA_HOME}/bin:/mnt/hdd/jboard-workspace/tools/bin:/home/jack/.local/bin:/home/jack/.cargo/bin:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/build-tools/35.0.0:${ANDROID_HOME}/platform-tools:${PATH:-}"

if [ -z "$TARGET_DIR" ]; then
  TARGET_DIR="$(git rev-parse --show-toplevel 2>/dev/null || pwd)"
fi

TARGET_REAL="$(cd "$TARGET_DIR" && pwd -P)"

if [ -z "$PRIMARY_REPO" ]; then
  if [ -d "/mnt/hdd/jboard-workspace/Jboard" ]; then
    PRIMARY_REPO="/mnt/hdd/jboard-workspace/Jboard"
  else
    detected="$(git -C "$TARGET_REAL" worktree list --porcelain 2>/dev/null | awk '/^worktree / {print substr($0, 10); exit}' || true)"
    if [ -n "$detected" ] && [ -d "$detected" ]; then
      PRIMARY_REPO="$detected"
    fi
  fi
fi

PRIMARY_REAL=""
if [ -n "$PRIMARY_REPO" ] && [ -d "$PRIMARY_REPO" ]; then
  PRIMARY_REAL="$(cd "$PRIMARY_REPO" && pwd -P)"
elif [ "$PRIMARY_EXPLICIT" -eq 1 ]; then
  echo "PREFLIGHT_FAIL primary_not_found=$PRIMARY_REPO" >&2
  exit 1
fi

FALLBACK_REAL=""
if [ -n "$FALLBACK_PRIMARY" ] && [ -d "$FALLBACK_PRIMARY" ]; then
  FALLBACK_REAL="$(cd "$FALLBACK_PRIMARY" && pwd -P)"
fi

resolve_source() {
  local rel="$1"
  if [ -n "$PRIMARY_REAL" ] && [ "$PRIMARY_REAL" != "$TARGET_REAL" ]; then
    if [ -e "$PRIMARY_REAL/$rel" ] || [ -L "$PRIMARY_REAL/$rel" ]; then
      printf '%s\n' "$PRIMARY_REAL/$rel"
      return 0
    fi
  fi
  if [ -n "$FALLBACK_REAL" ] && [ "$FALLBACK_REAL" != "$TARGET_REAL" ]; then
    if [ -e "$FALLBACK_REAL/$rel" ] || [ -L "$FALLBACK_REAL/$rel" ]; then
      printf '%s\n' "$FALLBACK_REAL/$rel"
      return 0
    fi
  fi
  return 1
}

created=()
for name in local.properties keystore.properties; do
  dst="$TARGET_REAL/$name"
  src="$(resolve_source "$name" || true)"
  if [ -z "$src" ]; then
    continue
  fi
  if [ -L "$src" ] && [ -e "$src" ]; then
    src="$(readlink -f "$src")"
  fi
  if [ ! -e "$dst" ] && [ ! -L "$dst" ]; then
    ln -s "$src" "$dst"
    created+=("$name")
  elif [ -L "$dst" ] && [ ! -e "$dst" ]; then
    rm -f "$dst"
    ln -s "$src" "$dst"
    created+=("$name(repaired)")
  fi
done

missing_tools=()
for bin in git python3; do
  if ! command -v "$bin" >/dev/null 2>&1; then
    missing_tools+=("$bin")
  fi
done

if [ "${#missing_tools[@]}" -gt 0 ]; then
  echo "PREFLIGHT_FAIL missing_tools=${missing_tools[*]}" >&2
  exit 1
fi

optional_missing=()
for bin in t8-run java cargo rustc cargo-ndk adb; do
  if ! command -v "$bin" >/dev/null 2>&1; then
    optional_missing+=("$bin")
  fi
done

has_sdk="no"
[ -d "$ANDROID_HOME" ] && has_sdk="yes"
has_local_props="no"
[ -f "$TARGET_REAL/local.properties" ] && has_local_props="yes"
has_gradlew="no"
[ -x "$TARGET_REAL/gradlew" ] && has_gradlew="yes"

echo "PREFLIGHT_OK worktree=$TARGET_REAL android_sdk=$has_sdk local_properties=$has_local_props gradlew=$has_gradlew symlinks_created=${created[*]:-none} optional_missing=${optional_missing[*]:-none}"
