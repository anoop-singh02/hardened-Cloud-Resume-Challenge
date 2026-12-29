#!/bin/bash
# Signs the version at the top of CHANGES.md and puts it on the release page. Phones that have the
# app find it there and install it by themselves.
#
#     ./publish.sh ALARM_SWITCH_KEY.txt
#
# Needs the Android SDK in ANDROID_HOME, jq, and gh with access to the repository. The workflow
# runs this too, if the repository has the key.
set -euo pipefail

key=$(realpath "${1:?Say where the file with the signing key is}")
cd "$(dirname "$0")"
repo=anoop-singh02/hardened-Cloud-Resume-Challenge
# Phones only accept versions signed with the key that this belongs to.
certificate=1240fbe2d8b54556b6d8d28d14a1ba68bf18d5fe2cbb4ff7acd2b0db015dec00

stop() {
  echo "Not published: $1" >&2
  exit 1
}

# What is published installs itself on a phone that has to ring in the morning. So by hand, too,
# only a commit goes out that the workflow has used on a real Android.
if [ -z "${GITHUB_ACTIONS:-}" ]; then
  [ -z "$(git status --porcelain .)" ] || stop "there are changes here that are not committed."
  passed=$(gh api "repos/$repo/commits/$(git rev-parse HEAD)/check-runs" --jq '[.check_runs[] |
    select(.name | test("^(test|phone)"))] | (map(.name) | contains(["test", "phone"])) and all(.conclusion == "success")')
  [ "$passed" = true ] || stop "the workflow has not passed for this commit yet."
fi

private=$(mktemp -d)
trap 'rm -rf "$private"' EXIT
base64 --decode --ignore-garbage "$key" > "$private/key.p12"
./gradlew :app:publication -Pkey="$private/key.p12"
rm "$private/key.p12"

cd app/build/publication
apksigner=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
"$apksigner" verify --print-certs alarm-switch.apk | grep "$certificate" > /dev/null ||
  stop "this is a different key, and phones would refuse the version."

release=$(gh api "repos/$repo/releases" --jq '.[] | select(.tag_name == "alarm-switch") | .id')
[ -n "$release" ] || release=$(gh api "repos/$repo/releases" --jq .id \
  -f tag_name=alarm-switch -f target_commitish=main -f make_latest=false -f name="Alarm Switch" \
  -f body="The newest version of the app in alarm-switch/. Phones that have it update themselves from here.")

file() {
  gh api "repos/$repo/releases/$release/assets" --jq ".[] | select(.name == \"$1\") | .id"
}

put() {
  local old
  old=$(file "$1")
  [ -z "$old" ] || gh api -X DELETE "repos/$repo/releases/assets/$old"
  gh api "https://uploads.github.com/repos/$repo/releases/$release/assets?name=$1" --silent \
    -H "Content-Type: application/octet-stream" --input "$1"
}

name=$(jq -r .name latest.json)
new=$(jq .code latest.json)
latest=$(file latest.json)
old=0
[ -z "$latest" ] || old=$(gh api "repos/$repo/releases/assets/$latest" -H "Accept: application/octet-stream" | jq .code)
if [ "$new" -le "$old" ]; then
  echo "Version $name is out already. A new entry in CHANGES.md makes a new version."
  exit 0
fi

# The small file goes last, because it is what sends phones to the other one.
put alarm-switch.apk
put latest.json

# What a phone gets now has to be what was built here.
page="https://github.com/$repo/releases/download/alarm-switch"
for part in alarm-switch.apk latest.json; do
  curl -fsSL "$page/$part" | cmp - "$part" || stop "$page/$part is not what was built."
done
echo "Published version $name."
