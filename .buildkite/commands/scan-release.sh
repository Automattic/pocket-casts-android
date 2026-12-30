#!/usr/bin/env bash

set -euo pipefail

# Scan release APKs (assembled locally or signed by Play) and Play bundles.
# Usage: .buildkite/commands/scan-release.sh app path/to/app-release.aab [more packages...]
# Pass --check to check that the scanner is installed before starting a build.
# Requires the Android-capable CI toolkit, Android SDK Build Tools, zip and unzip.
# Returns the scanner status (0 approved, 1 new finding, 2 incomplete scan).

app="${1:?Expected an app module: app, automotive, wear, or tv}"
shift
case "$app" in
  app|automotive|wear|tv) ;;
  *) echo "Unsupported app module: $app" >&2; exit 2 ;;
esac

scanner=scan_shipped_secrets
if [[ -n "${A8C_CI_TOOLKIT_PLUGIN_DIR:-}" ]]; then
  scanner="$A8C_CI_TOOLKIT_PLUGIN_DIR/bin/scan_shipped_secrets"
fi

if ! command -v "$scanner" >/dev/null 2>&1; then
  echo "Cannot run $scanner. Install the Android-capable a8c-ci-toolkit plugin or add its bin directory to PATH for local builds." >&2
  exit 2
fi

if [[ $# == 1 && "$1" == --check ]]; then
  exit 0
fi

baseline="$(dirname "${BASH_SOURCE[0]}")/../shipped-secrets/$app.yml"
exec "$scanner" --baseline "$baseline" "$@"
