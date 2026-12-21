#!/usr/bin/env bash
# Checks that the apps still accept this extension's lib version (see extension/build.gradle.kts).
# Exit 1 = an app's latest release (or Mihon's main branch) no longer lists our lib version.
# Needs: gh (authenticated) or GH_TOKEN in CI.
set -uo pipefail
export LC_ALL=C.UTF-8
cd "$(dirname "$0")/.."
LIB=$(grep -oP 'val extLib = "\K[0-9.]+' extension/build.gradle.kts)
LOADER=app/src/main/java/eu/kanade/tachiyomi/extension/util/ExtensionLoader.kt
status=0
echo "Extension lib version: $LIB"
check() { # repo ref label
  local src; src=$(gh api "repos/$1/contents/$LOADER?ref=$2" --jq .content 2>/dev/null | base64 -d 2>/dev/null)
  if [ -z "$src" ]; then echo "?  $3: couldn't read $LOADER (moved?) - check by hand"; return; fi
  local line; line=$(echo "$src" | grep -E 'SUPPORTED_LIB_VERSIONS\s*=|LIB_VERSION_M(IN|AX)\s*=' | tr -s ' ' | tr '\n' ' ')
  if echo "$src" | grep -qE "SUPPORTED_LIB_VERSIONS\s*=.*\b${LIB//./\\.}\b"; then echo "OK $3: $line"
  elif echo "$src" | grep -qE 'LIB_VERSION_MIN'; then
    local min max; min=$(echo "$src" | grep -oP 'LIB_VERSION_MIN\s*=\s*\K[0-9.]+'); max=$(echo "$src" | grep -oP 'LIB_VERSION_MAX\s*=\s*\K[0-9.]+')
    if awk "BEGIN{exit !($LIB >= $min && $LIB <= $max)}"; then echo "OK $3: $min..$max"; else echo "!! $3 dropped $LIB: $line"; status=1; fi
  else echo "!! $3 dropped $LIB: $line"; status=1; fi
}
for repo in mihonapp/mihon komikku-app/komikku jobobby04/TachiyomiSY null2264/yokai; do
  tag=$(gh api "repos/$repo/releases/latest" --jq .tag_name 2>/dev/null || echo "")
  [ -n "$tag" ] && check "$repo" "$tag" "$repo $tag (latest release)"
done
# Early warning: what Mihon's next release will accept
check mihonapp/mihon main "mihonapp/mihon main (unreleased)"
exit $status
