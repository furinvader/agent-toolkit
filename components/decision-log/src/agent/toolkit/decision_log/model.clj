(ns agent.toolkit.decision-log.model
  "Structural checks over the Markdown adapter's source ranges."
  (:require [clojure.edn :as edn]
            [clojure.string :as str])
  (:import (java.io PushbackReader StringReader)
           (java.time LocalDate DateTimeException)
           (java.util Locale)))

(def marker "<!-- adr:state -->")
(def support #{"README.md" "history.md" "guide.md" "template.md"})

(defn lower [^String s] (.toLowerCase s Locale/ROOT))

(defn identifier? [s]
  (and (string? s)
       (<= (count s) 64)
       (re-matches #"[a-z][a-z0-9]*(?:-[a-z0-9]+)*" s)
       (not (re-matches #"readme|history|guide|template|current-architecture-decisions|con|prn|aux|nul|com[1-9]|lpt[1-9]" s))))

(defn date? [s]
  (and (string? s)
       (re-matches #"[0-9]{4}-[0-9]{2}-[0-9]{2}" s)
       (try (LocalDate/parse s) true
            (catch DateTimeException _ false))))

(defn single-line? [s]
  (and (string? s) (not (str/blank? s)) (not (re-find #"[\r\n\u0085\u2028\u2029]" s))))

(defn finding
  ([path code message] (finding path nil code message))
  ([path line code message]
   {:path path :line line :target nil :severity :error :code code :message message}))

(defn- valid-map? [{:keys [topic date outcome supersedes kind reason] :as m}]
  (and (map? m)
       (every? #{:topic :date :outcome :supersedes :kind :reason} (keys m))
       (identifier? topic)
       (date? date)
       (#{:proposed :accepted :rejected} outcome)
       (or (not (contains? m :supersedes)) (identifier? supersedes))
       (or (not (contains? m :kind)) (and (= kind :retirement) supersedes))
       (if (= outcome :proposed) (not (contains? m :reason)) (single-line? reason))))

;; The schema allows only a flat map. Skip strings and comments before
;; checking its shape, so nested forms never reach the recursive EDN reader.
;; Possessive repetition keeps long quoted reasons off the regex call stack.
(defn- plain-edn? [literal]
  (let [outside (str/replace literal #"\x22(?:\x5c.|[^\x22\x5c])*+\x22|;[^\n]*+" "")]
    (re-matches #"[\p{javaWhitespace},]*+\{[^#^{}\[\]()]*+\}[\p{javaWhitespace},]*+" outside)))

(defn- read-metadata [literal]
  (let [end (Object.)
        reject (fn [_] (throw (ex-info "Tagged literals are forbidden." {})))
        opts {:eof end :readers {'inst reject 'uuid reject}}]
    (when (plain-edn? literal)
      (try
        (with-open [r (PushbackReader. (StringReader. literal))]
          (let [m (edn/read opts r)]
            (when (and (valid-map? m) (nil? (meta m))
                       (identical? end (edn/read opts r))) m)))
        (catch RuntimeException _ nil)))))

(def ^:private labels ["Decision" "Context" "Options" "Consequences" "Record"])

(defn- headings-valid? [sections lines]
  (let [[title & rest-sections] sections]
    (and (= labels (mapv :text rest-sections))
         (= [1 2 2 2 2 2] (mapv :level sections))
         (= 1 (:line title))
         (single-line? (:text title))
         (not (some #{(:id title)} (map lower labels)))
         (str/blank? (str/join (subvec lines 1 (dec (:line (second sections))))))
         (every? (fn [{:keys [line level plain? atx?]}]
                   (and plain? atx?
                        (re-find (if (= 1 level) #"^ {0,3}#[ \t]+" #"^ {0,3}##[ \t]+")
                                 (get lines (dec line)))))
                 sections))))

(defn- valid-slot? [lines text position]
  (let [state (get lines (dec position) "")]
    (and (= "" (get lines (- position 2)))
         (= "" (get lines position))
         (not (str/blank? (get lines (inc position))))
         (= (str/index-of text marker) (str/last-index-of text marker))
         (or (= state marker)
             (and (str/starts-with? state "> **")
                  (str/ends-with? state (str " " marker)))))))

(defn- fenced-record? [lines start {:keys [info line end-line]}]
  (and (= "edn" info)
       (< start line end-line)
       (= end-line (dec (count lines)))
       (str/blank? (str/join (subvec lines start (dec line))))
       (let [opening (re-matches #" {0,3}(\x60{3,}|~{3,})[ \t]*edn[ \t]*" (get lines (dec line)))
             closing (str/trim (get lines (dec end-line)))]
         (and opening
              (str/starts-with? closing (second opening))
              (apply = closing)))))

(defn parse-record [{:keys [path text sections fences html]} id]
  (let [lines (str/split text #"\n" -1)
        fail (fn [line message] {:error (finding path line "RECORD_INVALID" message)})]
    (cond
      (or (str/includes? text "\r") (not (str/ends-with? text "\n")))
      (fail nil "Use LF and one final newline.")

      (not (headings-valid? sections lines))
      (fail 1 "Use one plain ATX title, then Decision, Context, Options, Consequences and Record as level-two ATX headings.")

      :else
      (let [[title decision context options consequences record] sections
            slot (+ 2 (:line decision))
            state (get lines (dec slot))
            fence (first fences)]
        (cond
          (not (valid-slot? lines text slot))
          (fail slot "Place a single managed state line between blank lines before the complete decision.")

          (some #(not (and (= slot (:line %)) (= marker (str/trim (:literal %))))) html)
          (fail nil "Raw HTML is reserved for the state marker.")

          (or (>= (+ slot 2) (:line context))
              (some #(str/blank? (:body %)) [context options consequences]))
          (fail nil "Every prose section needs content.")

          (not (and (= 1 (count fences)) (fenced-record? lines (:line record) fence)))
          (fail (:line record) "End Record with exactly one closed EDN fence.")

          :else
          (if-let [m (read-metadata (:literal fence))]
            (let [prose (str/join "\n" (map :body [decision context options consequences]))]
              {:record (merge m {:id id :path path :text text :title (:text title)
                                 :metadata m :predecessor (:supersedes m)
                                 :state state :slot slot :fence fence
                                 :section-lines (mapv :line sections)
                                 :prose (str/replace-first prose state "")})})
            (fail (:line fence) "Expected one EDN map with a valid topic, date, outcome and allowed optional fields.")))))))

(defn accepted? [record] (= :accepted (:outcome record)))

(defn- invalid-edge [{:keys [id topic date predecessor path kind] :as record} records]
  (when predecessor
    (let [parent (get records predecessor)]
      (cond
        (or (= id predecessor) (not (accepted? parent)) (not= topic (:topic parent)))
        (finding path "PREDECESSOR_INVALID" "The predecessor must be a different accepted decision on this topic.")

        (and (accepted? record) (neg? (compare date (:date parent))))
        (finding path "DATE_REGRESSION" "A replacement cannot precede its accepted predecessor.")

        (and (= :retirement kind) (= :retirement (:kind parent)))
        (finding path "RETIREMENT_INVALID" "A retirement must end an active obligation.")))))

(defn- inspect-chain [group]
  (let [accepted (filterv accepted? group)
        children (group-by :predecessor accepted)
        root (first (get children nil))
        path (:path (first accepted))]
    (cond
      (empty? accepted) {}
      (not= 1 (count (get children nil)))
      {:error (finding path "CHAIN_ROOT" "Each accepted chain must have a single root.")}
      (some #(< 1 (count %)) (vals children))
      {:error (finding path "CHAIN_FORK" "An accepted decision cannot have two accepted successors.")}
      :else
      ;; With one predecessor per record, a cycle cannot be reached from a root.
      ;; Counting reachable records also detects cycles disconnected from the tip.
      (loop [node root seen 1]
        (if-let [child (first (get children (:id node)))]
          (recur child (inc seen))
          (if (= seen (count accepted))
            {:tip (:id node)}
            {:error (finding path "CHAIN_DISCONNECTED" "An accepted record is unreachable from the root.")}))))))

(defn- status [record successor]
  (case (:outcome record)
    :proposed "Proposed"
    :rejected "Rejected"
    :accepted (cond successor "Superseded"
                    (= :retirement (:kind record)) "Retired"
                    :else "Current")))

(defn graph [records]
  (let [groups (group-by :topic (vals records))
        chains (into (sorted-map) (map (fn [[topic rs]] [topic (inspect-chain rs)])) groups)
        errors (into (vec (keep #(invalid-edge % records) (vals records)))
                     (keep :error (vals chains)))
        topics (update-vals chains :tip)
        successors (into {} (for [{:keys [id predecessor] :as r} (vals records)
                                  :when (and predecessor (accepted? r))]
                              [predecessor id]))]
    {:errors errors :topics topics
     :records (update-vals records
                           (fn [{:keys [id topic] :as r}]
                             (let [child (get successors id)]
                               (assoc r :status (status r child)
                                      :successor child :currentId (get topics topic)))))}))
