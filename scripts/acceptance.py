"""Black-box verification. Every write and commit is confined to a disposable Git repository."""
from pathlib import Path
import hashlib
import json
import os
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
JAR = ROOT / "projects/toolkit/target/toolkit.jar"
SCRATCH = ROOT / ".tools/tmp"


def package():
    with zipfile.ZipFile(JAR) as z:
        names = z.namelist()
        assert len(names) == len(set(names))
        assert set(p for p in names if p.endswith("tool.edn")) == {"check-links/tool.edn", "decision-log/tool.edn"}
        assert "META-INF/LICENSE.txt" in names and "module-info.class" not in names
        assert b"Main-Class: agent.toolkit.cli.core" in z.read("META-INF/MANIFEST.MF")
        assert z.read("agent-toolkit/catalog.edn") == (ROOT / "bases/cli/resources/agent-toolkit/catalog.edn").read_bytes()
        assert not any(p.startswith(("polylith/", "clojure/tools/build", "clojure/test/check", ".git/"))
                       or p.endswith(("config.edn", ".agent-toolkit.edn", "SKILL.md")) for p in names)
    print("JAR resources and manifest passed", hashlib.sha256(JAR.read_bytes()).hexdigest())


def invoke(root, expected, *args):
    run = subprocess.run(["java", "-jar", str(JAR), "--json", *args], cwd=root,
                         stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    assert run.returncode == expected, (args, run.returncode, run.stdout, run.stderr)
    assert run.stdout.count(b"\n") == 1 and run.stdout.endswith(b"\n") and b"\r" not in run.stdout
    report = json.loads(run.stdout.decode("utf8"))
    assert set(report) == {"command", "tool", "data", "error", "status", "schema"}
    assert report["schema"] == 1 and report["status"] == ("ok", "findings", "error")[min(expected, 2)]
    assert (report["error"] is None) == (expected < 2)
    assert (report["data"] is None) == (expected > 1)
    return report["error"] or report["data"]


def exercise(project):
    def git(*args):
        return subprocess.check_output(["git", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                                        "-c", "commit.gpgsign=false", "-c", "core.hooksPath=disabled",
                                        *args], cwd=project, text=True).strip()

    def commit():
        git("add", "--all")
        git("commit", "-qm", "test fixture")
        return git("rev-parse", "HEAD")

    def cli(expected, *args):
        return invoke(project, expected, *args)

    git("init", "-q")
    (project / "read.md").write_bytes(b"# Read\n")
    base = commit()
    (project / "read.md").write_bytes(b"# Read\n\n[guide](draft.md)\n")
    head = commit()
    (project / "draft.md").write_bytes(b"# Guide\n")
    local = cli(0, "check-links")
    assert [f["code"] for f in local["findings"]] == ["TARGET_UNTRACKED"]
    ci = cli(1, "check-links", "--ci", "--base", base, "--head", head)
    assert ci["diff"]["added"] == 1 and ci["diff"]["changedPaths"] == ["read.md"]
    assert ci["findings"][0]["code"] == "LINK_MISSING"
    fixed = commit()
    close = cli(0, "check-links", "--ci", "--base", head, "--head", fixed)
    assert close["diff"]["resolved"] == 1
    unmanaged = cli(0, "decisions", "check", "--ci", "--base", head, "--head", fixed)
    assert unmanaged["records"] == unmanaged["topics"] == 0
    assert unmanaged["files"] == close["files"] and unmanaged["diff"] == close["diff"]
    print("Unadopted CI check reported zero records and topics and kept the link diff")
    if os.name == "posix":
        def ci_base(revision, before, forced=False, event="push", cwd=project):
            env = dict(os.environ, EVENT=event, BEFORE=before, FORCED=str(forced).lower())
            return subprocess.check_output([str(ROOT / "scripts/ci-base.sh"), revision],
                                           cwd=cwd, env=env, text=True).strip()

        missing = "f" * len(base)
        assert ci_base(base, missing) == missing
        assert ci_base(base, missing, forced=True) == "empty"
        for width in (40, 64):
            assert ci_base(fixed, "0" * width) == "empty"
        assert ci_base(fixed, base) == base  # A multi-commit push starts before HEAD^1.
        assert ci_base(fixed, missing, forced=True) == missing
        assert cli(3, "check-links", "--ci", "--base", missing, "--head", fixed)["code"] == "GIT_UNAVAILABLE"
        merge = git("commit-tree", "HEAD^{tree}", "-p", base, "-p", fixed, "-m", "test merge")
        assert ci_base(merge, "", event="pull_request") == base
        with tempfile.TemporaryDirectory(dir=SCRATCH) as shallow:
            git("clone", "-q", "--no-local", "--depth=1", ".", shallow)
            assert ci_base(fixed, missing, forced=True, cwd=shallow) == missing
        print("CI baselines passed for first imports, pushes, missing history, shallow clones and PR merges")

        # A caller's existing report belongs to the project. CI must only read.
        report = project / ".tools/changes.json"
        report.parent.mkdir()
        report.write_bytes(b"existing report")
        output = subprocess.check_output(
            [str(ROOT / "scripts/compare.sh"), head, fixed], cwd=project,
            env={**os.environ, "TOOLKIT_JAR": str(JAR), "GITHUB_OUTPUT": ""})
        assert b"Owner review required false" in output
        assert report.read_bytes() == b"existing report"
        print("Read-only comparison preserved the caller's report")
    print("Working warning, committed omission and committed repair passed", base, head, fixed)

    def simulate_review(*op):
        plan = cli(0, "decisions", *op)
        assert not plan["applied"] and plan["changes"]
        done = cli(0, "decisions", *op, "--apply", "--approve", plan["planId"])
        assert done["applied"] and done["changes"] == plan["changes"]

    simulate_review("init")
    body = project / "choice.txt"
    template = (project / "docs/decisions/template.md").read_text(encoding="utf8")
    body.write_bytes((template + "\n[guide](../../draft.md#guide)\n").encode())
    new = ("new", "choose-guide", "--date", "2027-01-01", "--topic", "writing", "--body", "choice.txt")
    prior = cli(0, "decisions", *new)
    (project / "draft.md").write_bytes(b"# Guide\n\nCorrected.\n")
    assert cli(4, "decisions", *new, "--apply", "--approve", prior["planId"])["code"] == "PLAN_STALE"
    simulate_review(*new)
    simulate_review("accept", "choose-guide", "--date", "2027-01-01", "--reason", "Shared reference")
    assert cli(0, "decisions", "generate")["changes"] == []
    assert cli(0, "decisions", "check")["records"] == 1
    assert cli(0, "check-links")["findings"] == []
    print("Preview, stale target refusal, fresh approval, closure and no-op generation passed")


if __name__ == "__main__":
    package()
    SCRATCH.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=SCRATCH, prefix="review & café ") as path:
        exercise(Path(path))
