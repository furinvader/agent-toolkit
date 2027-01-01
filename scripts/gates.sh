#!/usr/bin/env bash
# Run from a trusted checkout. Poly reads Git history even during "info".
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
root=$PWD
paths=(components/{markdown,check-links,decision-log}/{src,test}
       bases/cli/{src,test} development/src projects/toolkit/test build.clj install.clj)

fixture_checkout() {
    mkdir -p "$root/.tools/tmp"
    scratch=$(mktemp -d "$root/.tools/tmp/gates.XXXXXXXX")
    trap 'if [[ $scratch == "$root"/.tools/tmp/gates.???????? ]]; then rm -rf -- "$scratch"; fi' EXIT
    trap 'exit 1' HUP INT TERM
    git ls-files -co --exclude-standard -z -- . ':!.tools' |
        tar --null --no-recursion -T - -cf - |
        tar -xf - -C "$scratch"
    cd "$scratch"
    unset GIT_DIR GIT_INDEX_FILE GIT_WORK_TREE GIT_COMMON_DIR GIT_OBJECT_DIRECTORY
    export GIT_CONFIG_GLOBAL=/dev/null
    git init -q
    [[ $(git rev-parse --show-toplevel) == "$scratch" ]]
    if git rev-parse --verify HEAD >/dev/null 2>&1; then
        echo 'Expected a disposable unborn branch.' >&2
        exit 1
    fi
    git add -- .
    git -c user.name=Fixture -c user.email=fixture@example.invalid \
        -c core.hooksPath=/dev/null -c commit.gpgSign=false commit -qm 'Disposable Poly baseline'
    printf 'Temporary baseline for Poly %s\n' "$(git rev-parse --verify HEAD)"
}

lint_sources() {
    clj-kondo --repro --cache false --config-dir .clj-kondo --fail-level warning --lint "${paths[@]}"
}

format_sources() {
    cljfmt check --config .cljfmt.edn "${paths[@]}"
}

public_calls() {
    clojure -Srepro "$@" -e '
(require (quote [agent.toolkit.markdown.interface :as md])
         (quote [agent.toolkit.check-links.interface :as links])
         (quote [agent.toolkit.decision-log.interface :as log])
         (quote [agent.toolkit.cli.core :as cli]))
(let [snapshot {:entries {"source.md" {:kind :file :text "[go](gone.md)"}}}]
  (assert (= "alpha" (-> (md/parse {:path "source.md" :text "# Alpha" :profile :github-local})
                          :headings first :id)))
  (assert (= "LINK_MISSING" (-> (links/analyze snapshot ["source.md"]) :findings first :code)))
  (assert (map? (log/analyze snapshot "docs/decisions")))
  (assert (fn? cli/-main))
  (println "Public calls passed"))'
}

run_gates() {
    if ! git rev-parse --verify HEAD >/dev/null 2>&1; then fixture_checkout; fi
    clj-kondo --version | grep -F '2026.12.07'
    cljfmt --version | grep -F '0.16.6'
    lint_sources
    format_sources
    clojure -Srepro -T:build check
    clojure -Srepro -M:poly info
    clojure -Srepro -M:poly check :dev
    local messages
    messages=$(clojure -Srepro -M:poly ws get:messages)
    printf 'Validation messages %s\n' "$messages"
    [[ $(sed -E $'s/\x1b\\[[0-9;]*m//g' <<<"$messages") == '[]' ]]
    public_calls -M:dev
    (cd projects/toolkit && public_calls -M)
    clojure -Srepro -M:poly test :all :dev
    clojure -Srepro -M:dev:test
}
if [[ ${BASH_SOURCE[0]} == "$0" ]]; then run_gates; fi
