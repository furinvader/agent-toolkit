# CLI base

`agent.toolkit.cli.core/run` takes an argument vector and returns an exit code and an envelope. Only `-main` emits bytes and exits. `args` owns command grammar, `catalog` exposes packaged data and `schema` reads closed settings.

`snapshot` combines an exact-case inventory with selected UTF-8 content. `git` reads NUL-delimited names and frozen objects without shell interpolation. `project` passes immutable facts to the [checker](../../components/check-links/README.md) and [decision log](../../components/decision-log/README.md), loads missing facts in one more pass and checks prospective writes. `transaction` stages bytes and protects recovery. `acl` checks private Windows state.

```clojure
(require '[agent.toolkit.cli.core :as cli])
(-> (cli/run ["info" "decisions"]) :envelope :data :dependencies)
```

The [CLI tests](test/agent/toolkit/cli/core_test.clj) inject faults at each replacement boundary and preserve a competing editor's bytes.
