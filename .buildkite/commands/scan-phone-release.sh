#!/usr/bin/env bash

set -euo pipefail

# Scan the phone APKs from assembleRelease or the AAB about to be uploaded to Play.
# Usage: .buildkite/commands/scan-phone-release.sh path/to/app-release.aab [more packages...]
# Uses the step's toolkit checkout in CI and scan_shipped_secrets on PATH locally.
# Returns the scanner status (0 approved, 1 new finding, 2 incomplete scan).
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
export BUNDLE_GEMFILE="$repo_root/Gemfile"
baseline="$repo_root/.buildkite/shipped-secrets-baseline.yml"
exec bundle exec "${A8C_CI_TOOLKIT_PLUGIN_DIR:+$A8C_CI_TOOLKIT_PLUGIN_DIR/bin/}scan_shipped_secrets" --baseline "$baseline" "$@"
