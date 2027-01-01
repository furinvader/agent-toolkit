(ns agent.toolkit.check-links.interface
  (:require [agent.toolkit.check-links.core :as core]))

(defn analyze
  "Check selected Markdown sources against relative snapshot entries.
   Load any :needed targets and pass :documents back for a bounded second pass."
  [snapshot sources]
  (core/analyze snapshot sources))

(defn regressions
  "New error occurrences, matching earlier occurrences before later ones."
  [base-findings head-findings]
  (core/regressions base-findings head-findings))

(defn diff
  "Count added, persisting and resolved errors independently of line shifts."
  [base-findings head-findings]
  (core/diff base-findings head-findings))
