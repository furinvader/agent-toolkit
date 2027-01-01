(ns agent.toolkit.decision-log.planner
  "Propose bytes and dependencies only. The caller validates the whole overlay."
  (:require [agent.toolkit.decision-log.analysis :refer [require-arg]]
            [agent.toolkit.decision-log.model :as model]
            [agent.toolkit.decision-log.views :as views]
            [agent.toolkit.markdown.interface :as markdown]
            [clojure.string :as str]))

(defn- ensure-current [ok code message]
  (when-not ok
    (throw (ex-info message {:exit 4 :code code
                             :hint "Inspect the current records and ownership, then prepare a new preview."}))))

(defn- encode [m]
  (binding [*print-length* nil *print-level* nil *print-readably* true]
    (pr-str (select-keys m [:topic :date :outcome :supersedes :kind :reason]))))

(defn- draft [{:keys [dir records topics]} verb {:keys [id old topic body-text]} date]
  (let [parent (get records old)
        new? (= verb "new")
        retirement? (= verb "retire")
        subject (if new? topic (:topic parent))
        path (str dir "/" id ".md")]
    (require-arg (model/identifier? id) "ID_INVALID" "Choose a valid, descriptive record ID.")
    (require-arg (model/date? date) "DATE_INVALID" "Supply a valid ISO calendar date.")
    (require-arg (and (string? body-text) (not (str/blank? body-text)))
                 "BODY_INVALID" "Supply a nonempty UTF-8 draft.")
    (ensure-current (not (contains? records id)) "ID_OCCUPIED" "That permanent ID is already in use.")
    (if new?
      (do (require-arg (model/identifier? subject) "TOPIC_INVALID" "Choose a valid topic.")
          (ensure-current (nil? (get topics subject)) "TOPIC_OCCUPIED" "Supersede the accepted answer instead."))
      (do (require-arg parent "DECISION_NOT_FOUND" "The predecessor does not exist.")
          (ensure-current (= old (get topics subject)) "PREDECESSOR_STALE" "Choose the current tip.")
          (ensure-current (not (and retirement? (= :retirement (:kind parent))))
                          "ALREADY_RETIRED" "There is no active obligation to retire.")))
    (let [m (cond-> {:topic subject :date date :outcome :proposed}
              (not new?) (assoc :supersedes old)
              retirement? (assoc :kind :retirement))
          body (-> body-text (str/replace #"\r\n?" "\n") (str/replace #"\n+\z" ""))
          text (str body "\n\n## Record\n\n```edn\n" (encode m) "\n```\n")
          doc (markdown/parse {:path path :text text :profile :github-local})
          {:keys [record error]} (model/parse-record doc id)]
      (cond
        error {:errors [error]}
        (not= model/marker (:state record))
        {:errors [(model/finding path (:slot record) "BODY_INVALID" "Use the bare marker on its own line.")]}
        :else {:record record}))))

(defn- close-record [{:keys [records topics]} verb {:keys [id reason]} date]
  (let [{:keys [topic predecessor text fence metadata] :as r} (get records id)
        accept? (= verb "accept")]
    (require-arg r "DECISION_NOT_FOUND" "That proposal does not exist.")
    (require-arg (model/date? date) "DATE_INVALID" "Supply a valid ISO calendar date.")
    (require-arg (model/single-line? reason) "REASON_INVALID" "Give a nonblank, single-line closure reason.")
    (ensure-current (= :proposed (:outcome r)) "OUTCOME_CLOSED" "Only a proposal can be closed.")
    (ensure-current (not (neg? (compare date (:date r)))) "DATE_REGRESSION" "Closure cannot predate the proposal.")
    (when accept?
      (ensure-current (= predecessor (get topics topic)) "PROPOSAL_STALE" "This proposal no longer addresses the current tip."))
    (let [m (assoc metadata :date date :outcome (if accept? :accepted :rejected) :reason reason)
          lines (str/split text #"\n" -1)
          revised (concat (take (:line fence) lines) [(encode m)] (drop (dec (:end-line fence)) lines))]
      {:record (merge r m {:metadata m :text (str/join "\n" revised)})})))

(defn- init [{:keys [entries dir]}]
  (ensure-current (empty? entries) "LOG_OCCUPIED" "Adopt an empty log directory.")
  {:extra {(str dir "/guide.md") views/guide
           (str dir "/template.md") views/template}})

(defn- proposed [{:keys [records dir] :as analysis} verb args date]
  (let [{:keys [record errors extra]}
        (case verb
          "init" (init analysis)
          "generate" {}
          ("new" "supersede" "retire") (draft analysis verb args date)
          ("accept" "reject") (close-record analysis verb args date))
        graph (model/graph (cond-> records record (assoc (:id record) record)))]
    (if-let [invalid (seq (concat errors (:errors graph)))]
      {:errors (vec invalid)}
      {:files (into (views/render dir graph) extra)})))

(defn- action [entries path after]
  (let [before (:text (get entries path))]
    (when-not (= before after)
      (when (and before (re-find #"/(?:README|history)\.md$" path))
        (ensure-current (= views/header (first (str/split before #"\r?\n" 2)))
                        "VIEW_UNOWNED" "A view has no toolkit ownership header. Review it manually."))
      {:action (if before :replace :create) :path path :before before :after after})))

(defn plan [{:keys [entries structural documents] :as analysis} verb args date]
  (let [initial? (= verb "init")
        adopt? (and initial? (not (:adopted? args)))
        invalid (cond
                  adopt? (filterv #(= "LOG_UNSAFE" (:code %)) structural)
                  (= verb "generate") (filterv #(not= "VIEW_STALE" (:code %)) structural)
                  :else structural)
        {:keys [files errors]}
        (cond
          (seq invalid) {:errors invalid}
          (and initial? (not adopt?)) {}
          :else (proposed analysis verb args date))
        changes (into [] (keep (fn [[p text]] (action entries p text))) files)
        prior (into (sorted-map) (for [p (concat (keys entries) (keys files))]
                                   [p (:text (get entries p))]))]
    {:changes changes :findings (vec errors) :documents documents
     :preconditions {:files prior :targets (:targets analysis) :body (:body-text args)}}))
