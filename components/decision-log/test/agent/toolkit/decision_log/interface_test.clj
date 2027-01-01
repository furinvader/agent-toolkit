(ns agent.toolkit.decision-log.interface-test
  (:require [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.decision-log.interface :as decisions]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]))

(def dir "docs/decisions")
(def day "2026-03-10")
(def first-id "describe-tools-with-edn")
(def topic "tool-descriptors")
(def notice "> **Current** · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->")
(def marker "<!-- adr:state -->")

(defn path [id] (str dir "/" id ".md"))
(def first-path (path first-id))
(defn file [s] {:kind :file :text s})
(defn analyze [entries] (decisions/analyze {:entries entries} dir))

(def example
  (str "# Describe tools in EDN\n\n## Decision\n\n" notice
       "\n\nEach command has an EDN descriptor.\n\n## Context\n\n"
       "The catalog needs data it can read without running project code.\n\n## Options\n\n"
       "YAML would require another parser.\n\n## Consequences\n\n"
       "Keep agent compatibility separate. See [evidence](../format.md#types).\n\n## Record\n\n"
       "```edn\n{:topic \"tool-descriptors\" :date \"2026-03-10\" :outcome :accepted\n"
       " :reason \"Keep tool metadata readable with the standard EDN reader.\"}\n```\n"))

(defn overlay [entries changes]
  (reduce (fn [m {:keys [path after]}] (assoc m path (file after))) entries changes))

(defn step [entries verb args]
  (let [plan (decisions/plan (analyze entries) verb args day)]
    (is (empty? (:findings plan)) (pr-str (:findings plan)))
    (overlay entries (:changes plan))))

(defn empty-log [] (step {} "init" {}))

(defn fixture []
  (step (assoc (empty-log) first-path (file example)
               "docs/format.md" (file "# Types\n"))
        "generate" {}))

(defn proposal [entries id old]
  {:old old :id id :body-text (str/replace (get-in entries [(path "template") :text])
                                           "Name the choice" (str "Choose " id))})

(defn closure [id] {:id id :reason "Keep one reader, including # and ^ in text."})

(defn codes [report] (set (map :code (:findings report))))

(defn error-code [f]
  (try (f) nil
       (catch clojure.lang.ExceptionInfo e (:code (ex-data e)))))

(deftest historical-evidence
  (let [initial (fixture)
        baseline (analyze initial)
        rejected (-> initial
                     (step "supersede" (proposal initial "declined" first-id))
                     (step "reject" (closure "declined")))
        pending (-> rejected
                    (step "supersede" (proposal initial "first" first-id))
                    (step "supersede" (proposal initial "second" first-id)))
        accepted (step pending "accept" (closure "first"))
        current (analyze accepted)
        retired (-> accepted
                    (step "reject" (closure "second"))
                    (step "retire" (proposal initial "end-rule" "first"))
                    (step "accept" (closure "end-rule")))
        log (analyze retired)]
    (is (empty? (:findings baseline)))
    (is (= [] (:changes (decisions/plan baseline "generate" {} nil))))
    (is (= (decisions/lookup baseline "show" {:id first-id})
           (decisions/lookup baseline "show" {:topic topic})))
    (is (= example (:text (decisions/lookup baseline "show" {:id first-id}))))
    (is (= (get initial (path "README")) (get pending (path "README"))))
    (is (= "Rejected" (get-in current [:records "declined" :status])))
    (is (= "first" (get-in current [:topics topic])))
    (is (= :accepted (get-in current [:records first-id :outcome])))
    (is (= (str/replace example notice marker)
           (str/replace (get-in accepted [first-path :text])
                        "> **Superseded** · Replaced by [first](first.md) · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->"
                        marker)))
    (is (= "PROPOSAL_STALE" (error-code #(decisions/plan current "accept" (closure "second") day))))
    (is (empty? (:findings log)))
    (is (= "Retired" (get-in (decisions/lookup log "show" {:topic topic}) [:record :status])))
    (is (= ["end-rule"] (mapv :id (:records (decisions/lookup log "list" {})))))
    (is (= [first-id] (mapv :id (:records (decisions/lookup log "search" {:history true :terms ["YAML" "Edn"]})))))
    (is (= ["second" "first" "end-rule" first-id "declined"]
           (mapv :id (:records (decisions/lookup log "list" {:history true})))))
    (is (str/includes? (get-in retired [(path "README") :text]) "**Retired** [Choose end"))
    (is (= "ALREADY_RETIRED" (error-code #(decisions/plan log "retire" (proposal initial "repeat" "end-rule") day))))
    (doseq [[broken code] [[(dissoc retired "docs/format.md") "LINK_MISSING"]
                           [(assoc retired "docs/format.md" (file "# Renamed\n")) "ANCHOR_MISSING"]]]
      (let [report (analyze broken)
            all (links/analyze {:entries broken} (keys broken))]
        (is (= (:findings report) (:findings all)))
        (is (= [{:code code :path first-path :line 19 :target "../format.md#types"}]
               (mapv #(select-keys % [:code :path :line :target]) (:findings report))))
        (is (= first-id (get-in (decisions/lookup report "show" {:id first-id}) [:record :id])))))
    (is (empty? (:changes (decisions/plan log "generate" {} nil))))))

(deftest first-proposals-and-lookup
  (let [initial (empty-log)
        first-proposal (assoc (proposal initial "first" nil) :topic topic)
        drafts (-> initial (step "new" first-proposal)
                   (step "new" (assoc first-proposal :id "second")))
        log (analyze drafts)
        accepted (analyze (step drafts "accept" (closure "first")))]
    (is (= 4 (count initial)))
    (is (empty? (:changes (decisions/plan (analyze initial) "init" {:adopted? true} nil))))
    (is (= "LOG_OCCUPIED" (error-code #(decisions/plan log "init" {} nil))))
    (is (= "ID_OCCUPIED" (error-code #(decisions/plan log "new" first-proposal day))))
    (is (empty? (:records (decisions/lookup log "list" {}))))
    (is (= "DECISION_NOT_FOUND" (error-code #(decisions/lookup log "show" {:topic topic}))))
    (is (= "PROPOSAL_STALE" (error-code #(decisions/plan accepted "accept" (closure "second") day))))
    (is (= "DATE_REGRESSION" (error-code #(decisions/plan log "accept" (closure "first") "2026-03-09"))))
    (is (= "REASON_INVALID" (error-code #(decisions/plan log "reject" {:id "first" :reason "a\nb"} day))))
    (is (= "TOPIC_OCCUPIED" (error-code #(decisions/plan accepted "new" (assoc first-proposal :id "third") day))))
    (is (= "OUTCOME_CLOSED" (error-code #(decisions/plan accepted "reject" (closure "first") day))))))

(deftest hostile-structure-and-edn
  (let [entries (fixture)
        invalid (fn [text] (codes (analyze (assoc entries first-path (file text)))))]
    (doseq [[a b] [["# Describe tools in EDN" "# Decision"]
                   ["# Describe tools in EDN" "# **Description**"]
                   ["## Context" "### Context"]
                   ["## Options" "Options\n-------"]
                   ["Each command" "<b>Each</b> command"]
                   [notice ""] [notice (str notice "\n" marker)]
                   ["## Decision" "## Decision\n"]
                   ["2026-03-10" "2026-02-29"]
                   [":topic" ":bogus"] [":accepted" ":proposed"]
                   [":accepted" ":rejected :kind :retirement"]
                   [":topic" ":topic \"dup\" :topic"]
                   [":topic" "#_foo :topic"]
                   [":topic" ":extra #inst \"2026-03-10\" :topic"]
                   [":topic" ":extra #uuid \"00000000-0000-0000-0000-000000000000\" :topic"]
                   [":topic" ":extra #unknown \"x\" :topic"]
                   [":topic" ":extra symbol :topic"]
                   ["\"tool-descriptors\"" "\"com1\""]
                   ["}\n" "} {}\n"]
                   ["```\n" "```\npostscript\n"]]]
      (is (contains? (invalid (str/replace example a b)) "RECORD_INVALID") (str a " → " b)))
    (doseq [id ["readme" "history-copy/record" "con" "lpt9" "aux" "Choice" "describe-tools-with-EDN"
                "current-architecture-decisions" (apply str (repeat 65 "a"))]]
      (is (contains? (codes (analyze (assoc entries (path id) (file example)))) "LOG_UNMANAGED")))
    (doseq [kind [:dir :unsafe]]
      (is (contains? (codes (analyze (assoc entries (path "other") {:kind kind}))) "LOG_UNMANAGED")))))

(deftest stale-views
  (let [entries (fixture)
        changed (update-in entries [(path "README") :text] str "unreviewed\n")
        stale (analyze changed)]
    (is (= #{"VIEW_STALE"} (codes stale)))
    (doseq [verb ["list" "search" "show"]]
      (is (= #{"VIEW_STALE"} (codes (decisions/lookup stale verb {:id first-id})))))
    (is (empty? (:changes (decisions/plan stale "accept" (closure first-id) day))))
    (is (= entries (step changed "generate" {})))
    (is (contains? (codes (decisions/compare-logs (analyze entries) stale)) "HISTORY_PROTECTED"))))

(defn sample-record [subject predecessor]
  (file (str "# Sample plan\n\n## Decision\n\n" marker
             "\n\nA.\n\n## Context\n\nB.\n\n## Options\n\nC.\n\n## Consequences\n\nD.\n\n## Record\n\n```edn\n"
             (pr-str (cond-> {:topic subject :date day :outcome :accepted :reason "Reviewed."}
                       predecessor (assoc :supersedes predecessor))) "\n```\n")))

(deftest graph-integrity
  (let [base (assoc (empty-log) (path "start") (sample-record "sample" nil))
        extra (fn [id pred] [(path id) (sample-record "sample" pred)])
        check (fn [code & entries]
                (let [log (analyze (into base entries))]
                  (is (contains? (codes log) code))
                  (is (empty? (:changes (decisions/plan log "generate" {} nil))))))]
    (check "CHAIN_DISCONNECTED" (extra "a" "b") (extra "b" "a"))
    (check "CHAIN_FORK" (extra "a" "start") (extra "b" "start"))
    (check "CHAIN_ROOT" (extra "another" nil))
    (check "PREDECESSOR_INVALID" (extra "orphan" "missing"))
    (check "PREDECESSOR_INVALID" (extra "self" "self"))
    (check "PREDECESSOR_INVALID" [(path "different") (sample-record "another" "start")])
    (check "DATE_REGRESSION"
           [(path "earlier") (update (sample-record "sample" "start") :text str/replace day "2026-03-09")])))

(deftest thousand-records-in-ten-topics
  (let [id (fn [t n] (str "choice-" t "-" n))
        files (into (empty-log)
                    (for [t (range 10) i (range 100)]
                      [(path (id t i)) (sample-record (str "subject-" t)
                                                      (when (pos? i) (id t (dec i))))]))
        a (analyze files)
        b (analyze (into (sorted-map-by #(compare %2 %1)) files))
        generated (reduce-kv (fn [m p text] (assoc m p (file text))) files (:views a))
        actual (analyze generated)]
    (is (= (:views a) (:views b)))
    (is (= (:findings a) (:findings b)))
    (is (= 1002 (count (:views a))))
    (is (= 10 (count (:topics actual))))
    (is (= 1000 (count (:records actual))))
    (is (empty? (:findings actual)))
    (is (= 10 (count (:records (decisions/lookup actual "list" {})))))
    (is (= "choice-9-99" (get-in actual [:topics "subject-9"])))
    (is (empty? (:changes (decisions/plan actual "generate" {} nil))))))

(deftest comparison-and-evidence-repair
  (let [initial (fixture)
        baseline (analyze initial)
        compare-to #(decisions/compare-logs baseline (when % (analyze %)))
        edit #(update-in initial [first-path :text] str/replace %1 %2)
        typo (compare-to (edit "another parser" "a second parser"))
        different (compare-to (edit "Each command" "Only one command"))
        missing (dissoc initial "docs/format.md")
        note "docs/adr-evidence/describe-tools-with-edn-2026-03-11.md"
        repaired (-> missing
                     (assoc note (file (str "# Loss reviewed 2026-03-11\n\n"
                                            "The original `../format.md#types` cited descriptor types. "
                                            "The historical record is our only provenance. "
                                            "History and archives were searched. The source remains unknown.\n")))
                     (update-in [first-path :text] str/replace "[evidence](../format.md#types)"
                                "[loss note](../adr-evidence/describe-tools-with-edn-2026-03-11.md)"))
        pending (step initial "supersede" (proposal initial "another" first-id))
        candidate (step pending "accept" (closure "another"))
        closed (decisions/compare-logs (analyze pending) (analyze candidate))]
    (is (= #{"REVIEW_REQUIRED"} (codes typo) (codes different)))
    (is (= [{:path first-path :category "review-required"
             :before "YAML would require another parser.\n" :after "YAML would require a second parser.\n"}]
           (:changes typo)))
    (is (= #{"REVIEW_REQUIRED"} (codes (decisions/compare-logs nil baseline))))
    (is (= [] (:changes (compare-to initial))))
    (is (= #{"REVIEW_REQUIRED"} (codes closed)))
    (is (= #{"generated" "closure"} (set (map :category (:changes closed)))))
    (is (= #{"LINK_MISSING"} (codes (compare-to missing))))
    (is (= #{"REVIEW_REQUIRED"} (codes (compare-to repaired))))
    (is (empty? (:findings (analyze repaired))))
    (is (empty? (:findings (links/analyze {:entries repaired} (keys repaired)))))
    (doseq [snapshot [nil (dissoc initial first-path)
                      (edit "tool-descriptors" "other-topic")
                      (edit "Keep tool metadata" "Read tool metadata")
                      (edit ":accepted" ":proposed")]]
      (is (contains? (codes (compare-to snapshot)) "HISTORY_PROTECTED")))
    (is (contains? (codes (decisions/compare-logs baseline (assoc baseline :dir "other"))) "HISTORY_PROTECTED"))))

(deftest search-scope-and-precise-review
  (let [initial (fixture)
        baseline (analyze initial)
        edited (-> initial
                   (update-in [first-path :text] str/replace "# Describe tools in EDN" "# Describe tools in EDN!")
                   (update-in [first-path :text] str/replace "another parser." "a separate parser.")
                   (step "generate" {}))
        revised (analyze edited)
        changes (:changes (decisions/compare-logs baseline revised))]
    (is (empty? (:findings revised)))
    (is (= [] (:records (decisions/lookup baseline "search" {:terms ["adr:state"]}))))
    (is (= [] (:records (decisions/lookup baseline "search" {:terms ["## context"]}))))
    (is (= [first-id] (mapv :id (:records (decisions/lookup baseline "search" {:terms ["tools in EDN" "YAML"]})))))
    (is (= ["# Describe tools in EDN!\n" "YAML would require a separate parser.\n"]
           (mapv :after (filter #(= "review-required" (:category %)) changes))))
    (is (= 2 (count (filter #(= "generated" (:category %)) changes))))
    (is (= (:text (get edited first-path))
           (:text (decisions/lookup revised "show" {:topic topic}))))))

(deftest transition-and-retirement-edges
  (let [base (fixture)
        draft (step base "retire" (proposal base "finish" first-id))
        retired (step draft "accept" (closure "finish"))
        renewed (-> retired
                    (step "supersede" (proposal base "reinstate" "finish"))
                    (step "accept" (closure "reinstate")))
        edited-draft (update-in draft [(path "finish") :text] str/replace day "2026-03-11")
        closed (decisions/compare-logs (analyze edited-draft) (analyze retired))]
    (is (contains? (codes closed) "HISTORY_PROTECTED"))
    (is (= "reinstate" (get-in (analyze renewed) [:topics topic])))
    (is (= "Superseded" (get-in (analyze renewed) [:records "finish" :status])))
    (is (= "Current" (get-in (analyze renewed) [:records "reinstate" :status])))
    (is (empty? (:findings (analyze renewed))))
    (is (= "VIEW_UNOWNED"
           (error-code #(decisions/plan (analyze (assoc base (path "README") (file "Independent notes\n")))
                                        "generate" {} nil))))
    (is (= #{"VIEW_STALE" "SUPPORT_MISSING"}
           (codes (analyze {}))))))

(deftest preserve-raw-input-and-write-lf
  (let [base (empty-log)
        draft (-> (proposal base "windows-body" nil)
                  (assoc :topic "encoding")
                  (update :body-text str/replace "\n" "\r\n"))
        plan (decisions/plan (analyze base) "new" draft day)
        record (get-in (overlay base (:changes plan)) [(path "windows-body") :text])]
    (is (empty? (:findings plan)))
    (is (= (:body-text draft) (get-in plan [:preconditions :body])))
    (is (and record (not (str/includes? record "\r")) (str/ends-with? record "\n")))))

(deftest generated-header-ownership
  (let [base (fixture)
        manual (update-in base [(path "README") :text] str/replace-first "-->" "--> Retain these notes.")]
    (is (= "VIEW_UNOWNED" (error-code #(decisions/plan (analyze manual) "generate" {} nil))))))

(deftest metadata-depth-and-long-reasons
  (let [base (fixture)
        reason (str "Approved #1 ^ " (apply str (repeat 12000 "x")) " [section] {literal}")
        long-record (update-in base [first-path :text] str/replace
                               "Keep tool metadata readable with the standard EDN reader." reason)
        nested (str (apply str (repeat 4000 "[")) (apply str (repeat 4000 "]")))
        malformed (update-in base [first-path :text] str/replace ":reason" (str ":nested " nested " :reason"))]
    (is (= reason (get-in (analyze long-record) [:records first-id :reason])))
    (is (contains? (codes (analyze malformed)) "RECORD_INVALID"))))

(deftest review-closure-even-with-dishonest-notice
  (let [base (fixture)
        altered (update-in base [first-path :text] str/replace "**Current**" "**Rejected**")
        delta (decisions/compare-logs nil (analyze altered))]
    (is (contains? (codes delta) "HISTORY_PROTECTED"))
    (is (contains? (codes delta) "REVIEW_REQUIRED"))
    (is (some #(and (= first-path (:path %)) (= "closure" (:category %))) (:changes delta)))))

(deftest decoded-titles-must-stay-on-one-line
  (let [base (fixture)]
    (doseq [title ["First&#10;Second" "First&#13;Second"]]
      (let [edited (update-in base [first-path :text] str/replace "Describe tools in EDN" title)]
        (is (contains? (codes (analyze edited)) "RECORD_INVALID"))))))

(deftest stale-unchanged-notice-has-no-fictional-edit
  (let [base (fixture)
        closed (update-in base [first-path :text] str/replace ":accepted" ":rejected")
        delta (decisions/compare-logs (analyze base) (analyze closed))]
    (is (contains? (codes delta) "HISTORY_PROTECTED"))
    (is (every? #(not= (:before %) (:after %)) (:changes delta)))))
