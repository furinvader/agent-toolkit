(ns agent.toolkit.decision-log.interface
  (:require [agent.toolkit.decision-log.analysis :as analysis]
            [agent.toolkit.decision-log.comparison :as comparison]
            [agent.toolkit.decision-log.planner :as planner]))

(defn analyze
  "Return the log model, exact derived views, link coverage and structural findings."
  [snapshot dir]
  (analysis/analyze snapshot dir))

(defn lookup
  "Read valid current or historical summaries without silently repairing drift."
  [analysis verb args]
  (analysis/lookup analysis verb args))

(defn plan
  "Plan log files against a validated analysis. The CLI owns settings and effects."
  [analysis verb args date]
  (planner/plan analysis verb args date))

(defn compare-logs
  "Compare endpoint analyses. A nil endpoint has no adopted decision log."
  [base head]
  (comparison/compare-logs base head))
