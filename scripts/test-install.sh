#!/bin/sh
# Linux T09. Build from a committed, disposable copy. No user activation.
set -eu
cd "$(dirname "$0")/.."
mkdir -p .tools/tmp
scratch=$(mktemp -d "$PWD/.tools/tmp/install.XXXXXX")
trap 'rm -rf -- "$scratch"' EXIT
trap 'exit 1' HUP INT TERM
src=$scratch/checkout
home="$scratch/private home ü & 中"
project="$scratch/test project & 中"
mkdir -p "$src" "$project" "$home"
tar --exclude=target --exclude=.cpcache -cf - .gitignore deps.edn build.clj install.clj NOTICES.txt bases components projects skills launchers | tar -xf - -C "$src"
cd "$src"
git init -q
git add -A
git -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false -c core.hooksPath=none commit -qm fixture
rev=$(git rev-parse HEAD)
clojure -Srepro -T:build uber
sourcejar=$src/projects/toolkit/target/toolkit.jar
export JAVA_TOOL_OPTIONS="${JAVA_TOOL_OPTIONS:-} -Duser.home=\"$home\""
install="$home/.agent-toolkit"
launcher="$install/bin/toolkit"
release="$install/releases/$rev"
run_install() {
    clojure -Srepro -T:install run "$@"
}
must_refuse() {
    if run_install "$@" > "$scratch/denied.log" 2>&1; then
        printf >&2 'Unsafe install accepted\n'
        exit 1
    fi
}

run_install > "$scratch/plan"
cat "$scratch/plan"
grep -Fxq "Installation root $install" "$scratch/plan"
test ! -e "$install"
id=$(awk '/^Plan ID / {print $3}' "$scratch/plan")
test "${#id}" = 64
must_refuse :apply true :approve '"0000000000000000000000000000000000000000000000000000000000000000"'
test ! -e "$install"
run_install :apply true :approve "\"$id\""
test -x "$launcher"
test -s "$install/bin/toolkit.ps1"
test -s "$install/SKILLS.md"
cmp "$sourcejar" "$release/toolkit.jar"
grep -Fq "$release/skills/manage-decisions" "$install/SKILLS.md"
grep -Fq "$release/skills/review-markdown" "$install/SKILLS.md"
run_install > "$scratch/second"
grep -Fxq 'No changes.' "$scratch/second"
cp "$install/active.edn" "$scratch/active"
printf '\n' >> "$sourcejar"
must_refuse :apply true :approve "\"$id\""
cp "$release/toolkit.jar" "$sourcejar"
touch "$install/bin/unmanaged"
must_refuse
rm "$install/bin/unmanaged"
# Try an upgrade in the disposable repository. Inject a failure immediately
# after the final pointer move and prove the prior release is still usable.
printf '\nDisposable upgrade fixture.\n' >> NOTICES.txt
git add -- NOTICES.txt
git -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgsign=false -c core.hooksPath=none commit -qm upgrade
upgrade=$(git rev-parse HEAD)
clojure -Srepro -T:build uber
run_install > "$scratch/upgrade"
grep -Fxq "Installation root $install" "$scratch/upgrade"
upgrade_plan=$(awk '/^Plan ID / {print $3}' "$scratch/upgrade")
test "$rev" != "$upgrade"
test "X$upgrade_plan" != "X$id"
FIXTURE_PLAN="$upgrade_plan" clojure -Srepro -Sdeps '{:paths ["."]}' -M:install -e '
(require (quote [install :as installer]) (quote [agent.toolkit.cli.transaction :as tx]))
(let [transact tx/transact!
      crash (fn [path]
              (when (= path "active.edn")
                (throw (ex-info "Simulated interruption after activation" {:exit 5 :code "FIXTURE_FAULT"}))))
      observed (try
                 (with-redefs [tx/transact! (fn [root dir changes verify]
                                              (transact root dir changes verify crash))]
                   (installer/run {:apply true :approve (System/getenv "FIXTURE_PLAN")}))
                 (catch clojure.lang.ExceptionInfo e (:code (ex-data e))))]
  (assert (= "FIXTURE_FAULT" observed) (str "Unexpected upgrade result " observed)))'
cmp "$scratch/active" "$install/active.edn"
test ! -e "$install/releases/$upgrade"
run_install > "$scratch/after-fault"
cmp "$scratch/upgrade" "$scratch/after-fault"
"$launcher" list --json > "$scratch/after-fault.json"
printf 'Upgrade %s failed after pointer replacement. Prior release and preview restored.\n' "$upgrade"
printf '\n' >> "$install/SKILLS.md"
must_refuse
cmp "$scratch/active" "$install/active.edn"

cd "$project"
git init -q
printf '# Café\n' > './--Café & 中文 % guide.md'
printf '[wrong](missing.md)\n' > broken.md
printf '\377' > invalid.md
compare() {
    expected=$1
    shift
    a=0
    b=0
    "$launcher" "$@" > "$scratch/script.json" || a=$?
    java -jar "$release/toolkit.jar" "$@" > "$scratch/jar.json" || b=$?
    if [ "$a" != "$expected" ] || [ "$b" != "$expected" ]; then
        cat "$scratch/script.json" "$scratch/jar.json" >&2
        printf >&2 'Expected %s. Script %s. JAR %s.\n' "$expected" "$a" "$b"
        exit 1
    fi
    cmp "$scratch/script.json" "$scratch/jar.json"
    if command -v pwsh >/dev/null 2>&1; then
        ps=0
        pwsh -NoLogo -NoProfile -NonInteractive -File "$install/bin/toolkit.ps1" "$@" > "$scratch/ps.json" || ps=$?
        if [ "$ps" != "$expected" ]; then
            cat "$scratch/ps.json" >&2
            printf >&2 'PowerShell on Linux returned %s instead of %s.\n' "$ps" "$expected"
            exit 1
        fi
        cmp "$scratch/ps.json" "$scratch/jar.json"
        printf 'PowerShell on Linux also matched, exit %s.\n' "$ps"
    fi
    python3 -c 'import json,sys; b=open(sys.argv[1],"rb").read(); assert b[-1:]==b"\n" and b.count(b"\n")==1; assert set(json.loads(b.decode("utf8")))==set("schema command tool status data error".split())' "$scratch/jar.json"
    printf 'Matching UTF-8 JSON, exit %s. %s\n' "$expected" "$*"
}
compare 0 check-links --json -- '--Café & 中文 % guide.md'
compare 1 check-links --json broken.md
compare 2 search --json ''
compare 3 check-links --json --ci --base empty --head 0000000000000000000000000000000000000000
compare 4 decisions init --json --apply
compare 5 check-links --json invalid.md
printf '{:schema 1 :untrusted #inst "2020-01-01"}\n' > .agent-toolkit.edn
compare 0 list --json
compare 2 check-links --json broken.md
rm .agent-toolkit.edn
no_git=0
java_path=$(command -v java)
PATH="$scratch/absent" "$java_path" -jar "$release/toolkit.jar" check-links --json broken.md > "$scratch/no-git.json" || no_git=$?
test "$no_git" = 3
printf '\n' >> "$install/active.edn"
bad_pointer=0
"$launcher" list --json > "$scratch/bad-pointer.out" 2>&1 || bad_pointer=$?
test "$bad_pointer" = 4
printf 'T09 Linux installation and launch checks passed.\n'
