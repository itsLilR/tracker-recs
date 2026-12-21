#!/usr/bin/env bash
# Builds the signed release and publishes it to the `repo` branch (the extension store).
# Needs signing.properties + secrets/ (local only). Usage: bash scripts/publish-repo.sh
set -euo pipefail
export LC_ALL=C.UTF-8
cd "$(dirname "$0")/.."
ROOT=$(pwd)
LIB=$(sed -n 's/^val extLib = "\(.*\)"/\1/p' extension/build.gradle.kts)
VER=$(sed -n 's/^val extVersion = \([0-9]*\)/\1/p' extension/build.gradle.kts)
PKG=eu.kanade.tachiyomi.extension.all.trackerrecs
APK=tachiyomi-all.trackerrecs-v$LIB.$VER-release.apk
SOURCE_ID=4821951814921523377
B=https://raw.githubusercontent.com/lilrajoo/tracker-recs/repo
[ -f signing.properties ] || { echo "signing.properties missing: refusing to publish a debug-signed APK"; exit 1; }
./gradlew -q :extension:assembleRelease
prop() { sed -n "s/^$1=//p" signing.properties | tr -d '\r'; }
FP=$(keytool -exportcert -keystore "$(prop storeFile)" -storepass "$(prop storePassword)" -alias "$(prop keyAlias)" 2>/dev/null \
  | sha256sum | cut -d' ' -f1)
[ -n "$FP" ] || { echo "couldn't read signing key"; exit 1; }
W=$(mktemp -d); trap 'git worktree remove --force "$W" 2>/dev/null || true' EXIT
git fetch -q origin repo
git worktree add -q "$W" origin/repo --detach
cd "$W"
rm -f apk/*.apk; cp "$ROOT/extension/build/outputs/apk/release/$APK" apk/
cat > index.min.json <<J
[{"name":"Tachiyomi: Tracker Recs","pkg":"$PKG","apk":"$APK","lang":"all","code":$VER,"version":"$LIB.$VER","nsfw":1,"sources":[{"name":"Tracker Recs","lang":"all","id":$SOURCE_ID,"baseUrl":"https://mangabaka.org"}]}]
J
cat > repo.json <<J
{"index_v2":"$B/store.json","meta":{"name":"Tracker Recs","shortName":"trackerrecs","website":"https://github.com/lilrajoo/tracker-recs","signingKeyFingerprint":"$FP"}}
J
cat > store.json <<J
{"name":"Tracker Recs","badgeLabel":"trackerrecs","signingKey":"$FP","contact":{"website":"https://github.com/lilrajoo/tracker-recs","discord":null},"iconUrl":"$B/icon/$PKG.png","extensionListUrl":null,"extensionList":{"extensions":[{"name":"Tracker Recs","packageName":"$PKG","resources":{"apkUrl":"$B/apk/$APK","iconUrl":"$B/icon/$PKG.png"},"extensionLib":"$LIB","versionCode":$VER,"versionName":"$LIB.$VER","contentWarning":"MIXED","sources":[{"id":$SOURCE_ID,"name":"Tracker Recs","language":"all","homeUrl":"https://mangabaka.org"}]}]}}
J
git add -A
git commit -qm "Tracker Recs $LIB.$VER"
git push -q origin HEAD:repo
echo "Published $LIB.$VER ($FP)"
