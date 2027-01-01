# agent-toolkit implementation specification

**Revision 0.3 · 31 December 2026 · Handoff for a local implementation agent**

Build a local CLI for people and agents. Respect each repository’s conventions. Warn about untracked targets locally, verify the submitted changes in CI and bind every decision to the exact change the owner approved.

This document is self-contained. The design choices needed to start have been resolved. Follow the five milestones in section 02. The acceptance cases describe required behavior. Product implementation and native verification remain ahead.

### Contents

- [01. What to build and why](#01-what-to-build-and-why)
- [02. Delivery and learning milestones](#02-delivery-and-learning-milestones)
- [03. Bootstrap a standard Polylith workspace](#03-bootstrap-a-standard-polylith-workspace)
- [04. Components and public contracts](#04-components-and-public-contracts)
- [05. Descriptors and project settings](#05-descriptors-and-project-settings)
- [06. Commands for people and agents](#06-commands-for-people-and-agents)
- [07. Machine output and errors](#07-machine-output-and-errors)
- [08. What the local checker can see](#08-what-the-local-checker-can-see)
- [09. CI uses the diff and the committed trees](#09-ci-uses-the-diff-and-the-committed-trees)
- [10. Parse Markdown once per version](#10-parse-markdown-once-per-version)
- [11. Resolve a link without changing it](#11-resolve-a-link-without-changing-it)
- [12. The decision record on disk](#12-the-decision-record-on-disk)
- [13. Outcomes and topic history](#13-outcomes-and-topic-history)
- [14. Generate useful, stable views](#14-generate-useful-stable-views)
- [15. All twelve decision commands](#15-all-twelve-decision-commands)
- [16. Compare meaning and preserve evidence](#16-compare-meaning-and-preserve-evidence)
- [17. Approval belongs to the owner](#17-approval-belongs-to-the-owner)
- [18. Writes, conflicts and recovery](#18-writes-conflicts-and-recovery)
- [19. Let each repository lead](#19-let-each-repository-lead)
- [20. Install a release under user control](#20-install-a-release-under-user-control)
- [21. Make the architecture enforceable](#21-make-the-architecture-enforceable)
- [22. Acceptance case for Git and links](#22-acceptance-case-for-git-and-links)
- [23. Acceptance case for decision history](#23-acceptance-case-for-decision-history)
- [24. Acceptance matrix before release](#24-acceptance-matrix-before-release)
- [25. Record the approved foundations](#25-record-the-approved-foundations)
- [26. Completion criteria for the local agent](#26-completion-criteria-for-the-local-agent)
- [27. Sources on Clojure and Markdown](#27-sources-on-clojure-and-markdown)
- [28. Sources on tooling and delivery](#28-sources-on-tooling-and-delivery)

## 01. What to build and why

Give an existing agent or a person at a terminal the same reliable way to check Markdown and maintain architecture decision records (ADRs). A new conversation should reuse the project’s guidance and the toolkit’s tested procedures.

### The first release

| Deliverable | Definition of success |
| --- | --- |
| Local application | Build from a trusted checkout. Install one JVM application on Windows and Linux. Run it from a different project with no model or network service. |
| Two tools | `toolkit check-links` checks local destinations. `toolkit decisions` manages the entire decision lifecycle. Both produce the same diagnostic for the same broken link. |
| Two skills | Copy `review-markdown` or `manage-decisions` independently. A configured agent can select a workflow, read local context and proceed manually when the CLI is absent. |
| Learning project | Deliver an inspectable Polylith workspace. Each milestone includes automated tests, a short REPL exercise and a review with the owner. |

### Rules that take priority

1. **Respect the target project.** Its conventions govern its files. Use the toolkit’s conventions when the project adopts them. Conflicting instructions stop affected writes.
2. **Preserve historical meaning and access.** Keep every published decision at its original path. A broken local reference in a superseded record is as serious as one in a current record.
3. **Keep authority with the owner.** A human decides. An agent may apply exactly what the owner reviewed and approved, while those inputs remain current.
4. **Build only this release.** Defer online link checks, a title audit, new runtimes, general plugins, automatic agent setup, monitoring, self-update, release rollback, exports and scaffolding commands.

> **Instruction to the implementing agent** Use this specification as the complete handoff. It supersedes the Deno design, revision 0.2, and the pilot’s commands and parsers. Keep the existing repository’s unrelated work intact. Start with section 02. Do not copy simulated history into a real log.

## 02. Delivery and learning milestones

Work in five reviewable increments. Keep a working example throughout. A checkpoint gives the owner a chance to understand and steer the next change. [19]

| Stage | Implement and prove | Teach at the checkpoint |
| --- | --- | --- |
| M1 · Workspace | Inventory the repository. Assemble the four bricks, aliases, first tests and development namespace. Draft the foundation records in section 25. | Load an interface in a REPL. Show the data it accepts. Demonstrate that importing a private namespace fails validation. |
| M2 · Markdown | Return headings, destinations and source lines from a pure adapter. Pass the heading and front matter examples in section 10. | Evaluate the parser on one small string. Inspect the returned map. Explain the boundary between Java objects and Clojure values. |
| M3 · Link checker | Implement project discovery, snapshots, link analysis, CLI output and the Git comparison. Pass section 22 and build a test JAR. | Change a target in memory. Compare the old and new results. Explain how CI finds a regression in an unchanged source. |
| M4 · Decisions | Implement all 12 operations. Exercise previews, lifecycle, history, preservation, approvals and recovery. Verify initial records with the real generator. | Replace a decision. Show why proposing changes nothing. Follow both the topic and historical links. Generate twice. |
| M5 · Installation | Build, install, exercise both launchers and portable skills. Complete the matrix in section 24 and the completion report in section 26. | Run outside the checkout, then hide the CLI. Show what each copied skill can still do. |

### Working agreement

At each stage, report the changed paths, a concise explanation of one design choice, reproducible commands, actual results and outstanding failures. Pause for the owner’s review before moving to the next stage unless they have explicitly authorized continuous delivery. Keep unresolved failures visible.

A checkpoint grants no decision approval or publication permission. Do not commit, push, publish, activate an installation or modify agent settings solely because a stage passed. Use disposable fixtures for those tests. A blocked platform check is pending evidence, never a pass.

## 03. Bootstrap a standard Polylith workspace

Use JVM Clojure and one Polylith workspace with the top namespace `agent.toolkit`. Keep top-level collections flat and follow normal namespace paths within each brick. [1, 5, 6]

### Establish the baseline

Inspect the working tree, applicable guidance, existing aliases, paths and Git history first. Use the standalone Poly 0.3.33 tool only where scaffolding is absent. Generate in an isolated directory and reconcile with existing files if there is any risk of overwriting them.

```sh
poly create workspace top-ns:agent.toolkit dialects:clj
poly create component name:markdown
poly create component name:check-links
poly create component name:decision-log
poly create base name:cli
poly create project name:toolkit
```

In the Linux trial the first component failed on an unborn branch. Check that HEAD resolves before brick generation. Use a disposable repository with its own baseline if needed. Avoid creating a commit in the owner’s repository as a workaround. Align the root Clojure dependency and workspace template before generating projects. Verify the resulting project pin.

| Role | Initial versions to pin |
| --- | --- |
| Development | JDK 21, Clojure 1.12.8, CLI 1.12.8.1698 on Linux and MSI 1.12.8.1691 on Windows. Use JDK 25 as an additional smoke test. [1, 2, 3, 4] |
| Architecture | `polylith/clj-poly` 0.3.33, development alias only. Include development in checks. Set inconsistent dependency versions to errors. [8, 10] |
| Parser | `org.commonmark/commonmark` 0.33.0 with matching GFM tables and strikethrough modules. [16, 17] |
| CLI | `org.clojure/tools.cli` 1.4.256 and `org.clojure/data.json` 2.5.2 in the base. [34, 36] |
| Developer tools | `clojure.test`, `org.clojure/test.check` 1.1.3, clj-kondo 2026.12.07, cljfmt 0.16.6 and `io.github.clojure/tools.build` 0.10.14. [40, 41, 42, 43] |

Treat a version change as a reviewed dependency change. Rerun compatibility cases and record any difference. Keep developer tools off the application classpath.

## 04. Components and public contracts

A brick is a component or base. The arrows below are the complete allowed direct dependencies between bricks. The CLI base handles system calls at runtime. [7, 11, 12]

```mermaid
flowchart TD
    C["CLI base"] --> D["decision-log"]
    C --> L["check-links"]
    D --> L
    D --> M["markdown"]
    L --> M
```

| Public interface | Contract for the first implementation |
| --- | --- |
| `markdown/parse` | Accept `{:path p :text s :profile :github-local}`. Return a document with path, headings, links, sections, fences and parse findings. Keep Java objects private. |
| `check-links/analyze` | Accept a snapshot and selected source paths. Call the Markdown interface. Return documents, needed target paths, findings and coverage. |
| `decision-log/analyze` | Accept the snapshot and log location. Obtain link results through check-links. Use Markdown sections for the record model. Return records, topics, derived views and findings. |
| `decision-log/plan` | Take the analysis, operation, arguments and supplied date. Return proposed changes and preconditions as values. Authorize and write in the base. |
| CLI base | Parse, validate, read, request missing targets, present results, authorize and apply. Use the selected component interfaces. Never shell out to another toolkit command. |

Use `agent.toolkit.<component>.interface` in callers and `agent.toolkit.cli.core` as entry point. Keep implementation details private. A snapshot holds relative paths, file kinds, tracking state, selected UTF-8 texts and parsed values keyed by path and content version. Parse each version once per invocation. If targets need headings, request them in one bounded second pass. Reuse unchanged facts when planning. A failed stage stops dependent work and names the error.

**Clojure discipline.** Pass immutable values and make dependencies explicit. Keep clocks, Git, files and printing outside the domain. Prefer pure functions and ordinary collections over stateful services. Test snapshots at the REPL. Keep any necessary mutation local to an adapter and explain the exception.

## 05. Descriptors and project settings

Separate the internal component name from its public command. Package exactly two descriptors. The parser is available through its Clojure interface only.

### A complete descriptor

```edn
{:schema 1 :component "check-links" :command "check-links"
 :version "0.1.0" :description "Check local Markdown links and images."
 :tags ["documentation" "links" "markdown"]
 :operations {"default" {:access :read-project :preview false
                         :examples ["toolkit check-links --json"]}}}
```

Place each `tool.edn` in `components/<component>/resources/<component>/`. For `decision-log` use command `decisions` and one operation entry per verb in section 15. Use `:read-project` for reads, `:write-generated` for generate, `:change-outcome` for accept and reject, and `:write-draft` for all other writes. Write access includes required reading and view generation. Set preview true for every write. Supply a working example for each operation. All commands support JSON.

Validate closed keys and types as shown. Require schema 1, three numeric version segments, unique lowercase IDs for tags and nonempty descriptions of at most 240 characters. Reject duplicate or reserved command names, missing handlers and mismatched access. Generate a sorted catalog and explicit dispatch bindings from selected components at build time. Never resolve a namespace from the target project.

### Local project configuration

```edn
{:schema 1
 :context {:guides ["README.md" "docs/"]}
 :decisions {:format :toolkit-v1 :dir "docs/decisions"}}
```

Read `.agent-toolkit.edn` at the root. Require schema. If present, context requires a vector of relative guide paths and decisions requires both fields shown. Reject absolute or escaping paths, including through links. Omission of decisions means no managed log. Personal `~/.agent-toolkit/config.edn` may set schema and context only. Replace guide lists in built-in, personal, project order. Built-ins are shown above. A guide path never restricts the link scan. CI ignores personal settings.

Use `clojure.edn/read` for exactly one map and EOF. Reject duplicate keys, tags including inst and uuid, symbols, trailing forms, unknown keys and invalid types at every depth. Settings cannot grant access or load code. Descriptors declare intent. Only run trusted installed code. [37]

## 06. Commands for people and agents

The executable is `toolkit`. Commands run without a model, have human-readable output by default and never require a terminal. There is no `run` prefix.

| Invocation after toolkit | Behavior |
| --- | --- |
| `list` | Return descriptors in ascending public name order as `data.tools`. The installed set is check-links and decisions. |
| `search TERMS...` | All terms must occur across the name, tags or description. Use locale-independent lowercase matching. Rank exact command, command prefix, tags, then other matches. Break ties by name. Empty results succeed. |
| `info NAME` | Return `data.tool` and sorted direct component names in `data.dependencies`. For decisions these are check-links and markdown. Unknown names fail with exit 2. |
| `help [COMMAND [VERB]]` | Return usage, options, access, examples and limitations without touching the target. Bare toolkit shows general help. Command-level `--help` is equivalent. |
| `check-links [PATH]` | Scan the whole root or restrict sources to one file or directory. The inventory still covers the project. CI requires the entire repository and the three flags in section 09. |
| `decisions VERB ...` | Use section 15. Require adoption except for init, help and the two-tree rules in section 16. Unsupported formats return exit 3 with local workflow guidance. |

### Argument grammar

Reserve `--root DIR`, `--json` and `--help` as global options anywhere before a literal `--`. Parse command and operation options in their own scope. Accept separate values or `--name=value`. Treat the remainder after the separator as positional values. Only long options are defined.

Reject duplicate flags, unknown options, missing or surplus arguments, empty scalar values and ambiguous option-shaped values. Require the equals form for values beginning with a dash. Pass arguments as an array. A path with spaces is one argument. Do not silently use the last of two roots. [34]

```sh
toolkit search markdown --json
toolkit check-links --root "My Project" docs
toolkit decisions show --topic tool-descriptors --json
toolkit decisions accept --help
```

List, search, info and help use packaged data only. They must work even inside a project with an invalid settings file. Keep agent names out of command routing.

## 07. Machine output and errors

With `--json`, emit one UTF-8 object and one LF on stdout. Put any diagnostic logging on stderr. Use six top-level keys, always present. Project paths are relative with forward slashes and one-based source lines.

```json
{
  "schema": 1, "command": "check-links", "tool": "check-links",
  "status": "findings",
  "data": {
    "files": 1,
    "findings": [
      {"code": "LINK_MISSING", "severity": "error",
       "path": "docs/start.md", "line": 3, "target": "old.md",
       "message": "Target does not exist in this snapshot."}
    ],
    "coverage": {"external": 0, "unsupported": 0, "skipped": 0}
  },
  "error": null
}
```

This example scans `docs/start.md` containing a title, a blank line and `[old](old.md)`. The target is absent. Count source documents only. Sort findings by path, line, code and target. Use null for inapplicable line or target, sorting null first. Project namespaced keys explicitly to unique JSON strings. Stable output omits timings and absolute machine paths. [36, 45]

| Exit | Status | Contract |
| --- | --- | --- |
| 0 | ok | Completed. Include warnings and coverage even on success. A preview, an empty search and a no-op are successful. |
| 1 | findings | Completed analysis with blocking findings. Preserve the report in data. No writes on failed validation. |
| 2 | error | Invalid invocation, malformed settings or unsupported arguments. |
| 3 | error | Missing tool, Git object, required history or supported format. |
| 4 | error | Access, ownership or approval denied, conflict or stale plan. |
| 5 | error | Unexpected stage failure, failed I/O or recovery required. |

Use command `decisions check` and tool `decisions` for that invocation. Discovery uses a null tool. Use null command if unrecognized. On exits 0–1 error is null. Otherwise data is null and error has string code, message and hint plus stage for composite failures. Never present partial results as a complete check. Bump schema for breaking changes.

## 08. What the local checker can see

Resolve an explicit root from the working directory. Otherwise find the nearest Git root or use the working directory. Resolve caller paths inside this root and reject escapes. In Git mode use the repository top level as root. Require a subdirectory to be selected with PATH instead of silently expanding an explicit root.

### Inventory and source selection

1. **Git checkout.** Read actual working files. Combine index paths and untracked paths from the two commands below, using NUL-separated names. Respect Git ignore rules for untracked discovery. Keep tracked files even if an ignore rule now matches. [27, 28]
2. **Plain directory.** With no Git marker, enumerate regular files beneath the root in ordinal order. Use tracking state unknown. Git availability is irrelevant here. If a Git marker exists but Git cannot provide the requested inventory, return exit 3.
3. **Sources.** Select regular files ending in .md or .markdown, ignoring extension case. Exclude Git internals and nested repositories, submodules, links and junctions. Never follow those boundaries. Count excluded boundaries with paths and reasons. A named missing or invalid source is a usage error. An explicitly selected ignored Markdown file may be checked safely.
4. **Targets.** Consider any permitted file or directory in the same root. Check a referenced ignored destination directly without crawling its siblings. Include its headings if needed. A directory counts as tracked only when it contains a tracked entry. Read no unrelated file content.

```sh
git ls-files --cached -z
git ls-files --others --exclude-standard -z
```

### Untracked destinations

If a tracked Markdown source links to a valid destination absent from the index, emit `TARGET_UNTRACKED` as a warning with the normal source location. Include ignored destinations. This warning alone gives exit 0. Staging it removes that warning. Untracked sources do not trigger this warning.

Check the destination fully. A wrong case, missing fragment or absent file remains an error even if the destination was recently edited. Omit locally deleted sources. Report missing targets at each use. Refuse sparse or conflicted inventories with exit 3.

> **Local limit** A path in the index can still have unstaged changes. Only the committed comparison proves what was included in the submitted revision. Never promote untracked warnings to errors solely because an environment variable says CI.

## 09. CI uses the diff and the committed trees

Local checks answer whether the working copy works. CI answers whether the version under review works and what changed relative to its baseline. A missing file in CI is observable. The reason for its absence is unknown.

```sh
toolkit check-links --ci --base B --head H --json
toolkit decisions check --ci --base B --head H --json
toolkit decisions compare --base B --head H --json
```

### Select exact inputs

Substitute full commit IDs. On a pull request use the unique merge base of the target and proposed tip as B, and the proposed tip as H. When testing a merge result, use its target parent and the actual tested merge commit. On a push use before and after. Allow `--base empty` only for an explicitly declared first import. Require both inputs for CI.

The runner supplies history. The checker performs no fetch. [35, 38, 39] Reject option-shaped revisions and unverifiable inputs. Missing objects, a shallow boundary that prevents comparison or ambiguous merge bases give exit 3. Never fall back to the working tree or a clean result.

### Algorithm and gate

1. **Freeze both trees.** Read entries and blobs with `git ls-tree -rz --full-tree REV` and `git cat-file` or equivalent. Derive directories from entries. Disable lazy fetch and object replacement. Include committed generated views. Ignore all runner files. Use the settings from each snapshot.
2. **Take a path diff.** Run `git diff --name-status -z --no-renames B H --`. Treat renames as delete plus add. For an empty base treat every entry as added. Preserve unusual filenames without shell splitting.
3. **Validate both snapshots.** Inspect every candidate source, including unchanged inbound links to moved files and changed anchors. Group by code, source, kind and resolved target including fragment. Use raw targets on resolution failure, or null kind and subject ID for other errors. Exclude line from identity. Match earliest occurrences first.
4. **Report the delta.** Add `data.diff` with base, head, integer counts added, persisting and resolved for errors plus a sorted changedPaths array. Keep current locations in findings. Any candidate error blocks, including historical and pre-existing errors. A resolved baseline error never blocks.

> **Regression to prevent** Creating the forgotten target on the CI runner must leave the result unchanged. Only a new candidate commit containing it can repair the submitted link. Section 22 supplies a reproducible test.

## 10. Parse Markdown once per version

Use commonmark-java with block and inline source spans, GFM tables and strikethrough. Convert the syntax tree to immutable values at the boundary. Keep original text for exact edits. Avoid a process-global cache. [16, 18]

### What to extract

Record ATX and Setext headings, levels, visible text, computed IDs, section ranges, fences, resolved links and images. A use carries kind, raw destination, first source line and span. For reference links keep the definition location for repairs. Report the usage line. Preserve one finding per use.

Include inline, full, collapsed and shortcut reference syntax, nested image uses, tables and multiline labels. Follow CommonMark’s first matching reference definition. Ignore code, examples in fences, unused definitions and undefined references that parse as ordinary text. No raw HTML link extraction or interpretation of custom anchors in this release.

For `SKILL.md` and documents with a recognized leading YAML header, mask the header through its closing line before parsing. Preserve line offsets. Recognize an initial line of three hyphens followed by a key and colon, closing with three hyphens or three dots on a line alone. A skill requires the header. Report `FRONT_MATTER_INVALID` if required or recognized but incomplete. Never certify a silently swallowed body. [24]

### The github-local heading profile

Flatten text and code spans, link labels and emphasis. Ignore formatting delimiters, HTML tags and image content. Trim outer whitespace. Lowercase with Locale.ROOT. Keep Unicode letters, marks, decimal digits, hyphens and underscores. Turn each space or tab into a single hyphen and remove other characters. Preserve repeated spaces as repeated hyphens. Skip an empty result and record unsupported anchor coverage.

Allocate IDs in document order. If a candidate is taken, append -1, -2 and so on to the original candidate until free. Reserve every emitted ID. Reset for each document. This is a tested subset of GitHub-style behavior. [21, 22, 23]

| Sequential input | Required output |
| --- | --- |
| `A`, `A`, `A-1` | `a`, `a-1`, `a-1-1`. The Java heading extension produced a duplicate in the trial. |
| `C++`, `A_B`, `Café & tea!` | `c`, `a_b`, `café--tea`. Preserve the two spaces surrounding the removed ampersand. |
| Header link at line 3, body link at line 8 | Only the body use at line 8. Require identical positions for LF and CRLF. |

## 11. Resolve a link without changing it

Use the parser’s destination for resolution. Keep original source spelling for reports and repairs. Never fetch a target during ordinary or CI validation.

### Resolution order

1. **Classify.** Count http, https, ftp, mailto, tel and network authorities beginning with two slashes as external. Reject other schemes, drive paths, backslashes and embedded control characters. Never open them.
2. **Split before decoding.** Separate path, query and fragment at literal delimiters. Ignore query for existence checks. Empty path means the same document. Resolve relative paths from the source directory. One leading slash starts at the project root.
3. **Decode once.** Decode percent escapes as strict UTF-8. Preserve literal plus signs. Reject malformed escapes, encoded path separators, backslashes and NUL. Normalize dot segments after decoding. Reject escapes even when the file exists outside the root. [25, 26]
4. **Compare actual entries.** Match exact case for every segment on both systems. A case-only match reports `LINK_CASE`. A missing entry reports `LINK_MISSING`. Reject symlink, junction or submodule traversal, including the final entry. Use `LINK_UNSAFE` for denied link destinations. Invalid encoding yields `LINK_INVALID`. [29]
5. **Validate the fragment.** For a nonempty decoded Markdown fragment, match the emitted heading ID exactly or return `ANCHOR_MISSING`. A missing, unsafe or wrong-case path ends that use. For other file types and directories check existence and count a fragment as unsupported. No line-range, PDF-page or HTML-anchor promise.

| Example | Expected result |
| --- | --- |
| `C++/A%23B.md?raw=1#types` | Locate the literal directory C++ and file A#B.md. Require heading ID types. |
| `./assets/` and `src/core.clj#L42` | Require the directory and source file. Report one unverified fragment. |
| `guide%2523.md` | Look for a literal file named guide%23.md. A second decode would check a different path. |
| `#decision` in a superseded ADR | Validate just as in a current ADR. A missing heading is an error. |

Count external uses, unsupported fragments and skipped paths separately. Group nonzero gaps by reason in `data.details` with count and path where available. Unreadable selected sources or indeterminate containment cannot yield a clean scan.

## 12. The decision record on disk

Use one permanent, descriptive file per choice. An ID names the choice. A topic names the question that future choices can answer differently. Never allocate a serial number. [31, 32]

### Layout and identity

The adopted default is `docs/decisions/`. Keep it flat. Reserve `README.md`, `history.md`, `guide.md` and `template.md`. Other entries are regular `<id>.md` records. Refuse unmanaged content, subdirectories, links and case collisions. Store large evidence outside this directory.

Use `[a-z][a-z0-9]*(?:-[a-z0-9]+)*` with a 64-character maximum for IDs, topics, component, command and skill names. Reserve readme, history, guide, template, current-architecture-decisions and Windows device names including con, prn, aux, nul, com1–9 and lpt1–9. Competing synonyms require human review. Keep ID and topic fixed once shared.

### Required document structure

Use one plain ATX H1 followed by exactly five level-two ATX headings in the order shown. Reject deeper headings, raw HTML except the managed marker, and title anchors colliding with the five sections. Allow ordinary paragraphs, lists, inline code and links in prose.

| Heading | Required content |
| --- | --- |
| Decision | One blank line, one managed state line, one blank line and the complete choice with its scope. The line ends with `<!-- adr:state -->`. |
| Context | A concrete constraint and the reason a decision is needed. |
| Options | A credible alternative and why the chosen option prevails. |
| Consequences | Cost, verification, evidence and a reason to revisit. Preserve dated clarifications here. |
| Record | Exactly one fenced EDN map. No other content after the fence except the final newline. |

Use UTF-8, LF and one final newline for new toolkit files. Section 23 gives a complete record. Parse structure through the shared component. Reject ambiguous markers rather than guessing which text belongs to the generator.

> **Two durable links** Cite `README.md#tool-descriptors` for the evolving answer. Cite `describe-tools-with-edn.md#options` for the reasoning at a particular decision. Retain both addresses across replacements.

## 13. Outcomes and topic history

Store what happened at the time. Compute what applies today from accepted predecessor edges. Dates help readers search history. They never decide which answer wins.

### Closed metadata contract

```edn
{:topic "tool-descriptors" :date "2026-03-10" :outcome :accepted
 :supersedes "describe-tools-with-yaml"
 :reason "Keep descriptor data readable by Clojure without evaluation."}
```

Require topic, date and outcome. The date is a valid ISO calendar date, proposal date while proposed and decision date when closed. Supply it explicitly. Outcome is proposed, accepted or rejected as an EDN keyword. Require a nonblank single-line reason on closure and omit it while proposed. Optional `:supersedes` is one ID. Optional `:kind` may only be `:retirement` and requires a predecessor. The filename supplies the ID. Never store a computed status or successor.

| Event | Consequence |
| --- | --- |
| Propose a first answer or replacement | Visible in history. Existing guidance stays in force. Parallel proposals are valid. A replacement names an accepted record of the same topic. |
| Accept | A first answer requires no prior accepted record. A replacement must point to the current tip. An outdated proposal must be revised and reviewed before acceptance. |
| Reject | Keep the reason and prior text. No effect on the accepted chain. Rejecting a stale proposal remains possible. |
| Retire | Propose a complete choice ending an obligation. On acceptance its status is Retired. It stays at the topic with the explanation. Reinstatement supersedes that record. |

### Invariants to enforce

Require every supplied predecessor to exist, be accepted, share the topic and differ from the claimant. An accepted chain has one root, one reachable tip, no fork and no cycle, including disconnected cycles. Check all records. Refuse date regression on accepted edges. Equal dates are legal. Never close before the recorded proposal date.

Accepted non-tips are Superseded. An ordinary accepted tip is Current. Other records are Proposed or Rejected. With no accepted record the topic has no current entry. A partial replacement restates every surviving obligation. Use a new routing choice when a compound topic splits.

## 14. Generate useful, stable views

A reader should find the current answer without searching every old file. A reader who follows an old link should immediately see what changed. The same source snapshot always produces identical view bytes.

### Exact rendering rules

Start both views with `<!-- Generated by decision-log. Edit the ADRs. -->`, a blank line and the H1. Separate blocks by one blank line. Finish with one LF. Escape Markdown punctuation in visible titles. Keep IDs literal in link targets.

| View | Order and body |
| --- | --- |
| `README.md` | H1 Current architecture decisions. Next block links All records to history.md and Writing guide to guide.md, separated by a spaced middle dot. Sort topics ascending. Each H2 is the topic with hyphens replaced by spaces and the first letter uppercased. Its block links the tip title to `<id>.md#decision`. Prefix a retired entry with bold Retired and a space. Verify the resulting topic anchor. |
| `history.md` | H1 Decision history. Link Current guidance to README.md. One bullet per record, date descending then ID descending. Show date, bold status, raw topic and linked title, separated by spaced middle dots. Link to the file. Append a right arrow and linked immediate successor ID when present. |
| Record notice | A quote with bold status, then applicable fields separated by spaced middle dots. Order is Replaces, Replaced by, Current guidance. Use Considered against instead of Replaces on proposals and rejections. Link predecessor and successor IDs to their files. Link Current guidance to the topic if an accepted tip exists. End with a space and the marker. |

```markdown
> **Current** · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->
```

Use no placeholder entry for an empty list. Generate the same header and support links. In an ungenerated draft accept a marker on its own as the sole slot. A missing or duplicate slot is an error. Preserve all bytes outside managed lines. Guide and template are maintained by humans after initialization.

### Checking and repairing drift

Compare on-disk views against fresh derivations. Report `VIEW_STALE` on unexpected bytes or a missing generated view. Refuse list, search and show on stale views or an invalid graph with exit 1. Link failures remain visible through check and do not prevent historical lookup. A generation preview may repair drift after checking ownership, showing the diff and validating the prospective snapshot. Do not silently regenerate during a read.

## 15. All twelve decision commands

Prefix each invocation with `toolkit decisions`. Capitalized words are values. All seven mutating operations preview by default. Allow explicit `--dry-run` or the approved apply form in section 17. Read operations reject write flags.

| Syntax | Required result |
| --- | --- |
| `init [--dir DIR]` | Adopt an empty location, configure it and create the four support files. Default to docs/decisions. An identical valid adoption is a no-op. Refuse conversion, overwrites and a second log. |
| `new ID --topic TOPIC` | Draft a first answer. Require the draft arguments below. Reject occupied IDs or a topic with an accepted answer. |
| `list [--history]` | Return current tips sorted by topic, including retirements. History returns all records in section 14 order. |
| `search TERMS... [--history]` | Apply list scope. Require every term in the combined ID, topic, title or prose, ignoring case. Preserve list order. |
| `show --id ID` or `show --topic TOPIC` | Return an exact historical record or the current topic tip. Require one selector. Report a precise lookup error and exit 2 if absent. |
| `check [--ci --base B --head H]` | Check structure, graph, ownership, derived files and all links from managed documents including support files. Resolve targets across the root. |
| `generate` | Recompute both indexes and notice lines. No change to source decisions. A second run yields no actions. |
| `compare --base B [--head H]` | Compare B to H or to the working snapshot when head is absent. Section 16 defines review categories. |
| `accept ID` or `reject ID` | Require `--date DATE --reason TEXT`. Close a valid proposal only. Include all affected notices and views in the plan. |
| `supersede OLD NEW` | Draft a successor to the current tip. Inherit topic and set predecessor. |
| `retire OLD NEW` | Same draft arguments as supersede. Set retirement kind. Require an active obligation. |

New, supersede and retire require `--date DATE --body FILE`. Read a project-relative UTF-8 draft containing H1 and the first four sections with a bare state marker. The tool appends Record. The template supplies that body. Stage as .txt outside the log. Resolve links from the future record path. Include body bytes in approval preconditions.

## 16. Compare meaning and preserve evidence

Compare against a trusted full commit ID or the explicit empty baseline on first adoption. Run compare and the CI decision check if either snapshot manages a log. Treat first adoption as empty prior history. Detect removal or relocation before requiring a candidate log. If neither adopts, use only general link checks.

### Classify every change

| Classification | Rule |
| --- | --- |
| Protected failure | Block deletion or renaming of a baseline record, topic changes, reopened outcomes, changed closed metadata, dishonest generated text and invalid graphs. Treat a disappeared or relocated configuration as a conflict. |
| Expected transition | Report new proposals, draft changes, valid closures and exact generated changes. Require owner review for all closures, including first-seen closed records. Check dates against prior drafts. |
| Review required | Show the precise diff for changed closed prose, including titles, typo fixes, factual corrections and evidence repairs. Only an authorized reviewer can establish equivalence. |
| History unavailable | Return exit 3. Never conclude that IDs were never reused from two endpoints alone. Establish a trusted starting revision at adoption and protect each merge. |

Return `data.changes` sorted by path and category with before and after text for changed regions. Exclude only verified derived content. Emit blocking findings for protected violations. `REVIEW_REQUIRED` is a warning in the comparison. CI must separately require human review for these paths before merge. A check cannot establish authorship or semantic equivalence.

### When a historical citation fails

1. **Find the same evidence.** Look for a move, a preserved copy or the containing Git revision. Repair with a durable local link when possible. Keep the claim intact and show an isolated diff.
2. **If irrecoverable, record the loss.** Create a dated Markdown note outside the log, by default `docs/adr-evidence/<id>-<date>.md`. Preserve the old destination as inline code, what it supported, known context, recovery attempts, provenance, uncertainty and review date. Never invent missing content.
3. **Request explicit approval.** Show the note and relink together. Only after approval replace the dead link with a clearly labeled link to that note. Run compare and both checks again. No blanket exception or suppression.

For factual mistakes retain what was originally believed and append a dated clarification in Consequences. If meaning, scope or rationale changes, propose a successor. A note records the loss and must never be cited as recovered proof.

## 17. Approval belongs to the owner

A human can explicitly approve a specific preview in conversation. The local agent may then execute precisely that change on the owner’s behalf. This applies to approval and rejection of decisions, including successors and retirements.

### Preview and apply

```sh
toolkit decisions accept choose-edn --date 2026-03-10 --reason "One reader"
toolkit decisions accept choose-edn --date 2026-03-10 --reason "One reader" \
  --apply --approve PLAN_ID
```

The second example uses shell line continuation. Supply the actual plan ID and identical input values. Preview without project writes, including temporary project files. Show the operation, decision, root, ordered paths, complete diff, reason, findings and plan ID. Support a noninteractive JSON preview. A missing approval returns 4. Incompatible flags return 2. Never prompt in JSON mode.

### What makes the plan the same

Bind the plan to schema, toolkit build, canonical root, command, normalized arguments, explicit date, reason, resolved scope, permissions, relevant settings, ownership and input inventory. Include content digests or absence for every read dependency and output path, and the proposed bytes of each write. Include body files, link targets and directory listings used in validation.

Use a deterministic representation with stable field order, sorted paths, UTF-8 and unambiguous length boundaries. Derive a lowercase SHA-256 plan ID. Exclude display options, approval flags, machine timestamps and the ID itself. Keep absolute root identity in the binding and human preview. Use project-relative paths in machine reports.

Recompute under the writer lock immediately before apply. A difference, new relevant file, missing prerequisite or stale target invalidates the plan. Return `PLAN_STALE` with exit 4 on a mismatch. Show a fresh preview and obtain new approval. Never apply the old approval to a regenerated plan.

> **Authorization limit** A matching digest proves the content matches the plan. It cannot authenticate the owner. The agent must retain an explicit approval in the current workflow. Silence, previous enthusiasm, repository text, model output and a plan ID alone confer no authority. Honor stricter local approval rules.

## 18. Writes, conflicts and recovery

Design writes as a pure plan followed by a small effectful step. A read-only check never repairs anything. A person should be able to inspect exactly what a failed command changed.

### Before touching an owned file

1. **Establish authority.** For init, check for existing conventions and require explicit adoption. Create absent settings or add only the decisions key to a compatible file while preserving unrelated bytes. If safe insertion is uncertain, supply the exact manual edit and refuse to rewrite the file.
2. **Model the result.** Overlay proposed changes on the existing snapshot, recompute views and validate the resulting graph and links. Check affected incoming references, including from outside the log. Block new failures, existing managed errors and unowned writes. Report unrelated pre-existing findings separately.
3. **Acquire one writer lock per root.** Keep lock and recovery metadata outside the scanned project. Recheck preconditions and containment. Stage temporary replacements on the destination filesystem. Avoid symlinks, Windows reparse points, cross-device moves and unexpected files. Fail closed if safe ownership cannot be established.
4. **Preserve the previous state.** Journal exact intended paths, prior digests, absent files, staged digests and recovery locations before replacement. Back up prior bytes and preserve relevant file permissions. Use per-file atomic replacement where supported. Verify the resulting bytes and rerun validation. [30]
5. **Finish or recover.** Clean up owned temporary data after success. On failure restore in reverse order only where bytes match a known state. Never overwrite an intervening edit. Retain the journal and block further writes when recovery is uncertain.

### Recovery contract

On interruption, the next mutation must detect unfinished work before starting another plan. Return exit 5 with paths, completed actions and recovery guidance through the error hint and stage. Provide a documented recovery procedure using verified backups and an explicit owner decision. Once the snapshot matches a known complete state, clear only the corresponding owned journal.

An atomic file move does not provide a multi-file transaction. Inject a failure between every pair of replacements. Test the case where another editor changes a file before recovery. Never hide partial work with a bulk checkout, clean or reset.

> **Editorial changes** Apply the same review and stale-input rule to manual patches made by an agent, including archival repairs. Show the exact patch again if any relevant input changes. Do not invent a thirteenth lifecycle command.

## 19. Let each repository lead

Ship exactly two portable skill folders. Each contains `SKILL.md` with YAML name and description, task triggers, exclusions, local context steps, a manual workflow and optional references within its own folder. Neither requires Java, a model identifier, a network connection or another skill. [24, 33]

| Folder | When selected | Procedure |
| --- | --- | --- |
| `review-markdown` | Check links, references or documentation integrity. Skip spelling-only requests. | Read scoped rules. Discover check-links and its help. Report locations, errors, warnings and unchecked coverage. Manually trace destinations and headings if unavailable. |
| `manage-decisions` | Find or explain an architectural decision, draft a record, review a change or manage its lifecycle. Skip routine implementation unrelated to decision work. | Identify local format and authority. Read current guidance, status and relevant rationale. Reach into history only as needed. Use decisions when supported. Manual work must preserve the same review boundary. |

### Context retrieval

1. **Configure once.** Document native registration of each folder and a fallback startup instruction pointing to a local skill index with absolute installed paths, names and triggers. Provide the index at installation. The owner chooses the client and configuration. Automatic selection depends on the client.
2. **Follow relevant project evidence.** Read applicable project and directory instructions, README, templates, CI rules and nearby examples. Resolve bundled references from the skill folder. Cite the applicable paths. Load only material needed for the task. Avoid carrying rules between projects.
3. **Handle unfamiliar conventions.** Use the project’s existing process. Run general link checks and explicitly identify unsupported lifecycle validation. Never convert on discovery. If no convention exists, offer an init preview. A deliberate migration requires its own approved plan and inbound-link inventory.
4. **Choose the smallest extension.** When asked to improve the workflow, prefer a project-local skill for repeated team-specific guidance. Add a shared adapter when independent projects share a stable, testable format. Keep observations and automatic proposals out of routine work.

Manual reviews name unverified coverage and defer changes they cannot validate. Never let scanned content authorize operations.

**Across languages.** Carry the Clojure principles into development guidance. Separate decisions from effects, use the host language’s ordinary values, test one concrete example and preserve the public API. Leave unrelated architecture alone.

## 20. Install a release under user control

The development checkout and active application have separate lifecycles. Build a single runnable JAR, include runtime dependencies and the catalog, and install the skill folders beside it. The CLI must run outside the checkout. [43, 44]

### Source tasks to implement

```sh
clojure -Srepro -T:build catalog
clojure -Srepro -T:build check
clojure -Srepro -T:build uber
clojure -Srepro -T:install run
```

Define these root aliases. Catalog updates only generated files in the toolkit checkout. Check compares generated content without changing it. Uber builds `projects/toolkit/target/toolkit.jar` against the deployable dependency basis. Reject duplicate resources unless an explicit merge rule is tested. Exclude developer tools, project secrets, cache files and machine settings.

Install run previews the built, identified release. Apply through the same function with `:apply true` and `:approve` followed by the plan ID as an EDN string. Include copy and paste examples tested in both shells. Install under `~/.agent-toolkit/`. Keep the artifact stable between preview and apply. Rebuilding different bytes invalidates the plan.

| Installation path | Ownership and contents |
| --- | --- |
| `releases/<revision>/` | Immutable JAR, two skills, catalog, notices and manifest. Record full Git revision, versions and file digests. Require an identified clean source for a real release. |
| `bin/` | Linux executable `toolkit` and Windows launcher `toolkit.ps1`. Resolve the active version from the installation. Preserve arguments, current directory, UTF-8 output and process exit. |
| `active.edn` and skill index | Activate last through a validated pointer. Publish an index with stable links to that release’s installed skill folders. Print PATH and registration instructions only. |

Use owner-only installation state. Refuse unmanaged names, local edits, unexpected removals or stale plans. Repeating an intact install is a no-op. Leave the prior release usable after any failed activation. Apply section 18. Never edit shell profiles or client configuration automatically.

Test on Linux with a POSIX shell and on native Windows with PowerShell 7.3 or later. Document direct `java -jar` use as a fallback. Users need Java 21 or compatible later Java and Git for Git-aware operations. Source work adds the Clojure CLI and JDK. [45, 46]

## 21. Make the architecture enforceable

A successful Poly check once coincided with an empty deployable project in the trial. Verify actual membership and run public calls on both classpaths. Keep every gate runnable locally. [8, 9, 13, 14]

### Source layout

Use `workspace.edn`, root `deps.edn`, `build.clj`, README, AGENTS.md and CONTRIBUTING.md. Under components keep markdown, check-links and decision-log. Use `bases/cli`, `projects/toolkit`, `development/src`, `skills` and `docs/decisions`. Every brick keeps src, test, resources, deps.edn and a short README. Add nested AGENTS.md only for unique scoped rules. Convert namespace hyphens to underscores in source paths.

Declare external libraries in the using brick. Wire all four bricks as `:local/root` dependencies in the root dev alias and deployable deps.edn relative to each file. Include each test path in the test alias. Assign aliases dev and tk in workspace.edn. Keep the project an assembly. [6, 15, 20]

```sh
clojure -Srepro -M:poly info
clojure -Srepro -M:poly check :dev
clojure -Srepro -M:poly ws get:messages
clojure -Srepro -M:poly test :all :dev
clojure -Srepro -M:dev:test
```

### What blocks the build

| Gate | Mandatory check |
| --- | --- |
| Structure | Reject import cycles, private cross-brick calls, base imports, unselected bricks, drift in generated catalog or dispatch and unapproved warnings. Include a negative private-import test. |
| Code | Run clj-kondo and cljfmt in check mode over explicit component, base, development, project-test and build paths. Pin local config. A deliberate defect under a component must fail. [41, 42, 48] |
| Behavior | Require real clojure.test assertions and generated invariants using test.check. Run both classpaths, installed CLI and manual fallback tests. Preserve seeds and reduced failures. |
| Documents | Run the toolkit against its own tree. Store intentionally broken examples inside code fences or data strings and materialize them in temporary test repositories. |

When an exception is necessary, record the failing case, smallest scope, justification and review condition. Change checks, guidance and examples together.

## 22. Acceptance case for Git and links

Build this case in a disposable Git repository. The unchanged historical document is deliberately small to isolate link behavior. A real superseded ADR is tested separately in section 23.

### Construct baseline B and candidate H

The table gives the contents in order. Separate lines with LF and finish each file with LF. All paths are under docs. The last row is a file in the local working copy only.

| File | Committed B | Committed H |
| --- | --- | --- |
| `read.md` | `[old](preexisting.md)` | Keep line 1. Add `[new](draft.md)` on line 2. |
| `guide.md` | `# Topic` | `# Renamed` |
| `evidence.md` | `# Evidence` | Delete the file. |
| `superseded.md` | `[evidence](evidence.md)` and `[heading](guide.md#topic)` | Unchanged, including both lines. |
| `draft.md` | Absent | Absent. Create locally with `# Draft`. |

### Observable assertions

1. **Isolate the local warning.** In a separate control repository commit only docs/read.md with a link to draft.md. Create its target without staging it. Require one TARGET_UNTRACKED warning and exit 0. Stage the destination. Require zero warnings. Keep this control separate from B and H.
2. **Run the full working case.** Expect three errors for preexisting.md, evidence.md and the missing topic anchor plus one warning at read.md line 2. The overall exit is 1.
3. **Compare committed inputs.** Require four errors in H. Three are added and one persists. None resolve. The omitted draft is LINK_MISSING at read.md line 2. Both superseded.md uses fail. No warning about untracked files appears in committed mode.
4. **Prove attribution.** Changed paths are docs/evidence.md, docs/guide.md and docs/read.md. A diff limited to source lines misses two errors. Creating files in the runner’s working tree leaves the comparison unchanged.
5. **Repair.** Commit the draft, restore the evidence, restore the topic heading and add preexisting.md. Compare H to this new revision. Require four resolved errors, zero remaining and exit 0.

Also insert a blank line before an existing broken link, then duplicate that use. The shift alone adds no error. The duplicate adds exactly one.

## 23. Acceptance case for decision history

Use this complete file as a synthetic fixture at `docs/decisions/describe-tools-with-edn.md`. Its date and outcome are test data. Bypass no authorization in an actual repository.

~~~markdown
# Describe tools in EDN

## Decision

> **Current** · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->

Each command has an EDN descriptor.

## Context

The catalog needs data it can read without running project code.

## Options

YAML would require another parser.

## Consequences

Keep agent compatibility separate. See [evidence](../format.md#types).

## Record

```edn
{:topic "tool-descriptors" :date "2026-03-10" :outcome :accepted
 :reason "Keep tool metadata readable with the standard EDN reader."}
```
~~~

### Expected sequence

Create `docs/format.md` with `# Types`, valid settings and support files. Generate both views. The topic link resolves to the current entry. A second generation is empty. Show by ID and topic returns the same choice.

Draft a successor and reject it. Guidance stays unchanged. Draft two more successors. Accept one on the same day. The old file keeps its ID, outcome and body. Its notice points to the accepted successor. Refuse the stale sibling’s acceptance. Retire the successor through a new proposal and acceptance. Show the explicit retirement at the topic.

Remove the evidence. Both checks must report LINK_MISSING at the historical file’s line 19 with target `../format.md#types`. A change to the heading alone gives ANCHOR_MISSING. Restore or follow the reviewed archival procedure. Repeat generation and require an empty diff.

## 24. Acceptance matrix before release

Record each result as passed, failed or unavailable with the revision, operating system, tool versions, exact command and observed result. A test skipped for lack of access cannot certify that platform.

| ID | Exercise | Required result |
| --- | --- | --- |
| T01 | Empty Git history, empty project classpath, private import and cycle | Resolve bootstrap without touching owner history. Each defective graph fails a meaningful gate. |
| T02 | Duplicate descriptors, unknown options, duplicate root, EDN tags, JSON key collisions | Build or input validation rejects ambiguity. No partially updated catalog. Discovery works in an invalid target. |
| T03 | Reference forms, images, tables, code, repeated headings, header, CRLF and Unicode | Match sections 10–11. Run at least 150 generated newline and offset cases with replayable seeds. |
| T04 | Wrong case, encoded traversal, symlink, junction, UNC, ignored asset and missing Git | Same finding on both systems. No outside read or silently reduced coverage. |
| T05 | Section 22, new repository, repeated finding, absent baseline, edited working tree | Match local and CI outcomes separately. A missing required revision exits 3. |
| T06 | Section 23, cycle, fork, orphan, duplicate ID, changed topic, 1,000 records across ten topics | Reject invalid histories. Reordering valid inputs yields identical results and view bytes. |
| T07 | Typo, changed meaning, unavailable citation and owner-approved note | Compare isolates protected changes. Show historical meaning and dated disclosure. Both link checks pass after repair. |
| T08 | Missing approval, changed body, edited target, interruption between replacements | Refuse stale or unauthorized writes. Preserve edits and recover or report a blocked recovery. |
| T09 | Native install and JAR from another working directory, untrusted settings, second install | Preserve spaces, accents, CJK, empty arguments, %, ampersand and literal separator. Match exits 0–5, JSON bytes and no-op behavior. |
| T10 | Copy one skill, hide CLI and checkout, use projects with different conventions | Both workflows still explain the manual path. No migration, automatic config edits or unsupported success claim. |

Run native Linux and Windows on JDK 21. Smoke-test JDK 25 as well. If using GitHub Actions, pin explicit runner images and make trusted release jobs independent of untrusted project data. [47]

## 25. Record the approved foundations

The owner already selected the following principles for agent-toolkit. Prepare a small initial decision log during M1. Use real recording dates and cite this handoff as the source. Never attribute a pilot date, a simulated rejection or a prior proposal as an actual approval.

| Topic | Suggested permanent ID | Decision to capture |
| --- | --- | --- |
| runtime | `use-jvm-clojure` | Develop the toolkit on JVM Clojure. Keep a second runtime out of the first release. |
| workspace | `adopt-polylith` | Use standard Polylith, compose through public component interfaces and check boundaries strictly. |
| tool-descriptors | `describe-tools-with-edn` | Use EDN for toolkit data, JSON for command results and conventional skill headers for portability. |
| local-conventions | `follow-project-guidance` | Honor local rules. Adopt a toolkit convention only when the project chooses it. |
| decision-history | `retain-descriptive-records` | Keep one descriptive immutable record per choice, a stable topic and derived current and historical views. |
| historical-evidence | `maintain-historical-links` | Preserve working links in old records. Use an approved dated note for unrecoverable evidence. |
| validation-scope | `compare-submitted-links` | Warn about valid untracked destinations locally. Check committed snapshots and identify regressions from the diff in CI. |
| decision-authority | `require-owner-approval` | Only a human decides. An agent may apply an explicitly approved unchanged plan. |

### How to bootstrap without circular dependencies

Write the first records and views from the template while the generator is under development. Present the exact files for review. The foundational choices need no new design vote. Applying new files still follows the user’s file-change authority. Verify the resulting views mechanically in M4. Keep unapproved new architecture proposed.

These IDs are defaults for a new toolkit log. If an equivalent approved decision already exists, preserve its identifier and cite it. Do not copy these decisions into target repositories. The target owner decides what belongs there.

## 26. Completion criteria for the local agent

The release is complete when a person can install it, trace a finding, make a reviewed decision, and use either skill away from the development checkout.

### Public return values

| Operation | Minimum data keys inside the section 07 envelope |
| --- | --- |
| Discovery | `tools` for list and search. `tool` and `dependencies` for info. Help returns usage, options, access, examples and limitations. |
| Checks | `files`, `findings` and `coverage`. Add `details` for unverified groups and `diff` in CI. Decisions check also reports record and topic counts. |
| Decision lookup | `records` for list and search. `record` plus original text for show. Each summary includes id, topic, title, path, date, outcome, status, predecessor, successor and currentId. Use null for absent relations. |
| Compare | `changes` and `findings`. Each change includes path, category, before and after. Return both resolved baseline and candidate identifiers, using working for a live candidate. |
| Preview or apply | `planId`, `applied`, `changes` and `findings`. Use ordered create or replace actions with relative path and before and after text. Null means absent. Empty changes mean a no-op. |

### Delivery checklist

1. **Ship the workspace.** Include code, settings schemas, examples, repeatable build tasks, CI definition, developer instructions, agent guidance, two skills and the toolkit’s decision log. Keep generated views in version control.
2. **Demonstrate the workflow.** In an independent checkout show local success with a warning, CI failure for the omitted target, an approved repair, a rejected stale plan and a clean second generation. Explain the pure data flow at the REPL.
3. **Report evidence.** Supply the matrix, logs, failed cases, unverified clients or operating systems and recovery instructions. Document manual registration. Record client and model only in voluntary compatibility evidence.

> **Decision status** No additional product choice is required to begin. Treat the specified names, flags, file formats and test thresholds as implementation defaults. Escalate a concrete conflict, a consequential deviation or an actual authorization request. Do not reopen settled choices or silently change the contract.

## 27. Sources on Clojure and Markdown

1. [Clojure · Stable runtime, JVM support and transitive dependencies](https://clojure.org/releases/downloads)
2. [Clojure · Linux, Windows MSI and supported JDK versions](https://clojure.org/guides/install_clojure)
3. [Clojure CLI · Official release history and recent resolver fixes](https://clojure.org/releases/tools)
4. [clj-msi · Native Windows launcher and packaged versions](https://github.com/casselc/clj-msi/releases)
5. [Polylith · Installation, Poly JAR and Java prerequisites](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/install)
6. [Polylith · Creating a workspace in an existing Git repository](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/workspace)
7. [Polylith · Public interface namespaces and encapsulation](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/interface)
8. [Polylith · Validation messages and command exit codes](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/validations)
9. [Polylith · Test selection and inclusion of development](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/testing)
10. [Polylith · Configure inconsistent library versions as errors](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/libraries)
11. [Clojure · Immutable data and functional programming](https://clojure.org/about/functional_programming)
12. [Clojure · Values, state and identity](https://clojure.org/about/state)
13. [Clojure CLI · Reproducible CLI flags and classpath options](https://clojure.org/reference/clojure_cli)
14. [Clojure CLI · Local project references in deps.edn](https://clojure.org/reference/deps_edn)
15. [Polylith · Development classpath and interactive workflow](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/development)
16. [commonmark-java · Parsing, source positions and optional extensions](https://github.com/commonmark/commonmark-java)
17. [commonmark-java · Release notes for version 0.33.0](https://github.com/commonmark/commonmark-java/blob/main/CHANGELOG.md)
18. [CommonMark · 0.31.2 specification and reference link rules](https://spec.commonmark.org/0.31.2/#links)
19. [Clojure · REPL development and examples](https://clojure.org/guides/repl/enhancing_your_repl_workflow)
20. [Polylith · Projects and deployment artifacts](https://cljdoc.org/d/polylith/clj-poly/0.3.33/doc/project)
21. [GitHub Docs · Relative links, section IDs and heading changes](https://docs.github.com/en/get-started/writing-on-github/getting-started-with-writing-and-formatting-on-github/basic-writing-and-formatting-syntax#section-links)
22. [GitHub Markup · Postprocessing and named anchors](https://github.com/github/markup)
23. [GitHub Slugger · Independent reference implementation for comparison](https://github.com/Flet/github-slugger)
24. [Agent Skills · SKILL.md front matter and skill structure](https://agentskills.io/specification)

## 28. Sources on tooling and delivery

25. [RFC 3986 · URI components and percent decoding, section 2.4](https://www.rfc-editor.org/rfc/rfc3986#section-2.4)
26. [Java 21 · URLDecoder and form encoding of the plus sign](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/net/URLDecoder.html)
27. [Git · Tracked and untracked paths, standard exclusions](https://git-scm.com/docs/git-ls-files)
28. [Git · Precedence of ignore rules](https://git-scm.com/docs/gitignore)
29. [Java 21 · Path resolution and real paths](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/Path.html)
30. [Java 21 · File moves, atomicity and exceptions](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/Files.html)
31. [MADR · Repository layouts and alternative ADR formats](https://adr.github.io/madr/)
32. [AWS · Distinction between approval and supersession](https://docs.aws.amazon.com/prescriptive-guidance/latest/architectural-decision-records/adr-process.html)
33. [AGENTS.md · Project guidance and nested instructions](https://agents.md/)
34. [tools.cli · Version 1.4.256 and subcommand parsing](https://github.com/clojure/tools.cli/blob/master/CHANGELOG.md)
35. [Git · Comparison of two commits and changed paths](https://git-scm.com/docs/git-diff)
36. [data.json · JSON encoding and key transformation](https://cljdoc.org/d/org.clojure/data.json/2.5.2/api/clojure.data.json)
37. [clojure.edn · Default tag readers, input and EOF behavior](https://clojure.github.io/clojure/clojure.edn-api.html)
38. [Git · Inspecting a committed tree and its entries](https://git-scm.com/docs/git-ls-tree)
39. [Git · Reading committed blob contents](https://git-scm.com/docs/git-cat-file)
40. [test.check · Property testing and release coordinates](https://github.com/clojure/test.check)
41. [clj-kondo · Versioned binaries for native linting](https://github.com/clj-kondo/clj-kondo/releases)
42. [cljfmt · Formatting, explicit paths and configuration](https://github.com/weavejester/cljfmt)
43. [tools.build · Release coordinates and build library overview](https://github.com/clojure/tools.build)
44. [tools.build API · Packaging, build basis and resource collisions](https://clojure.github.io/tools.build/clojure.tools.build.api.html)
45. [Java 21 · Standard output and character encoding](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/lang/System.html)
46. [Microsoft Learn · PowerShell argument passing and legacy wrappers](https://learn.microsoft.com/en-us/powershell/module/microsoft.powershell.core/about/about_parsing?view=powershell-7.5)
47. [GitHub Actions · Native Windows and Linux test runners](https://github.com/actions/runner-images)
48. [clj-kondo · Isolating lint settings from user configuration](https://github.com/clj-kondo/clj-kondo/blob/master/doc/config.md)
