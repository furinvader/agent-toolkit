# Retain descriptive records

## Decision

> **Current** · [Current guidance](README.md#decision-history) <!-- adr:state -->

Keep one descriptive permanent file per choice, with a stable topic for the question. Derive current guidance, chronological history and record notices from outcomes and accepted predecessor edges.

## Context

Readers need the latest obligation and the reasons that applied when earlier work was done. Rewriting the old answer erases the distinction.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

A single mutable guidance page is easier to edit. Permanent records preserve citations and let proposals coexist with the current answer.

## Consequences

Keep the log flat and regenerate both views after changes. Test replacements, retirements and a second empty generation. Revisit topic boundaries if one choice splits into independent obligations.

## Record

```edn
{:topic "decision-history" :date "2027-01-01" :outcome :accepted
 :reason "Permanent records preserve rationale while stable topics lead to current guidance."}
```
