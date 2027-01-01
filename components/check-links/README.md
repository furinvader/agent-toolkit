# Check links

`agent.toolkit.check-links.interface/analyze` takes a snapshot and source paths. Paths are project-relative and use forward slashes. Entries describe files, directories or unsafe boundaries with optional tracking state. The CLI supplies the selected UTF-8 text and owns all I/O.

```clojure
(require '[agent.toolkit.check-links.interface :as links])
(def before {:entries {"read.md" {:kind :file :text "[guide](guide.md#topic)"}
                       "guide.md" {:kind :file :text "# Topic"}}})
(def after (assoc-in before [:entries "guide.md" :text] "# Renamed"))
(defn issues [snap] (:findings (links/analyze snap ["read.md"])))
(links/diff (issues before) (issues after))
; {:added 1, :persisting 0, :resolved 0}
```

The failing use remains at line 1 in the unchanged source. This is why CI analyzes both complete committed trees. Matching uses the code, source, kind and resolved destination. `regressions` consumes matching occurrences in source order before returning additional errors.

`:targets` lists normalized destinations. The CLI probes `:needed` once for ignored or missing entries and loads Markdown text only when `:heading-targets` requires it. Pass the first result's `:documents` back on the augmented snapshot to reuse unchanged versions. Missing entries in that result remain errors. No target is fetched. Coverage reports external uses, unsupported fragments or heading IDs, and excluded project boundaries.

Run `clojure -Srepro -M:dev:test agent.toolkit.check-links.interface-test` at the workspace root.
