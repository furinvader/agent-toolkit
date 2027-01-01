# Install a reviewed release

The CLI runs on Java 21 or compatible later Java. Install Git for Git-aware checks. The Linux launcher uses a POSIX shell, `sha256sum` and `cmp`. The Windows launcher requires PowerShell 7.3 or later. Building also needs a JDK, the Clojure CLI and dependency access.

## Prepare the artifact

Run these commands in a trusted, clean checkout with a real Git revision. The installer refuses an unidentified build, dirty source or an artifact that differs from its receipt. A development JAR from an unborn branch is useful for tests but cannot be installed.

```sh
clojure -Srepro -T:build check
clojure -Srepro -T:build uber
clojure -Srepro -T:install run
```

Inspect the installation root, revision, ordered file changes, SHA-256 digests and plan ID. Read the launcher and skill sources. Obtain explicit owner approval for this exact plan before applying. Keep the same JAR, checkout, inputs and user home between preview and apply. A rebuild that changes bytes needs a fresh preview and approval.

## Apply on Linux

In a POSIX shell replace the placeholder with the approved ID. The inner quotes make the ID an EDN string.

```sh
plan='PASTE_APPROVED_PLAN_ID'
clojure -Srepro -T:install run :apply true :approve "\"$plan\""
export PATH="$HOME/.agent-toolkit/bin:$PATH"
toolkit list --json
```

## Apply on Windows

Use PowerShell 7.3 or newer. After approval, pass the exact plan ID in the same shell and user home.

```powershell
$plan = 'PASTE_APPROVED_PLAN_ID'
clojure -Srepro -T:install run :apply true :approve ('"' + $plan + '"')
$env:PATH = "$HOME\.agent-toolkit\bin;$env:PATH"
toolkit.ps1 list --json
```

The PATH changes above affect only the current shell. Both launchers use the installed `active.edn` and check the release manifest and JAR before running from the caller's directory. If a launcher is unavailable, verify the revision and hashes in `active.edn` against the installed files and use Java directly. Substitute the full active revision.

```sh
java -jar "$HOME/.agent-toolkit/releases/REVISION/toolkit.jar" check-links --json
```

```powershell
java -jar "$HOME\.agent-toolkit\releases\REVISION\toolkit.jar" check-links --json
```

On Windows, prefer the PowerShell launcher for Unicode arguments. Quote a literal `'--'` when invoking a script directly from PowerShell so the script receives the separator.

```powershell
toolkit.ps1 check-links --json '--' '--Café & 中文 % guide.md'
```

On an ANSI code page, `java.exe` can replace characters outside that code page with question marks before the application starts. For a direct JAR invocation with such arguments, use the same per-argument UTF-8 transport as the launcher. Keep the path to the JAR representable on the host. The encoding preserves empty arguments and adds no secrecy.

```powershell
$jar = "$HOME\.agent-toolkit\releases\REVISION\toolkit.jar"
$values = @('check-links', '--json', '--', '--Café & 中文 % guide.md')
$encoded = @(foreach ($value in $values) {
    [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($value))
})
& java '-Dagent.toolkit.argv64=true' -jar $jar @encoded
```

## Register each skill independently

Open `~/.agent-toolkit/SKILLS.md`. Choose `review-markdown` for documentation integrity or `manage-decisions` for decision work. For a client with native skill support, register the chosen absolute folder containing `SKILL.md` in its local skill settings or copy that entire folder into its designated skill directory. Reload the client and confirm it lists the chosen name. Repeat only for skills you want. Registration and automatic selection depend on the client. A copied folder can be used without the CLI.

For a client that accepts startup instructions, replace the placeholder below with the absolute path of the installed index. Set the instruction yourself.

> Consult the local skill index at ABSOLUTE_PATH_TO_SKILLS.md when a task involves documentation links or architectural decisions. Read the matching skill's SKILL.md and the project's applicable instructions. Follow the local workflow and use the manual procedure when tools are unavailable.

Release folders retain their original paths. Review registrations after a new installation. A registration pinned to an earlier folder continues to point there. The installer leaves shell profiles and client configuration untouched.

## Ownership and recovery

The installer places immutable files in `~/.agent-toolkit/releases/REVISION/`, writes shared launchers and the index, then replaces `active.edn` last. A second intact preview reports no changes. The private root can also contain a personal `config.edn`. Unexpected names, missing files, altered permissions or edited installed bytes block installation. Keep local customizations outside managed files. On Linux use owner-only directories (0700), the executable launcher (0700) and private files (0600). On Windows the installation needs an owner-only ACL.

If interrupted, preserve the current files and the journal in `~/.agent-toolkit-state/ROOT_HASH/pending.edn`. Identify the matching journal using its paths and the SHA-256 of the canonical installation root encoded in UTF-8. Stop competing writers. Compare every listed path with its before and after digest, honoring recorded absence. Inspect intervening edits with the owner. Never overwrite them. Verify backups against their before digests.

With an explicit recovery decision, restore the complete previous state in reverse order from verified backups. Remove a newly created file only if it still has the recorded staged digest. Restore recorded permissions and check the previous pointer, launcher, manifest and JAR. Inspect any new empty directories before removing them. The next locked operation clears the corresponding journal only for a complete known state. If evidence is missing, keep the journal and request a recovery review. Preview again before applying any further change.

## Reproduce the checks

On Linux run `scripts/test-install.sh` with the build tools available. It builds a disposable Git checkout and exercises the installed launcher and JAR from a different directory. On Windows run `pwsh -NoProfile -File scripts/test-install.ps1` and `pwsh -NoProfile -File scripts/test-windows-files.ps1` after a clean build. Use a checkout path the Windows code page can represent because Java reads the test home from `JAVA_TOOL_OPTIONS`. Tests use disposable JVM homes. The filesystem script reports unavailable short names or live symbolic link privileges separately. Run `scripts/test-skills.sh` for the offline folder checks. These tests do not establish client compatibility.
