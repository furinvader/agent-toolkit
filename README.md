# Agent Toolkit

Check the local links in a working copy or a submitted Git revision. Maintain architecture decisions with stable citations, readable history and explicit approval. Both commands run offline on Java 21 or later.

## Run a first check

From a trusted checkout with the Clojure CLI, build the executable JAR once.

```sh
clojure -Srepro -T:build check
clojure -Srepro -T:build uber
jar="$PWD/projects/toolkit/target/toolkit.jar"
java -jar "$jar" list
java -jar "$jar" check-links --json
java -jar "$jar" decisions show --topic runtime
```

Use `java -jar "$jar"` in place of `toolkit` from another directory. Source builds download dependencies. The installed commands need no Clojure CLI, network or model. Git is required for Git worktrees and comparisons. See [installation and manual skill registration](docs/install.md) for both launchers.

```sh
toolkit help
toolkit search markdown
toolkit info decisions
toolkit check-links --root "My Project" docs
toolkit decisions accept --help
```

Global options are `--root DIR`, `--help` and `--json`. Use long options only, one occurrence each. Put a value that begins with a dash after `=`. A literal `--` ends option parsing. Discovery reads the packaged catalog even in a project with broken settings.

## Trace a finding

A location such as `docs/read.md:3 LINK_MISSING old.md` identifies the use. Check spelling and case, then follow the path from the document directory. A leading slash starts at the project root. Split the query and fragment before decoding. The heading profile lowercases visible text and preserves repeated spaces as repeated hyphens. External addresses and unsupported fragments are counted. The CLI never follows a link to fetch a remote resource.

The default scan starts at the nearest Git root, or at the current directory in a plain tree. A path argument selects sources while the target inventory covers the whole root. A valid untracked or ignored target from a tracked source produces a warning. A missing heading still fails. A staged path may have unstaged changes.

In CI use full commit IDs. Check the submitted trees and review unchanged documents whose destinations moved. The checker performs no fetch.

```sh
toolkit check-links --ci --base "$B" --head "$H" --json
toolkit decisions check --ci --base "$B" --head "$H" --json
toolkit decisions compare --base "$B" --head "$H" --json
```

Use `--base empty` only for an intentional first import. The [comparison script](scripts/compare.sh) runs the three checks. For an unmerged proposal use its unique merge base with the target and the proposed tip. For a merge result use its target parent and the tested merge commit. For pushes use the before and after commits. Every remaining error fails the gate.

## Work with a decision

Follow the repository's existing instructions first. The [settings contract](docs/settings.md) describes adoption. Start a new log only in an empty location after the owner has chosen this format. All seven writing commands preview by default. Review the entire diff, root, findings and plan ID with the owner before applying. Each later write needs a fresh review.

```sh
toolkit decisions init
toolkit decisions init --apply --approve "$reviewed_init_id"
cp docs/decisions/template.md draft.txt
# Edit the draft outside the log before previewing it.
toolkit decisions new use-local-files --topic storage --date 2027-01-01 --body draft.txt
toolkit decisions new use-local-files --topic storage --date 2027-01-01 --body draft.txt --apply --approve "$reviewed_draft_id"
toolkit decisions accept use-local-files --date 2027-01-02 --reason "Offline access is required"
```

Use `--dry-run` to request a preview explicitly. Supply identical inputs with `--apply --approve PLAN_ID` only for the exact approved preview. A digest identifies content. It cannot grant consent. On `PLAN_STALE` inspect a new preview. See [recovery](docs/recovery.md) for interrupted writes.

| Need | Command after `toolkit decisions` |
| --- | --- |
| Find current guidance | `list`, `search storage`, `show --topic storage` |
| Inspect an older choice | `list --history`, `search storage --history`, `show --id use-local-files` |
| Validate or preview repairs | `check`, `generate` |
| Compare against the working copy | `compare --base FULL_ID` |
| Close a proposal | `accept ID --date DATE --reason TEXT` or `reject ID --date DATE --reason TEXT` |
| Propose a replacement | `supersede OLD NEW --date DATE --body FILE` |
| Propose ending the obligation | `retire OLD NEW --date DATE --body FILE` |

Proposing and rejecting preserve current guidance. An accepted successor updates the topic and the old record's notice. Keep every historical file at its published path. See the [writing guide](docs/decisions/guide.md), [current guidance](docs/decisions/README.md) and [history](docs/decisions/history.md).

## Integrate with an agent

Copy [review-markdown](skills/review-markdown/SKILL.md) or [manage-decisions](skills/manage-decisions/SKILL.md) independently. Each contains a manual procedure. Register the chosen folder in the client yourself. The toolkit does not change agent settings or shell profiles.

With `--json` stdout is one UTF-8 object and LF. The keys are `schema`, `command`, `tool`, `status`, `data` and `error`. Success and findings preserve `data`. Operational errors supply a code, message and hint. Discovery has a null tool.

| Exit | Meaning |
| --- | --- |
| 0 | Complete, including previews, no-ops and warnings |
| 1 | Blocking findings with a complete report |
| 2 | Invalid invocation or settings |
| 3 | Missing Git, revision, history or supported log format |
| 4 | Approval, ownership, conflict or stale plan |
| 5 | Failed stage, I/O or recovery required |

Read the [contributor guide](CONTRIBUTING.md) for reproducible checks and REPL exercises. The [acceptance report](docs/verification.md) records evidence and outstanding platform checks.
