# Verification report

**Ubuntu and native Windows suites passed. Live Windows symlink creation was unavailable.** This report covers the [v0.3 handoff](../agent-toolkit-spec-v0.3.md) on 2027-01-01. The project began with the handoff alone and no Git metadata. The local `main` branch remains unborn. This is a development build. No project commit, publication, real activation or client configuration was made.

See the [final audit](evidence/final-audit.txt), [earlier Ubuntu runs](evidence/ubuntu.txt) and [earlier native Windows results](evidence/windows.txt) for commands, output excerpts and fixture revisions. Git hashes identify disposable test repositories. No fixture event is part of the project's decision history.

## Environment and inputs

| Item | Observed value |
| --- | --- |
| Ubuntu | 22.04.3 LTS under WSL2 x86-64, Git 2.34.1, Python 3.10.12 |
| Windows | Windows 11 x64 build 26300, NTFS, code page 1252, PowerShell 7.7.0, Git 2.55.0.windows.5, Python 3.12.10 |
| JVM | Temurin 21.0.13.1+2 for development, 25.0.5.1+2 for smoke tests |
| Tools | Clojure 1.12.8, CLI 1.12.8.1698 on Ubuntu and 1.12.8.1691 from the Windows MSI, Poly 0.3.33, tools.build 0.10.14, clj-kondo 2026.12.07, cljfmt 0.16.6, test.check 1.1.3 |
| Runtime libraries | CommonMark and GFM tables and strikethrough 0.33.0, tools.cli 1.4.256, data.json 2.5.2 |
| Final WSL-built JAR SHA-256, tested on both systems | `8e77a7b90e6e2942ab657eedc283b0acdf18cf3d91a9fb32252359c9fad78a08` |
| Ubuntu Poly baseline | `63715a98e7e35b64b385c2f9216d1fc889ae9216` |
| Linux installer, POSIX shell and PowerShell 7.5.4 Linux smoke | `0d21e961080c636070a5fa911ee508bb4c6ed8bb` |
| Earlier Windows-built JAR SHA-256 | `aea106bfe6106ccf3c60f67e40051eff03e18bbe01bda5c5e6a899e4cbd03fe6` |
| Earlier Windows build, Poly and installer fixture | `5e22cdfc17eda583f555f3693b8121cfe2efa43e` |

On Ubuntu run from the root with `source .tools/env` in this workspace. On Windows the test copied the WSL sources into local temporary storage outside OneDrive, unpacked the verified MSI and used isolated caches and homes. All installation exercises used disposable directories. The [contributor guide](../CONTRIBUTING.md) explains fresh setup and the checkpoint exercises. The local JAR is at `projects/toolkit/target/toolkit.jar`. Rebuilds can change its digest. An install requires a matching build receipt from a clean identified revision.

## Acceptance matrix

The final suite ran **52 tests on each platform with zero failures or errors**. Ubuntu ran 688 assertions with `clojure -Srepro -M:dev:test`. Native Windows ran 676 with `java -cp $cp clojure.main -m test-runner` using the same source, test roots and dependency JARs. The additional Ubuntu assertions exercise POSIX permissions and live symlinks.

The final WSL-built JAR ran on Ubuntu with JDK 21 and 25 and on Windows with Temurin 21. The earlier Windows run covered the native build, installer, PowerShell launcher, Git Bash skills and JDK 25. Those Windows steps were not repeated after the audit. The [workflow](../.github/workflows/verify.yml) includes Windows 2025 and Ubuntu 24.04 jobs. Their remote execution and reviewer environment have not been verified.

| ID | Ubuntu | Native Windows | Reproduce and inspect |
| --- | --- | --- | --- |
| T01 | Passed | Earlier build gates passed | `scripts/gates.sh` and `scripts/gate-tests.sh`. Poly selected four bricks in both projects, returned no messages and ran tests. Missing assembly, direct and grouped private imports, a cycle, a base import, a lint error, a format error and catalog drift all failed as expected on Ubuntu. |
| T02 | Passed | Passed | `clojure -Srepro -M:dev:test agent.toolkit.cli.core-test`. Rejected ambiguous inputs, duplicate descriptors, EDN tags, invalid settings and JSON key collisions. Discovery worked in an invalid project. |
| T03 | Passed | Passed | `clojure -Srepro -M:dev:test agent.toolkit.markdown.interface-test agent.toolkit.check-links.interface-test`. Reference definitions, nested images, tables, code, repeated headings, Unicode and front matter passed. Ran 200 generated line and UTF-16 offset trials with seed `20261231`. No reduced failure. The lifecycle suite also verifies that each path and text version is parsed at most once per invocation, including post-write checks. |
| T04 | Passed for POSIX | Partial, live symlink blocked | `clojure -Srepro -M:dev:test agent.toolkit.cli.snapshot-test agent.toolkit.check-links.interface-test` and `scripts/test-install.sh`. Checked wrong case, ignored assets, traversal, backslashes, UNC, nested Git, symlinks and missing Git. Windows refused a live junction and a committed symlink in `scripts/test-install.ps1` and `scripts/test-windows-files.ps1`. Live symlink creation returned Windows error 1314. |
| T05 | Passed | Passed | `clojure -Srepro -M:dev:test agent.toolkit.cli.snapshot-test` and `python3 scripts/acceptance.py`. Local case gave three errors and one warning. Candidate gave four errors, three added and one persisting. Repair resolved all four. An edited runner, line shifts, duplicate uses, empty history and missing revisions behaved as required. |
| T06 | Passed | Passed | `clojure -Srepro -M:dev:test agent.toolkit.decision-log.interface-test agent.toolkit.lifecycle-test`. Checked the full replacement and retirement sequence, forks, cycles, orphans, identity collisions, changed topics and 1,000 records across ten topics with identical reordered views. |
| T07 | Passed in fixtures | Passed in fixtures | `clojure -Srepro -M:dev:test agent.toolkit.lifecycle-test`. Both checks located the historical citation on line 19. Closed prose required review. A dated loss disclosure and relink restored both checks. A closed metadata rewrite failed. Review in the fixture simulates a decision and grants no real authority. |
| T08 | Passed | Passed | `clojure -Srepro -M:dev:test agent.toolkit.cli.core-test`. Refused missing approval, stale body and binary target edits, and broken incoming anchors. Faults at all four boundaries in a five-file transaction restored known bytes. Preserved competing edits and reported interrupted writes at recovery stage with exit 5. |
| T09 | Passed | Earlier run passed with launcher transport | `PATH="$PWD/.tools/powershell:$PATH" scripts/test-install.sh` on Ubuntu and `pwsh -NoProfile -File scripts/test-install.ps1` on Windows. Separate clean fixture builds, private homes, other working directories, launchers and direct JAR. UTF-8 bytes matched for exits 0–5, empty argument, separator, spaces, accents, CJK, percent and ampersand. A repeat preview was empty. Ubuntu also exercised an edited JAR, unexpected files, an invalid pointer and an injected upgrade failure after replacing the pointer. The previous release ran and the next upgrade preview matched byte for byte. Windows checked owner-only ACLs and refused an edited install with the pointer unchanged. |
| T10 | Passed for standalone folders | Earlier Git Bash run passed | `scripts/test-skills.sh`. Copied each skill alone and hid Java and toolkit. The manual review identified the renamed heading in Notes.md and the separate board-managed numbered decision convention. Both fixtures stayed unchanged. Client auto-selection is unverified. |

## Findings from the final audit

- **Approvals and recovery** now bind permissions on read inputs and exact personal settings bytes. A concurrent writer created a planned file with the same bytes during the fault test. Rollback previously deleted it. It now restores only replacements this process made, checks file identity where available, and leaves uncertain changes for recovery. POSIX staging of restricted files starts with private permissions.
- **Command handling** now keeps the command name on argument errors with intervening global options. Oversized strings and deeply nested EDN are tested. Initialization refuses a log underneath the settings file and detects the numbered architecture convention in the skill fixture.
- **Git and links** now account for symlink-disabled checkouts, case-only directory renames and submodule changes hidden by Git configuration. Redirected worktrees fail closed. Source spans preserve escaped table cells, email autolinks and multiline uses. Duplicate CI findings on a single line match in source order. The comparison script preserves a caller's existing report.
- **Decision history** now normalizes draft line endings for new files, validates the entire ownership header, rejects multiline titles produced by entity decoding and preserves the review warning for a closure even when its notice is false. CI returns explicit zero record and topic counts for two unadopted trees.
- **Architecture** now checks grouped Clojure imports as well as fully qualified references. The extra negative case failed with the expected private-import diagnostic.

## Native Windows findings

- T01 used an initial commit only in the throwaway copy. PowerShell ran the commands from `scripts/gates.sh` and replayed the original seven mutations from `scripts/gate-tests.sh` in another copy. Each failed with the expected diagnostic. Git marked loose objects read-only on NTFS, causing six errors in the first suite. Fixture cleanup now clears that attribute only on regular test objects.
- T04 and T08 uncovered a short-name alias and an ACL-only change that allowed a stale approval and lost restricted access. The writer now checks exact directory entries and includes ordered access rules and read-only state in its permission checks. Run `pwsh -NoProfile -File scripts/test-windows-files.ps1` after building. It refused an 8.3 alias, stale access changes and replacement of read-only settings. A fresh approved replacement retained protected permissions and ownership.
- T09 exposed character loss in the native Java launcher on code page 1252. The PowerShell launcher encodes each argument separately as UTF-8 bytes in Base64. For the CJK case, the direct JAR comparison used the same explicit transport. Other cases ran plain `java -jar`. The test used a Unicode working directory and an ASCII home because `JAVA_TOOL_OPTIONS` lost CJK characters in the home path. See the [direct JAR instructions](install.md) for limitations and an example.

## Five delivery checkpoints

| Stage | Files and design choice | Observed check |
| --- | --- | --- |
| M1 | [Workspace](../workspace.edn), [root aliases](../deps.edn), [assembly](../projects/toolkit/deps.edn), [development examples](../development/src/dev.clj), [foundation log](decisions/README.md). Scaffolding ran against a separate baseline to preserve owner history. | Direct Poly inspection failed on the unborn branch. The disposable baseline and negative tests in T01 passed. |
| M2 | [Markdown](../components/markdown/README.md). Java source spans become immutable document facts. | T03 passed with seed recorded above. |
| M3 | [Link checker](../components/check-links/README.md), [CLI](../bases/cli/README.md), [build](../build.clj). Each commit supplies its own settings, sources and targets. | `clojure -Srepro -T:build uber` and T05 passed. Independent JAR exercise demonstrated a tracked source with an untracked target, committed failure and committed repair. |
| M4 | [Decision model](../components/decision-log/README.md), [transaction writer](../bases/cli/src/agent/toolkit/cli/transaction.clj), [history](decisions/history.md). Accepted predecessor edges determine current guidance. | T06–T08 passed. Eight foundation records and eight topics verified across twelve files. A second generation had zero changes. |
| M5 | [Installer](../install.clj), [launchers](install.md), [review-markdown](../skills/review-markdown/SKILL.md), [manage-decisions](../skills/manage-decisions/SKILL.md). Activation writes the verified pointer last. | T09 and T10 passed within their stated coverage. Both JDKs passed local checks of 26 Markdown documents. The 48 external references and one Git boundary were reported as unchecked. |

## Issues found and limits

During development, a fresh init tried to enumerate an absent proposed directory, a launcher disagreed with the rendered activation pointer, and ignored guides could enter source selection. The fixes were retested. A new incoming-link test initially expected an absent path becoming a missing anchor to count as unchanged. The corrected test asserts that a new diagnostic blocks the write.

A first-import comparison of the fixture correctly reported eight `REVIEW_REQUIRED` warnings for first-seen closed records. Require owners on the protected decision review environment before relying on that workflow. See [recovery instructions](recovery.md) for a failed or interrupted write. The Windows test ran the unpacked CLI. Machine MSI registration, live Windows symlink handling, a Windows installation path outside the local code page and automatic agent selection remain unverified. No client, model or external publication was exercised.
