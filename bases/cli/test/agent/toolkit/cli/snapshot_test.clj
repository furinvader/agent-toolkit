(ns agent.toolkit.cli.snapshot-test
  (:require [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.cli.snapshot :as snapshot]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [java.nio.file FileVisitOption Files LinkOption Path]
           [java.nio.file.attribute FileAttribute]))

;; Git for Windows marks loose objects read-only. Only clear that bit for
;; regular objects in this test's disposable repository, never through links.
(defn- delete-fixture! [^Path root ^Path p]
  (let [nofollow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS])]
    (when (and (= (char 92) java.io.File/separatorChar)
               (.startsWith p (.resolve root ".git/objects"))
               (Files/isRegularFile p nofollow)
               (Files/getAttribute p "dos:readonly" nofollow))
      (Files/setAttribute p "dos:readonly" false nofollow))
    (Files/deleteIfExists p)))

(defn- workspace [f]
  (let [p (Files/createTempDirectory "toolkit git ü & " (make-array FileAttribute 0))]
    (try (f (str p))
         (finally
           (with-open [paths (Files/walk p (make-array FileVisitOption 0))]
             (doseq [child (reverse (iterator-seq (.iterator paths)))]
               (delete-fixture! p child)))))))

(defn- git [dir & args]
  (let [pb (ProcessBuilder.
            ^java.util.List
            (into ["git" "-C" dir "-c" "user.name=Test" "-c" "user.email=test@example.invalid"
                   "-c" "core.autocrlf=false" "-c" "commit.gpgsign=false"
                   "-c" "core.hooksPath=disabled-hooks"] args))
        p (.start (.redirectErrorStream pb true))
        output (slurp (.getInputStream p) :encoding "UTF-8")]
    (when-not (zero? (.waitFor p)) (throw (ex-info output {:args args})))
    (str/trim output)))

(defn- file! [dir path s]
  (let [file (io/file dir path)]
    (io/make-parents file)
    (spit file s :encoding "UTF-8")))

(defn- commit! [dir]
  (git dir "add" "--all")
  (git dir "commit" "-m" "test snapshot")
  (git dir "rev-parse" "HEAD"))

(defn- exit [f]
  (try (f) 0 (catch clojure.lang.ExceptionInfo e (:exit (ex-data e)))))

(defn- check
  ([s] (check s nil))
  ([s path]
   (let [sources (snapshot/sources s path)
         s (snapshot/load-texts s sources)
         first-pass (links/analyze s sources)]
     (links/analyze (-> s
                        (assoc :documents (:documents first-pass))
                        (snapshot/complete (:needed first-pass) (:heading-targets first-pass)))
                    sources))))

(defn- comparison [dir b h]
  (let [{:keys [base head changedPaths]} (snapshot/trees dir b h)
        before (:findings (check base))
        after (:findings (check head))]
    {:diff (links/diff before after) :paths changedPaths :findings after}))

(deftest warning-control
  (workspace
   (fn [dir]
     (git dir "init")
     (file! dir "docs/read.md" "[draft](draft.md)\n")
     (is (= ["docs/read.md"] (snapshot/sources (snapshot/working dir) nil)))
     (commit! dir)
     (file! dir "docs/draft.md" "# Draft\n")
     (let [fs (:findings (check (snapshot/working dir)))]
       (is (= [["TARGET_UNTRACKED" :warning "docs/read.md" 1 "draft.md"]]
              (mapv (juxt :code :severity :path :line :target) fs))))
     (git dir "add" "docs/draft.md")
     (is (empty? (:findings (check (snapshot/working dir)))))
     (git dir "update-index" "--skip-worktree" "docs/read.md")
     (is (= 3 (exit #(snapshot/working dir)))))))

(deftest submitted-changes
  (workspace
   (fn [dir]
     (git dir "init")
     (file! dir "docs/read.md" "[old](preexisting.md)\n")
     (file! dir "docs/guide.md" "# Topic\n")
     (file! dir "docs/evidence.md" "# Evidence\n")
     (file! dir "docs/superseded.md" "[evidence](evidence.md)\n[heading](guide.md#topic)\n")
     (let [b (commit! dir)
           _ (file! dir "docs/read.md" "[old](preexisting.md)\n[new](draft.md)\n")
           _ (file! dir "docs/guide.md" "# Renamed\n")
           _ (io/delete-file (io/file dir "docs/evidence.md"))
           h (commit! dir)
           _ (file! dir "docs/draft.md" "# Draft\n")
           local (check (snapshot/working dir))
           delta (comparison dir b h)]
       (is (= {:error 3 :warning 1} (frequencies (map :severity (:findings local)))))
       (is (= [2] (mapv :line (filter #(= :warning (:severity %)) (:findings local)))))
       (is (= {:added 3 :persisting 1 :resolved 0} (:diff delta)))
       (is (= ["docs/evidence.md" "docs/guide.md" "docs/read.md"] (:paths delta)))
       (is (= [["docs/read.md" 1 "LINK_MISSING" "preexisting.md"]
               ["docs/read.md" 2 "LINK_MISSING" "draft.md"]
               ["docs/superseded.md" 1 "LINK_MISSING" "evidence.md"]
               ["docs/superseded.md" 2 "ANCHOR_MISSING" "guide.md#topic"]]
              (mapv (juxt :path :line :code :target) (:findings delta))))
       (is (= {:added 4 :persisting 0 :resolved 0} (:diff (comparison dir "empty" h))))
       (is (= 3 (exit #(snapshot/trees dir (apply str (repeat 40 "0")) h))))
       (is (= 3 (exit #(snapshot/trees dir "--help" h))))
       (file! dir "docs/evidence.md" "# Evidence\n")
       (file! dir "docs/guide.md" "# Topic\n")
       (file! dir "docs/preexisting.md" "# Present\n")
       (is (= delta (comparison dir b h)))
       (let [result (comparison dir h (commit! dir))]
         (is (= {:added 0 :persisting 0 :resolved 4} (:diff result)))
         (is (empty? (:findings result))))))))

(deftest matching-occurrences-and-nul-delimiters
  (workspace
   (fn [dir]
     (git dir "init")
     (let [path (if (= "/" java.io.File/separator) "a\nb\tø 中.md" "a b ø 中.md")
           link "[a](absent)\n"
           _ (file! dir path link)
           b (commit! dir)
           _ (file! dir path (str "\n" link))
           shifted (commit! dir)
           _ (file! dir path (str "\n" link link))
           repeated (commit! dir)]
       (is (= [path] (:paths (comparison dir b shifted))))
       (is (= {:added 0 :persisting 1 :resolved 0}
              (:diff (comparison dir b shifted))))
       (is (= {:added 1 :persisting 1 :resolved 0}
              (:diff (comparison dir shifted repeated))))))))

(deftest ignored-destinations
  (workspace
   (fn [dir]
     (git dir "init")
     (file! dir ".gitignore" "/assets/\n*.MARKDOWN\n")
     (file! dir "read.md" (str "[good](assets/Good.MARKDOWN#title)\n"
                               "![ignored](assets/picture.png)\n"
                               "[wrong](Assets/picture.png)\n"
                               "[bad](assets/Good.MARKDOWN#absent)\n"
                               "[root](%2e%2e/secret)\n"
                               "[drive](C:/secret)\n"
                               "[denied](.git/config)\n"))
     (commit! dir)
     (file! dir "assets/Good.MARKDOWN" "# Title\n")
     (file! dir "assets/picture.png" "img")
     (file! dir "assets/other.md" "[not scanned](missing.txt)")
     (let [s (snapshot/working (snapshot/root dir))
           result (check s)]
       (is (= ["read.md"] (snapshot/sources s nil)))
       (is (= ["assets/other.md"] (snapshot/sources s "assets/other.md")))
       (is (= ["read.md"] (snapshot/sources (snapshot/probe s ["assets/other.md"]) nil)))
       (is (= ["LINK_MISSING"] (mapv :code (:findings (check s "assets/other.md")))))
       (is (= 1 (:files result)))
       (is (= ["TARGET_UNTRACKED" "TARGET_UNTRACKED" "LINK_CASE" "ANCHOR_MISSING"
               "LINK_UNSAFE" "LINK_UNSAFE" "LINK_UNSAFE"]
              (mapv :code (:findings result))))
       (is (= 2 (exit #(snapshot/root (str (io/file dir "assets"))))))
       (is (= 2 (exit #(snapshot/sources s "../outside.md"))))
       (is (= 2 (exit #(snapshot/sources s ".git"))))
       (is (= 2 (exit #(snapshot/sources s "assets/picture.png"))))
       (is (= :file (get-in (snapshot/inventory-log s "assets")
                            [:entries "assets/other.md" :kind])))))))

(deftest confined-files
  (workspace
   (fn [dir]
     (let [project (str (io/file dir "plain"))]
       (file! project "read.md" "[case](docs/Upper.md)\n[nested](nested/other.md)\n")
       (file! project "Docs/Upper.md" "# Title\n")
       (file! project "nested/.git" "not a usable checkout")
       (file! project "nested/other.md" "[no](target)\n")
       (let [s (snapshot/working project)]
         (is (= ["Docs/Upper.md" "read.md"] (snapshot/sources s nil)))
         (is (nil? (get-in s [:entries "read.md" :tracked])))
         (is (= ["LINK_CASE" "LINK_UNSAFE"] (mapv :code (:findings (check s)))))
         (is (= 4 (exit #(snapshot/safe-path project "../other.md"))))
         (is (= 4 (exit #(snapshot/safe-path project "nested/file"))))
         (is (= 3 (exit #(snapshot/working (str (io/file project "nested")))))))
       (when (= "/" java.io.File/separator)
         (testing "a symlink cannot disclose a file outside the selected root"
           (let [outside (io/file dir "outside")]
             (file! (str outside) "secret.md" "# Private\n")
             (Files/createSymbolicLink (.toPath (io/file project "link"))
                                       (.toPath outside) (make-array FileAttribute 0))
             (file! project "read.md" "[unsafe](link/secret.md)\n")
             (let [s (snapshot/working project)]
               (is (= :unsafe (get-in s [:entries "link" :kind])))
               (is (nil? (get-in (snapshot/load-texts s ["link/secret.md"])
                                 [:entries "link/secret.md"])))
               (is (= ["LINK_UNSAFE"] (mapv :code (:findings (check s)))))
               (is (= 4 (exit #(snapshot/safe-path project "link/secret.md"))))))))))))

(deftest missing-binary-object
  (workspace
   (fn [dir]
     (git dir "init")
     (file! dir "read.md" "![ghost](asset.bin)\n")
     (file! dir "asset.bin" "image data")
     (let [h (commit! dir)
           oid (git dir "rev-parse" "HEAD:asset.bin")
           blob (io/file dir ".git" "objects" (subs oid 0 2) (subs oid 2))]
       (is (delete-fixture! (.toPath (io/file dir)) (.toPath blob)))
       (is (= 3 (exit #(snapshot/trees dir "empty" h))))))))

(deftest index-boundaries-and-runner-config
  (workspace
   (fn [dir]
     (git dir "init")
     (git dir "config" "core.symlinks" "false")
     (file! dir "read.md" "[alias](alias.md)\n[module](mod/file.md)\n")
     (let [base (commit! dir)]
       ;; A checkout with symlinks disabled stores the link as a regular
       ;; file. Its index mode must still protect the boundary.
       (file! dir "alias.md" "read.md")
       (let [oid (git dir "hash-object" "-w" "alias.md")]
         (git dir "update-index" "--add" "--cacheinfo" (str "120000," oid ",alias.md")))
       (git dir "update-index" "--add" "--cacheinfo" (str "160000," base ",mod"))
       (git dir "commit" "-qm" "stage boundaries")
       (let [h (git dir "rev-parse" "HEAD")
             s (snapshot/working dir)]
         (is (= ["read.md"] (snapshot/sources s nil)))
         (is (= ["LINK_UNSAFE" "LINK_UNSAFE"] (mapv :code (:findings (check s)))))
         (is (= 2 (exit #(snapshot/sources s "alias.md"))))
         (git dir "config" "diff.ignoreSubmodules" "all")
         (let [frozen (comparison dir base h)]
           (is (= ["alias.md" "mod"] (:paths frozen)))
           (is (= ["LINK_UNSAFE" "LINK_UNSAFE"] (mapv :code (:findings frozen))))
           (git dir "replace" h base)
           (is (= frozen (comparison dir base h)))))))))

(deftest case-only-working-renames
  (workspace
   (fn [dir]
     (git dir "init")
     (git dir "config" "core.ignorecase" "true")
     (file! dir "Docs/read.md" "[wrong](../Docs/read.md)\n[new](draft.md)\n")
     (commit! dir)
     ;; Git can omit case-only renames from the other-files list.
     ;; Go through a third name on case-insensitive filesystems too.
     (let [move! (fn [a b] (Files/move (.toPath (io/file dir a)) (.toPath (io/file dir b))
                                       (make-array java.nio.file.CopyOption 0)))]
       (move! "Docs" "rename")
       (move! "rename" "docs"))
     (file! dir "docs/draft.md" "# Draft\n")
     (let [s (snapshot/working dir)]
       (is (= ["docs/draft.md" "docs/read.md"] (snapshot/sources s nil)))
       (is (true? (get-in s [:entries "docs/read.md" :tracked])))
       (is (= ["LINK_CASE" "TARGET_UNTRACKED"] (mapv :code (:findings (check s)))))))))

(deftest foreign-working-directory
  (workspace
   (fn [dir]
     (git dir "init")
     (file! dir "other/hidden.md" "Unrelated content\n")
     (git dir "config" "core.worktree" (str (io/file dir "other")))
     (is (= 3 (exit #(snapshot/working dir)))))))
