# Markdown

`agent.toolkit.markdown.interface/parse` converts one source version into immutable document data. Only the parser adapter sees commonmark-java objects. A per-parse observer remembers the reference definition selected by CommonMark and the original spelling, including escapes. Resolution uses the parser's decoded destination.

In the development REPL, inspect a repeated heading, a reference use and its definition.

```clojure
(require '[agent.toolkit.markdown.interface :as md])
(def page (md/parse {:path "intro.md" :profile :github-local
                     :text "# A\n# A\n[see][target]\n\n[target]: #a-1\n"}))
(mapv :id (:headings page)) ; ["a" "a-1"]
((juxt :line :destination (comp :line :definition)) (first (:links page)))
; [3 "#a-1" 5]
```

Source lines and columns start at one. Each span uses a zero-based UTF-16 offset and length in the original text. A section extends to the next heading of equal or higher rank. Its body retains line endings. A heading without a usable local ID has a nil ID. The checker counts those in unsupported coverage. Raw HTML is recorded for decision validation but does not supply links or custom anchors.

Run `clojure -Srepro -M:dev:test agent.toolkit.markdown.interface-test` at the workspace root. The generated offset property runs 200 examples with seed 20261231. Failures report the seed and reduced input.
