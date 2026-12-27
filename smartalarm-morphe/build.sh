#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
git clone --quiet https://github.com/MorpheApp/morphe-patches-template.git "$TMP/template"
cd "$TMP/template"
git checkout --quiet 0283b59bd1eb67e83b82853787ae75542b177ec4
# Keep the Patcher and its Smali version in sync.
sed -i 's/^morphe-patcher = ".*"/morphe-patcher = "2.6.0"/; s/^smali = ".*"/smali = "5a5249e22f"/' gradle/libs.versions.toml
find patches/src/main/kotlin -name '*.kt' ! -path '*/util/*' -delete
mkdir -p patches/src/main/kotlin/app/smartalarm/patches
cp "$ROOT/SmartAlarmWidgetPatch.kt" "$ROOT/SmartAlarmBandPatch.kt" patches/src/main/kotlin/app/smartalarm/patches/
mkdir -p extensions/extension/src/main/java/app/smartalarm/extension
cp "$ROOT/BandAlarmBridge.java" extensions/extension/src/main/java/app/smartalarm/extension/
python3 - "$ROOT" <<'PY'
import base64, hashlib, pathlib, sys
root = pathlib.Path(sys.argv[1])
expected = {
    "blue_gloss": "b9f0248cb85d195ba013f5775ab7ca6e966e8a3d9abe0b1dc404171662f2abc1",
    "navy_glass": "3899067d1ed65a0254382f916b392ec57536fdbc2489315874dfbbd2fd75987b",
    "blue_signal": "353978b3eb9555dc8f5f23cbf693c4aed37f3d63c177ee0a392f8a638d5f8e76",
    "cyan_neon": "065c4f121b93b99f897e5d08c10e0071aec9c23ccaeb590fc1af6c41f55c16f4",
    "blue_flat": "a578fc8f59c9cd05337b8d105a206f0fb59aa48fdd844f0a5b368a2d016dbf3d",
    "cyber": "d077e7aa3870a51d7ff7ee7bdf0be2d0eb2e389d9288e612ca7acc3446c24290",
    "orange": "f16273dd8d1a247f3293e3f9dfafdf2712861d1ecbefbcfcb00c672f053747ba",
    "purple": "8c21dd09d0dd6ae5474739766782cb68798fe8f753e18c8dd45e0d20942d7eee",
}
icons = {}
for path in (root / "icons-first.b64", root / "icons-second.b64"):
    for line in path.read_text().splitlines():
        if not line.strip():
            continue
        key, encoded = line.split()
        assert key not in icons, key
        data = base64.b64decode(encoded, validate=True)
        assert data[:4] == b"RIFF" and data[8:12] == b"WEBP", key
        assert hashlib.sha256(data).hexdigest() == expected[key], "Icon data mismatch: " + key
        icons[key] = encoded
assert icons.keys() == expected.keys(), "Expected eight icon images"
out = pathlib.Path("patches/src/main/kotlin/app/smartalarm/patches/SmartAlarmIconData.kt")
out.write_text('package app.smartalarm.patches\n\ninternal val smartAlarmIconData = mapOf(\n' + ''.join('    "' + key + '" to "' + data + '",\n' for key, data in icons.items()) + ')\n')
print("Verified all eight generated icons (64x64 WebP)")
PY
sed -i 's/group = "app.template"/group = "app.smartalarm"/; s/UserXYZ Patches/Smart Alarm Widget Patches/; s/Patches for apps I like/2x2 widget, app identity and Band 10 stop/; s/Awesome dev/takanawamenntai/; s#git@github.com:UserXYZ/morphe-patches.git#https://github.com/takanawamenntai/a#' patches/build.gradle.kts
chmod +x gradlew
./gradlew --no-daemon -Pversion="${PATCH_VERSION:-1.0.5}" buildAndroid
mapfile -t files < <(find patches/build -type f -name '*.mpp')
printf '%s\n' "${files[@]}"
test "${#files[@]}" -eq 1
mkdir -p "$ROOT/dist"
cp "${files[0]}" "$ROOT/dist/5.mpp"
test -s "$ROOT/dist/5.mpp"
unzip -t "$ROOT/dist/5.mpp"
