# Configuration contracts

Use UTF-8 and exactly one EDN map. No tags, metadata, discard forms, symbols, duplicate keys, unknown fields or trailing forms are allowed. The [reader](../bases/cli/src/agent/toolkit/cli/schema.clj) and [descriptor checks](../bases/cli/src/agent/toolkit/cli/catalog.clj) are executable schemas.

## Project and personal settings

A project may keep `.agent-toolkit.edn` in its root. Only `:schema` is required. This example adopts a log explicitly.

```edn
{:schema 1
 :context {:guides ["README.md" "docs/"]}
 :decisions {:format :toolkit-v1 :dir "docs/decisions"}}
```

| Field | Contract |
| --- | --- |
| `:schema` | Integer 1 |
| `:context` | A map containing only `:guides`, a vector of nonblank relative path strings |
| `:decisions` | A map containing a keyword `:format` and a relative directory string `:dir`. This release manages `:toolkit-v1`. Omission leaves decisions unmanaged. |

Paths use forward slashes and stay within the project, without dot segments, drive prefixes or linked boundaries. The decision directory cannot occupy or descend from the root settings file. Initialization stops for an existing decision convention, including numbered Markdown records under `architecture/`. Guide paths describe context for agents. They do not narrow file scans. Personal settings at `~/.agent-toolkit/config.edn` accept only schema and context. Each supplied list replaces the preceding list in built-in, personal and project order. Built-ins are the two paths shown above. Committed checks ignore personal settings. No setting loads code or grants authority.

## Packaged descriptors

Each [check-links descriptor](../components/check-links/resources/check-links/tool.edn) and [decisions descriptor](../components/decision-log/resources/decision-log/tool.edn) supplies these fields.

| Field | Contract |
| --- | --- |
| `:schema`, `:version` | Integer 1 and three decimal segments separated by dots |
| `:component`, `:command` | Selected internal component and unique public command |
| `:tags`, `:description` | A vector of distinct lowercase identifiers and a nonblank string up to 240 characters |
| `:operations` | A map from supported verb strings to exactly `:access`, Boolean `:preview` and a vector of working string `:examples` |

Identifiers begin with a lowercase ASCII letter, then use lowercase letters or digits and single internal hyphens, up to 64 characters. Support names, reserved headings and Windows device names are unavailable. Discovery names are reserved. Each write requires preview capability. Read access is `:read-project`. Generate uses `:write-generated`, accept and reject use `:change-outcome`, and all other mutations use `:write-draft`.

The [catalog](../bases/cli/resources/agent-toolkit/catalog.edn) includes explicit dispatch bindings. Rebuild only from a trusted checkout. Target repositories cannot supply tools.
