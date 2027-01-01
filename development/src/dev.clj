(ns dev
  (:require [agent.toolkit.markdown.interface :as md]
            [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.decision-log.interface :as log]))

(def example {:entries {"read.md" {:kind :file :text "[guide](guide.md#topic)"}
                        "guide.md" {:kind :file :text "# Topic"}}})

(comment
  (md/parse {:path "read.md" :text "# A\n# A" :profile :github-local})
  (links/analyze example ["read.md"])
  (links/analyze (assoc-in example [:entries "guide.md" :text] "# Changed") ["read.md"])
  (log/analyze example "docs/decisions"))
