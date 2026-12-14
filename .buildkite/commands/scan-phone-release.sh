#!/usr/bin/env bash

set -euo pipefail

# Scan the phone APKs from assembleRelease or the AAB about to be uploaded to Play.
# Usage: .buildkite/commands/scan-phone-release.sh path/to/app-release.aab [more packages...]
# Returns the scanner status (0 approved, 1 new finding, 2 incomplete scan).

scanner=scan_shipped_secrets
if [[ -n "${A8C_CI_TOOLKIT_PLUGIN_DIR:-}" ]]; then
  scanner="$A8C_CI_TOOLKIT_PLUGIN_DIR/bin/scan_shipped_secrets"
fi

baseline="$(dirname "${BASH_SOURCE[0]}")/../shipped-secrets-baseline.yml"
exec "$scanner" --baseline "$baseline" "$@"
