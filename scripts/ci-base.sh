#!/usr/bin/env bash
# Select the comparison base for the exact commit tested by GitHub Actions.
set -euo pipefail
head=$1
if [[ $EVENT == pull_request ]]; then
    git rev-parse --verify "$head^1"
elif [[ $EVENT == push && $BEFORE =~ ^(0{40}|0{64})$ ]]; then
    # First import of a new ref.
    echo empty
elif [[ $EVENT != push || ${#BEFORE} != ${#head} || ! $BEFORE =~ ^[0-9a-f]+$ ]]; then
    echo "Expected a push with a full before ID or a pull request." >&2
    exit 3
elif [[ $FORCED == true && $(git rev-parse --is-shallow-repository) == false &&
        $(git --no-replace-objects rev-list -1 --parents "$head") == "$head" ]]; then
    # A forced replacement with a single root imports the whole tree again.
    echo empty
else
    # Keep the exact push baseline even if it is missing. The checker must fail.
    echo "$BEFORE"
fi
