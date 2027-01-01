(ns agent.toolkit.assembly-test
  (:require [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.cli.core :as cli]
            [agent.toolkit.decision-log.interface :as log]
            [agent.toolkit.markdown.interface :as md]
            [clojure.test :refer [deftest is]]))

(deftest assembled-public-interfaces
  (let [source "log/guide.md"
        text "# A\n\n[see](missing.md)"
        snapshot {:entries {source {:kind :file :text text}}}
        scan (links/analyze snapshot [source])
        decision-scan (log/analyze snapshot "log")
        result (cli/run ["list" "--json"])]
    (is (= ["check-links" "decisions"] (mapv :command (get-in result [:envelope :data :tools]))))
    (is (= (md/parse {:path source :text text :profile :github-local})
           (get-in scan [:documents source])))
    (is (= ["LINK_MISSING"] (mapv :code (:findings scan))))
    (is (= (:findings scan)
           (filter #(= "LINK_MISSING" (:code %)) (:findings decision-scan))))))
