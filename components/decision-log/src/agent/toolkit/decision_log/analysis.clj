(ns agent.toolkit.decision-log.analysis
  (:require [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.decision-log.model :as model]
            [agent.toolkit.decision-log.views :as views]
            [clojure.string :as str]))

(defn- id-from [name]
  (when (str/ends-with? name ".md")
    (let [id (subs name 0 (- (count name) 3))]
      (when (model/identifier? id) id))))

(defn- inventory [entries dir]
  (let [prefix (str dir "/")
        named (into (sorted-map)
                    (for [[p e] entries :when (str/starts-with? p prefix)]
                      [p (assoc e :name (subs p (count prefix)))]))
        duplicates (->> (keys named) (map model/lower) frequencies
                        (keep (fn [[p n]] (when (< 1 n) p))) set)
        managed (into (sorted-map)
                      (for [[p {:keys [kind name]}] named
                            :when (and (= kind :file) (or (model/support name) (id-from name)))]
                        [p (id-from name)]))
        errors (concat
                (when (and (contains? entries dir) (not= :dir (:kind (get entries dir))))
                  [(model/finding dir "LOG_UNSAFE" "The log must be a regular directory.")])
                (for [p (keys named) :when (or (not (contains? managed p)) (duplicates (model/lower p)))]
                  (model/finding p "LOG_UNMANAGED" "Unexpected entry or case collision in the flat decision log."))
                (for [file ["guide.md" "template.md"] :let [p (str prefix file)]
                      :when (not (contains? managed p))]
                  (model/finding p "SUPPORT_MISSING" "A human-maintained support file is missing.")))]
    {:paths (keys managed)
     :entries named
     :ids (into (sorted-map) (filter val) managed)
     :errors (vec errors)}))

(defn- stale [entries views records]
  (for [[path text] views :when (not= text (:text (get entries path)))]
    (model/finding path (get-in records [(id-from (last (str/split path #"/"))) :slot])
                   "VIEW_STALE" "The generated view or state line differs. Preview decisions generate.")))

(defn- verify-anchors [dir topics views documents]
  (let [path (str dir "/README.md")
        document (get documents path)]
    (when (and document (= (:text document) (get views path)))
      (let [anchors (set (map :id (:headings document)))]
        (for [[topic tip] topics :when (and tip (not (anchors topic)))]
          (model/finding path "TOPIC_ANCHOR" (str "Missing generated topic anchor " topic ".")))))))

(defn sort-findings [findings]
  (vec (sort-by (juxt :path :line :code :target) findings)))

(defn analyze [snapshot dir]
  (let [{:keys [entries paths ids errors]} (inventory (:entries snapshot) dir)
        {:keys [documents findings] :as scan} (links/analyze snapshot (vec paths))
        parsed (mapv (fn [[p id]]
                       (if-let [doc (get documents p)]
                         (model/parse-record doc id)
                         {:error (model/finding p "RECORD_UNREADABLE" "The selected record needs UTF-8 text.")}))
                     ids)
        graph (model/graph (into (sorted-map) (keep (fn [{:keys [record]}]
                                                      (when record [(:id record) record]))) parsed))
        invalid (into errors (concat (keep :error parsed) (:errors graph)))
        views (when (every? #(= "SUPPORT_MISSING" (:code %)) invalid) (views/render dir graph))
        structural (sort-findings (concat invalid
                                          (stale entries views (:records graph))
                                          (verify-anchors dir (:topics graph) views documents)))]
    (assoc scan
           :dir dir :entries entries :records (:records graph) :topics (:topics graph)
           :views views :structural structural
           :findings (sort-findings (concat findings structural)))))

(defn require-arg [ok code message]
  (when-not ok
    (throw (ex-info message {:exit 2 :code code :hint "Check the arguments against toolkit help decisions."}))))

(defn- summary [record]
  (select-keys record [:id :topic :title :path :date :outcome :status :predecessor :successor :currentId]))

(defn- matches? [terms {:keys [id topic title prose]}]
  (let [haystack (model/lower (str id "\n" topic "\n" title "\n" prose))]
    (every? #(str/includes? haystack (model/lower %)) terms)))

(defn lookup [{:keys [records topics structural]} verb {:keys [id topic history terms]}]
  (cond
    (seq structural) {:findings structural}
    (= verb "show")
    (let [r (get records (or id (get topics topic)))]
      (require-arg (and (or id topic) (not (and id topic)))
                   "SELECTOR_INVALID" "Choose exactly one ID or topic.")
      (require-arg r "DECISION_NOT_FOUND"
                   (if id (str "No record has ID " id ".")
                       (str "No accepted answer exists for topic " topic ".")))
      {:record (summary r) :text (:text r)})
    :else
    (let [scope (if history (views/history records) (views/tips records topics))]
      {:records (into [] (comp (filter #(matches? terms %)) (map summary)) scope)})))
