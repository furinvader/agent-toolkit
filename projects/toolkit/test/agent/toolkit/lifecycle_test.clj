(ns agent.toolkit.lifecycle-test
  "Exercise the public CLI and real Git trees in a throwaway repository."
  (:require [agent.toolkit.cli.core :as cli]
            [agent.toolkit.markdown.interface :as markdown]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [java.nio.file Files Path FileVisitOption LinkOption]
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

(defn- git [root & args]
  (let [{:keys [exit out err]}
        (apply shell/sh "git" "-C" root "-c" "user.name=Toolkit fixture"
               "-c" "user.email=fixture@example.invalid" "-c" "commit.gpgsign=false"
               "-c" "core.hooksPath=.git/disabled-hooks" "-c" "core.autocrlf=false" args)]
    (when-not (zero? exit) (throw (ex-info err {:args args})))
    (str/trim out)))

(defn- commit! [root message]
  (git root "add" "-A" "--" ".")
  (git root "commit" "-q" "-m" message)
  (git root "rev-parse" "HEAD"))

(defn- put! [root path text]
  (let [file (io/file root path)]
    (io/make-parents file)
    (spit file text :encoding "UTF-8")))

(defn- contents [root path]
  (slurp (io/file root path) :encoding "UTF-8"))

(defn- invoke [root expected & args]
  (let [argv (into ["--json" "--root" root] args)
        original markdown/parse
        seen (atom [])
        record (fn [{:keys [path text] :as input}]
                 (swap! seen conj [path text])
                 (original input))
        {:keys [exit envelope]} (with-redefs [markdown/parse record] (cli/run argv))]
    (is (= (count @seen) (count (set @seen))) (str "Repeated parse in " args))
    (is (= expected exit) (pr-str [args (:error envelope) (get-in envelope [:data :findings])]))
    (if (:error envelope) (:error envelope) (:data envelope))))

(defn- change! [root & args]
  (let [preview (apply invoke root 0 "decisions" args)
        plan (:planId preview)]
    (is (= false (:applied preview)))
    (is (and plan (re-matches #"[0-9a-f]{64}" plan)))
    (doseq [{:keys [path before]} (:changes preview)]
      (is (if (nil? before)
            (not (.exists (io/file root path)))
            (= before (contents root path)))))
    (let [actual (apply invoke root 0 "decisions" (concat args ["--apply" "--approve" plan]))]
      (is (:applied actual))
      (is (= plan (:planId actual)))
      (is (= (:changes preview) (:changes actual)))
      (doseq [{:keys [path after]} (:changes actual)]
        (is (= after (contents root path))))
      actual)))

(def ^:private day "2026-03-10")
(def ^:private topic "tool-descriptors")
(def ^:private original "describe-tools-with-edn")
(def ^:private historical "docs/decisions/describe-tools-with-edn.md")
(def ^:private slot "> **Current** · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->")
(def ^:private fixture
  (str "# Describe tools in EDN\n\n## Decision\n\n" slot
       "\n\nEach command has an EDN descriptor.\n\n## Context\n\n"
       "The catalog needs data it can read without running project code.\n\n## Options\n\n"
       "YAML would require another parser.\n\n## Consequences\n\n"
       "Keep agent compatibility separate. See [evidence](../format.md#types).\n\n## Record\n\n"
       "```edn\n{:topic \"tool-descriptors\" :date \"2026-03-10\" :outcome :accepted\n"
       " :reason \"Keep tool metadata readable with the standard EDN reader.\"}\n```\n"))

(defn- write-proposal! [root verb old id]
  (let [body "draft 文.txt"]
    (put! root body (str/replace (contents root "docs/decisions/template.md")
                                 "Name the choice" (str "Choose " id)))
    (if old
      (change! root verb old id "--date" day "--body" body)
      (change! root verb id "--topic" "other-choice" "--date" day "--body" body))))

(defn- close! [root verb id]
  (change! root verb id "--date" day "--reason" "One reader for this fixture."))

(defn- current [root]
  (:record (invoke root 0 "decisions" "show" "--topic" topic)))

(defn- no-drift! [root]
  (is (= [] (:changes (invoke root 0 "decisions" "generate" "--dry-run")))))

(defn- exercise-lifecycle! [root]
  (put! root ".agent-toolkit.edn" "{:schema 1\n ; keep this comment\n :context {:guides [\"docs/\"]}}\n")
  (is (= 5 (count (:changes (change! root "init")))))
  (is (str/includes? (contents root ".agent-toolkit.edn") "; keep this comment"))
  (is (empty? (:changes (invoke root 0 "decisions" "init"))))
  (put! root historical fixture)
  (put! root "docs/format.md" "# Types\n")
  (change! root "generate")
  (no-drift! root)
  (is (= (current root) (:record (invoke root 0 "decisions" "show" "--id" original))))
  (is (= fixture (:text (invoke root 0 "decisions" "show" "--id" original))))
  (let [start (commit! root "Adopt one historical choice")
        adoption (invoke root 0 "decisions" "compare" "--base" "empty" "--head" start)]
    (is (some #(= "REVIEW_REQUIRED" (:code %)) (:findings adoption)))
    (write-proposal! root "supersede" original "discard-choice")
    (close! root "reject" "discard-choice")
    (is (= original (:id (current root))))
    (doseq [id ["replace-choice" "sibling-choice"]]
      (write-proposal! root "supersede" original id))
    (is (= original (:id (current root))))
    (close! root "accept" "replace-choice")
    (is (= "replace-choice" (:id (current root))))
    (is (= (str/replace fixture slot
                        "> **Superseded** · Replaced by [replace-choice](replace-choice.md) · [Current guidance](README.md#tool-descriptors) <!-- adr:state -->")
           (contents root historical)))
    (is (= "PROPOSAL_STALE" (:code (invoke root 4 "decisions" "accept" "sibling-choice"
                                           "--date" day "--reason" "Stale choice"))))
    (write-proposal! root "retire" "replace-choice" "end-obligation")
    (close! root "accept" "end-obligation")
    (is (= "Retired" (:status (current root))))
    (write-proposal! root "new" nil "unrelated")
    (is (= ["end-obligation"] (mapv :id (:records (invoke root 0 "decisions" "list")))))
    (is (= 6 (count (:records (invoke root 0 "decisions" "list" "--history")))))
    (is (= [original] (mapv :id (:records (invoke root 0 "decisions" "search" "--history" "EDN" "YAML")))))
    (no-drift! root)
    (let [retired (commit! root "Retire via an accepted successor")
          check (invoke root 0 "decisions" "check" "--ci" "--base" start "--head" retired)]
      (is (= 0 (get-in check [:diff :added])))
      retired)))

(defn- expect-broken! [root code]
  (let [links (invoke root 1 "check-links")
        decisions (invoke root 1 "decisions" "check")]
    (is (= (:findings links) (:findings decisions)))
    (is (= [{:code code :path historical :line 19 :target "../format.md#types"}]
           (mapv #(select-keys % [:code :path :line :target]) (:findings decisions))))))

(defn- exercise-repairs! [root baseline]
  (let [published (contents root historical)]
    (testing "Live comparison isolates changed closed prose"
      (doseq [replacement ["YAML requires another parser." "Use YAML instead."]]
        (put! root historical (str/replace published "YAML would require another parser." replacement))
        (let [result (invoke root 0 "decisions" "compare" "--base" baseline)]
          (is (= baseline (:base result)))
          (is (= "working" (:head result)))
          (is (= [{:path historical :category "review-required"
                   :before "YAML would require another parser.\n" :after (str replacement "\n")}]
                 (:changes result)))
          (is (= ["REVIEW_REQUIRED"] (mapv :code (:findings result)))))))
    (put! root historical published)
    (Files/delete (.toPath (io/file root "docs/format.md")))
    (expect-broken! root "LINK_MISSING")
    (let [lost (commit! root "Lose cited evidence")]
      (put! root "docs/format.md" "# Renamed\n")
      (expect-broken! root "ANCHOR_MISSING")
      (let [check (invoke root 1 "decisions" "check" "--ci" "--base" baseline "--head" lost)]
        (is (= ["LINK_MISSING"] (mapv :code (:findings check))))
        (is (= 1 (get-in check [:diff :added]))))
      (Files/delete (.toPath (io/file root "docs/format.md")))
      (testing "Synthetic reviewed note records the loss and restores the historical link"
        (put! root "docs/adr-evidence/describe-tools-with-edn-2026-03-11.md"
              (str "# Evidence loss reviewed 2026-03-11\n\n"
                   "Original citation `../format.md#types` described descriptor types. "
                   "The record is the only surviving provenance. The archive and available history "
                   "were searched. Exact wording is unknown. This note documents that loss.\n"))
        (put! root historical
              (str/replace published "[evidence](../format.md#types)"
                           "[loss note](../adr-evidence/describe-tools-with-edn-2026-03-11.md)"))
        (let [fixed (commit! root "Disclose evidence loss in the fixture")
              compare-result (invoke root 0 "decisions" "compare" "--base" lost "--head" fixed)]
          (is (= ["REVIEW_REQUIRED"] (mapv :code (:findings compare-result))))
          (doseq [cmd [["decisions" "check"] ["check-links"]]]
            (let [check (apply invoke root 0 (concat cmd ["--ci" "--base" lost "--head" fixed]))]
              (is (= 1 (get-in check [:diff :resolved])))))
          (no-drift! root)
          (testing "Protected metadata cannot be changed in a submitted revision"
            (let [good (contents root historical)]
              (put! root historical (str/replace good "Keep tool metadata" "Change tool metadata"))
              (let [bad (commit! root "Attempt to rewrite the old closure")]
                (put! root historical good)
                (doseq [cmd [["compare"] ["check" "--ci"]]]
                  (let [report (apply invoke root 1 "decisions" (concat cmd ["--base" fixed "--head" bad]))]
                    (is (some #(= "HISTORY_PROTECTED" (:code %)) (:findings report)))))))))))))

(deftest historical-record-cli
  (let [tmp (Files/createTempDirectory "toolkit lifecycle " (make-array FileAttribute 0))
        root (str tmp)]
    (try
      (git root "init" "-q")
      (exercise-repairs! root (exercise-lifecycle! root))
      (finally
        (with-open [tree (Files/walk tmp (make-array FileVisitOption 0))]
          (doseq [^Path p (reverse (vec (iterator-seq (.iterator tree))))]
            (delete-fixture! tmp p)))))))
