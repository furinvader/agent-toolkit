# Use JVM Clojure

## Decision

> **Current** · [Current guidance](README.md#runtime) <!-- adr:state -->

Build the first release as one JVM Clojure application. Use one runtime for local checks, decision workflows and the installed command.

## Context

People and agents need the same results on Linux and Windows without a service. The parser and command entry point must run from a packaged application.

The owner selected this principle in [the implementation handoff](../../agent-toolkit-spec-v0.3.md#25-record-the-approved-foundations).

## Options

A second runtime could reduce startup cost for some commands. Sharing the parser, filesystem rules and test suite across every invocation matters more for this release.

## Consequences

Users need Java 21 or compatible later Java. Exercise the JAR outside the checkout on both platforms. Revisit runtime choice if measured startup latency blocks a supported workflow.

## Record

```edn
{:topic "runtime" :date "2027-01-01" :outcome :accepted
 :reason "One JVM application keeps the parser and command behavior consistent."}
```
