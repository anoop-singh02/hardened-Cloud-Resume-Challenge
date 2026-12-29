#!/bin/bash
# Signs the version at the top of CHANGES.md and puts it into published/. Phones that have the app
# look there, on the main branch, and install it by themselves.
#
#     ./publish.sh ALARM_SWITCH_KEY.txt
#
# Needs the Android SDK in ANDROID_HOME, jq, and gh with access to the repository.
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

# What is published installs itself on a phone that has to ring in the morning. So only a commit
# goes out that the workflow has used on a real Android.
[ -z "$(git status --porcelain .)" ] || stop "there are changes here that are not committed."
passed=$(gh api "repos/$repo/commits/$(git rev-parse HEAD)/check-runs" --jq '[.check_runs[] |
  select(.name | test("^(test|phone)"))] | (map(.name) | contains(["test", "phone"])) and all(.conclusion == "success")')
[ "$passed" = true ] || stop "the workflow has not passed for this commit yet."

private=$(mktemp -d)
trap 'rm -rf "$private"' EXIT
base64 --decode --ignore-garbage "$key" > "$private/key.p12"
./gradlew :app:publication -Pkey="$private/key.p12"

new=app/build/publication
apksigner=$(ls "$ANDROID_HOME"/build-tools/*/apksigner | sort -V | tail -1)
"$apksigner" verify --print-certs $new/alarm-switch.apk | grep "$certificate" > /dev/null ||
  stop "this is a different key, and phones would refuse the version."
if [ -e published/latest.json ] && [ "$(jq .code $new/latest.json)" -le "$(jq .code published/latest.json)" ]; then
  stop "version $(jq -r .name published/latest.json) is out already. A new entry in CHANGES.md makes a new version."
fi

mkdir -p published
cp $new/alarm-switch.apk $new/latest.json published/
echo "Version $(jq -r .name published/latest.json) is in published/. Phones get it once that is on main."
