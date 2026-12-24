#!/usr/bin/env bash
# Publishes one Claude Kavach release and the in-app update feed, all in the
# Kavach repo itself (it is public, so the apps download straight from it).
#
# Usage: publish_release.sh <version> <owner/repo> <commit sha> <bundle dir>
#   <bundle dir> holds Android/  portable/  windows-x64/  macOS/  as built by the workflow.
# Needs: GH_TOKEN with contents: write on <owner/repo>, plus gh, node, python3, zip, curl.
#
# What it leaves on GitHub:
#   release claude-v<version>   Kavach_Claude_<version>.zip, the five app files, latest.json
#   release claude-feed         latest.json of the newest version - the fixed address
#                               "Check for updates" reads in every app
#
# It ends by reading the feed and every file it lists WITHOUT signing in, exactly
# as the apps do, and fails if any of that does not work. A release the apps
# cannot see must never leave this job green.
set -euo pipefail

if [ "$#" -ne 4 ]; then
  echo "Usage: publish_release.sh <version> <owner/repo> <commit sha> <bundle dir>" >&2
  exit 2
fi
V="$1"; REPO="$2"; SHA="$3"; BUNDLE="$4"
if ! printf '%s' "$V" | grep -Eq '^[0-9]+\.[0-9]+(\.[0-9]+)?$'; then
  echo "::error::bad version '$V'"; exit 1
fi
if [ ! -d "$BUNDLE" ]; then
  echo "::error::bundle folder '$BUNDLE' not found"; exit 1
fi

HERE="$(cd "$(dirname "$0")" && pwd)"
BUNDLE="$(cd "$BUNDLE" && pwd)"
TAG="claude-v${V}"
FEED_TAG="claude-feed"
REPO_LC="$(printf '%s' "$REPO" | tr '[:upper:]' '[:lower:]')"
FEED_URL="https://github.com/${REPO_LC}/releases/download/${FEED_TAG}/latest.json"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

feed_version() {   # prints the "version" of a latest.json, or nothing
  python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("version",""))' "$1" 2>/dev/null || true
}
is_newer() {       # is_newer A B -> true when version A is newer than version B
  python3 -c 'import sys
def p(v):
    n = [int(x) for x in v.split(".")]
    return n + [0] * (3 - len(n))
sys.exit(0 if p(sys.argv[1]) > p(sys.argv[2]) else 1)' "$1" "$2"
}

# ---------- 1. the release ----------
if gh release view "$TAG" -R "$REPO" >/dev/null 2>&1; then
  echo "::notice::Release $TAG already exists here. Bump Claude/VERSION to publish a new one."
else
  mkdir "$WORK/pub"
  cp "$BUNDLE/Android/KavachKid_${V}.apk" "$BUNDLE/Android/KavachFamily_${V}.apk" "$WORK/pub/"
  cp "$BUNDLE/portable/KavachDesktop_${V}.exe" "$WORK/pub/KavachDesktop_${V}.exe"
  cp "$BUNDLE/windows-x64/KavachDesktop_${V}.exe" "$WORK/pub/KavachDesktop_Setup_${V}.exe"
  cp "$BUNDLE/macOS/KavachDesktop_${V}.dmg" "$WORK/pub/KavachDesktop_${V}.dmg"
  python3 "$HERE/make_update_feed.py" "$V" "$WORK/pub" "$REPO"
  # Gate: the apps' own update code must accept the feed before anything is published.
  node "$HERE/check_update_feed.js" "$WORK/pub/latest.json" "$V"
  (cd "$BUNDLE" && zip -qr "$WORK/Kavach_Claude_${V}.zip" .)
  {
    echo "Claude Kavach ${V} - every app shares this version."
    echo ""
    echo "| SrNo. | File | For |"
    echo "|---|---|---|"
    echo "| 1 | KavachKid_${V}.apk | Child phone |"
    echo "| 2 | KavachFamily_${V}.apk | Parent phone |"
    echo "| 3 | KavachDesktop_Setup_${V}.exe | Parent PC, 64-bit installer |"
    echo "| 4 | KavachDesktop_${V}.exe | Parent PC, portable |"
    echo "| 5 | KavachDesktop_${V}.dmg | Parent Mac, Apple silicon |"
    echo "| 6 | Kavach_Claude_${V}.zip | All of the above in one file |"
    echo "| 7 | latest.json | Update feed read by the apps |"
  } > "$WORK/notes.md"
  gh release create "$TAG" "$WORK/Kavach_Claude_${V}.zip" "$WORK"/pub/* -R "$REPO" \
    --target "$SHA" --title "Claude Kavach ${V}" --notes-file "$WORK/notes.md"
  echo "Published release $TAG."
fi

# ---------- 2. the update feed ----------
# The feed is always the latest.json stored with the release. A re-run of this
# job rebuilds the apps, so only that stored file has the hashes of the files
# people actually download.
mkdir "$WORK/rel"
if ! gh release download "$TAG" -R "$REPO" -p latest.json -D "$WORK/rel"; then
  echo "::error::Release $TAG has no latest.json, so the apps cannot update to it."
  exit 1
fi
node "$HERE/check_update_feed.js" "$WORK/rel/latest.json" "$V"

EXPECT="$V"
if gh release view "$FEED_TAG" -R "$REPO" >/dev/null 2>&1; then
  CUR=""
  mkdir "$WORK/cur"
  if gh release download "$FEED_TAG" -R "$REPO" -p latest.json -D "$WORK/cur" >/dev/null 2>&1; then
    CUR="$(feed_version "$WORK/cur/latest.json")"
  fi
  if printf '%s' "$CUR" | grep -Eq '^[0-9]+\.[0-9]+(\.[0-9]+)?$' && is_newer "$CUR" "$V"; then
    echo "::notice::The update feed already offers $CUR, newer than $V; it is left as it is."
    EXPECT="$CUR"
  else
    gh release upload "$FEED_TAG" "$WORK/rel/latest.json" -R "$REPO" --clobber
    echo "Update feed now offers $V."
  fi
else
  # A pre-release never becomes the repo's "Latest" release, so the feed stays out of the way.
  gh release create "$FEED_TAG" "$WORK/rel/latest.json" -R "$REPO" --target "$SHA" --prerelease \
    --title "Claude Kavach update feed" \
    --notes "Not a version. latest.json here is the fixed address every Kavach app reads for \"Check for updates\"; the release workflow replaces it on each release. Do not delete this release."
  echo "Created the update feed; it offers $V."
fi

# ---------- 3. gate: read it the way the apps do, without signing in ----------
GOT=""
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12; do
  if curl -fsSL --max-time 30 -o "$WORK/live.json" "$FEED_URL"; then
    GOT="$(feed_version "$WORK/live.json")"
    if [ "$GOT" = "$EXPECT" ]; then break; fi
  fi
  echo "Feed not readable as $EXPECT yet (attempt $attempt, got '${GOT:-nothing}'); waiting 10 s."
  sleep "${FEED_RETRY_SECONDS:-10}"
done
if [ "$GOT" != "$EXPECT" ]; then
  echo "::error::The update feed at $FEED_URL cannot be read without signing in, or does not offer $EXPECT (got '${GOT:-nothing}'). The apps will not see this release. Is the repository still public?"
  exit 1
fi
node "$HERE/check_update_feed.js" "$WORK/live.json" "$EXPECT"

FAIL=0
while IFS= read -r url; do
  # One byte is enough to prove the file can be downloaded.
  if curl -fsSL --max-time 60 -r 0-0 -o /dev/null "$url"; then
    echo "ok: $url"
  else
    echo "::error::Listed in the update feed but cannot be downloaded without signing in: $url"
    FAIL=1
  fi
done < <(python3 -c 'import json,sys
d = json.load(open(sys.argv[1]))
for group in ("android", "windows", "mac"):
    for entry in d.get(group, {}).values():
        print(entry["url"])' "$WORK/live.json")
[ "$FAIL" = "0" ] || exit 1
echo "Update feed verified: $EXPECT is visible to every app at $FEED_URL"
