#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
cd "${REPO_ROOT}"

export JAVA_HOME="${JAVA_HOME:-/mnt/hdd/jboard-workspace/jdk-17}"
export ANDROID_HOME="${ANDROID_HOME:-/mnt/hdd/jboard-workspace/android-sdk}"
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/mnt/hdd/jboard-workspace/gradle-home}"
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-/mnt/hdd/jboard-workspace/cargo-target}"
export TMPDIR="${TMPDIR:-/mnt/hdd/jboard-workspace/tmp}"
mkdir -p "${TMPDIR}"
export PATH="${JAVA_HOME}/bin:/home/jack/.cargo/bin:/home/jack/.local/bin:${PATH}"

GRADLE_JVM_ARG="-Dorg.gradle.jvmargs=-Xmx512m -Dfile.encoding=UTF-8 -Djava.io.tmpdir=${TMPDIR}"

# Cap forked Robolectric test-worker heap so Gradle daemon + worker stay comfortably
# inside t8-run's 2048M focused memory budget without modifying app/build.gradle.kts.
# Also route java.io.tmpdir onto /mnt/hdd so Robolectric native runtime never fills SSD /tmp.
INIT_SCRIPT="$(mktemp "${TMPDIR}/jboard-regression-guard-XXXXXX.gradle")"
trap 'rm -f "${INIT_SCRIPT}"' EXIT
cat > "${INIT_SCRIPT}" <<'GRADLE'
gradle.projectsEvaluated {
    allprojects {
        tasks.withType(Test).configureEach {
            maxHeapSize = "1024m"
            systemProperty("java.io.tmpdir", System.getenv("TMPDIR") ?: "/mnt/hdd/jboard-workspace/tmp")
        }
    }
}
GRADLE

run_with_t8() {
    if command -v t8-run >/dev/null 2>&1; then
        t8-run focused 90 240 "$@"
    else
        "$@"
    fi
}

run_gradle_tests() {
    run_with_t8 ./gradlew testDebugUnitTest --no-daemon --init-script "${INIT_SCRIPT}" "${GRADLE_JVM_ARG}" "$@"
}

echo "=== [1/3] Rust Core Tests (including vi_ko_accuracy_benchmark) ==="
(
    cd "${REPO_ROOT}/rust/jboard-core"
    run_with_t8 cargo test
    run_with_t8 cargo test --test vi_ko_accuracy_benchmark
)

echo "=== [2/3] Jboard Android Unit & Behavioral Regression Suites ==="
echo "--- [2a/2h] Core Contract, Tools & Privacy Defaults ---"
run_gradle_tests \
    --tests com.jboard.keyboard.core.JboardCoreContractTest \
    --tests com.jboard.keyboard.dictionary.JboardToolsTest \
    --tests com.jboard.keyboard.JboardPrivacyDefaultsTest

echo "--- [2b/2h] IME Integration ---"
run_gradle_tests \
    --tests com.jboard.keyboard.service.JboardImeIntegrationTest

echo "--- [2c/2h] Dynamic Hit Target & Audit ---"
run_gradle_tests \
    --tests com.jboard.keyboard.view.DynamicHitTargetViewTest \
    --tests com.jboard.keyboard.JboardV110AuditTest

echo "--- [2d/2h] 100% Options Behavioral Matrix ---"
run_gradle_tests \
    --tests com.jboard.keyboard.JboardOptionsMatrixTest

echo "--- [2e/2h] Wave 2 Regression Suite ---"
run_gradle_tests \
    --tests com.jboard.keyboard.JboardWave2Test

echo "--- [2f/2h] Wave 3 VI/KO Prediction Suite ---"
run_gradle_tests \
    --tests com.jboard.keyboard.JboardViKoPredictionTest

echo "--- [2g/2h] Wave 4 UX Suite ---"
run_gradle_tests \
    --tests com.jboard.keyboard.JboardUxWave4Test

echo "--- [2h/2h] Autocorrect Accuracy Suite ---"
run_gradle_tests \
    --tests com.jboard.keyboard.ui.AutocorrectAccuracyTest

echo "=== [3/3] Offline Privacy Manifest Permission Guard ==="
python3 - "${REPO_ROOT}" <<'PY'
import os
import sys
import xml.etree.ElementTree as ET

repo_root = sys.argv[1]
ANDROID_NS = "{http://schemas.android.com/apk/res/android}"
TOOLS_NS = "{http://schemas.android.com/tools}"

ALLOWED_SOURCE = {
    "android.permission.VIBRATE",
    "android.permission.RECORD_AUDIO",
}
ALLOWED_MERGED = ALLOWED_SOURCE | {
    "com.jboard.keyboard.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
    "com.jboard.keyboard.debug.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
FORBIDDEN = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
    "android.permission.REQUEST_DELETE_PACKAGES",
}

manifests = [
    (os.path.join(repo_root, "app/src/main/AndroidManifest.xml"), ALLOWED_SOURCE),
]
merged_debug = os.path.join(
    repo_root,
    "app/build/intermediates/merged_manifest/debug/processDebugMainManifest/AndroidManifest.xml",
)
if os.path.isfile(merged_debug):
    manifests.append((merged_debug, ALLOWED_MERGED))

for path, allowed_set in manifests:
    if not os.path.isfile(path):
        print(f"ERROR: Manifest not found: {path}", file=sys.stderr)
        sys.exit(1)
    tree = ET.parse(path)
    root = tree.getroot()
    active_perms = []
    for elem in root.findall("uses-permission"):
        name = elem.attrib.get(f"{ANDROID_NS}name", "")
        node = elem.attrib.get(f"{TOOLS_NS}node", "")
        if node == "remove":
            continue
        active_perms.append(name)
        if name in FORBIDDEN:
            print(f"FAIL: Forbidden permission '{name}' active in {path}", file=sys.stderr)
            sys.exit(1)
        if name not in allowed_set:
            print(f"FAIL: Unexpected permission '{name}' active in {path} (allowed: {sorted(allowed_set)})", file=sys.stderr)
            sys.exit(1)
    print(f"PASS: {os.path.relpath(path, repo_root)} -> active permissions: {active_perms}")
PY

echo "=== REGRESSION GUARD PASSED (3/3) ==="
