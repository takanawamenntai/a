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
cp "$ROOT/SmartAlarmWidgetPatch.kt" patches/src/main/kotlin/app/smartalarm/patches/
sed -i 's/group = "app.template"/group = "app.smartalarm"/; s/UserXYZ Patches/Smart Alarm Widget Patches/; s/Patches for apps I like/4x2 Skip OFF widget/; s/Awesome dev/takanawamenntai/; s#git@github.com:UserXYZ/morphe-patches.git#https://github.com/takanawamenntai/a#' patches/build.gradle.kts
chmod +x gradlew
./gradlew --no-daemon buildAndroid
mapfile -t files < <(find patches/build -type f -name '*.mpp')
printf '%s\n' "${files[@]}"
test "${#files[@]}" -eq 1
mkdir -p "$ROOT/dist"
cp "${files[0]}" "$ROOT/dist/5.mpp"
test -s "$ROOT/dist/5.mpp"
unzip -t "$ROOT/dist/5.mpp"
