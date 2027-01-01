(ns agent.toolkit.check-links.interface-test
  (:require [agent.toolkit.check-links.interface :as links]
            [agent.toolkit.markdown.interface :as markdown]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]))

(defn- file [text] {:kind :file :text text :tracked true})

(defn- run-links [targets entries]
  (let [s (str/join "\n" (map #(str "[go](" % ")") targets))]
    (links/analyze {:entries (assoc entries "docs/read.md" (file s))} ["docs/read.md"])))

(deftest path-and-anchor-semantics
  (let [report (run-links ["C++/A%23B.md?raw=1#types" "/café.md#%C3%A9"
                           "./assets/" "/src/core.clj#L42" "guide%2523.md" "../" ""
                           "../%E6%96%87%E4%BB%B6.MARKDOWN#x"
                           "https://x" "http://x" "MAILTO:a" "ftp://x" "tel:1234" "//cdn/a"]
                          {"docs/C++/A#B.md" (file "# Types\n") "docs/assets/x" (file "")
                           "docs/guide%23.md" (file "") "café.md" (file "# É")
                           "文件.MARKDOWN" (file "# X") "src/core.clj" (file "")})]
    (is (empty? (:needed report)))
    (is (empty? (:findings report)))
    (is (= 1 (:files report)))
    (is (= {:external 6 :unsupported 1 :skipped 0} (:coverage report)))
    (is (= ["external" "unsupported-fragment"] (mapv :reason (:details report))))
    (is (= #{"docs/read.md" "docs/C++/A#B.md" "café.md" "文件.MARKDOWN"}
           (set (keys (:documents report)))))))

(deftest denied-and-invalid-targets
  (doseq [[code targets]
          {"LINK_UNSAFE" ["../../outside" "%2e%2e/%2E%2E/out" "dir%2fother" "a%5Cb" "%00"
                          "/.git/config" "link" "link/child" "C:/file" "\\\\server\\share"
                          "file:///etc" "unknown:scheme" "bad%0dname" "prefix\u0000suffix" "#%00"]
           "LINK_INVALID" ["%" "%0" "%c0%80" "%FF" "#%E2%28" "a%zz"]
           "LINK_CASE" ["./GUIDE.md" "/DOCS/guide.md" "/DOCS/a/b/c.md"]
           "LINK_MISSING" ["absent.png" "guide.md/" "guide.md/child"]
           "ANCHOR_MISSING" ["guide.md#Topic" "guide.md#missing"]}]
    (let [report (run-links targets {"docs/link" {:kind :unsafe}
                                     "docs/guide.md" (file "# Topic")})]
      (is (= targets (mapv :target (:findings report))))
      (is (= (repeat (count targets) code) (map :code (:findings report)))))))

(deftest tracking-and-unsupported-coverage
  (let [entries {"docs/assets/a" {:kind :file :tracked false}
                 "docs/draft.md" {:kind :file :tracked false :text "# Draft"}}
        report (run-links ["draft.md#draft" "draft.md#bad" "assets/"] entries)]
    (is (= ["TARGET_UNTRACKED" "ANCHOR_MISSING" "TARGET_UNTRACKED"]
           (mapv :code (:findings report))))
    (is (= [:warning :error :warning] (mapv :severity (:findings report))))
    (is (empty? (:findings (run-links ["draft.md"] (assoc-in entries ["docs/draft.md" :tracked] true))))))
  (let [report (links/analyze {:entries {"x.md" {:kind :file :text "# ?\n[a](a)" :tracked false}
                                         "a" {:kind :file :tracked false}}
                               :skipped [{:path "blocked" :reason "symlink"}]}
                              ["x.md"])]
    (is (empty? (:findings report)))
    (is (= {:external 0 :unsupported 1 :skipped 1} (:coverage report)))))

(deftest bounded-load-and-reuse
  (let [snap {:entries {"read.md" (file "[a](a.md#types) [a](a.md#types) [b](b.png) [c](c.md#c)")
                        "a.md" {:kind :file}}}
        pass1 (links/analyze snap ["read.md"])
        full (-> snap
                 (assoc-in [:entries "a.md"] (file "# Types"))
                 (assoc-in [:entries "b.png"] {:kind :file})
                 (assoc-in [:entries "c.md"] (file "# C"))
                 (assoc :documents (:documents pass1)))
        seen (atom [])
        parse markdown/parse
        pass2 (with-redefs [markdown/parse (fn [input]
                                             (swap! seen conj (:path input))
                                             (parse input))]
                (links/analyze full ["read.md"]))]
    (is (= #{"a.md" "b.png" "c.md"} (:needed pass1) (:targets pass1)))
    (is (= #{"a.md" "c.md"} (:heading-targets pass1)))
    (is (= ["a.md" "c.md"] (sort @seen)))
    (is (empty? (:needed pass2)))
    (is (empty? (:findings pass2)))
    (is (= "ANCHOR_MISSING" (-> full
                                (assoc :documents (:documents pass2))
                                (assoc-in [:entries "c.md" :text] "# Changed")
                                (links/analyze ["read.md"]) :findings first :code)))))

(deftest ci-occurrence-identity
  (let [issues (fn [text] (:findings (links/analyze {:entries {"x.md" (file text)}} ["x.md"])))
        old (issues "[one](bad.md)")
        shifted (issues "\n[one](./bad.md)")
        twice (issues "\n[one](bad.md)\n[two](bad.md)")
        image (issues "![one](bad.md)")]
    (is (= {:added 0 :persisting 1 :resolved 0} (links/diff old shifted)))
    (is (= {:added 1 :persisting 1 :resolved 0} (links/diff old twice)))
    (is (= [3] (mapv :line (links/regressions old twice))))
    (is (= {:added 1 :persisting 0 :resolved 1} (links/diff old image)))
    (is (= {:added 0 :persisting 0 :resolved 2} (links/diff twice [])))))

(deftest case-comparison-is-per-segment
  (let [report (run-links ["a/only.md" "a/BOTH.md" "ς.md"]
                          {"docs/A/only.md" (file "# Upper")
                           "docs/a/both.md" (file "# Lower")
                           "docs/Σ.md" (file "# Sigma")})]
    (is (= ["LINK_MISSING" "LINK_CASE" "LINK_CASE"] (mapv :code (:findings report))))))

(deftest ci-matches-uses-in-source-order-within-a-line
  (let [issues (fn [text] (:findings (links/analyze {:entries {"x.md" (file text)}} ["x.md"])))
        old (issues "[one](bad.md)")
        twice (issues "[one](bad.md) [two](./bad.md)")]
    (is (= ["./bad.md" "bad.md"] (mapv :target twice)))
    (is (= ["./bad.md"] (mapv :target (links/regressions old twice))))))

(deftest embedded-control-after-escaped-pipe
  (let [raw "a\\|b\u0000"
        text (str "| x |\n|---|\n| [link](" raw ") |")
        report (links/analyze {:entries {"x.md" (file text)}} ["x.md"])]
    (is (= [[raw "LINK_UNSAFE"]]
           (mapv (juxt :target :code) (:findings report))))))
