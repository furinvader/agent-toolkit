(ns agent.toolkit.cli.snapshot
  "NIO and Git boundaries. Snapshots contain relative, slash-separated names.
  An empty string represents the project directory."
  (:require [agent.toolkit.cli.git :as git]
            [clojure.string :as str])
  (:import [java.io File IOException]
           [java.nio ByteBuffer]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files InvalidPathException LinkOption NoSuchFileException OpenOption Path]
           [java.nio.file.attribute BasicFileAttributes]
           [java.security MessageDigest]
           [java.util HexFormat]))

(def ^:private nofollow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
(def ^:private read-options (into-array OpenOption [LinkOption/NOFOLLOW_LINKS]))
(def ^:private windows? (= "\\" File/separator))

(defn- fail! [exit code message hint]
  (throw (ex-info message {:exit exit :code code :hint hint})))

(defn- usage! [message]
  (fail! 2 "INVALID_PATH" message "Select an existing project directory or a Markdown source inside it."))

(defn- denied! [path]
  (fail! 4 "UNSAFE_PATH" (str "Unsafe or ambiguous project path: " path)
         "Check spelling, ownership, repository boundaries and directory links."))

(defn- path-of ^Path [^String path]
  (try (Path/of path (make-array String 0))
       (catch InvalidPathException _ (usage! "Invalid filesystem path."))))

(defn- attrs ^BasicFileAttributes [^Path p]
  (try (Files/readAttributes p BasicFileAttributes nofollow)
       (catch NoSuchFileException _ nil)))

(defn- kind [^Path p]
  (when-let [a (attrs p)]
    (cond
      (.isSymbolicLink a) :symlink
      ;; NOFOLLOW_LINKS exposes junctions as other reparse points on Windows.
      (.isOther a) :special
      (.isDirectory a) :dir
      (.isRegularFile a) :file
      :else :special)))

(defn- marker [^Path p]
  (kind (.resolve p ".git")))

(defn- git-root [dir]
  (some #(when (marker %) %) (take-while some? (iterate #(.getParent ^Path %) dir))))

(defn root [explicit]
  (let [p (.normalize (.toAbsolutePath (path-of (or explicit "."))))]
    (when-not (= :dir (kind p)) (usage! "Project root must be a regular directory."))
    (let [dir (.toRealPath p (make-array LinkOption 0))
          top (git-root dir)]
      (when (and explicit top (not= dir top))
        (usage! "Use the Git top level as --root and select the subdirectory with PATH."))
      (str (or top dir)))))

(defn- segments [rel]
  (if (= "" rel) [] (str/split rel #"/" -1)))

(defn- safe-segment? [s]
  (and (not (contains? #{"" "." ".."} s))
       (not (str/includes? s "\u0000"))
       (not (and windows?
                 (or (str/includes? s File/separator) (re-find #"[:<>\"|?*]|[. ]$" s)
                     (re-matches #"(?i)(?:aux|prn|nul|con|com[1-9]|lpt[1-9])(?:\..*)?" s))))))

(defn- names [^Path p]
  (with-open [stream (Files/newDirectoryStream p)]
    (into (sorted-set) (map #(str (.getFileName ^Path %))) stream)))

(defn- alias-of [listing segment]
  (some #(when (.equalsIgnoreCase ^String % segment) %) listing))

(defn- boundary [^Path p segment k]
  (cond
    (.equalsIgnoreCase ".git" segment) "git"
    (= k :symlink) "symlink"
    (= k :special) "special"
    (and (= k :dir) (marker p)) "nested-repository"))

(defn safe-path
  "Validate every existing prefix and exact spelling before a read or write.
  A new leaf or directory is allowed. No symlink or nested checkout is."
  ^Path [root rel]
  (let [dir (path-of root)]
    (when-not (and (= :dir (kind dir)) (seq rel)) (denied! rel))
    (loop [p dir [s & more] (segments rel) exists? true]
      (when (or (not (safe-segment? s)) (.equalsIgnoreCase ".git" s)) (denied! rel))
      (let [child (.resolve ^Path p ^String s)
            k (when exists? (kind child))]
        (when (or (boundary child s k)
                  (and k more (not= :dir k))
                  (and exists?
                       (or windows? (nil? k))
                       (let [listing (names p)]
                         (and (not (contains? listing s)) (or k (alias-of listing s))))))
          (denied! rel))
        (if more (recur child more (some? k)) child)))))

(defn- append-name [parent segment]
  (if (empty? parent) segment (str parent "/" segment)))

(defn- parent-dirs [s]
  (when-let [i (str/last-index-of s "/")]
    (let [p (subs s 0 i)]
      (cons p (parent-dirs p)))))

(defn- remember [snap path entry]
  (cond-> (assoc-in snap [:entries path] entry)
    (= :unsafe (:kind entry))
    (update :skipped conj {:path path :reason (:reason entry)})))

(defn- inspect [{:keys [git? tracked tracked-dirs submodules link-files]} p path segment]
  (let [k (kind p)
        reason (cond
                 (contains? submodules path) "submodule"
                 (and (= k :file) (contains? link-files path)) "symlink"
                 :else (boundary p segment k))]
    (when (or k reason)
      (cond-> {:kind (if reason :unsafe k)
               :tracked (when git? (contains? (if (= :dir k) tracked-dirs tracked) path))}
        reason (assoc :reason reason)))))

(defn- scan
  "Visit just the requested names at each level, listing a directory once
  for exact-case comparison. :all is for a plain directory, :children for
  checking ownership of one managed directory, including ignored entries."
  [snap ^Path dir prefix requests case-hints?]
  (let [listing (names dir)
        ;; Git may omit an unstaged case-only rename from --others. Follow
        ;; its index spelling to the actual name during inventory only.
        index-alias? (and (:ignore-case? snap) (not case-hints?))
        by-name (if (keyword? requests)
                  (zipmap listing (repeat nil))
                  (group-by first requests))]
    (reduce
     (fn [s segment]
       (let [actual (if (contains? listing segment)
                      segment
                      (when (or case-hints? index-alias?) (alias-of listing segment)))
             path (append-name prefix (or actual segment))]
         (if (or actual (contains? (:submodules s) path))
           (let [p (.resolve dir ^String (or actual segment))
                 known (get-in s [:entries path])
                 entry (or known (inspect s p path (or actual segment)))
                 next-requests (if (= requests :all) :all (keep next (get by-name segment)))]
             (when-not entry (denied! path))
             (let [s' (if known s (remember s path (cond-> entry case-hints? (assoc :probed? true))))]
               (if (and (= :dir (:kind entry)) (or (= actual segment) index-alias?)
                        (or (= :all next-requests) (seq next-requests)))
                 (do
                   ;; An ignored target may be requested after the initial walk.
                   ;; Recheck cached ancestors before listing them again.
                   (when (and known (not= :dir (:kind (inspect s p path actual))))
                     (denied! path))
                   (scan s' p path next-requests case-hints?))
                 s')))
           s)))
     snap (sort (keys by-name)))))

(defn- initial [root git? revision]
  {:root root :git? git? :revision revision :documents {} :skipped []
   :entries {"" {:kind :dir :tracked (when git? false)}}})

(defn working [root]
  (let [dir (path-of root)
        m (marker dir)
        s (initial root (some? m) "working")]
    (if-not m
      (scan s dir "" :all false)
      (do
        (when-not (#{:file :dir} m)
          (fail! 3 "GIT_UNAVAILABLE" "Unsafe Git marker." "Use a regular Git checkout."))
        (let [{:keys [tracked submodules untracked link-files ignore-case?]} (git/inventory root)
              index-set (fn [paths] (if ignore-case?
                                      (into (sorted-set-by String/CASE_INSENSITIVE_ORDER) paths)
                                      (set paths)))
              requests (map segments (concat tracked untracked [".git"]))]
          (scan (-> s
                    (assoc :tracked (index-set tracked)
                           :tracked-dirs (index-set (mapcat parent-dirs tracked))
                           :submodules (index-set submodules)
                           :link-files (index-set link-files)
                           :ignore-case? ignore-case?)
                    (assoc-in [:entries "" :tracked] (boolean (seq tracked))))
                dir "" requests false))))))

(defn probe
  "Probe individual paths, including ignored destinations. Never consult
  runner files when a snapshot is frozen at a commit."
  [{:keys [root entries revision] :as s} paths]
  (let [requests (->> paths (map #(str/replace % #"/$" ""))
                      (remove #(contains? entries %)) (map segments)
                      (filter #(and (seq %) (every? safe-segment? %))))]
    (if (and (= "working" revision) (seq requests))
      (scan s (path-of root) "" requests true)
      s)))

(defn inventory-log [s dir]
  (let [s (probe s [dir])]
    (if (and (= "working" (:revision s)) (= :dir (get-in s [:entries dir :kind])))
      (scan s (safe-path (:root s) dir) dir :children false)
      s)))

(defn- markdown? [path]
  (boolean (re-find #"(?i)\.(?:md|markdown)\z" path)))

(defn- relative [root path from-cwd?]
  (let [p (path-of root)
        value (path-of path)
        absolute (.normalize (if from-cwd? (.toAbsolutePath value) (.resolve p value)))]
    (when-not (.startsWith absolute p) (usage! "PATH escapes the selected project."))
    (str/replace (str (.relativize p absolute)) File/separator "/")))

(defn sources
  ([s path] (sources s path false))
  ([s path from-cwd?]
   (let [rel (if path (relative (:root s) path from-cwd?) "")
         s (if path (probe s [rel]) s)
         prefix (if (empty? rel) "" (str rel "/"))]
     (case (get-in s [:entries rel :kind])
       :file (if (markdown? rel) [rel] (usage! "Named source must be Markdown."))
       :dir (->> (:entries s)
                 (keep (fn [[p entry]]
                         (when (and (= :file (:kind entry)) (not (:probed? entry)) (markdown? p)
                                    (str/starts-with? p prefix)) p)))
                 sort vec)
       (usage! "Named source does not exist or is excluded.")))))

(defn digest
  "Bind arbitrary binary targets without interpreting them as text."
  [s path]
  (when (= :file (get-in s [:entries path :kind]))
    (if (= "working" (:revision s))
      (with-open [in (Files/newInputStream (safe-path (:root s) path) read-options)]
        (let [md (MessageDigest/getInstance "SHA-256")
              buf (byte-array 65536)]
          (loop []
            (let [n (.read in buf)]
              (when (pos? n)
                (.update md buf 0 n)
                (recur))))
          (.formatHex (HexFormat/of) (.digest md))))
      (get-in s [:entries path :oid]))))

(defn- read-local [root path]
  (try
    (with-open [in (Files/newInputStream (safe-path root path) read-options)]
      (str (.decode (.newDecoder StandardCharsets/UTF_8)
                    (ByteBuffer/wrap (.readAllBytes in)))))
    (catch IOException _
      (fail! 5 "READ_FAILED" (str "Cannot read UTF-8 project file: " path)
             "Check encoding, permissions and whether the file changed during analysis."))))

(defn load-texts [s paths]
  (let [{:keys [entries root revision] :as s} (probe s paths)
        files (filterv #(let [e (get entries %)]
                          (and (= :file (:kind e)) (not (contains? e :text))))
                       (sort (set paths)))]
    (cond
      (empty? files) s
      (= revision "working")
      (reduce (fn [m p] (assoc-in m [:entries p :text] (read-local root p))) s files)
      :else (assoc s :entries (git/texts root entries files)))))

(defn complete
  ([s needed] (complete s needed nil))
  ([s needed heading-targets]
   (let [probed (probe s needed)]
     (load-texts probed (filter #(and (contains? (:entries probed) %)
                                      (if heading-targets (contains? heading-targets %) (markdown? %)))
                                needed)))))

(defn- committed [root rev]
  (let [s (initial root true rev)]
    (if (= "empty" rev)
      s
      (let [pairs (git/entries root rev)
            dirs (set (mapcat (comp parent-dirs first) pairs))
            initial-dirs (zipmap (conj dirs "") (repeat {:kind :dir :tracked (boolean (seq pairs))}))]
        (reduce (fn [m [p entry]] (remember m p entry))
                (assoc s :entries initial-dirs) pairs)))))

(defn trees [root base head]
  (when (and (or head (not= base "empty")) (not (#{:file :dir} (marker (path-of root)))))
    (fail! 3 "GIT_UNAVAILABLE" "Git history is unavailable." "Use a regular Git checkout."))
  (when-not (= base "empty") (git/verify! root base))
  (when head (git/verify! root head))
  (let [before (committed root base)
        after (if head (committed root head) (working root))
        changed (cond
                  (nil? head) []
                  (= base "empty") (->> (:entries after)
                                        (keep (fn [[p e]] (when (:oid e) p)))
                                        sort vec)
                  :else (git/changed root base head))]
    {:base before :head after :changedPaths changed}))
