#!/usr/bin/env bash
# All mutations here are confined to the disposable copy.
set -euo pipefail
source "$(dirname "$0")/gates.sh"
fixture_checkout

expect_failure() {
    local label=$1 pattern=$2 output
    shift 2
    if output=$("$@" 2>&1); then
        printf '%s unexpectedly passed\n%s\n' "$label" "$output" >&2
        exit 1
    fi
    if ! grep -Eiq "$pattern" <<<"$output"; then
        printf '%s failed for an unexpected reason\n%s\n' "$label" "$output" >&2
        exit 1
    fi
    printf '%s rejected\n' "$label"
    grep -Ei "$pattern" <<<"$output"
}

build_check() { clojure -Srepro -T:build check; }

# Test failures against a working baseline to exclude a broken build tool.
build_check
project=projects/toolkit/deps.edn
catalog=bases/cli/resources/agent-toolkit/catalog.edn
links=components/check-links/src/agent/toolkit/check_links
markdown=components/markdown/src/agent/toolkit/markdown
printf '{:paths [] :deps {}}\n' > "$project"
expect_failure 'Empty assembly' 'Missing or unselected brick' build_check
git restore -- "$project"

printf '(ns agent.toolkit.check-links.illegal (:require [agent.toolkit.markdown.parser]))\n' > "$links/illegal.clj"
expect_failure 'Private import' 'Forbidden brick import' build_check
printf '(ns agent.toolkit.check-links.illegal (:require [agent.toolkit.markdown [parser :as parser]]))\n' > "$links/illegal.clj"
expect_failure 'Grouped private import' 'Forbidden brick import' build_check
rm -- "$links/illegal.clj"

printf '(ns agent.toolkit.markdown.illegal (:require [agent.toolkit.check-links.interface]))\n' > "$markdown/illegal.clj"
expect_failure 'Circular dependency' 'Forbidden brick import' build_check
printf '(ns agent.toolkit.markdown.illegal (:require [agent.toolkit.cli.core]))\n' > "$markdown/illegal.clj"
expect_failure 'Base import' 'Forbidden brick import' build_check

printf '(ns agent.toolkit.markdown.illegal)\n(def n (undeclared))\n' > "$markdown/illegal.clj"
expect_failure 'Defect in component' 'Unresolved symbol: undeclared' lint_sources
printf '(ns agent.toolkit.markdown.illegal)\n(def n (inc 1 ) )\n' > "$markdown/illegal.clj"
expect_failure 'Formatting in component' 'illegal.clj' format_sources
rm -- "$markdown/illegal.clj"

printf '\n' >> "$catalog"
expect_failure 'Generated data drift' 'Catalog or dispatch drift' build_check
git restore -- "$catalog"
git diff --exit-code
echo 'Negative gates passed.'
