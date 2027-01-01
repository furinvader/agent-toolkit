(ns agent.toolkit.cli.args
  (:require [agent.toolkit.cli.catalog :as cat]
            [agent.toolkit.cli.schema :refer [id? require-valid]]
            [clojure.string :as str]
            [clojure.tools.cli :as cli]))

(def grammar
  {"list" [0 0 #{}] "info" [1 1 #{}] "search" [1 nil #{}] "help" [0 2 #{}]
   "check-links" [0 1 #{:ci :base :head}]
   "decisions init" [0 0 #{:dir}]
   "decisions list" [0 0 #{:history}]
   "decisions show" [0 0 #{:id :topic}]
   "decisions search" [1 nil #{:history}]
   "decisions check" [0 0 #{:ci :base :head}]
   "decisions compare" [0 0 #{:base :head} #{:base}]
   "decisions generate" [0 0 #{}]
   "decisions new" [1 1 #{:topic :date :body} #{:topic :date :body}]
   "decisions supersede" [2 2 #{:date :body} #{:date :body}]
   "decisions retire" [2 2 #{:date :body} #{:date :body}]
   "decisions accept" [1 1 #{:date :reason} #{:date :reason}]
   "decisions reject" [1 1 #{:date :reason} #{:date :reason}]})

(def globals #{:root :json :help})
(def write-flags #{:apply :dry-run :approve})
(def switches #{:json :help :history :apply :dry-run :ci})
(def options (into globals (concat write-flags (mapcat #(nth % 2) (vals grammar)))))

(defn- flags [command]
  (let [[tool op] (str/split command #" ")
        access (get-in cat/operations [tool op])]
    (into globals (concat (nth (grammar command) 2 nil)
                          (when (and access (not= access :read-project)) write-flags)))))

(defn- option [k] (str "--" (name k) (when-not (switches k) " VALUE")))

(defn- tokenize [argv]
  ;; tools.cli accepts repeated switches. Check tokens before any value can be lost.
  (loop [[s & more] argv opts {} pos []]
    (cond
      (nil? s) [opts pos]
      (= s "--") [opts (into pos more)]
      (not (str/starts-with? s "-")) (recur more opts (conj pos s))
      :else
      (let [[flag value] (str/split s #"=" 2)
            k (some #(when (= flag (str "--" (name %))) %) options)
            switch? (switches k)
            separate? (and (not switch?) (nil? value))
            v (if separate? (first more) value)]
        (require-valid (and k (not (contains? opts k))) (str "Unknown or duplicate option " flag))
        (require-valid (or (globals k) (and (seq pos) (or (not= "decisions" (first pos)) (> (count pos) 1))))
                       "Place tool options after the command and verb.")
        (require-valid (if switch? (nil? v)
                           (and (not (str/blank? v)) (not (and separate? (str/starts-with? v "-")))))
                       (str "Invalid or missing value for " flag))
        (let [parsed (cli/parse-opts (if separate? [s v] [s]) [[nil (option k) ""]])]
          (require-valid (empty? (:errors parsed)) "Invalid option.")
          (recur (if separate? (next more) more) (merge opts (:options parsed)) pos))))))

(defn usage [command]
  (let [[tool op] (str/split command #" ")
        d (cat/tool tool)
        entry (get-in d [:operations (or op "default")])
        syntax {"list" "" "search" " TERMS..." "info" " NAME" "help" " [COMMAND [VERB]]"
                "check-links" " [PATH] [--ci --base B --head H]"
                "decisions" " {init|new|list|search|show|check|generate|compare|accept|reject|supersede|retire}"
                "decisions init" " [--dir DIR]" "decisions new" " ID --topic TOPIC --date DATE --body FILE"
                "decisions list" " [--history]" "decisions search" " TERMS... [--history]"
                "decisions show" " (--id ID | --topic TOPIC)" "decisions check" " [--ci --base B --head H]"
                "decisions compare" " --base B [--head H]" "decisions generate" ""
                "decisions accept" " ID --date DATE --reason TEXT" "decisions reject" " ID --date DATE --reason TEXT"
                "decisions supersede" " OLD NEW --date DATE --body FILE" "decisions retire" " OLD NEW --date DATE --body FILE"
                "" " [list|search|info|help|check-links|decisions]"}]
    (require-valid (contains? syntax command) "Unknown help topic.")
    {:usage (str "toolkit" (when (seq command) " ") command (syntax command)
                 (when (:preview entry) " [--dry-run | --apply --approve PLAN_ID]"))
     :options (sort (map option (flags command)))
     :access (or (:access entry) (when d (into (sorted-map) (map (fn [[k v]] [k (:access v)]) (:operations d)))) :packaged)
     :examples (or (:examples entry) (when d (mapcat :examples (vals (:operations d))))
                   [(case command "info" "toolkit info decisions" "search" "toolkit search markdown"
                          "help" "toolkit help decisions" "toolkit list")])
     :limitations (str "Local Markdown only. External URLs, custom HTML anchors and non-Markdown fragments are unverified."
                       (when (= tool "decisions") " Requires toolkit-v1 adoption except init and comparisons. Writes preview by default. Apply only with explicit owner approval."))}))

(defn route
  "Recover the recognized command for an argument error without accessing any project."
  [argv]
  (let [[cmd verb] (loop [[s & more] argv pos []]
                     (cond
                       (or (nil? s) (= 2 (count pos))) pos
                       (= s "--root") (recur (next more) pos)
                       (or (#{"--json" "--help"} s) (str/starts-with? s "--root=")) (recur more pos)
                       (= s "--") (into pos more)
                       :else (recur more (conj pos s))))
        name (if (= "decisions" cmd) (str cmd " " verb) cmd)]
    {:command (when (grammar name) name)
     :tool (when (cat/components cmd) cmd)}))

(defn parse [argv]
  (let [[opts pos] (tokenize argv)
        _ (require-valid (not-any? str/blank? pos) "Empty argument.")
        help? (or (empty? pos) (:help opts) (= "help" (first pos)))
        pos (if (and help? (not= "help" (first pos))) (into ["help"] pos) pos)
        [tool verb] pos
        decisions? (= tool "decisions")
        command (if decisions? (str tool " " verb) tool)
        args (drop (if decisions? 2 1) pos)
        [lo hi _ required] (grammar command)
        allowed (flags command)]
    (require-valid (and lo (not (str/includes? tool " "))) "Unknown command or missing verb.")
    (when (= "help" command)
      (require-valid (not-any? #(str/includes? % " ") args) "Use separate help arguments."))
    (require-valid (and (<= lo (count args)) (or (nil? hi) (<= (count args) hi))) "Wrong number of arguments.")
    (require-valid (and (every? allowed (keys opts)) (every? opts required)) "Missing or incompatible options.")
    (when (and (not= command "decisions compare") (some opts [:ci :head :base]))
      (require-valid (and (:ci opts) (:head opts) (:base opts) (empty? args)) "CI requires both revisions and the entire repository."))
    (when (= command "decisions show")
      (require-valid (not= (boolean (:topic opts)) (boolean (:id opts))) "Select either --id or --topic."))
    (require-valid (not (or (and (:apply opts) (:dry-run opts)) (and (:approve opts) (not (:apply opts)))))
                   "Incompatible approval flags.")
    (let [result (cond-> (assoc opts :command command :tool (when (cat/components tool) tool) :terms (vec args))
                   decisions? (assoc :verb verb)
                   (= "check-links" tool) (assoc :path (first args))
                   (and decisions? (seq args) (not= "search" verb)) (assoc :id (last args))
                   (and decisions? (= 2 (count args)) (not= "search" verb)) (assoc :old (first args)))]
      (doseq [id (keep result [:old :id :topic])]
        (require-valid (id? id) "Invalid or reserved decision ID or topic."))
      result)))
