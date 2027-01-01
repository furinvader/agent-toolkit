(ns agent.toolkit.markdown.parser
  "CommonMark objects and source positions are confined to this adapter."
  (:require [clojure.string :as str])
  (:import [java.util Locale]
           [org.commonmark.ext.gfm.strikethrough StrikethroughExtension]
           [org.commonmark.ext.gfm.tables TableCell TablesExtension]
           [org.commonmark.node Code FencedCodeBlock HardLineBreak Heading HtmlBlock
            HtmlInline Image Link LinkReferenceDefinition Node SoftLineBreak SourceSpan Text]
           [org.commonmark.parser IncludeSourceSpans Parser]
           [org.commonmark.parser.beta LinkProcessor LinkResult]))

(defn- line-starts [text]
  (let [m (re-matcher #"\r\n?|\n" text)]
    (loop [offsets [0]]
      (if (.find m)
        (recur (conj offsets (.end m)))
        offsets))))

(defn- front-matter [path text offsets]
  (let [skill? (re-find #"(?:^|/)SKILL\.md$" path)
        yaml? (re-find #"^---(?:\r\n?|\n)[\p{L}\p{N}_.-]+:" text)
        end (when yaml?
              (some (fn [i]
                      (let [line (subs text (offsets i) (get offsets (inc i) (count text)))]
                        (when (re-matches #"(?:---|\.\.\.)(?:\r\n?|\n)?" line)
                          (get offsets (inc i) (count text)))))
                    (range 2 (count offsets))))]
    (cond
      end [(str (str/join (map #(if (#{\newline \return} %) % \space) (subs text 0 end))) (subs text end)) []]
      (or skill? yaml?)
      [text [{:code "FRONT_MATTER_INVALID" :severity :error :path path
              :line 1 :target nil :message "Expected a complete leading YAML header."}]]
      :else [text []])))

(defn- children [^Node n]
  (take-while some? (iterate #(.getNext ^Node %) (.getFirstChild n))))

(defn- source-span [^SourceSpan s]
  {:line (inc (.getLineIndex s)) :column (inc (.getColumnIndex s))
   :offset (.getInputIndex s) :length (.getLength s)})

(defn- location [^Node node]
  (let [span (mapv source-span (.getSourceSpans node))]
    {:line (:line (first span)) :end-line (:line (peek span)) :span span}))

(defn- source [text {:keys [span]}]
  (str/join "\n" (map (fn [{:keys [offset length]}] (subs text offset (+ offset length))) span)))

(defn- token-end [^String s delimiter]
  (loop [i 0]
    (cond
      (>= i (count s)) (count s)
      (= \\ (.charAt s i)) (recur (+ i 2))
      (delimiter (.charAt s i)) i
      :else (recur (inc i)))))

(defn- raw-destination
  "Only recover spelling after the parser recognized a link. Never resolve from this token."
  [s]
  (let [s (str/triml s)]
    (if (str/starts-with? s "<")
      (subs s 1 (token-end s #{\>}))
      (subs s 0 (token-end s #{\space \tab \newline \return})))))

(defn- observe-links [text observations]
  ;; Link and Image nodes omit the definition used. Observe the parser's own
  ;; first matching definition, then leave link recognition entirely to it.
  ;; The observations are local to one parse, keyed by opening source offset.
  (reify LinkProcessor
    (process [_ info scanner context]
      (let [start (or (.marker info) (.openingBracket info))
            offset (-> start location :span first :offset)]
        (if (.destination info)
          (let [suffix (.getSource scanner (.afterTextBracket info) (.position scanner))]
            (vswap! observations assoc offset
                    {:suffix (mapv source-span (.getSourceSpans suffix))}))
          (let [label (or (not-empty (.label info)) (.text info scanner))]
            (when-let [definition (.getDefinition context LinkReferenceDefinition label)]
              (let [loc (location definition)
                    s (source text loc)
                    after (+ 2 (token-end s #{\]}))]
                (vswap! observations assoc offset
                        {:definition loc :raw (raw-destination (subs s (min (count s) after)))}))))))
      (LinkResult/none))))

(defn- table-offsets [text nodes]
  ;; GFM unescapes pipes before parsing inlines. A cell retains its original
  ;; span, but its links are measured against the shortened cell contents.
  (when (str/includes? text "\\|")
    (into {}
          (for [node nodes :when (instance? TableCell node)
                {:keys [offset length]} (:span (location node))
                :let [cell (subs text offset (+ offset length))]
                :when (str/includes? cell "\\|")]
            [node (loop [i 0 offsets []]
                    (let [offsets (conj offsets (+ offset i))]
                      (if (= i length)
                        offsets
                        (recur (+ i (if (.startsWith cell "\\|" i) 2 1)) offsets))))]))))

(defn- restore-span [offsets {:keys [column offset length] :as span}]
  (let [i (- offset (first offsets))
        start (offsets i)]
    (assoc span :offset start :column (+ column (- start offset))
           :length (- (offsets (+ i length)) start))))

(defn- link [text cells observations node]
  (let [loc (location node)
        {:keys [definition suffix] :as observed} (get observations (-> loc :span first :offset))
        offsets (when (seq cells)
                  (some cells (take-while some? (iterate #(.getParent ^Node %) node))))
        restore (fn [spans] (if offsets (mapv (partial restore-span offsets) spans) spans))
        loc (update loc :span restore)
        image? (instance? Image node)
        dest (if image? (.getDestination ^Image node) (.getDestination ^Link node))
        ;; Use original input for diagnostics, including NUL characters that
        ;; CommonMark replaces with U+FFFD and email addresses without mailto:.
        spelling (cond
                   definition observed
                   suffix (let [s (source text {:span (restore suffix)})]
                            {:raw (raw-destination (subs s 1 (dec (count s))))})
                   :else (let [s (source text loc)] {:raw (subs s 1 (dec (count s)))}))]
    (merge loc spelling {:kind (if image? :image :link) :destination dest})))

(defn- visible [node]
  (->> (tree-seq #(not (instance? Image %)) children node)
       (keep (fn [n]
               (cond
                 (instance? Text n) (.getLiteral ^Text n)
                 (instance? Code n) (.getLiteral ^Code n)
                 (or (instance? SoftLineBreak n) (instance? HardLineBreak n)) " ")))
       str/join
       str/trim))

(defn- slug [^String s]
  (-> (.toLowerCase s Locale/ROOT)
      (str/replace #"[ \t]" "-")
      (str/replace #"[^\p{L}\p{M}\p{Nd}_-]" "")
      not-empty))

(defn- headings [text nodes]
  (second
   (reduce
    (fn [[next-suffix out] ^Heading node]
      (let [loc (location node)
            title (visible node)
            base (slug title)
            [id i] (loop [i (get next-suffix base 0)]
                     (let [id (if (zero? i) base (str base "-" i))]
                       (if (contains? next-suffix id)
                         (recur (inc i)) [id i])))]
        [(if id (assoc next-suffix id 1 base (inc i)) next-suffix)
         (conj out (assoc loc :level (.getLevel node) :text title :id id
                          :atx? (boolean (re-find #"^ {0,3}#{1,6}(?:[ \t]|$)" (source text loc)))
                          :plain? (every? #(instance? Text %) (children node))))]))
    [{} []] nodes)))

(defn- sections [headings text offsets]
  (let [last-line (if (= (peek offsets) (count text)) (dec (count offsets)) (count offsets))]
    (mapv
     (fn [i]
       (let [{:keys [level end-line] :as h} (headings i)
             next-h (first (drop-while #(> (:level %) level) (subvec headings (inc i))))
             end (if next-h (dec (:line next-h)) last-line)]
         (assoc h :last-line end
                :body (subs text (get offsets end-line (count text))
                            (get offsets end (count text))))))
     (range (count headings)))))

(defn parse [{:keys [path text profile] :or {profile :github-local}}]
  (when-not (= :github-local profile)
    (throw (ex-info "Unsupported Markdown profile." {:profile profile})))
  (let [offsets (line-starts text)
        [masked findings] (front-matter path text offsets)
        observations (volatile! {})
        parser (-> (Parser/builder)
                   (.extensions [(TablesExtension/create) (StrikethroughExtension/create)])
                   (.includeSourceSpans IncludeSourceSpans/BLOCKS_AND_INLINES)
                   (.linkProcessor (observe-links text observations))
                   .build)
        nodes (vec (tree-seq (constantly true) children (.parse parser ^String masked)))
        headings (headings text (filter #(instance? Heading %) nodes))]
    {:path path :text text :profile profile :findings findings
     :headings headings :sections (sections headings text offsets)
     :links (mapv (partial link text (table-offsets text nodes) @observations)
                  (filter #(or (instance? Link %) (instance? Image %)) nodes))
     :fences (into [] (keep (fn [n]
                              (when (instance? FencedCodeBlock n)
                                (assoc (location n) :info (.getInfo ^FencedCodeBlock n)
                                       :literal (.getLiteral ^FencedCodeBlock n))))) nodes)
     :html (into [] (keep (fn [n]
                            (when-let [literal (cond
                                                 (instance? HtmlBlock n) (.getLiteral ^HtmlBlock n)
                                                 (instance? HtmlInline n) (.getLiteral ^HtmlInline n))]
                              (assoc (location n) :literal literal)))) nodes)}))
