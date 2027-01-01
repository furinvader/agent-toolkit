(ns agent.toolkit.cli.core-test
  (:require [agent.toolkit.cli.catalog :as cat]
            [agent.toolkit.cli.core :as cli]
            [agent.toolkit.cli.schema :as schema]
            [agent.toolkit.cli.transaction :as tx]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(defn- fixture [f]
  (let [dir (.toFile (Files/createTempDirectory "toolkit-cli-" (make-array FileAttribute 0)))]
    (try
      (is (zero? (:exit (shell/sh "git" "init" "-q" :dir dir))))
      (f (.getCanonicalPath dir))
      (finally (run! io/delete-file (reverse (file-seq dir)))))))

(defn- exit [args] (:exit (cli/run args)))
(defn- data [args] (get-in (cli/run args) [:envelope :data]))

(deftest closed-inputs
  (doseq [s ["{} {}" "#_other {}" "^:tag {}" "{:schema 1 :schema 1}" "{:schema 1 :a #inst \"2026-03-10\"}"
             "{:schema 1 :test #uuid \"db9c5644-8dda-4119-8fed-173fa86eb2e3\"}"
             "{:a #local []}" "{:x nested}" "{:x []} :end" "#=(System/exit 1)"]]
    (is (thrown? clojure.lang.ExceptionInfo (schema/read-map s))))
  (doseq [s ["{:schema 1 :a 2}" "{:schema 1 :context {:guides [\"../go\"]}}"
             "{:schema 1 :decisions {:format :toolkit-v1 :dir \"/out\"}}"
             "{:schema 1 :context {:guides [\"C:/docs\"]}}" "{:schema 1 :decisions {}}"]]
    (is (thrown? clojure.lang.ExceptionInfo (schema/settings s false))))
  (is (thrown? clojure.lang.ExceptionInfo (schema/settings "{:schema 1 :decisions {:format :a :dir \"docs\"}}" true)))
  (is (thrown? Exception (cli/encode {:a/id 1 "a/id" 2})))
  (is (= "{\"a/id\":1,\"b/id\":2}" (cli/encode {:b/id 2 :a/id 1})))
  (let [tools (:tools @cat/packaged)]
    (doseq [bad [(conj tools (first tools)) (assoc-in tools [0 :command] "info")
                 (assoc-in tools [0 :unexpected] 1) (assoc-in tools [1 :tags] ["a" "a"])
                 (assoc-in tools [1 :operations "init" :access] :read-project)
                 (update-in tools [1 :operations] dissoc "init")]]
      (is (thrown? clojure.lang.ExceptionInfo (cat/compile-catalog bad))))))

(deftest argument-grammar
  (doseq [argv [["nope"] ["--json" "--json"] ["list" "--root" "a" "--root=b"]
                ["search"] ["list" "x"] ["info" "bad"] ["help" "decisions" "maybe"]
                ["check-links" "--unknown"] ["list" "--root="] ["--root" "-x" "list"]
                ["decisions" "check" "--ci"] ["decisions" "show" "--id" "a" "--topic" "b"]
                ["decisions" "list" "--apply"] ["decisions" "check" "--dry-run"]
                ["decisions" "init" "--dry-run" "--apply"] ["check-links" "--base" "empty"]
                ["decisions" "new" "abc" "--topic" "format"] ["search" ""]]]
    (is (= 2 (exit argv)) (pr-str argv)))
  (is (= (data ["help" "decisions" "accept"]) (data ["decisions" "accept" "--help"])))
  (is (= ["check-links" "decisions"] (mapv :command (:tools (data ["--json" "list"])))))
  (is (= ["check-links" "markdown"] (:dependencies (data ["info" "decisions"]))))
  (is (= ["check-links"] (mapv :command (:tools (data ["search" "local" "LINKS"])))))
  (is (= [] (:tools (data ["search" "--" "--json"]))))
  (is (= 0 (exit ["--root=-space" "list"])))
  (is (= 0 (exit [])))
  (fixture
   (fn [root]
     (spit (io/file root ".agent-toolkit.edn") "not-edn")
     (is (= 2 (exit ["--root" root "check-links"])))
     (doseq [argv [["list"] ["info" "decisions"] ["help"] ["search" "a"]]]
       (is (= 0 (exit (into ["--root" root] argv))))))))

(deftest approval-and-stale-inputs
  (fixture
   (fn [root]
     (let [invoke ["--root" root "decisions"]
           init (conj invoke "init")
           settings (io/file root ".agent-toolkit.edn")
           old "{:schema 1 ; keep this comment\n :context {:guides []}}\n"
           _ (spit settings old)
           plan (:planId (data init))
           apply-plan (fn [args id] (cli/run (into args ["--apply" "--approve" id])))
           draft (io/file root "draft.txt")
           target (io/file root "evidence.bin")
           new-op (into invoke ["new" "alpha" "--topic" "format" "--body" "draft.txt" "--date" "2027-01-01"])]
       (is (= plan (:planId (data (into init ["--dry-run" "--json"])))))
       (is (= 4 (exit (conj init "--apply"))))
       (is (= old (slurp settings)))
       (is (not (.exists (io/file root "docs"))))
       (is (= 0 (:exit (apply-plan init plan))))
       (is (str/includes? (slurp settings) "; keep this comment"))
       (is (empty? (:changes (data init))))
       (spit draft (str (slurp (io/file root "docs/decisions/template.md")) "\n[asset](../../evidence.bin)\n"))
       (is (= 1 (exit new-op)))
       (spit target "one")
       (let [preview (data new-op)
             id (:planId preview)]
         (is (seq (:changes preview)))
         (is (empty? (:findings preview)))
         (spit target "two")
         (is (= "PLAN_STALE" (get-in (apply-plan new-op id) [:envelope :error :code])))
         (spit target "one")
         (spit draft "altered" :append true)
         (is (= 4 (:exit (apply-plan new-op id))))
         (is (not (.exists (io/file root "docs/decisions/alpha.md")))))))))

(defn- caught [f]
  (try (f) nil (catch clojure.lang.ExceptionInfo e (ex-data e))))

(deftest every-replacement-boundary
  (fixture
   (fn [root]
     (let [paths ["a" "b" "c" "d" "e"]
           file #(io/file root %)
           changes (mapv (fn [p] {:path p :before (when (not= "c" p) "old") :after "new"}) paths)
           write (fn [hook] (tx/with-lock root #(tx/transact! root % changes (constantly nil) hook)))]
       (doseq [{:keys [path before]} changes :when before] (spit (file path) before))
       (doseq [stop (butlast paths)]
         (testing (str "After " stop)
           (is (= 5 (:exit (caught #(write (fn [p] (when (= stop p) (throw (Exception. "fault")))))))))
           (is (= ["old" "old" nil "old" "old"] (mapv #(when (.exists (file %)) (slurp (file %))) paths)))))
       (let [failure (caught #(write (fn [p] (when (= "b" p)
                                               (spit (file "a") "editor")
                                               (throw (Exception. "fault"))))))]
         (is (= "RECOVERY_REQUIRED" (:code failure)))
         (is (= "editor" (slurp (file "a"))))
         (is (= "old" (slurp (file "b"))))
         (is (= "recovery" (:stage (caught #(tx/inspect! root)))))
         (spit (file "a") "old")
         (tx/with-lock root (fn [_] nil))
         (is (nil? (tx/inspect! root))))))))

(deftest interrupted-process
  (fixture
   (fn [root]
     (let [call (fn [hook] (tx/with-lock root
                             #(tx/transact! root % [{:path "nested/a" :before nil :after "one"}
                                                    {:path "nested/b" :before nil :after "two"}]
                                            (constantly nil) hook)))]
       (is (= 5 (:exit (caught #(call (fn [_] (throw (Exception. "fault"))))))))
       (is (not (.exists (io/file root "nested"))))
       ;; A process death bypasses the normal Exception rollback path.
       (is (thrown? Error (call (fn [_] (throw (Error. "interruption"))))))
       (is (= "one" (slurp (io/file root "nested/a"))))
       (is (not (.exists (io/file root "nested/b"))))
       (let [res (cli/run ["decisions" "init" "--root" root])]
         (is (= 5 (:exit res)))
         (is (= "RECOVERY_REQUIRED" (get-in res [:envelope :error :code])))
         (is (str/includes? (get-in res [:envelope :error :hint]) "nested/a")))
       (io/delete-file (io/file root "nested/a"))
       (tx/with-lock root (fn [_] nil))
       (is (empty? (seq (.list (io/file root "nested")))))))))

(deftest settings-and-incoming-links
  (fixture
   (fn [root]
     (let [init ["decisions" "init" "--root" root]
           cfg (io/file root ".agent-toolkit.edn")
           readme (io/file root "README.md")
           settings "{:schema 1 :context {:guides [\"hidden/\"]}}\n"]
       (spit cfg "{:schema 1 :decisions {:format :other :dir \"docs/old\"}}")
       (is (= 3 (exit init)))
       (is (= 0 (exit ["check-links" "--root" root])))
       (spit cfg settings)
       (spit (io/file root ".gitignore") "hidden/\n")
       (.mkdir (io/file root "hidden"))
       (spit (io/file root "hidden/.git") "fixture marker")
       (is (= 2 (exit ["check-links" "--root" root])))
       (io/delete-file (io/file root "hidden/.git"))
       (spit readme "[inbound](docs/decisions/README.md#manual)\n[old](absent)\n")
       ;; Creating a previously absent file changes LINK_MISSING to
       ;; ANCHOR_MISSING. The new finding blocks even this initial plan.
       (is (= ["ANCHOR_MISSING"] (mapv :code (:findings (data init)))))
       (spit readme "[old](absent)\n")
       (let [preview (data init)]
         (is (= 1 (count (:unrelated preview))))
         (is (= 0 (exit (into init ["--apply" "--approve" (:planId preview)])))))
       (spit readme "[inbound](docs/decisions/README.md#manual)\n" :append true)
       (spit (io/file root "docs/decisions/README.md") "\n## Manual\n" :append true)
       (let [generate ["decisions" "generate" "--root" root]
             repair (data generate)]
         (is (= 1 (exit generate)))
         (is (= ["ANCHOR_MISSING"] (mapv :code (:findings repair))))
         (is (= 1 (count (:unrelated repair))))
         (is (= 1 (exit (into generate ["--apply" "--approve" (:planId repair)]))))
         (is (str/includes? (slurp (io/file root "docs/decisions/README.md")) "Manual")))))))

(deftest settings-input-depth
  (let [long-name (apply str (repeat 12000 "x"))
        deep (str "{:schema 1 :context " (apply str (repeat 5000 "[")) (apply str (repeat 5000 "]")) "}")]
    (is (= {:schema 1 :context {:guides [long-name]}}
           (try (schema/settings (pr-str {:schema 1 :context {:guides [long-name]}}) false)
                (catch StackOverflowError _ :overflow))))
    (is (= 2 (try (:exit (caught #(schema/settings deep false))) (catch StackOverflowError _ :overflow))))))

(deftest invalid-command-routing
  (is (= "decisions new" (get-in (cli/run ["decisions" "--json" "--root=." "new" "--bad"])
                                 [:envelope :command])))
  (is (= 2 (exit ["help" "decisions new"]))))

(deftest adoption-conflicts
  (fixture
   (fn [root]
     (let [init ["decisions" "init" "--root" root]]
       (is (= 2 (exit (into init ["--dir" ".agent-toolkit.edn/log"]))))
       (io/make-parents (io/file root "architecture/0007-queue.md"))
       (spit (io/file root "architecture/0007-queue.md") "# Queue\n\nStatus - accepted by board\n")
       (is (= "CONVENTION_CONFLICT" (get-in (cli/run init) [:envelope :error :code])))
       (is (not (.exists (io/file root ".agent-toolkit.edn"))))))))

(deftest permission-bound-preview
  (when (= "/" java.io.File/separator)
    (fixture
     (fn [root]
       (let [init ["decisions" "init" "--root" root]
             file (io/file root "target.bin")]
         (spit (io/file root "read.md") "[proof](target.bin)\n")
         (spit file "evidence")
         (let [id (:planId (data init))]
           (is (some? id))
           (is (.setExecutable file true true))
           (is (= "PLAN_STALE" (get-in (cli/run (into init ["--apply" "--approve" id]))
                                       [:envelope :error :code])))
           (is (not (.exists (io/file root ".agent-toolkit.edn"))))))))))

(deftest competing-replacement
  (fixture
   (fn [root]
     (let [changes [{:path "a" :before "old" :after "new"}
                    {:path "b" :before nil :after "other"}]
           a (io/file root "a")
           b (io/file root "b")
           call (fn [hook] (tx/with-lock root #(tx/transact! root % changes (constantly nil) hook)))]
       (spit a "old")
       ;; A competing process creates b after a moves. Even identical bytes belong to it.
       (let [result (caught #(call (fn [_] (spit b "other"))))]
         (is (= "RECOVERY_REQUIRED" (:code result)))
         (is (= "old" (slurp a)))
         (is (and (.exists b) (= "other" (slurp b)))))
       (when (.exists b) (io/delete-file b))
       (tx/with-lock root (constantly nil))
       (when (= "/" java.io.File/separator)
         (let [result (caught #(call (fn [_]
                                       (.setExecutable a true true)
                                       (throw (Exception. "fault")))))]
           (is (= "RECOVERY_REQUIRED" (:code result)))
           (is (.canExecute a))
           (is (= "new" (slurp a)))
           (.setExecutable a false false)
           (spit a "old")
           (tx/with-lock root (constantly nil))))))))
