#!/usr/bin/env bash
set -euo pipefail

phase=${1:?Expected prepare or submit}
version=${2:?Expected release version}
job_url="${BUILDKITE_BUILD_URL}#${BUILDKITE_JOB_ID}"
work_dir=$(mktemp -d)
finish() {
  result=$?
  if (( result != 0 )); then
    buildkite-agent annotate --style warning --context "amazon-fire-tv-$phase" \
      "Fire TV $phase for $version needs attention. Check the [job log]($job_url) and retry the Amazon step." || true
  fi
  rm -rf "$work_dir"
}
trap finish EXIT

[[ "$version" =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || { echo "Invalid release version: $version" >&2; exit 1; }

case "$phase" in
  prepare)
    # The Play job checks out the version bump *after* the Buildkite build was created.
    producer=${BUILDKITE_TRIGGERED_FROM_BUILD_ID:?Missing Play build ID}
    buildkite-agent artifact download version.properties "$work_dir" --step play-release-build --build "$producer"
    built_version=$(sed -n 's/^versionName=//p' "$work_dir/version.properties")
    if [[ "$built_version" == "$version"-rc-* ]]; then
      echo "Skipping Fire TV for $built_version."
      exit 0
    fi
    [[ "$built_version" == "$version" ]] || { echo "Unexpected built version: $built_version" >&2; exit 1; }
    build_code=$(sed -n 's/^versionCode=//p' "$work_dir/version.properties")
    apk="artifacts/tv-$version.apk"
    buildkite-agent artifact download "$apk" "$work_dir" --step play-release-build --build "$producer"

    # Notes can be corrected independently of the APK when retrying this job.
    notes="metadata/amazon/$version.json"
    notes_path="$work_dir/notes.json"
    for ref in "release/$version" main; do
      if git fetch --quiet --no-tags origin "refs/heads/$ref" && git show "FETCH_HEAD:$notes" > "$notes_path"; then
        break
      fi
    done
    [[ -s "$notes_path" ]] || { echo "Add approved notes to $notes and retry this job." >&2; exit 1; }
    install_gems
    bundle exec fastlane prepare_fire_tv version:"$version" build_code:"$build_code" \
      apk:"$work_dir/$apk" notes:"$notes_path"
    ;;
  submit)
    if [[ "${AMAZON_FIRE_TV_AUTO_SUBMIT:-false}" != true ]]; then
      buildkite-agent annotate --style info --context amazon-fire-tv-submit \
        "Check the Fire TV and tablet selections for $version before enabling automatic Amazon submission."
      exit 0
    fi
    install_gems
    bundle exec fastlane submit_fire_tv version:"$version"
    ;;
  *) echo "Unknown Fire TV operation: $phase" >&2; exit 1 ;;
esac

buildkite-agent annotate --style info --context "amazon-fire-tv-$phase" \
  "Fire TV $phase for $version finished. See the [job log]($job_url) for the Amazon result."
