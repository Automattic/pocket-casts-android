#!/usr/bin/env bash

set -euo pipefail

# Build one Android module on a release agent, e.g. `assemble-release-apk.sh app`.
# Only upload phone APKs after all pass. Propagate a failed build or scan to CI.

APP="${1:?Expected an app module: app, automotive, wear, or tv}"
GRADLE_PROPERTIES=(-PskipSentryProguardMappingUpload=true)
case "$APP" in
  app) ;;
  automotive) GRADLE_PROPERTIES+=(-PIS_AUTOMOTIVE_BUILD=true) ;;
  wear) GRADLE_PROPERTIES+=(-PIS_WEAR_BUILD=true) ;;
  tv) GRADLE_PROPERTIES+=(-PIS_TV_BUILD=true) ;;
  *) echo "Unsupported app module: $APP" >&2; exit 1 ;;
esac

commands_dir="$(dirname "${BASH_SOURCE[0]}")"
if [[ "$APP" == app ]]; then
  "$commands_dir/scan-phone-release.sh" --check
fi

"$commands_dir/restore-cache.sh"

echo "--- :rubygems: Setting up Gems"

install_gems

"$commands_dir/install-secrets.sh"

echo "--- ⚙️ Building release variant"

./gradlew "$APP:assembleRelease" "${GRADLE_PROPERTIES[@]}"

if [[ "$APP" == app ]]; then
  apks=(app/build/outputs/apk/release/*.apk)
  "$commands_dir/scan-phone-release.sh" "${apks[@]}"

  # Buildkite's automatic artifact collection also runs after a failed scan.
  if [[ "${BUILDKITE:-}" == true ]]; then
    for apk in "${apks[@]}"; do
      buildkite-agent artifact upload --literal "$apk"
    done
  fi
fi
