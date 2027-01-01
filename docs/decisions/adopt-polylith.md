# Adopt Polylith

## Decision

> **Current** · [Current guidance](README.md#workspace) <!-- adr:state -->

Use standard Polylith with public component interfaces. Keep system effects in the CLI base, the deployable project an assembly and the domain components pure. Enforce those boundaries in checks.

## Context

The checker and the decision log both need the Markdown model. Private imports could let one caller depend on parser details that another caller cannot use.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

A single source tree would shorten setup. Bricks make the dependency graph inspectable and let both the development and deployable classpaths exercise the same interfaces.

## Consequences

Maintain brick dependencies and test paths. Run Poly checks, test both classpaths and confirm a deliberate private import fails. Revisit the boundaries if a new shared responsibility cannot fit them.

## Record

```edn
{:topic "workspace" :date "2027-01-01" :outcome :accepted
 :reason "Public interfaces make dependency boundaries visible and testable."}
```
