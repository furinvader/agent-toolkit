(ns agent.toolkit.cli.core
  (:gen-class)
  (:require [agent.toolkit.cli.args :as args]
            [agent.toolkit.cli.catalog :as cat]
            [agent.toolkit.cli.project :as project]
            [agent.toolkit.cli.schema :refer [require-valid]]
            [agent.toolkit.cli.snapshot :as snap]
            [clojure.data.json :as json]
            [clojure.string :as str]))

(defn- dispatch [{:keys [command terms] :as options}]
  (case command
    "list" {:tools (:tools @cat/packaged)}
    "search" {:tools (cat/search-tools terms)}
    "help" (args/usage (str/join " " terms))
    "info" (let [name (first terms) t (cat/tool name)]
             (require-valid t "Unknown tool name.")
             {:tool t :dependencies (cat/dependencies name)})
    (project/execute options)))

(defn- json-key [k]
  (cond (keyword? k) (subs (str k) 1) (string? k) k
        :else (throw (ex-info "Non-string JSON key" {}))))

(defn project-json [data]
  (cond
    (map? data) (reduce-kv (fn [m k v]
                             (let [key (json-key k)]
                               (when (contains? m key) (throw (ex-info "Ambiguous JSON key" {})))
                               (assoc m key (project-json v)))) (sorted-map) data)
    (keyword? data) (json-key data)
    (sequential? data) (mapv project-json data)
    :else data))

(defn encode [data]
  (json/write-str (project-json data) :escape-unicode false :escape-slash false))

(defn- result [opts code data error]
  {:exit code :envelope {:schema 1 :command (:command opts) :tool (:tool opts)
                         :status (case code 0 "ok" 1 "findings" "error")
                         :data data :error error}})

(defn- failure [opts e]
  (let [{:keys [exit code hint stage]} (ex-data e)]
    (result opts (or exit 5) nil
            (cond-> {:code (or code "STAGE_FAILED")
                     :message (if exit (.getMessage e) "The operation could not be completed.")
                     :hint (or hint "Check file access, UTF-8 input and installation integrity.")}
              (or stage (= exit 5) (nil? exit)) (assoc :stage (or stage "execution"))))))

(defn run [argv]
  (try
    (let [options (args/parse argv)]
      (try
        (let [data (dispatch options)]
          (result options (if (project/blocking? (:findings data)) 1 0) data nil))
        (catch Exception e (failure options e))))
    (catch Exception e (failure (args/route argv) e))))

(defn- render-change [{:keys [path category before after action]}]
  (str (name (or category action)) " " path "\n"
       "--- before\n" (or before "(absent)") "\n+++ after\n" (or after "(absent)")))

(defn- human [argv {:keys [data error command]}]
  (let [{:keys [usage tools tool text records findings changes planId coverage files]} data]
    (cond error (str (:code error) " " (:message error) "\n" (:hint error))
          usage (str/join "\n" (concat [usage (str/join "  " (:options data))
                                        (str "Access " (:access data))]
                                       (:examples data) [(:limitations data)]))
          tools (if (empty? tools) "No matching tools."
                    (str/join "\n" (map #(str (:command %) "  " (:description %)) tools)))
          tool (str (:command tool) "  " (:description tool) "\nDependencies "
                    (str/join ", " (:dependencies data)) "\n" (pr-str (:operations tool)))
          text text
          (vector? records) (if (seq records)
                              (str/join "\n" (map #(str (:topic %) "  " (:status %) "  " (:id %) "  " (:title %)) records))
                              "No decisions in this scope.")
          :else
          (str/join "\n"
                    (concat [command]
                            (when planId [(if (:applied data) "Applied" "Preview")
                                          (snap/root (:root (args/parse argv))) (:decision data)
                                          (str "Reason " (or (:reason data) "(none)"))])
                            (when files [(str files " Markdown sources" (when records (str ", " records " records, " (:topics data) " topics")))])
                            (when (:base data) [(str (:base data) " → " (:head data))])
                            (map render-change changes)
                            (when (and changes (empty? changes)) ["No changes."])
                            (for [{:keys [path line code message target severity]} findings]
                              (str path (when line (str ":" line)) " " (name severity) " " code " " message " " target))
                            (when (seq (:unrelated data)) [(str "Unrelated findings " (pr-str (:unrelated data)))])
                            (when coverage [(str "Unchecked " (pr-str coverage)) (pr-str (:details data))])
                            (when-let [diff (:diff data)] [(pr-str diff)])
                            (when planId [(str "Plan " planId)]))))))

(defn- process-args [argv]
  ;; Windows java.exe can narrow ordinary arguments to the system code page.
  ;; The PowerShell launcher carries each value independently as UTF-8 bytes.
  (if (Boolean/getBoolean "agent.toolkit.argv64")
    (let [decoder (java.util.Base64/getDecoder)]
      (mapv (fn [^String arg]
              (str (.decode (.newDecoder java.nio.charset.StandardCharsets/UTF_8)
                            (java.nio.ByteBuffer/wrap (.decode decoder arg))))) argv))
    argv))

(defn -main [& args]
  (let [decoded (try (process-args args) (catch IllegalArgumentException _ nil)
                     (catch java.nio.charset.CharacterCodingException _ nil))
        argv (or decoded ["--invalid-transport"])
        json? (some #{"--json"} (take-while #(not= "--" %) argv))
        {:keys [exit envelope]} (run argv)
        [code s] (try [exit (if json? (encode envelope) (human argv envelope))]
                      (catch Exception e [5 (encode (:envelope (failure envelope e)))]))
        out (.getBytes (str (str/replace s #"\n+\z" "") "\n") "UTF-8")]
    (.write System/out out 0 (alength out))
    (.flush System/out)
    (shutdown-agents)
    (System/exit code)))
