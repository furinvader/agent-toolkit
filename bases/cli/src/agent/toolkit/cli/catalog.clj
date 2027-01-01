(ns agent.toolkit.cli.catalog
  (:require [agent.toolkit.cli.schema :refer [id? read-map require-valid]]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.util Locale]))

(def operations
  {"check-links" {"default" :read-project}
   "decisions" {"init" :write-draft "new" :write-draft "list" :read-project
                "search" :read-project "show" :read-project "check" :read-project
                "generate" :write-generated "compare" :read-project
                "accept" :change-outcome "reject" :change-outcome
                "supersede" :write-draft "retire" :write-draft}})

(def components {"check-links" "check-links" "decisions" "decision-log"})
(def dependencies {"check-links" ["markdown"] "decisions" ["check-links" "markdown"]})

(defn- content? [s] (and (string? s) (not (str/blank? s))))

(defn compile-catalog [descriptors]
  (require-valid (= (sort (keys components)) (sort (map :command descriptors)))
                 "Duplicate, reserved, missing or unknown command.")
  (doseq [{:keys [schema component command version tags description] :as d} descriptors]
    (require-valid
     (and (= #{:schema :command :component :version :description :tags :operations} (set (keys d)))
          (= 1 schema) (= component (components command)) (id? command) (id? component)
          (string? version) (re-matches #"[0-9]+\.[0-9]+\.[0-9]+" version)
          (content? description) (<= (count description) 240)
          (vector? tags) (seq tags) (every? id? tags) (= (count tags) (count (set tags)))
          (map? (:operations d)) (= (set (keys (operations command))) (set (keys (:operations d)))))
     "Malformed descriptor or missing handlers.")
    (doseq [[op {:keys [access preview examples] :as v}] (:operations d)]
      (require-valid
       (and (map? v) (= #{:access :preview :examples} (set (keys v)))
            (= access (get-in operations [command op])) (= preview (not= access :read-project))
            (vector? examples) (seq examples) (every? content? examples))
       "Invalid operation, access or examples.")))
  {:tools (vec (sort-by :command descriptors))
   :dispatch (into (sorted-map)
                   (for [{:keys [command component operations]} descriptors]
                     [command (into (sorted-map)
                                    (for [op (keys operations)] [op [(keyword component) op]]))]))})

(def packaged (delay (read-map (slurp (io/resource "agent-toolkit/catalog.edn") :encoding "UTF-8"))))
(defn lower [^String s] (.toLowerCase s Locale/ROOT))
(defn tool [command] (some #(when (= command (:command %)) %) (:tools @packaged)))

(defn search-tools [terms]
  (let [terms (map lower terms)]
    (->> (:tools @packaged)
         (keep (fn [{:keys [command tags description] :as t}]
                 (let [rank (fn [q]
                              (cond (= q command) 0 (str/starts-with? command q) 1
                                    (some #(str/includes? % q) tags) 2
                                    (or (str/includes? command q) (str/includes? (lower description) q)) 3))
                       scores (map rank terms)]
                   (when (every? some? scores) [(reduce + scores) command t]))))
         (sort-by (juxt first second)) (mapv last))))
