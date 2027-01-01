(ns test-runner
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :as t]))

(defn -main [& select]
  (let [tests (if (seq select)
                (map symbol select)
                (for [dir (str/split (System/getProperty "java.class.path")
                                     (re-pattern java.io.File/pathSeparator))
                      :let [f (io/file dir)]
                      :when (= "test" (.getName f))
                      file (file-seq f)
                      :when (str/ends-with? (.getName file) "_test.clj")]
                  (second (read-string (slurp file)))))]
    (run! require tests)
    (let [{:keys [test fail error]} (apply t/run-tests tests)]
      (shutdown-agents)
      (when (or (zero? test) (pos? (+ fail error))) (System/exit 1)))))
