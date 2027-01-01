# Describe tools with EDN

## Decision

> **Current** · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->

Store toolkit descriptors and settings as closed EDN data. Return JSON for machine consumers and keep conventional YAML headers in portable skills.

## Context

Discovery needs to identify packaged commands and their permissions without evaluating code from a target project. Skill clients also need familiar metadata.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

Executable registrations could combine declarations with behavior. Data permits validation before dispatch and separates client discovery from implementation.

## Consequences

Maintain schema checks, generated bindings and examples together. Test duplicate keys, unknown fields, tags and stable JSON output. Revisit the formats if consumers cannot reliably read them.

## Record

```edn
{:topic "tool-descriptors" :date "2027-01-01" :outcome :accepted
 :reason "Closed data contracts support validation and portable discovery."}
```
