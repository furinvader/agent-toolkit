# Review and recovery

## Write protocol

A preview validates the overlaid log, its generated notices, all managed links and incoming references. Unrelated existing findings are listed separately. It writes no project files. Each approval binds the root, build, operation, arguments, input inventory, settings, body, permissions, targets and ordered changes. A different preview needs its own approval. On Windows, compare the owner, ordered access rules and read-only state. A permission change invalidates the plan. A read-only file blocks replacement even with a fresh approval.

At apply time the toolkit locks per canonical root, repeats validation, stages replacements beside their destinations and journals prior and proposed file digests. A single atomic move protects one replacement. Multiple moves can be interrupted. After the last move the toolkit reads the result again. On a failure it attempts reverse restoration only for files it moved. The bytes, owner, permissions and filesystem identity where available must still match. Another writer may have created an identical file at a later destination. Leave that file in place and review the conflict.

## After a failure

1. Stop other writers and preserve the error envelope. `PLAN_STALE` means inspect a new preview and seek approval. For `RECOVERY_REQUIRED` keep the exact paths, completed actions and recovery stage. Do not retry a write while the state is uncertain.
2. Locate `~/.agent-toolkit-state/ROOT_HASH/pending.edn` in the same JVM home. The directory key is lowercase SHA-256 of the UTF-8 canonical root string with no trailing newline. On Linux, from that root, run `printf %s "$(pwd -P)" | sha256sum`. For installation use the canonical installation directory. Inspect only the corresponding owner-private directory.
3. Save a separate copy of the journal, available backups, staged files and any intervening edits. Read `:entries` in order. Each entry gives the relative destination, sibling stage, prior digest or nil for absence, proposed digest, backup name, expected owner and file permissions. Compare SHA-256 bytes, including newlines. Verify prior bytes in the named backup against `:before` before using it. Missing verified backups require manual investigation.
4. Present the exact recovery diff and obtain an explicit owner decision. For restoration, work in reverse order. Leave unchanged original files alone. Restore a backup only if the destination still matches the reviewed replacement. For a formerly absent file, remove only that exact replacement. Preserve a competing editor's version and resolve the conflict with them. Recheck every digest and permission. Never use a bulk checkout, clean or reset.
5. Inspect listed staged paths and `:directories`. With approval remove only verified toolkit stages and newly created empty directories that the owner confirms belong to this operation. Preserve unknown files. A complete intended result may be retained after verification and owner review. Keep the journal and backups until every destination matches one complete known state.
6. Rerun both checks. Preview again. The next locked operation verifies a complete state before clearing its own journal. No read-only check performs repairs. If there is a mismatch or an uncertain permission, preserve the evidence and keep writes blocked.

## Historical citations

Look for the original material in moves, preserved copies and Git history. Prefer a durable local citation to the same evidence. For an irrecoverable source, prepare `docs/adr-evidence/ID-DATE.md` outside the log. Record the original destination as inline code, its claim, known context, search attempts, provenance, uncertainty and review date. Label it clearly as a loss disclosure.

Present the complete note and proposed relink together. After explicit owner approval, recheck every input, apply only the approved patch, compare against the trusted revision and run both checks. A loss disclosure cannot prove the original claim. For a factual correction keep the original belief and append a dated clarification in Consequences. If scope, rationale or meaning changes, propose a successor.
