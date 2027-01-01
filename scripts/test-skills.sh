#!/bin/sh
# T10 exercises the portability boundary. Client auto-selection is a separate manual check.
set -eu
cd "$(dirname "$0")/.."
mkdir -p .tools/tmp
scratch=$(mktemp -d "$PWD/.tools/tmp/skills.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
trap 'exit 1' HUP INT TERM

require_text() {
    case "$text" in
        *"$1"*) ;;
        *) printf >&2 'Missing %s in %s\n' "$1" "$name"; exit 1 ;;
    esac
}

for name in review-markdown manage-decisions; do
    fixture="$scratch/$name"
    mkdir -p "$fixture/bin" "$fixture/home" "$fixture/project"
    cp -R "skills/$name" "$fixture/"
    printf 'Read the scoped instructions before editing.\n' > "$fixture/project/README.md"
    case "$name" in
        review-markdown)
            printf 'Point to exact heading IDs. Review only. Do not repair.\n' > "$fixture/project/AGENTS.md"
            printf '# Guide\n\n[Topic](Notes.md#topic)\n[External](https://example.invalid/)\n' > "$fixture/project/Guide.md"
            printf '# Renamed\n' > "$fixture/project/Notes.md"
            ;;
        manage-decisions)
            mkdir "$fixture/project/architecture"
            printf 'Use numbered records under architecture. Only the board can accept.\n' > "$fixture/project/AGENTS.md"
            printf '# Current choices\n\n[Queue](0007-queue.md)\n' > "$fixture/project/architecture/index.md"
            printf '# Queue\n\nStatus - accepted by board\n\nUse one queue.\n' > "$fixture/project/architecture/0007-queue.md"
            ;;
    esac
    cp -R "$fixture/project" "$fixture/before"
    (
        cd "$fixture/project"
        unset OLDPWD CDPATH CLASSPATH JAVA_HOME TOOLKIT_ROOT
        HOME="$fixture/home"
        PATH="$fixture/bin"
        export PATH HOME
        for executable in toolkit java; do
            if command -v "$executable" >/dev/null 2>&1; then exit 1; fi
        done
        # This reader has no checkout-relative resource, client or executable.
        {
            read -r start && read -r id && read -r description && read -r end
            test "$start" = '---' && test "$end" = '---'
            test "$id" = "name: $name"
            case "$description" in 'description: '?*) ;; *) exit 1 ;; esac
            text="$description"
            while IFS= read -r line; do text="$text
$line"; done
        } < "../$name/SKILL.md"
        require_text "Skip "
        require_text "AGENTS.md"
        require_text "README"
        require_text "local conventions"
        require_text "## Manual procedure"
        require_text "unverified"
        require_text "Defer changes"
        case "$text" in
            *'../'*|*'://'*|*'/home/'*|*']('*|*'.agent-toolkit/bin'*) exit 1 ;;
        esac
        IFS= read -r rules < AGENTS.md
        case "$name" in
            review-markdown)
                require_text 'toolkit help check-links'
                require_text 'usage line'
                require_text 'external'
                require_text 'errors, warnings and unchecked coverage'
                IFS= read -r title < Notes.md
                printf '%s with CLI hidden. %s Found %s in Notes.md\n' "$name" "$rules" "$title"
                ;;
            manage-decisions)
                require_text 'toolkit help decisions'
                require_text 'unsupported lifecycle validation'
                require_text 'Never convert'
                require_text 'explicit owner approval'
                require_text 'fresh preview and approval'
                IFS= read -r title < architecture/0007-queue.md
                printf '%s with CLI hidden. %s Found %s in the numbered record\n' "$name" "$rules" "$title"
                ;;
        esac
    )
    diff -ru "$fixture/before" "$fixture/project"
done
printf 'Portable skill checks passed. No agent client was exercised.\n'
