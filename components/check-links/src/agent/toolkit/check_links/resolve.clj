(ns agent.toolkit.check-links.resolve
  "Pure destination checks. No platform path operations or URL fetching."
  (:require [clojure.string :as str])
  (:import [java.nio ByteBuffer]
           [java.nio.charset CharacterCodingException StandardCharsets]
           [java.util Locale]))

(defn markdown? [path]
  (boolean (re-find #"(?i)\.(?:md|markdown)\z" path)))

(defn- lower [^String path]
  (.toLowerCase path Locale/ROOT))

(defn- directory [path]
  (let [i (str/last-index-of path "/")]
    (if i (subs path 0 i) "")))

(defn- child [parent part]
  (if (= "" parent) part (str parent "/" part)))

(defn index
  "Include implicit tree ancestors for snapshots built directly from blob names."
  [entries]
  (let [dirs (reduce-kv
              (fn [acc path {:keys [tracked]}]
                (loop [acc acc parent (directory path)]
                  (if (or (true? (get-in acc [parent :tracked]))
                          (and (contains? acc parent) (not tracked)))
                    acc
                    (let [acc (assoc acc parent {:kind :dir :tracked tracked})]
                      (if (empty? parent) acc (recur acc (directory parent)))))))
              {"" {:kind :dir :tracked nil}} entries)
        items (merge dirs entries)
        ;; Only compare case among siblings of the exact parent. Use the
        ;; same Unicode comparison as the CLI's filesystem probe.
        names (sorted-set-by String/CASE_INSENSITIVE_ORDER)
        children (reduce (fn [m p] (update m (directory p) (fnil conj names) p))
                         {} (keys items))]
    {:entries items :children children}))

(defn- decode-run [encoded]
  (let [bytes (byte-array
               (for [i (range 1 (count encoded) 3)]
                 (unchecked-byte (Integer/parseInt (subs encoded i (+ i 2)) 16))))]
    (str (.decode (.newDecoder StandardCharsets/UTF_8) (ByteBuffer/wrap bytes)))))

(defn- decode [part]
  ;; Decode runs as UTF-8 bytes, never as application/x-www-form-urlencoded.
  (when-not (re-find #"%(?![0-9a-fA-F]{2})" part)
    (try
      (str/replace part #"(?:%[0-9a-fA-F]{2})+" decode-run)
      (catch CharacterCodingException _ nil))))

(defn- normalize [source path]
  (if (empty? path)
    source
    (let [parent (if (str/starts-with? path "/") "" (directory source))
          stack (if (empty? parent) [] (str/split parent #"/"))
          parts (reduce (fn [stack part]
                          (case part
                            ("" ".") stack
                            ".." (if (seq stack) (pop stack) (reduced nil))
                            (conj stack part)))
                        stack (str/split path #"/"))]
      (when parts (str/join "/" parts)))))

(defn- unsafe? [s]
  (re-find #"[\\\p{Cc}]" s))

(defn destination [source {:keys [destination raw]}]
  (cond
    (or (unsafe? destination) (re-find #"\p{Cc}" raw)) {:code "LINK_UNSAFE"}
    (re-find #"(?i)^(?:(?:https?|ftp|mailto|tel):|//)" destination) {:external true}
    (re-find #"^[a-zA-Z][a-zA-Z0-9+.-]*:" destination) {:code "LINK_UNSAFE"}
    :else
    (let [[local anchor] (str/split destination #"#" 2)
          raw (first (str/split local #"\?" 2))
          path (decode raw)
          fragment (decode (or anchor ""))]
      (cond
        (or (nil? path) (nil? fragment)) {:code "LINK_INVALID"}
        (or (unsafe? path) (unsafe? fragment) (re-find #"(?i)%2f" raw)
            (re-find #"(?:^|/)[a-zA-Z]:" path)) {:code "LINK_UNSAFE"}
        :else
        (if-some [target (normalize source path)]
          {:path target :fragment (not-empty fragment)
           :directory? (boolean (re-find #"(?:/|(?:^|/)\.{1,2})$" path))}
          {:code "LINK_UNSAFE"})))))

(defn locate
  "Match each segment exactly, even on a case-insensitive host."
  [{:keys [entries children]} {:keys [path directory?]}]
  (loop [parent "" [part & more] (when (seq path) (str/split path #"/"))]
    (let [p (if part (child parent part) parent)
          entry (get entries p)]
      (cond
        (or (= ".git" (some-> part lower)) (= :unsafe (:kind entry))) {:code "LINK_UNSAFE"}
        (nil? entry) {:code (if (contains? (get children parent) p) "LINK_CASE" "LINK_MISSING")
                      :probe? true}
        (and (or more directory?) (not= :dir (:kind entry))) {:code "LINK_MISSING"}
        more (recur p more)
        :else entry))))
