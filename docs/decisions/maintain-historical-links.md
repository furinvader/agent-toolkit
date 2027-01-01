# Maintain historical links

## Decision

> **Current** · [Current guidance](README.md#historical-evidence) <!-- adr:state -->

Check local links in every published record, including superseded and rejected records. Restore missing evidence when possible. For an irrecoverable citation, seek explicit approval for a dated note and the exact relink.

## Context

Historical claims depend on the evidence available when the decision was made. A lost source can otherwise leave readers unable to assess that claim.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

Exempting old records reduces maintenance but hides gaps. A dated disclosure keeps the loss visible without inventing evidence.

## Consequences

Document the old destination, claim, provenance, recovery attempts, uncertainty and review date. Compare the repair and run both checks. Revisit a loss note when an authentic source becomes available.

## Record

```edn
{:topic "historical-evidence" :date "2027-01-01" :outcome :accepted
 :reason "Readers need working citations or an honest account of unavailable evidence."}
```
