# Compare submitted links

## Decision

> **Current** · [Current guidance](README.md#validation-scope) <!-- adr:state -->

Warn locally when a tracked Markdown source links to a valid untracked destination. In CI check both committed snapshots, use the path diff for attribution and block every candidate error.

## Context

A local file can make a link work while remaining absent from the submitted change. Deleting evidence or renaming a heading can also break an unchanged source.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

Checking only modified Markdown is faster but misses inbound uses. Inspecting the committed trees separates actual submissions from files on the runner.

## Consequences

CI needs exact revisions and available Git objects. Test omitted files, changed anchors and unchanged historical sources in a disposable repository. Revisit performance if full scans become costly.

## Record

```edn
{:topic "validation-scope" :date "2027-01-01" :outcome :accepted
 :reason "Committed snapshots expose missing submissions and regressions in unchanged sources."}
```
