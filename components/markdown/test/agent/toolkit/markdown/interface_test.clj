(ns agent.toolkit.markdown.interface-test
  (:require [agent.toolkit.markdown.interface :as markdown]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [clojure.test.check :as check]
            [clojure.test.check.generators :as gen]
            [clojure.test.check.properties :as prop]))

(defn- parse
  ([text] (parse "page.md" text))
  ([path text] (markdown/parse {:path path :text text :profile :github-local})))

(deftest github-local-headings
  (let [doc (parse (str "# A\n# A\n# A-1\n# C++\n# A_B\n# Café & tea!\n# 𐐀　😀\n"
                        "# ***\n# १२\té\n# ~~A~~ [Test](a) ![Hidden](b) `OK` <b>HTML</b>\n"
                        "Under *line*\n----\ntext\n"))
        hs (:headings doc)]
    (is (= ["a" "a-1" "a-1-1" "c" "a_b" "café--tea" "𐐨"
            nil "१२-é" "a-test--ok-html" "under-line"]
           (mapv :id hs)))
    (is (= "A Test  OK HTML" (:text (nth hs 9))))
    (is (= {:atx? false :level 2 :line 11 :end-line 12 :last-line 13 :body "text\n"}
           (select-keys (last (:sections doc)) [:atx? :level :line :end-line :last-line :body])))
    (is (= "a" (-> "# A" parse :headings first :id)))))

(deftest references-images-and-inlines
  (let [doc (parse (str "[two\nlines][Ref] ![ref][] [REF] [unresolved]\n\n"
                        "| column |\n| --- |\n| [![Icon](a.png)](page.md) |\n\n"
                        "[ref]: <a b.md> \"The page\"\n[REF]: ignored.md\n[unused]: extra.jpg\n\n"
                        "`[fake](missing)`\n\n```md\n[fake](missing)\n```\n"
                        "<a href=\"ignored\">Name</a>\n"))
        uses (:links doc)]
    (is (= [1 2 2 6 6] (mapv :line uses)))
    (is (= [:link :image :link :link :image] (mapv :kind uses)))
    (is (= ["a b.md" "a b.md" "a b.md" "page.md" "a.png"] (mapv :destination uses)))
    (is (= [8 8 8 nil nil] (mapv (comp :line :definition) uses)))
    (is (= [1 2] (mapv :line (:span (first uses)))))
    (is (= ["md" 14 16 "[fake](missing)\n"]
           ((juxt :info :line :end-line :literal) (first (:fences doc)))))
    (is (= ["<a href=\"ignored\">" "</a>"] (mapv :literal (:html doc))))))

(deftest source-spelling
  (let [uses (:links (parse "[a](x\\(hi\\)) [b][key] [a](<a b> \"title\")\n\n[key]: c&amp;d\n"))]
    (is (= ["x(hi)" "c&d" "a b"] (mapv :destination uses)))
    (is (= ["x\\(hi\\)" "c&amp;d" "a b"] (mapv :raw uses)))))

(deftest front-matter
  (doseq [path ["skills/testing/SKILL.md" "README.md"]
          end ["---" "..."]
          eol ["\n" "\r\n"]]
    (let [s (str/join eol ["---" "name: example" "see: [foo](missing.md)" end
                           "" "# Overview" "" "[body](ok.md)"])
          doc (parse path s)]
      (is (empty? (:findings doc)))
      (is (= [8] (mapv :line (:links doc))))
      (is (= s (:text doc)))))
  (doseq [[path s] [["SKILL.md" "# No header"]
                    ["README.md" "---\nname: unclosed\n[body](ok.md)"]]]
    (is (= ["FRONT_MATTER_INVALID"] (mapv :code (:findings (parse path s))))))
  (is (empty? (:findings (parse "---\nExample\n---\n")))))

(deftest generated-lines-and-utf16-offsets
  (let [result
        (check/quick-check
         200
         (prop/for-all [newline (gen/elements ["\r" "\n" "\r\n"])
                        offset (gen/choose 0 32)
                        prefix (gen/elements ["A" "😀" "中" "é" "é" "🎲🎲"])]
                       (let [before (str "---" newline "name: " prefix newline "---" newline
                                         (str/join (repeat offset newline)) prefix " ")
                             text (str before "[go](a.md)" newline)
                             link (first (:links (parse "SKILL.md" text)))]
                         (and (= (+ offset 4) (:line link))
                              (= (count before) (-> link :span first :offset))
                              (= (count "[go](a.md)") (-> link :span first :length))
                              (= (+ 2 (count prefix)) (-> link :span first :column)))))
         :seed 20261231)]
    (is (:pass? result) (pr-str (select-keys result [:seed :num-tests :shrunk :fail])))))

(deftest escaped-table-pipes-and-autolink-spelling
  (let [row "| left \\| [one](a\\|b.md) ![two](z.png) | [see][ref] |"
        text (str "| X | Y |\r\n| --- | --- |\r\n" row
                  "\r\n\r\n[ref]: a&amp;b.md\r\n\r\n<test@example.org>\r\n")
        uses (:links (parse text))]
    (is (= ["a|b.md" "z.png" "a&b.md" "mailto:test@example.org"]
           (mapv :destination uses)))
    (is (= ["a\\|b.md" "z.png" "a&amp;b.md" "test@example.org"] (mapv :raw uses)))
    (is (= ["[one](a\\|b.md)" "![two](z.png)" "[see][ref]" "<test@example.org>"]
           (mapv (fn [{:keys [span]}]
                   (let [{:keys [offset length]} (first span)]
                     (subs text offset (+ offset length)))) uses)))
    (is (= (inc (str/index-of row "![")) (get-in uses [1 :span 0 :column])))
    (is (= 5 (get-in uses [2 :definition :line])))))

(deftest multiline-inline-destination
  (let [doc (parse "> [label](\r\n> <a &amp; b>\r\n> \"title\")\r\n")]
    (is (= [["a & b" "a &amp; b" 1]]
           (mapv (juxt :destination :raw :line) (:links doc))))))
