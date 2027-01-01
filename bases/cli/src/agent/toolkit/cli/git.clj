(ns agent.toolkit.cli.git
  "A read-only Git adapter. No shell, filters, replacement objects or lazy network access."
  (:require [clojure.string :as str])
  (:import [java.io BufferedInputStream ByteArrayOutputStream IOException]
           [java.lang ProcessBuilder$Redirect]
           [java.nio ByteBuffer]
           [java.nio.charset CharacterCodingException StandardCharsets]))

(defn- unavailable! [message]
  (throw (ex-info message {:code "GIT_UNAVAILABLE" :exit 3
                           :hint "Check Git, the full commit IDs, local objects and checkout state."})))

(defn- start [root args]
  (let [pb (ProcessBuilder.
            ^java.util.List
            (into ["git" "--no-pager" "--no-replace-objects" "-C" root
                   "-c" "core.fsmonitor=false" "-c" "core.untrackedCache=false"]
                  args))
        env (.environment pb)]
    (doseq [key ["GIT_DIR" "GIT_WORK_TREE" "GIT_INDEX_FILE" "GIT_COMMON_DIR"
                 "GIT_OBJECT_DIRECTORY" "GIT_ALTERNATE_OBJECT_DIRECTORIES"
                 "GIT_CONFIG_COUNT" "GIT_CONFIG_PARAMETERS" "GIT_NAMESPACE"
                 "GIT_SHALLOW_FILE" "GIT_GRAFT_FILE"]]
      (.remove env key))
    (.putAll env {"GIT_OPTIONAL_LOCKS" "0" "GIT_NO_LAZY_FETCH" "1"
                  "GIT_ALLOW_PROTOCOL" "" "GIT_TERMINAL_PROMPT" "0"})
    (.redirectError pb ProcessBuilder$Redirect/DISCARD)
    (try
      (.start pb)
      (catch IOException _ (unavailable! "Cannot start Git.")))))

(defn- decode [^bytes data]
  (str (.decode (.newDecoder StandardCharsets/UTF_8) (ByteBuffer/wrap data))))

(defn- run [root & args]
  (let [p (start root args)]
    (try
      (.close (.getOutputStream p))
      (with-open [in (.getInputStream p)]
        (let [data (.readAllBytes in)]
          (when-not (zero? (.waitFor p))
            (unavailable! (str "Git " (first args) " failed.")))
          (decode data)))
      (catch IOException _ (unavailable! "Could not read UTF-8 data from Git."))
      (finally (.destroy p)))))

(defn- fields [s]
  (if (empty? s) [] (str/split s #"\u0000")))

(defn- config-flag [root key default]
  (= "true" (str/trim (run root "config" "--type=bool" (str "--default=" default) key))))

(defn inventory [root]
  (when-not (= "true" (str/trim (run root "rev-parse" "--is-inside-work-tree" "--show-prefix")))
    (unavailable! "Expected the top level of a Git checkout."))
  (when (config-flag root "core.sparseCheckout" false)
    (unavailable! "Sparse checkouts are unsupported."))
  ;; Add the status and mode to cached names so skip-worktree, conflicts
  ;; and submodules cannot disappear from the inventory.
  (let [cached (fields (run root "ls-files" "--cached" "--stage" "-t" "-z"))
        untracked (fields (run root "ls-files" "--others" "--exclude-standard" "-z"))
        entries (reduce
                 (fn [m item]
                   (let [[_ mode path] (re-matches #"(?s)H ([0-7]+) [0-9a-f]+ 0	(.+)" item)]
                     (when-not path
                       (unavailable! "Sparse or conflicted index."))
                     (cond-> (update m :tracked conj path)
                       (= mode "160000") (update :submodules conj path)
                       (= mode "120000") (update :link-files conj path))))
                 {:tracked #{} :submodules #{} :link-files #{}}
                 cached)]
    (cond-> (assoc entries :untracked (mapv #(str/replace % #"/$" "") untracked)
                   :ignore-case? (config-flag root "core.ignorecase" false))
      ;; A symlink-disabled checkout materializes link targets as text.
      ;; Where real links are supported, trust the live file kind instead.
      (and (seq (:link-files entries)) (config-flag root "core.symlinks" true))
      (dissoc :link-files))))

(defn verify! [root revision]
  (let [length (case (str/trim (run root "rev-parse" "--show-object-format"))
                 "sha1" 40 "sha256" 64 (unavailable! "Unknown object format."))]
    (when-not (and (string? revision) (= length (count revision))
                   (re-matches #"[a-fA-F0-9]+" revision)
                   (= "commit" (str/trim (run root "cat-file" "-t" revision))))
      (unavailable! "A full local commit ID is required.")))
  ;; Check even non-text targets for object presence without loading their
  ;; contents. Limit the walk to this commit's tree, independent of parents.
  (run root "rev-list" "--no-walk" "--objects" "--no-object-names" "--missing=error" revision "--")
  nil)

(defn entries [root revision]
  (mapv (fn [item]
          (let [[_ mode oid path] (re-matches #"(?s)([0-7]+) \w+ ([0-9a-f]+)\t(.+)" item)]
            (when-not path (unavailable! "Malformed tree entry."))
            [path (merge {:oid oid :tracked true}
                         (case mode
                           ("100644" "100755") {:kind :file}
                           "120000" {:kind :unsafe :reason "symlink"}
                           "160000" {:kind :unsafe :reason "submodule"}
                           (unavailable! "Unsupported Git tree entry.")))]))
        (fields (run root "ls-tree" "-rz" "--full-tree" revision "--"))))

(defn changed [root base head]
  (when-not (= 1 (count (str/split-lines (run root "merge-base" "--all" base head))))
    (unavailable! "The commits have no unique merge base."))
  (let [parts (fields (run root "diff" "--name-status" "-z" "--no-renames"
                           "--ignore-submodules=none" "--no-ext-diff" "--no-textconv" base head "--"))]
    (when (odd? (count parts)) (unavailable! "Malformed path diff."))
    (vec (sort (take-nth 2 (rest parts))))))

(defn- read-size [^BufferedInputStream in expected]
  (let [buf (ByteArrayOutputStream.)]
    (loop []
      (let [b (.read in)]
        (cond
          (or (neg? b) (> (.size buf) 128)) (unavailable! "Invalid blob header.")
          (= 10 b)
          (let [[_ oid n] (re-matches #"([0-9a-f]+) blob ([0-9]+)"
                                      (.toString buf StandardCharsets/US_ASCII))]
            (when-not (= oid expected) (unavailable! "Missing or unexpected Git blob."))
            (Integer/parseInt n))
          :else (do (.write buf b) (recur)))))))

(defn texts
  "Batch only the requested blobs. Git's byte length delimits each body,
  so newlines and tabs in filenames and contents never become separators."
  [root entries paths]
  (let [p (start root ["cat-file" "--batch"])]
    (try
      (with-open [in (BufferedInputStream. (.getInputStream p))]
        (let [result
              (with-open [out (.getOutputStream p)]
                (reduce (fn [m path]
                          (let [oid (:oid (get entries path))]
                            (.write out (.getBytes (str oid "\n") StandardCharsets/US_ASCII))
                            (.flush out)
                            (let [size (read-size in oid)
                                  data (.readNBytes in size)]
                              (when-not (and (= size (alength data)) (= 10 (.read in)))
                                (unavailable! "Incomplete blob."))
                              (assoc-in m [path :text] (decode data)))))
                        entries paths))]
          (when-not (zero? (.waitFor p)) (unavailable! "Git could not finish reading blobs."))
          result))
      (catch CharacterCodingException _
        (throw (ex-info "Source is not UTF-8." {:exit 5 :code "INVALID_UTF8"
                                                :hint "Save the selected sources in UTF-8."})))
      (catch IOException _ (unavailable! "Could not read Git blobs."))
      (finally (.destroy p)))))
