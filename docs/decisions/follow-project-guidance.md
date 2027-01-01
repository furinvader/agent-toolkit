# Follow project guidance

## Decision

> **Current** · [Current guidance](README.md#local-conventions) <!-- adr:state -->

Follow applicable project and directory rules. Adopt toolkit conventions only by explicit project choice. Stop affected writes on conflicts and keep unfamiliar decision formats intact.

## Context

An existing repository can have its own naming rules, templates and review authority. Discovery alone cannot establish consent to change them.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

Automatic migration would simplify tooling at the cost of changing published paths and bypassing local review. A manual path keeps existing workflows usable.

## Consequences

Skills must read relevant local guidance and state which checks remain unverified. Exercise a repository with another format. Revisit an adapter when independent projects share a stable convention.

## Record

```edn
{:topic "local-conventions" :date "2027-01-01" :outcome :accepted
 :reason "Local owners control their conventions and any migration."}
```
