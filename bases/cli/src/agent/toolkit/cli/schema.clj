(ns agent.toolkit.cli.schema
  (:require [clojure.edn :as edn]
            [clojure.string :as str])
  (:import [java.io PushbackReader StringReader]))

(defn fail
  ([exit code message] (fail exit code message "See toolkit help for supported inputs."))
  ([exit code message hint]
   (throw (ex-info message {:exit exit :code code :hint hint}))))

(defn require-valid [ok message]
  (when-not ok (fail 2 "INVALID_INPUT" message)))

(defn- tagged [& _] (fail 2 "INVALID_EDN" "EDN tags are not supported."))

;; Bound nesting before entering the recursive reader. All allowed inputs
;; (including the release manifest and recovery journal) are shallow data.
(defn- plain-data? [s]
  (let [outside (str/replace s #"\x22(?:\x5c.|[^\x22\x5c])*+\x22|;[^\n\r]*+" "")]
    (loop [chars (seq outside) depth 0]
      (cond
        (or (> depth 32) (neg? depth)) false
        (nil? chars) (zero? depth)
        :else (let [c (first chars)]
                (cond
                  (#{\# \^} c) false
                  (#{\{ \[ \(} c) (recur (next chars) (inc depth))
                  (#{\} \] \)} c) (recur (next chars) (dec depth))
                  :else (recur (next chars) depth)))))))

(defn read-map [s]
  (try
    (require-valid (plain-data? s) "Unexpected EDN syntax or nesting.")
    (let [in (PushbackReader. (StringReader. s))
          eof (Object.)
          opts {:eof eof :readers {'inst tagged 'uuid tagged} :default tagged}
          m (edn/read opts in)]
      (require-valid (and (map? m) (identical? eof (edn/read opts in))
                          (not-any? symbol? (tree-seq coll? seq m)))
                     "Expected exactly one EDN map without symbols.")
      m)
    (catch Exception _ (fail 2 "INVALID_EDN" "Invalid or ambiguous EDN map."))))

(defn id? [s]
  (and (string? s) (<= 1 (count s) 64)
       (re-matches #"[a-z][a-z0-9]*(?:-[a-z0-9]+)*" s)
       (not (re-matches #"readme|history|guide|template|current-architecture-decisions|con|prn|aux|nul|com[1-9]|lpt[1-9]" s))))

(defn relative? [s]
  (and (string? s) (not (str/blank? s))
       (not (re-find #"[\\:\p{Cntrl}]|^/|//|(?:^|/)(?:\.{1,2}|(?i:\.git))(?:/|$)" s))))

(defn log-dir? [s]
  (and (relative? s) (not (re-find #"(?i)^\.agent-toolkit\.edn(?:/|$)" s))))

(defn settings [s personal?]
  (let [{:keys [schema context decisions] :as m} (read-map s)]
    (require-valid
     (and (= 1 schema) (every? (if personal? #{:schema :context} #{:schema :context :decisions}) (keys m))
          (or (not (contains? m :context))
              (and (map? context) (= #{:guides} (set (keys context)))
                   (vector? (:guides context)) (every? relative? (:guides context))))
          (or (not (contains? m :decisions))
              (and (map? decisions) (= #{:format :dir} (set (keys decisions)))
                   (keyword? (:format decisions)) (log-dir? (:dir decisions)))))
     "Invalid settings. Check the schema, guide paths, format and directory.")
    (cond-> m decisions (update-in [:decisions :dir] str/replace #"/$" ""))))

(defn adopt [s dir]
  (let [entry (str ":decisions {:format :toolkit-v1 :dir " (pr-str dir) "}")]
    (if (nil? s)
      (str "{:schema 1\n " entry "}\n")
      (let [i (.lastIndexOf ^String s "}")
            candidate (str (subs s 0 i) "\n " entry (subs s i))]
        (if (and (re-matches #"(?s)\s*\{.*\}\s*" s)
                 (= (assoc (settings s false) :decisions {:format :toolkit-v1 :dir dir})
                    (try (settings candidate false) (catch Exception _ nil))))
          candidate
          (fail 4 "CONFIG_EDIT" "Cannot safely insert the adoption." (str "After review, insert " entry " into the settings map.")))))))
