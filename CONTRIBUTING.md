# Contributing

Start with [the handoff](agent-toolkit-spec-v0.3.md) and [current decisions](docs/decisions/README.md). Develop in a trusted checkout. Use Java 21, Clojure 1.12.8 and CLI 1.12.8.1698 on Linux or the 1.12.8.1691 MSI on Windows. Java 25 is a second smoke target. Check pins in [deps.edn](deps.edn), the brick dependencies and [workspace.edn](workspace.edn) before changing any version. Record compatibility results for deliberate upgrades.

## Pull requests and releases

Keep `main` releasable. After the initial import, each commit on `main` should correspond to one merged pull request.

1. Start a short-lived branch from the latest `main`. Keep one logical change per PR, including documentation fixes. Use as many commits as you need on the branch.
2. Run the [applicable checks](#repeatable-checks). Open a PR against `main` with a title that describes the change. Explain why it matters, what changed, how you verified it and any remaining risks. GitHub uses the PR title and description for the squash commit.
3. Request an independent review with `@codex review` in a PR comment. Address findings and resolve review conversations. For changes flagged by `decision-review`, follow [Protect reviews](#protect-reviews). Codex feedback cannot grant [owner approval](docs/decisions/require-owner-approval.md#decision).
4. Bring the branch up to date with `main` and check the latest CI run. Both `ubuntu` and `windows` must pass. The workflow skips `decision-review` when no decision needs review.
5. Once the owner authorizes the merge, use **Squash and merge**. GitHub deletes the merged branch. Never push directly to `main`, force-push it or bypass protections.

Prepare version changes and release notes in a focused PR. After it merges, tag the approved commit on `main` (for example, `v0.1.0`) and publish a GitHub Release from that tag with the owner's explicit authorization. A merge alone does not publish a release.

## Local setup

This Ubuntu workspace already has isolated Java, Clojure and tooling under ignored `.tools/`. Activate those paths in a Bash session with `source .tools/env`. The session uses a disposable JVM home inside the checkout. Use it for development and disposable projects. A real user installation requires a clean revision, a normal JVM home and specific approval.

A fresh x86-64 Linux checkout can supply its own Java 21 and use `scripts/linux-tools.sh` followed by `export PATH="$PWD/.tools/bin:$PATH"`. The script downloads the pinned CLI, clj-kondo 2026.12.07 and cljfmt 0.16.6. Source checks also use Bash, a POSIX shell, Python 3, Git, curl and tar. Runtime dependencies are declared in the bricks that use them. The deployable [project](projects/toolkit/deps.edn) only composes those bricks.

## Repeatable checks

```sh
clojure -Srepro -M:dev:test
clojure -Srepro -T:build check
scripts/gates.sh
scripts/gate-tests.sh
clojure -Srepro -T:build uber
python3 scripts/acceptance.py
scripts/test-install.sh
scripts/test-skills.sh
java -jar projects/toolkit/target/toolkit.jar check-links --json
java -jar projects/toolkit/target/toolkit.jar decisions check --json
java -jar projects/toolkit/target/toolkit.jar decisions generate --json
```

Run `clojure -Srepro -T:build catalog` after intentional descriptor edits. Review the generated catalog and dispatch together. Check only reads them. The JAR uses the deployable basis. Its manifest supplies the main class, modular dependency descriptors are excluded and the shared CommonMark license is retained once. Other duplicate resources fail the build. The package test checks these rules, packaged tools and absence of developer dependencies.

On a branch with no commits, Poly cannot inspect history. The gate scripts make a disposable Git baseline under `.tools/tmp`. They leave the source history alone. With existing history the equivalent Poly commands are below.

```sh
clojure -Srepro -M:poly info
clojure -Srepro -M:poly check :dev
clojure -Srepro -M:poly ws get:messages
clojure -Srepro -M:poly test :all :dev
```

Require all four bricks in both projects and an empty message vector. The negative suite deliberately tests a missing assembly, direct and grouped private imports, a reversed edge, base import, unresolved symbol, formatting defect and generated drift. The positive suite includes public calls from both classpaths. Keep test.check seeds and reduced failing inputs when reporting a failure. Record any proposed gate exception with its failing example, scope, justification and review condition.

## Five checkpoints

Start `clojure -Srepro -M:dev` and evaluate each example in order. Review each milestone's scope, results and unresolved checks with the owner. Pause between milestones unless continuing has been authorized. Each write still requires its own authority.

### M1 · Boundaries

```clojure
(require '[dev :as dev]
         '[agent.toolkit.markdown.interface :as md]
         '[agent.toolkit.check-links.interface :as links]
         '[agent.toolkit.decision-log.interface :as log]
         '[agent.toolkit.cli.core :as cli])
(keys dev/example)
(-> (cli/run ["info" "decisions"]) :envelope :data :dependencies)
```

Read [the four contracts](agent-toolkit-spec-v0.3.md#04-components-and-public-contracts). A brick reaches another component through its interface. Try `scripts/gate-tests.sh` to see a private import rejected. The allowed graph confines system calls to the [base](bases/cli/README.md).

### M2 · Parser

```clojure
(def doc (md/parse {:path "demo.md" :text "# A\n# A\n[see](x.md)" :profile :github-local}))
(mapv :id (:headings doc))
(select-keys (first (:links doc)) [:line :kind :raw :span])
```

Expect `["a" "a-1"]` and a link on line 3. The [adapter](components/markdown/README.md) confines the mutable parser and reference observations to one parse. Other bricks receive Clojure data.

### M3 · Regressions

```clojure
(defn check [s] (links/analyze s ["read.md"]))
(def renamed (assoc-in dev/example [:entries "guide.md" :text] "# Changed"))
(links/diff (:findings (check dev/example)) (:findings (check renamed)))
```

Expect one added error. The source bytes did not change. Both frozen trees must resolve the link independently. The [snapshot tests](bases/cli/test/agent/toolkit/cli/snapshot_test.clj) also move and duplicate a broken use.

### M4 · Replacement and history

Work through the [in-memory adoption](components/decision-log/README.md) and inspect the [lifecycle exercise](projects/toolkit/test/agent/toolkit/lifecycle_test.clj). It drafts parallel replacements, rejects one, accepts another and retires the tip. It keeps both the old file and the evolving topic address.

```clojure
(defn result [& args] (-> (cli/run (vec args)) :envelope :data))
(:record (result "decisions" "show" "--topic" "runtime"))
(:record (result "decisions" "show" "--id" "use-jvm-clojure"))
(repeatedly 2 #(-> (result "decisions" "generate") :changes))
```

Expect the same current ID and two empty change vectors. A proposal adds history. Only accepted edges change the answer.

### M5 · Installation and fallback

```clojure
(mapv :command (:tools (result "list")))
(:limitations (result "help" "decisions" "check"))
```

Run `scripts/test-install.sh` to exercise the launcher outside the checkout and inject an upgrade failure after changing the disposable activation pointer. Run `scripts/test-skills.sh` to hide the CLI and inspect independent copies of both skills. See [installation](docs/install.md) for native Windows instructions and [verification](docs/verification.md) for the results and limits of each run.

## Protect reviews

In the [workflow](.github/workflows/verify.yml), enable required owner reviewers on the `decision-owners` environment, disallow self-approval and require the workflow before merging. Protect the workflow and release sources in repository settings. These controls are external to this checkout. Only trusted builds should validate another project's data. No workflow publishes or activates an owner release. The comparison can identify two endpoint states. Protect each merge from an agreed adoption baseline, since two endpoints alone cannot rule out intervening ID reuse.

For an unmerged proposal resolve `git merge-base --all TARGET TIP` and require one answer. Run `scripts/compare.sh BASE HEAD` with full IDs in the target checkout, or point `TOOLKIT_JAR` at an already trusted build. Treat unavailable history as a failed check. Retain the comparison and review protected or historical edits with the owner.
