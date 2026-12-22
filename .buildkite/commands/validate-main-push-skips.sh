#!/usr/bin/env bash

set -euo pipefail

# Treats this branch as the default one, so the real webhook of this push goes through the `main` path.
# HEAD's `Expect-Skipped:` trailer lists the job variables that must be skipped, or `none`.

ALL="APP_BUILD AUTOMOTIVE_BUILD INSTRUMENTED_TESTS LINT TV_BUILD UNIT_TESTS VALIDATION WEAR_BUILD"

skipped_jobs() {
  env -u PIPELINE -u CI_CHANGED_FILES_BASE "$@" bash -c '
    . .buildkite/shared-pipeline-vars >&2
    for job in '"$ALL"'; do
      name="SKIP_$job"
      [[ -n "${!name:-}" ]] || { echo "UNSET_$job"; continue; }
      [[ "${!name}" == false ]] || echo "$job"
    done' | sort | xargs
}

check() {
  echo "$1: expected [$2], got [$3]"
  [[ "$2" == "$3" ]] || { echo "^^^ +++"; echo "FAILED: $1"; exit 1; }
}

as_main=(BUILDKITE_PULL_REQUEST=false BUILDKITE_PIPELINE_DEFAULT_BRANCH="$BUILDKITE_BRANCH")

echo "--- Push payload"
[[ "${BUILDKITE_SOURCE:-}" == webhook ]]
webhook=$(buildkite-agent meta-data get buildkite:webhook)
jq '{ref, before, after, forced}' <<< "$webhook"
before=$(jq -r .before <<< "$webhook")
git log --oneline "$before..HEAD"
git diff --stat "$before" HEAD

echo "--- Diff base"
base=$(env -u CI_CHANGED_FILES_BASE -u CI_FULL_BUILD "${as_main[@]}" buildkite_diff_base)
check "Diff base is the previous branch tip" "$before" "$base"

echo "--- Skip decisions"
expected=$(git log -1 --format='%(trailers:key=Expect-Skipped,valueonly)' | xargs)
[[ -n "$expected" ]] || { echo "HEAD has no Expect-Skipped trailer"; exit 1; }
case "$expected" in all) expected=$ALL ;; none) expected='' ;; esac
check "Jobs skipped for this push" "$expected" "$(skipped_jobs CI_FULL_BUILD= "${as_main[@]}")"
check "Jobs skipped with CI_FULL_BUILD=1" "" "$(skipped_jobs CI_FULL_BUILD=1 "${as_main[@]}")"

if [[ "$(git rev-parse HEAD^1)" != "$before" ]]; then
  echo "--- Control: compare with HEAD^1 instead of the push"
  reason=$(.buildkite/commands/should-skip-job.sh instrumented-tests "$(git rev-parse HEAD^1)")
  check "Instrumented tests against HEAD^1" "No relevant files changed" "$reason"
fi

echo "+++ All checks passed"
