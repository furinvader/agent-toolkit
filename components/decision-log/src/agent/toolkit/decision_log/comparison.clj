(ns agent.toolkit.decision-log.comparison
  "Endpoint comparison. Two snapshots cannot establish authorship or semantic equivalence."
  (:require [agent.toolkit.decision-log.analysis :as analysis]
            [agent.toolkit.decision-log.model :as model]
            [clojure.string :as str]))

(defn- changed-region [a b]
  (if (and a b)
    (let [left (str/split a #"(?<=\n)" -1)
          right (str/split b #"(?<=\n)" -1)
          prefix (count (take-while true? (map = left right)))
          suffix (count (take-while true? (map = (reverse (drop prefix left)) (reverse (drop prefix right)))))
          region #(str/join (subvec % prefix (- (count %) suffix)))]
      {:before (region left) :after (region right)})
    {:before a :after b}))

(defn- change [path category before after]
  (assoc (changed-region before after) :path path :category category))

(defn- protect [path before after message]
  {:changes (if (= before after) [] [(change path "protected" before after)])
   :findings [(model/finding path "HISTORY_PROTECTED" message)]})

(defn- classify [old new]
  (let [proposed? (= :proposed (:outcome old))
        closed? (not= :proposed (:outcome new))]
    (cond
      (nil? new)
      ["protected" "A published record disappeared or was renamed."]
      (and old (not= (:topic old) (:topic new)))
      ["protected" "The topic of a published record changed."]
      (and old (not proposed?) (not= (:metadata old) (:metadata new)))
      ["protected" "A closed outcome or its metadata changed."]
      (and proposed? closed? (neg? (compare (:date new) (:date old))))
      ["protected" "Closure predates the recorded proposal."]
      (and closed? (or proposed? (nil? old)))
      ["closure" "The owner must explicitly review each decision outcome."]
      (nil? old) ["proposal"]
      proposed? ["draft"]
      :else ["review-required" "Review the closed record for preserved meaning and evidence."])))

(defn- authored-sections [{:keys [text slot section-lines]}]
  ;; Separate edits to the title, prose and metadata. Elide only a verified
  ;; managed line, reported independently below, keeping every other byte.
  (let [lines (assoc (str/split text #"(?<=\n)" -1) (dec slot) "")
        starts (conj (mapv dec section-lines) (count lines))]
    (map (fn [[a b]] (str/join (subvec lines a b))) (partition 2 1 starts))))

(defn- record-delta [old new stale-notice?]
  (let [path (or (:path old) (:path new))
        [category message] (classify old new)
        edits (if (and old new)
                (for [[a b] (map vector (authored-sections old) (authored-sections new))
                      :when (not= a b)]
                  (change path category a b))
                [(change path category (:text old) (:text new))])
        ;; A falsely labelled outcome still needs a closure review. Classify
        ;; its notice independently, and only call a verified line generated.
        notice (cond
                 stale-notice?
                 (protect path (:state old) (:state new) "The candidate has an incorrect managed notice.")
                 (and old new (not= (:state old) (:state new)))
                 {:changes [(change path "generated" (:state old) (:state new))]})
        issue (when (and message (seq edits))
                (if (= category "protected")
                  (model/finding path "HISTORY_PROTECTED" message)
                  (assoc (model/finding path "REVIEW_REQUIRED" message) :severity :warning)))]
    {:changes (into (vec edits) (:changes notice))
     :findings (cond-> (vec (:findings notice)) issue (conj issue))}))

(defn- by-path [analysis]
  (into {} (map (juxt :path identity)) (vals (:records analysis))))

(defn- changes-at [base head]
  (let [previous (by-path base)
        current (by-path head)
        stale (into {} (map (juxt :path :code)) (:structural head))
        paths (set (concat (keys (:entries base)) (keys (:entries head))))]
    (for [p (sort paths)
          :let [a (get-in base [:entries p :text]) b (get-in head [:entries p :text])]
          :when (not= a b)]
      (cond
        (and (current p) (= "VIEW_STALE" (stale p)))
        (record-delta (previous p) (current p) true)
        (stale p)
        (protect p a b "The candidate has invalid or unverified generated content.")
        (or (previous p) (current p))
        (record-delta (previous p) (current p) false)
        (and b (= b (get-in head [:views p])))
        {:changes [(change p "generated" a b)]}
        :else {:changes [(change p "support" a b)]}))))

(defn compare-logs [base head]
  (let [from (:dir base)
        to (:dir head)
        config (when (not= from to)
                 (if from
                   (protect ".agent-toolkit.edn" from to "The adopted decision log disappeared or moved.")
                   {:changes [(change ".agent-toolkit.edn" "adoption" nil to)]}))
        changes (cons config (changes-at base head))]
    {:changes (vec (sort-by (juxt :path :category) (mapcat :changes changes)))
     :findings (analysis/sort-findings
                (concat (:findings head) (mapcat :findings changes)))}))
