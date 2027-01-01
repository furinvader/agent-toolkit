# Decision log

Call `agent.toolkit.decision-log.interface` with immutable snapshot data. The [Markdown adapter](../markdown/README.md) supplies section ranges. [Link analysis](../check-links/README.md) checks every managed document, including old records, both indexes, the guide and the template.

* `analyze` returns the graph, generated text keyed by path, coverage and findings. Keep its document cache when supplying missing targets. Structural findings are separate so a reader can still inspect an old choice with a broken citation.
* `lookup` returns summaries or the original text. A stale notice or index blocks lookup until the owner reviews generation.
* `plan` proposes file actions and preconditions. The CLI adds project settings, rechecks links on the prospective tree, verifies approval and performs the writes.
* `compare-logs` compares two analyses. A missing endpoint means the project has no adopted log there. A reviewer determines whether a closed prose edit preserves meaning.

Try this in a development REPL. The proposals live only in memory.

```clojure
(require '[agent.toolkit.decision-log.interface :as log])
(def initial (log/analyze {:entries {}} "docs/decisions"))
(def adoption (log/plan initial "init" {} nil))
(mapv :path (:changes adoption))
(defn overlay [entries plan]
  (reduce (fn [m {:keys [path after]}]
            (assoc m path {:kind :file :text after}))
          entries (:changes plan)))
(def files (overlay {} adoption))
(def log-state (log/analyze {:entries files} "docs/decisions"))
(:changes (log/plan log-state "generate" {} nil)) ; []
```

Accepted predecessor edges determine the current answer. Parallel proposals leave it in place. The [writing guide](../../docs/decisions/guide.md) describes the review process, and the [lifecycle test](../../projects/toolkit/test/agent/toolkit/lifecycle_test.clj) demonstrates replacement and retirement in a disposable repository.

Run the component and CLI exercises together from the workspace root.

```sh
clojure -Srepro -M:dev:test agent.toolkit.decision-log.interface-test agent.toolkit.lifecycle-test
```
