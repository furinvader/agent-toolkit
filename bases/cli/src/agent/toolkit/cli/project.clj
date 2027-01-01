(ns agent.toolkit.cli.project
  (:require [agent.toolkit.cli.catalog :as cat]
            [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.decision-log.interface :as decisions]
            [agent.toolkit.cli.schema :as schema :refer [fail require-valid]]
            [agent.toolkit.cli.snapshot :as snap]
            [agent.toolkit.cli.transaction :as tx]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.nio.file Files LinkOption]))

(def settings-file ".agent-toolkit.edn")
(defn blocking? [findings] (boolean (some #(#{:error "error"} (:severity %)) findings)))

(defn- personal []
  (let [p (snap/safe-path (System/getProperty "user.home") ".agent-toolkit/config.edn")]
    (when (Files/exists p (make-array LinkOption 0))
      (let [text (Files/readString p)]
        {:settings (schema/settings text true) :digest (tx/sha text)
         :permissions (tx/permissions (System/getProperty "user.home") ".agent-toolkit/config.edn")}))))

(defn- safe-setting! [s path]
  (let [parts (str/split path #"/")
        prefixes (reductions #(str %1 "/" %2) parts)]
    (require-valid (not-any? #(= :unsafe (get-in s [:entries % :kind])) prefixes)
                   "A settings path crosses a project boundary.")))

(defn- configure [s personal?]
  (let [s (snap/load-texts s [settings-file])
        entry (get-in s [:entries settings-file])
        _ (require-valid (or (nil? entry) (= :file (:kind entry))) "Settings must be a regular file.")
        cfg (when entry (schema/settings (:text entry) false))
        local (when personal? (personal))
        guides (or (get-in cfg [:context :guides]) (get-in local [:settings :context :guides]) ["README.md" "docs/"])
        dir (get-in cfg [:decisions :dir])
        paths (cond-> (mapv #(str/replace % #"/$" "") guides) dir (conj dir))
        s (snap/probe s paths)]
    (doseq [p paths] (safe-setting! s p))
    (assoc s :cfg cfg :guides guides :dir dir :personal local)))

(defn- supported! [s]
  (when-not (= :toolkit-v1 (get-in s [:cfg :decisions :format]))
    (fail 3 "LOG_UNSUPPORTED" "No supported decision log is configured."
          "Follow local decision guidance. Use check-links for general checks. Preview init only for deliberate adoption.")))

(defn- finish [s analyze]
  (let [a (analyze s)
        s (update s :documents merge (:documents a))
        needs (:needed a)
        expanded (if (seq needs) (snap/complete s needs (:heading-targets a)) s)
        result (if (= s expanded) a (analyze expanded))]
    (assoc result :snapshot (update expanded :documents merge (:documents result)))))

(defn- scan [s path from-cwd?]
  (let [paths (snap/sources s path from-cwd?)]
    (finish (snap/load-texts s paths) #(links/analyze % paths))))

(defn- log-analysis [{:keys [dir] :as s}]
  (let [s (if (:overlay? s) s (snap/inventory-log s dir))
        paths (filter #(and (str/starts-with? % (str dir "/")) (str/ends-with? % ".md"))
                      (keys (:entries s)))]
    (finish (snap/load-texts s paths) #(decisions/analyze % dir))))

(defn- report [analysis]
  (cond-> (select-keys analysis [:files :findings :coverage :details])
    (:dir analysis) (assoc :records (count (:records analysis)) :topics (count (:topics analysis)))))

(defn- comparison [{:keys [root base head tool verb ci]}]
  (let [{b :base h :head paths :changedPaths} (snap/trees root base head)
        before (configure b false)
        after (configure h false)
        managed? (and (= tool "decisions") (or (:dir before) (:dir after)))
        endpoint (fn [s] (if managed?
                           (when (:dir s) (supported! s) (log-analysis s))
                           (scan s nil false)))
        x (endpoint before)
        y (endpoint (assoc after :documents (:documents (:snapshot x))))
        delta (when managed? (decisions/compare-logs x y))
        current (or (:findings delta) (:findings y) [])
        refs {:base (:revision b) :head (:revision h)}]
    (if (= "compare" verb)
      (merge refs {:changes (or (:changes delta) []) :findings current})
      (cond-> (assoc (if y (report y)
                         {:files 0 :records 0 :topics 0 :coverage {:skipped 0 :unsupported 0 :external 0} :details []})
                     :findings current)
        (and (= tool "decisions") (not managed?)) (assoc :records 0 :topics 0)
        ci (assoc :diff (merge refs {:changedPaths paths} (links/diff (:findings x) current)))))))

(defn- init-dir [{:keys [dir entries root] :as s} requested]
  (let [choice (or requested dir "docs/decisions")]
    (require-valid (schema/log-dir? choice) "Select a relative log directory.")
    (let [target (str/replace choice #"/$" "")]
      (snap/safe-path root target)
      (when (or (and dir (not= dir target))
                (and (nil? dir) (some #(re-find #"(?i)(^|/)(?:(?:adr|adrs|decisions|architecture-decisions)/.+|architecture/[0-9]+[-_ ].+|adr[-_ ][0-9]+.*)\.(?:md|markdown)$" %) (keys entries))))
        (fail 4 "CONVENTION_CONFLICT" "An existing log or decision convention needs review."
              "Follow the local workflow. Do not initialize a second log or convert automatically."))
      (assoc s :dir target))))

(defn- body [s path]
  (if-not path s
          (do
            (require-valid (and (schema/relative? path) (str/ends-with? path ".txt")
                                (not (str/starts-with? path (str (:dir s) "/"))))
                           "Use a project-relative .txt body outside the log.")
            (let [s (snap/load-texts s [path])]
              (require-valid (= :file (get-in s [:entries path :kind])) "Draft file unavailable or unsafe.")
              s))))

(defn- overlay [s changes]
  (reduce (fn [m {:keys [path after]}]
            (let [parents (butlast (reductions #(str %1 "/" %2) (str/split path #"/")))]
              (-> (reduce #(update-in %1 [:entries %2] (fn [e] (or e {:kind :dir :tracked false}))) m parents)
                  (update-in [:entries path] merge {:kind :file :text after}))))
          s changes))

(defn- inside? [dir finding] (str/starts-with? (:path finding) (str dir "/")))

(defn- validate-overlay [before changes]
  (let [original (scan (:snapshot before) nil false)
        updated (assoc (overlay (:snapshot original) changes) :overlay? true)
        after (log-analysis updated)
        all (scan (:snapshot after) nil false)
        outside (remove #(inside? (:dir before) %) (:findings all))
        added (links/regressions (:findings original) outside)]
    {:findings (vec (sort-by (juxt :path :line :code :target) (concat (:findings after) added)))
     :unrelated (vec (remove (set added) outside))
     :targets (into (set (:targets original)) (concat (:targets after) (:targets all)))
     :documents (get-in all [:snapshot :documents])
     :snapshot (:snapshot original)}))

(defn- build-identity []
  (let [url (io/resource "agent-toolkit/catalog.edn")]
    (if (= "jar" (.getProtocol url))
      (let [file (io/file (.toURI (.getJarFileURL ^java.net.JarURLConnection (.openConnection url))))]
        (tx/sha (Files/readAllBytes (.toPath file))))
      (tx/plan-id [@cat/packaged
                   (for [dir (str/split (System/getProperty "java.class.path") (re-pattern java.io.File/pathSeparator))
                         :let [base (io/file dir "agent/toolkit")]
                         :when (.isDirectory base)
                         f (sort (file-seq base)) :when (str/ends-with? (.getName f) ".clj")]
                     (tx/sha (Files/readAllBytes (.toPath f))))]))))

(defn- binding-data [{:keys [root dir entries cfg guides personal] :as s} args changes targets]
  (let [full (snap/probe s targets)
        ;; Bind permissions of read dependencies as well as destinations.
        inputs (for [[p e] (:entries full)
                     :when (and (#{:file :dir} (:kind e))
                                (or (contains? e :text) (contains? targets p)))] p)
        access-paths (into #{"" dir settings-file}
                           (mapcat #(reductions (fn [a b] (str a "/" b)) (str/split % #"/")))
                           (concat inputs (map :path changes)))]
    {:schema 1 :build (build-identity) :root root :dir dir :guides guides :personal personal :settings cfg
     :args (dissoc args :json :dry-run :apply :approve :help)
     :entries (into {} (map (fn [[p e]] [p (cond-> (select-keys e [:kind :reason :tracked])
                                             (:text e) (assoc :digest (tx/sha (:text e))))]) entries))
     :access (into {} (for [p access-paths]
                        [p (tx/permissions root p)]))
     :targets (into {} (for [p targets
                             :let [entry (get-in full [:entries p])]]
                         [p [(:kind entry) (or (some-> (:text entry) tx/sha) (snap/digest full p))]]))
     :changes changes}))

(defn- preview [{:keys [root verb dir date] :as args}]
  (let [s (configure (snap/working root) true)
        init? (= verb "init")
        adopted? (some? (:dir s))
        _ (when (or adopted? (not init?)) (supported! s))
        s (body (if init? (init-dir s dir) s) (:body args))
        analysis (log-analysis s)
        plan (decisions/plan analysis verb
                             (assoc args :adopted? adopted? :body-text (get-in s [:entries (:body args) :text])) date)
        config (when (and init? (not adopted?))
                 (let [old (get-in s [:entries settings-file :text])]
                   {:action (if old :replace :create) :path settings-file :before old
                    :after (schema/adopt old (:dir s))}))
        changes (cond-> (vec (:changes plan)) config (conj config))
        validation (if (blocking? (:findings plan))
                     {:findings (:findings plan) :snapshot (:snapshot analysis)}
                     (validate-overlay analysis changes))
        id (tx/plan-id (binding-data (:snapshot validation) args changes (:targets validation)))]
    {:documents (:documents validation)
     :report {:planId id :applied false :changes changes :findings (:findings validation)
              :unrelated (or (:unrelated validation) []) :operation verb
              :decision (or (:id args) (:dir s)) :reason (:reason args)}}))

(defn- verify! [args preview documents]
  ;; Read fresh bytes. The domain reuses a document only if its path and text still match.
  (let [s (assoc (configure (snap/working (:root args)) true) :documents documents)
        _ (supported! s)
        analysis (log-analysis s)
        all (scan (:snapshot analysis) nil false)
        outside (remove #(inside? (:dir s) %) (:findings all))]
    (when (or (blocking? (:findings analysis))
              (seq (links/regressions (:unrelated preview) outside))
              (some (fn [{:keys [path after]}]
                      (not= after (get-in analysis [:snapshot :entries path :text]))) (:changes preview)))
      (fail 5 "VALIDATION_FAILED" "The result failed validation after replacement."))))

(defn- mutate [{:keys [root apply approve] :as args}]
  (when (and apply (not approve))
    (fail 4 "APPROVAL_REQUIRED" "Explicit approval of the preview is required."
          "Review the complete preview with the owner before using --apply --approve PLAN_ID."))
  (tx/inspect! root)
  (if-not apply (:report (preview args))
          (tx/with-lock
            root
            (fn [dir]
              (let [{p :report docs :documents} (try (preview args)
                                                     (catch clojure.lang.ExceptionInfo e
                                                       (if (#{2 3 4} (:exit (ex-data e))) (tx/stale!) (throw e))))]
                (when-not (= (:planId p) approve) (tx/stale!))
                (if (blocking? (:findings p)) p
                    (do (tx/transact! root dir (:changes p) #(verify! args p docs))
                        (assoc p :applied true))))))))

(defn execute [{:keys [root path tool verb base] :as args}]
  (let [args (assoc args :root (snap/root root))
        [handler op] (get-in @cat/packaged [:dispatch tool (or verb "default")])
        _ (require-valid handler "Command is not packaged.")]
    (cond
      base (comparison args)
      (= :check-links handler) (report (scan (configure (snap/working (:root args)) true) path (nil? root)))
      (get-in (cat/tool tool) [:operations op :preview]) (mutate args)
      :else (let [s (configure (snap/working (:root args)) true)]
              (supported! s)
              (let [a (log-analysis s)]
                (if (= "check" op) (report a) (decisions/lookup a op args)))))))
