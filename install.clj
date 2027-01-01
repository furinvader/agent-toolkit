(ns install
  "Preview and activate one previously built release from a trusted checkout."
  (:require [agent.toolkit.cli.acl :as acl]
            [agent.toolkit.cli.schema :as schema]
            [agent.toolkit.cli.snapshot :as snap]
            [agent.toolkit.cli.transaction :as tx]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.nio.file Files LinkOption OpenOption Path]
           [java.nio.file.attribute PosixFilePermissions]))

(def ^:private nofollow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
(def ^:private posix? (contains? (.supportedFileAttributeViews (java.nio.file.FileSystems/getDefault)) "posix"))
(def ^:private assets
  {"catalog.edn" "bases/cli/resources/agent-toolkit/catalog.edn"
   "NOTICES.txt" "NOTICES.txt"
   "skills/review-markdown/SKILL.md" "skills/review-markdown/SKILL.md"
   "skills/manage-decisions/SKILL.md" "skills/manage-decisions/SKILL.md"})
(def ^:private launchers
  {"bin/toolkit" "launchers/toolkit" "bin/toolkit.ps1" "launchers/toolkit.ps1"})
(def ^:private versions
  {:toolkit "0.1.0" :clojure "1.12.8" :data.json "2.5.2" :tools.cli "1.4.256"
   :commonmark "0.33.0" :spec.alpha "0.5.238" :core.specs.alpha "0.4.74" :java-minimum 21})

(defn- require! [ok message]
  (when-not ok
    (schema/fail 4 "INSTALL_CONFLICT" message
                 "Check the trusted source, build receipt, ownership and previous installation. Preserve any edits.")))

(defn- git [& args]
  (let [builder (ProcessBuilder. ^java.util.List
                 (into ["git" "--no-replace-objects" "-c" "core.fsmonitor=false"] args))
        env (.environment builder)]
    (doseq [k ["GIT_DIR" "GIT_WORK_TREE" "GIT_INDEX_FILE" "GIT_COMMON_DIR"]]
      (.remove env k))
    (.putAll env {"GIT_OPTIONAL_LOCKS" "0" "GIT_NO_LAZY_FETCH" "1" "GIT_ALLOW_PROTOCOL" ""})
    (let [p (.start (.redirectErrorStream builder true))
          out (slurp (.getInputStream p) :encoding "UTF-8")]
      (require! (zero? (.waitFor p)) "Git could not identify the release sources.")
      out)))

(defn- revision? [x]
  (and (string? x) (re-matches #"[0-9a-f]{40}(?:[0-9a-f]{24})?" x)))

(defn- read-bytes [root path]
  (let [p (snap/safe-path root path)]
    (require! (Files/isRegularFile p nofollow) (str "Missing or unsafe file " path))
    (with-open [in (Files/newInputStream p (into-array OpenOption [LinkOption/NOFOLLOW_LINKS]))]
      (.readAllBytes in))))

(defn- read-data [root path]
  (schema/read-map (String. ^bytes (read-bytes root path) "UTF-8")))

(defn- hashes [files]
  (into (sorted-map) (for [[p content] files] [p (tx/sha content)])))

(defn- release-dir [revision]
  (require! (revision? revision) "Invalid release identifier.")
  (str "releases/" revision "/"))

(defn- skill-index [root revision]
  (str "# Installed Agent Toolkit skills\n\n"
       (str/join "\n\n"
                 (for [[name trigger] [["review-markdown" "Review links, images and documentation integrity."]
                                       ["manage-decisions" "Find, review and manage architecture decisions."]]
                       :let [dir (io/file root (str (release-dir revision) "skills/" name))]]
                   (str "- [" name "](<" (str/replace (.toASCIIString (.toURI dir)) #"/?$" "") "/" ">) " trigger
                        "\n  Absolute folder `" dir "`")))
       "\n"))

(defn- source [root]
  (let [cwd (.getCanonicalPath (io/file "."))
        revision (str/trim (git "rev-parse" "--verify" "HEAD"))]
    (require! (and (revision? revision)
                   (str/blank? (git "rev-parse" "--show-prefix"))
                   (empty? (git "status" "--porcelain=v1" "-z" "--untracked-files=all")))
              "A clean, identified Git checkout is required.")
    (apply git "ls-files" "--error-unmatch" "--" (concat (vals assets) (vals launchers)))
    (let [receipt (read-data cwd "projects/toolkit/target/build.edn")
          jar (read-bytes cwd "projects/toolkit/target/toolkit.jar")
          load-files (fn [paths] (into (sorted-map) (for [[p f] paths] [p (read-bytes cwd f)])))]
      (require! (and (= revision (:revision receipt)) (= (:sha256 receipt) (tx/sha jar)))
                "The artifact does not match the clean checkout and its build receipt.")
      {:checkout cwd :revision revision :receipt receipt
       :files (assoc (load-files assets) "toolkit.jar" jar)
       :shared (assoc (load-files launchers) "SKILLS.md" (skill-index root revision))})))

(defn- check-private! [^Path p directory? executable?]
  (require! (and (if directory? (Files/isDirectory p nofollow) (Files/isRegularFile p nofollow))
                 (= (Files/getOwner p nofollow)
                    (Files/getOwner (.toPath (io/file (System/getProperty "user.home"))) nofollow)))
            "Private installation paths must be owned by the user.")
  (if posix?
    (require! (and (= (if (or directory? executable?) "rwx------" "rw-------")
                      (PosixFilePermissions/toString (Files/getPosixFilePermissions p nofollow)))
                   (or directory? (= 1 (Files/getAttribute p "unix:nlink" nofollow))))
              "Unexpected permissions or hard link in private installation.")
    (acl/check! p)))

(defn- expected-tree [paths]
  (reduce (fn [tree path]
            (let [parts (str/split path #"/")]
              (reduce (fn [m i]
                        (update m (str/join "/" (take i parts)) (fnil conj #{}) (nth parts i)))
                      tree (range (count parts)))))
          {"" #{}} paths))

(defn- verify-tree! [root expected]
  (doseq [[dir allowed] (expected-tree (keys expected))]
    (let [path (if (empty? dir) (.toPath (io/file root)) (snap/safe-path root dir))]
      (check-private! path true false)
      (with-open [stream (Files/newDirectoryStream path)]
        (let [found (into #{} (map #(str (.getFileName ^Path %))) stream)
              personal? (and (= "" dir) (contains? found "config.edn"))]
          (when personal?
            (require! (Files/isRegularFile (snap/safe-path root "config.edn") nofollow)
                      "Personal configuration must be a regular file."))
          (require! (= (cond-> found personal? (disj "config.edn")) allowed)
                    "Missing or unmanaged installation entries.")))))
  (doseq [[path digest] expected]
    (check-private! (snap/safe-path root path) false (= path "bin/toolkit"))
    (require! (= digest (tx/sha (read-bytes root path))) (str "Edited installed file " path))))

(defn- pointer [revision jar-hash manifest-hash]
  (str "{:schema 1 :revision " (pr-str revision) " :sha256 " (pr-str jar-hash)
       " :manifest " (pr-str manifest-hash) "}\n"))

(defn- release-state [root revision expected-hash]
  (let [prefix (release-dir revision)
        path (str prefix "manifest.edn")
        digest (tx/sha (read-bytes root path))
        m (read-data root path)]
    (require! (and (= expected-hash digest) (= 1 (:schema m)) (= revision (:revision m))
                   (= (set (keys (:files m))) (conj (set (keys assets)) "toolkit.jar"))
                   (= (set (keys (:shared m))) (conj (set (keys launchers)) "SKILLS.md"))
                   (map? (:prior m)))
              "Modified or incompatible release manifest.")
    {:manifest m
     :files (into {path digest} (for [[p h] (:files m)] [(str prefix p) h]))}))

(defn- installed [root]
  (let [dir (.toPath (io/file root))]
    (when (Files/exists dir nofollow)
      (check-private! dir true false)
      (if (Files/exists (snap/safe-path root "active.edn") nofollow)
        (let [{:keys [revision sha256 manifest]} (read-data root "active.edn")
              state (release-state root revision manifest)
              m (:manifest state)
              prev (:prior m)
              _ (require! (and (not (contains? prev revision))
                               (= sha256 (get-in m [:files "toolkit.jar"])))
                          "Inconsistent activation pointer.")
              index (assoc (:shared m) "active.edn" (tx/sha (pointer revision sha256 manifest)))
              old (map (fn [[r h]] (:files (release-state root r h))) prev)
              all (apply merge index (:files state) old)]
          (verify-tree! root all)
          {:revision revision :prior (into (sorted-map) (assoc prev revision manifest)) :files all})
        (do (verify-tree! root {}) nil)))))

(defn- plan [root]
  (let [{:keys [checkout revision receipt files shared]} (source root)
        previous (installed root)
        live (:revision previous)
        old (:files previous)
        prefix (release-dir revision)
        manifest (str (pr-str {:schema 1 :revision revision :versions versions
                               :files (hashes files) :shared (hashes shared)
                               :prior (dissoc (or (:prior previous) (sorted-map)) revision)}) "\n")
        immutable (into (sorted-map)
                        (for [[p content] (assoc files "manifest.edn" manifest)]
                          [(str prefix p) content]))
        proposed (concat immutable shared
                         [["active.edn" (pointer revision (tx/sha (files "toolkit.jar")) (tx/sha manifest))]])
        changes (vec
                 (for [[p content] proposed
                       :let [before (get old p)]
                       :when (not= before (tx/sha content))]
                   (do
                     (require! (not (and before (contains? immutable p)))
                               "A release is immutable. Use a new clean revision.")
                     {:path p :private true :executable (= p "bin/toolkit")
                      :before (when before (read-bytes root p)) :after content})))
        id (tx/plan-id {:schema 1 :operation :install :root root :checkout checkout
                        :build receipt :state previous :writes changes})]
    (require! (or (= live revision) (not (contains? (:prior previous) revision)))
              "Reactivation of an earlier release is unsupported.")
    {:planId id :root root :revision revision :changes changes}))

(defn- display [{:keys [planId root revision changes]} applied?]
  (println "Installation root" root)
  (println "Revision" revision)
  (doseq [{:keys [path before after]} changes]
    (println (if before "Replace" "Create") path (or (tx/sha before) "absent") "->" (tx/sha after)))
  (when (empty? changes) (println "No changes."))
  (println "Plan ID" planId)
  (println (if applied? "Applied." "Preview only."))
  (println "Add to PATH manually" (str (io/file root "bin")))
  (println "Register either skill folder manually using" (str (io/file root "SKILLS.md"))))

(defn run [{:keys [apply approve] :as opts}]
  (schema/require-valid (and (every? #{:apply :approve} (keys opts))
                             (or (nil? apply) (boolean? apply))
                             (or apply (not (contains? opts :approve))))
                        "Use :apply true with :approve and the quoted plan ID.")
  (when (and apply (not (and (string? approve) (re-matches #"[0-9a-f]{64}" approve))))
    (schema/fail 4 "APPROVAL_REQUIRED" "Approval must be the reviewed plan ID as an EDN string."))
  (let [home (.getCanonicalPath (io/file (System/getProperty "user.home")))
        path (snap/safe-path home ".agent-toolkit")
        root (str path)]
    (tx/inspect! root)
    (if-not apply
      (display (plan root) false)
      (tx/with-lock
        root
        (fn [dir]
          (let [{:keys [planId changes revision] :as preview} (plan root)]
            (when-not (= planId approve) (tx/stale!))
            (tx/private-dir! path)
            (tx/transact! root dir changes
                          (fn []
                            (require! (= revision (:revision (installed root)))
                                      "Activation verification failed.")))
            (display preview true)))))))
