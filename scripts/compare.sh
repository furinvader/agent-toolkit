#!/usr/bin/env bash
# The caller supplies full local IDs. Keep this script independent of any database.
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: scripts/compare.sh BASE HEAD" >&2; exit 2; }
jar=${TOOLKIT_JAR:-projects/toolkit/target/toolkit.jar}
status=0
java -jar "$jar" check-links --ci --base "$1" --head "$2" --json || status=$?
java -jar "$jar" decisions check --ci --base "$1" --head "$2" --json || status=$?
# Keep the report off the target filesystem, including untrusted .tools paths.
changes=$(java -jar "$jar" decisions compare --base "$1" --head "$2" --json) || status=$?
printf '%s\n' "$changes"
if [[ $status != 0 ]]; then exit "$status"; fi
required=$(python3 -c '
import json, sys
changes = json.load(sys.stdin.buffer)["data"]
print("true" if any(f["code"] == "REVIEW_REQUIRED" for f in changes["findings"]) else "false")
' <<<"$changes")
printf 'Owner review required %s\n' "$required"
if [[ -n ${GITHUB_OUTPUT:-} ]]; then printf 'required=%s\n' "$required" >> "$GITHUB_OUTPUT"; fi
