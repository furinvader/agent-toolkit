(ns agent.toolkit.cli.transaction
  "One lock per canonical project. Only known bytes may be replaced or restored."
  (:require [agent.toolkit.cli.acl :as acl]
            [agent.toolkit.cli.schema :refer [fail read-map]]
            [agent.toolkit.cli.snapshot :as snap]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.nio.channels FileChannel OverlappingFileLockException]
           [java.nio.file CopyOption Files LinkOption OpenOption Path StandardCopyOption StandardOpenOption]
           [java.nio.file.attribute FileAttribute PosixFilePermissions]
           [java.security MessageDigest]
           [java.util HexFormat UUID]))

(def ^:private nofollow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
(def ^:private attrs (make-array FileAttribute 0))
(def ^:private moves (into-array CopyOption [StandardCopyOption/ATOMIC_MOVE StandardCopyOption/REPLACE_EXISTING]))
(def ^:private fresh (into-array OpenOption [StandardOpenOption/CREATE_NEW StandardOpenOption/WRITE StandardOpenOption/SYNC]))
(def ^:private posix? (contains? (.supportedFileAttributeViews (java.nio.file.FileSystems/getDefault)) "posix"))
(defn raw [x] (if (string? x) (.getBytes ^String x "UTF-8") x))

(defn sha [s]
  (when (some? s)
    (.formatHex (HexFormat/of) (.digest (MessageDigest/getInstance "SHA-256") ^bytes (raw s)))))

(defn- canonical [x]
  (cond (map? x) (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
                       (map (fn [[k v]] [k (canonical v)]) x))
        (set? x) (vec (sort-by pr-str (map canonical x)))
        (sequential? x) (mapv canonical x)
        (bytes? x) [:bytes (sha x)]
        :else x))

(defn plan-id [data]
  (binding [*print-length* nil *print-level* nil *print-meta* false *print-namespace-maps* false]
    (sha (pr-str (canonical data)))))

(defn stale! []
  (fail 4 "PLAN_STALE" "The preview no longer matches these inputs."
        "Inspect a new preview and obtain fresh approval."))

(defn- exists? [p] (Files/exists p nofollow))
(defn- file-sha [^Path p]
  (when (exists? p)
    (when-not (Files/isRegularFile p nofollow) (stale!))
    (with-open [in (Files/newInputStream p (into-array OpenOption [LinkOption/NOFOLLOW_LINKS]))]
      (sha (.readAllBytes in)))))

(defn- mode [p]
  (when (exists? p)
    (if posix?
      (PosixFilePermissions/toString (Files/getPosixFilePermissions p nofollow))
      (acl/permissions p))))

(defn- set-mode! [p bits]
  (when (and bits posix?) (Files/setPosixFilePermissions p (PosixFilePermissions/fromString bits))))

(defn permissions [root path]
  (let [p (if (= "" path) (.toPath (io/file root)) (snap/safe-path root path))]
    (when (exists? p) [(str (Files/getOwner p nofollow)) (mode p)])))

(defn- state-dir [root]
  (let [home (System/getProperty "user.home")
        state (snap/safe-path home (str ".agent-toolkit-state/" (sha root)))]
    (when (and (exists? state) (.startsWith state (.toPath (io/file root))))
      (fail 4 "STATE_INSIDE_ROOT" "The writer state must be outside this project."))
    state))

(defn private-dir! [^Path p]
  (when-not (exists? p)
    (try
      (Files/createDirectory p (if posix?
                                 (into-array FileAttribute [(PosixFilePermissions/asFileAttribute
                                                             (PosixFilePermissions/fromString "rwx------"))])
                                 attrs))
      (when-not posix? (acl/private! p true))
      (catch java.nio.file.FileAlreadyExistsException _ nil)))
  (when-not posix? (acl/check! p))
  (when-not (and (Files/isDirectory p nofollow)
                 (= (Files/getOwner p nofollow)
                    (Files/getOwner (.toPath (io/file (System/getProperty "user.home"))) nofollow))
                 (or (not posix?) (= "rwx------" (mode p))))
    (fail 4 "OWNERSHIP" "Expected a private directory owned by the current user.")))

(defn- journal ^Path [^Path dir] (.resolve dir "pending.edn"))

(defn- recovery! [paths completed]
  (throw (ex-info "An interrupted write needs review."
                  {:exit 5 :code "RECOVERY_REQUIRED" :stage "recovery"
                   :hint (str "Inspect pending.edn and verified backups in ~/.agent-toolkit-state/<root SHA-256>/. "
                              "Preserve intervening edits. With owner approval, restore the complete previous state. "
                              "Paths " (pr-str paths) ", completed " (pr-str completed))})))

(defn- cleanup! [dir entries root]
  (doseq [{:keys [stage backup after before]} entries
          [base path digest] [[root stage after] [(str dir) backup before]]
          :when path]
    (let [p (snap/safe-path base path)]
      (when (exists? p)
        (when-not (= digest (file-sha p)) (recovery! (mapv :path entries) []))
        (Files/delete p))))
  (Files/deleteIfExists (journal dir)))

(defn- matches-state? [root entries hashes side]
  (and (= hashes (mapv side entries))
       (every? (fn [e]
                 (let [bits (get e (if (= side :before) :mode :new-mode))]
                   (or (nil? (side e))
                       (let [[owner actual] (permissions root (:path e))]
                         (and (or (nil? (:owner e)) (= (:owner e) owner))
                              (or (nil? bits) (= bits actual)))))))
               entries)))

(defn- check-journal! [root dir locked?]
  (when (exists? (journal dir))
    (when-not (Files/isRegularFile (journal dir) nofollow) (recovery! [] []))
    (let [{:keys [entries directories]} (read-map (Files/readString (journal dir)))
          paths (mapv :path entries)
          hashes (mapv #(file-sha (snap/safe-path root %)) paths)
          done (keep-indexed (fn [i e] (when (= (:after e) (nth hashes i)) (:path e))) entries)
          previous? (matches-state? root entries hashes :before)
          leftovers (concat (map :stage entries) (when previous? directories))]
      (if (and (seq entries)
               (or previous? (matches-state? root entries hashes :after))
               (or locked? (not-any? #(exists? (snap/safe-path root %)) leftovers)))
        (when locked? (cleanup! dir entries root))
        (recovery! paths (vec done))))))

(defn- pending! [root dir locked?]
  (try (check-journal! root dir locked?)
       (catch Exception e
         (if (= "RECOVERY_REQUIRED" (:code (ex-data e))) (throw e)
             (recovery! ["pending.edn"] [])))))

(defn inspect! [root]
  (let [dir (state-dir root)]
    (when (exists? dir) (pending! root dir false))))

(defn with-lock [root f]
  (let [^Path dir (state-dir root)]
    (when (.startsWith dir (.toPath (io/file root))) (fail 4 "STATE_INSIDE_ROOT" "Keep writer state outside the project."))
    (private-dir! (.getParent dir))
    (private-dir! dir)
    (with-open [ch (FileChannel/open (.resolve dir "writer.lock")
                                     (into-array OpenOption [StandardOpenOption/CREATE StandardOpenOption/WRITE LinkOption/NOFOLLOW_LINKS]))]
      (let [lock (try (.tryLock ch) (catch OverlappingFileLockException _ nil))]
        (when-not lock (fail 4 "BUSY" "Another writer owns this project lock."))
        (try (pending! root dir true) (f dir) (finally (.release lock)))))))

(defn- check-owner! [p]
  (when (and (exists? p)
             (not= (Files/getOwner p nofollow)
                   (Files/getOwner (.toPath (io/file (System/getProperty "user.home"))) nofollow)))
    (fail 4 "OWNERSHIP" "Cannot establish ownership for replacement.")))

(defn- prepare [root {:keys [path before after executable private]}]
  (let [p (snap/safe-path root path)
        digest (sha before)
        token (str (UUID/randomUUID))
        stage (str (subs path 0 (- (count path) (count (str (.getFileName p))))) ".toolkit-" token)]
    (check-owner! p)
    (when-not (= digest (file-sha p)) (stale!))
    (when (and digest posix? (> (long (Files/getAttribute p "unix:nlink" nofollow)) 1))
      (fail 4 "OWNERSHIP" "Refusing to replace a multiply linked file."))
    (let [original (mode p)]
      (when (:readonly original) (fail 4 "OWNERSHIP" "Refusing to replace a read-only file."))
      {:path path :stage stage :backup (when digest (str token ".bak"))
       :owner (str (Files/getOwner (.toPath (io/file (System/getProperty "user.home"))) nofollow))
       :mode original :new-mode (cond (not posix?) original
                                      executable "rwx------" private "rw-------" :else original)
       :before digest :after (sha after)})))

(defn- durable-write!
  ([path content] (durable-write! path content fresh false))
  ([path content options] (durable-write! path content options false))
  ([path content options private?]
   ;; A replacement must never expose private content under the caller's
   ;; default umask while it is being staged beside the destination.
   (with-open [channel (if (and posix? private?)
                         (FileChannel/open path (set options)
                                           (into-array FileAttribute [(PosixFilePermissions/asFileAttribute
                                                                       (PosixFilePermissions/fromString "rw-------"))]))
                         (FileChannel/open path ^"[Ljava.nio.file.OpenOption;" options))]
     (let [buf (java.nio.ByteBuffer/wrap (raw content))]
       (while (.hasRemaining buf) (.write channel buf))
       (.force channel true)))))

(defn- stage! [original tmp content bits]
  ;; On NTFS copying the existing file preserves both the DACL and its
  ;; inheritance protection. Do this before writing replacement bytes.
  (if (and (not posix?) bits)
    (do
      (when-not (= bits (mode original)) (stale!))
      (Files/copy ^Path original ^Path tmp (into-array CopyOption [LinkOption/NOFOLLOW_LINKS
                                                                   StandardCopyOption/COPY_ATTRIBUTES]))
      (when-not (= bits (mode tmp))
        (fail 4 "OWNERSHIP" "Cannot preserve the destination ACL."))
      (durable-write! tmp content (into-array OpenOption [LinkOption/NOFOLLOW_LINKS
                                                          StandardOpenOption/TRUNCATE_EXISTING
                                                          StandardOpenOption/WRITE])))
    (do (durable-write! tmp content fresh (some? bits))
        (set-mode! tmp bits))))

(defn- identity-at [^Path p]
  ;; File keys distinguish a replacement by another editor even if bytes match.
  (when (exists? p)
    [(.fileKey (Files/readAttributes p java.nio.file.attribute.BasicFileAttributes nofollow))
     (str (Files/getOwner p nofollow)) (mode p)]))

(defn- restore! [root dir entries moved]
  ;; A competing writer can create a planned file before our move. Never
  ;; infer that we wrote a file just because its bytes match the preview.
  (doseq [{:keys [path before after stage backup mode]} (reverse entries)
          :when (contains? moved path)]
    (let [p (snap/safe-path root path)
          current (file-sha p)]
      (when (and (= current after) (= (moved path) (identity-at p)))
        (if-not backup
          (Files/delete p)
          (let [copy (snap/safe-path (str dir) backup)
                tmp (snap/safe-path root stage)]
            (when-not (= before (file-sha copy)) (recovery! [path] []))
            (stage! p tmp (Files/readAllBytes copy) mode)
            (when-not (and (= current (file-sha (snap/safe-path root path)))
                           (= (moved path) (identity-at p))) (recovery! [path] []))
            (Files/move tmp p moves))))))
  (when-not (matches-state? root entries (mapv #(file-sha (snap/safe-path root (:path %))) entries) :before)
    (recovery! (mapv :path entries)
               (mapv :path (filter #(and (contains? moved (:path %))
                                         (= (:after %) (file-sha (snap/safe-path root (:path %))))) entries))))
  (pending! root dir true))

(defn- parent-paths [path]
  (butlast (reductions #(str %1 "/" %2) (str/split path #"/"))))

(defn- parents! [root path private? created]
  (doseq [parent (parent-paths path)]
    (let [p (snap/safe-path root parent)
          missing? (not (exists? p))]
      (if private? (private-dir! p)
          (when missing? (Files/createDirectory p attrs)))
      (when missing? (vswap! created conj parent)))))

(defn- remove-empty! [root created]
  (doseq [parent (reverse created)]
    (try
      (let [p (snap/safe-path root parent)]
        (when (Files/isDirectory p nofollow) (Files/delete p)))
      (catch java.nio.file.DirectoryNotEmptyException _ nil))))

(defn transact!
  "Must be called under with-lock. The hook is for fault-injection tests."
  ([root dir changes verify] (transact! root dir changes verify (constantly nil)))
  ([root ^Path dir changes verify after-move]
   (when (seq changes)
     (let [entries (mapv #(prepare root %) changes)
           paths (mapv :path entries)
           ;; Keep only directories created by this attempt, in creation order.
           created (volatile! [])
           moved (volatile! {})
           directories (->> paths (mapcat parent-paths) distinct
                            (remove #(exists? (snap/safe-path root %))) vec)
           draft (.resolve dir (str (UUID/randomUUID) ".edn"))]
       (when-not (= (count paths) (count (set paths))) (stale!))
       (Files/write draft ^bytes (raw (pr-str {:entries entries :directories directories})) fresh)
       (Files/move draft (journal dir) moves)
       (try
         (doseq [[{:keys [stage backup new-mode]} {:keys [path before after private]}] (map vector entries changes)]
           (when backup (durable-write! (.resolve dir ^String backup) before))
           (parents! root path private created)
           (let [tmp (snap/safe-path root stage)]
             (stage! (snap/safe-path root path) tmp after new-mode)))
         (doseq [{:keys [stage path before after mode new-mode]} entries]
           (let [p (snap/safe-path root path)
                 tmp (snap/safe-path root stage)]
             (check-owner! p)
             (when-not (and (= before (file-sha p)) (= mode (agent.toolkit.cli.transaction/mode p))
                            (or (nil? new-mode) (= new-mode (agent.toolkit.cli.transaction/mode tmp)))
                            (= after (file-sha tmp))) (stale!))
             (let [staged (identity-at tmp)]
               (Files/move tmp p moves)
               (vswap! moved assoc path staged))
             (when-not (and (= after (file-sha p))
                            (or (nil? new-mode) (= new-mode (agent.toolkit.cli.transaction/mode p)))) (stale!))
             (after-move path)))
         (verify)
         (catch Exception e
           (try (restore! root dir entries @moved)
                (remove-empty! root @created)
                (catch Exception reason
                  (if (= "RECOVERY_REQUIRED" (:code (ex-data reason))) (throw reason)
                      (recovery! paths []))))
           (if (:exit (ex-data e)) (throw e)
               (throw (ex-info "Write failed. Prior file bytes restored."
                               {:code "WRITE_FAILED" :stage "replace" :exit 5
                                :hint "Check file access before retrying."} e)))))
       (cleanup! dir entries root)))))
