# Require owner approval

## Decision

> **Current** · [Current guidance](README.md#decision-authority) <!-- adr:state -->

Only a human decides. An agent may apply exactly the plan the owner explicitly approved while its inputs remain current. Any relevant change requires a fresh preview and approval.

## Context

Files, settings and evidence can change between review and application. A broad instruction cannot identify the exact outcome or bytes the owner reviewed.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

Reusing approval for a similar operation would shorten the workflow but could apply different content. Binding the reviewed plan to its inputs exposes stale changes.

## Consequences

Review complete diffs and retain explicit authorization. Test refusal after editing a draft or target. A digest alone cannot authenticate a person. Revisit controls if stronger local approval requirements apply.

## Record

```edn
{:topic "decision-authority" :date "2027-01-01" :outcome :accepted
 :reason "The owner retains authority over each exact change."}
```
