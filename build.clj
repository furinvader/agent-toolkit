(ns build
  (:require [agent.toolkit.cli.catalog :as catalog]
            [agent.toolkit.cli.schema :as schema]
            [agent.toolkit.cli.transaction :as tx]
            [clojure.edn :as edn]
            [clojure.java.shell :as shell]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.build.api :as b])
  (:import [java.nio.file Files StandardCopyOption]
           [java.util.jar JarFile]))

(def generated "bases/cli/resources/agent-toolkit/catalog.edn")
(def jar "projects/toolkit/target/toolkit.jar")
(def classes "projects/toolkit/target/classes")
(def bricks ["components/markdown" "components/check-links" "components/decision-log" "bases/cli"])

(defn- contents []
  (let [descriptors
        (for [[command component] catalog/components
              :let [f (io/file "components" component "resources" component "tool.edn")
                    m (schema/read-map (slurp f :encoding "UTF-8"))]]
          (do (schema/require-valid (= command (:command m)) "Misplaced tool descriptor.") m))]
    (str (pr-str (catalog/compile-catalog descriptors)) "\n")))

(defn catalog [_]
  (let [s (contents)
        file (io/file generated)]
    (io/make-parents file)
    (let [tmp (java.io.File/createTempFile "catalog" ".tmp" (.getParentFile file))]
      (try
        (spit tmp s :encoding "UTF-8")
        (Files/move (.toPath tmp) (.toPath file)
                    (into-array StandardCopyOption [StandardCopyOption/ATOMIC_MOVE StandardCopyOption/REPLACE_EXISTING]))
        (finally (.delete tmp))))
    (println generated)))

(defn- membership! [file deps]
  (let [parent (.getParentFile (.getAbsoluteFile (io/file file)))
        local (keep :local/root (vals deps))]
    (schema/require-valid
     (and (= 4 (count local))
          (= (set (map #(.getCanonicalPath (io/file %)) bricks))
             (set (map #(.getCanonicalPath (io/file parent %)) local))))
     (str "Missing or unselected brick in " file))))

(def allowed {"cli" #{"decision-log" "check-links"}
              "decision-log" #{"markdown" "check-links"}
              "check-links" #{"markdown"}
              "markdown" #{}})

(defn- imported-names [spec]
  (cond
    (symbol? spec) [(str spec)]
    (and (sequential? spec) (symbol? (first spec)))
    (let [[prefix & more] spec]
      (if (or (empty? more) (keyword? (first more)))
        [(str prefix)]
        (for [child more suffix (imported-names child)] (str prefix "." suffix))))))

(defn validate-imports! [brick text]
  ;; Clojure supports prefix lists, e.g. [a.b [c :as x] [d :as y]].
  ;; Expand them in the ns declaration and check qualified calls in the body.
  (let [form (binding [*read-eval* false] (read-string text))
        _ (schema/require-valid (and (seq? form) (= 'ns (first form))) "Expected an ns declaration.")
        libraries (for [clause (drop 2 form)
                        :when (and (seq? clause) (#{:require :use :import} (first clause)))
                        spec (rest clause)
                        lib (imported-names spec)] lib)]
    (doseq [source (cons text libraries)
            [_ other api] (re-seq #"agent\.toolkit\.([a-z-]+)\.([\w.-]+)" source)
            :when (not= brick other)]
      (schema/require-valid (and ((allowed brick) other) (= "interface" api))
                            (str "Forbidden brick import from " brick " to " other "." api)))))

(defn check [_]
  (schema/require-valid (= (contents) (slurp generated :encoding "UTF-8")) "Catalog or dispatch drift. Run build catalog.")
  (let [project "projects/toolkit/deps.edn"]
    (membership! "deps.edn" (get-in (edn/read-string (slurp "deps.edn")) [:aliases :dev :extra-deps]))
    (membership! project (:deps (edn/read-string (slurp project)))))
  (doseq [brick bricks
          f (file-seq (io/file brick "src"))
          :when (str/ends-with? (.getName f) ".clj")]
    (validate-imports! (.getName (io/file brick)) (slurp f)))
  (println "Catalog, dispatch, membership and imports verified."))

(defn- resources [path]
  (let [f (io/file path)]
    (if (.isDirectory f)
      (for [file (file-seq f) :when (.isFile file)]
        (str/replace (str (.relativize (.toPath f) (.toPath file))) "\\" "/"))
      (with-open [j (JarFile. f)]
        (mapv #(.getName %) (remove #(.isDirectory %) (enumeration-seq (.entries j))))))))

(defn- duplicates! [basis]
  (let [rules #{"META-INF/MANIFEST.MF" "module-info.class" "META-INF/LICENSE.txt"}
        collisions (for [[p n] (frequencies (mapcat resources (:classpath-roots basis)))
                         :when (and (> n 1) (not (rules p)))] p)]
    (schema/require-valid (empty? collisions) (str "Duplicate runtime resources " (vec collisions)))))

(defn- validate-resources! [basis]
  (let [packaged #{"check-links/tool.edn" "decision-log/tool.edn" "agent-toolkit/catalog.edn"}]
    (doseq [path (:classpath-roots basis) :when (.isDirectory (io/file path))
            file (resources path)]
      (schema/require-valid
       (or (packaged file) (re-matches #"agent/toolkit/[a-z_]+/[a-z0-9_]+\.clj" file)
           (re-matches #"\.[a-z-]+-resources" file))
       (str "Refusing to package unexpected file " file)))))

(defn- revision []
  (let [head (shell/sh "git" "rev-parse" "--verify" "HEAD")
        tree (shell/sh "git" "status" "--porcelain" "--untracked-files=all")]
    (when (and (zero? (:exit head)) (zero? (:exit tree)) (str/blank? (:out tree)))
      (str/trim (:out head)))))

(defn uber [opts]
  (check opts)
  (let [start (revision)
        basis (b/create-basis {:dir "projects/toolkit" :project "deps.edn" :user nil})
        main 'agent.toolkit.cli.core]
    (duplicates! basis)
    (validate-resources! basis)
    (b/delete {:path classes})
    (b/copy-dir {:src-dirs (filterv #(.isDirectory (io/file %)) (:classpath-roots basis))
                 :target-dir classes :ignores [#"(^|/)\." #"\.tmp$"]})
    (b/compile-clj {:basis basis :src-dirs ["bases/cli/src"] :class-dir classes :ns-compile [main]})
    (b/uber {:basis basis :class-dir classes :uber-file jar :main main
             :exclude ["^module-info.class$" "^META-INF/[^/]+\\.(SF|DSA|RSA)$"]
             :conflict-handlers {"META-INF/LICENSE.txt" :ignore}})
    (spit "projects/toolkit/target/build.edn"
          (pr-str {:revision (when (= start (revision)) start)
                   :sha256 (tx/sha (Files/readAllBytes (.toPath (io/file jar))))}))
    (println jar)))
