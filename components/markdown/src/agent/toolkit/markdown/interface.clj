(ns agent.toolkit.markdown.interface
  (:require [agent.toolkit.markdown.parser :as parser]))

(defn parse
  "Adapt {:path p :text s :profile :github-local} to immutable document data.
   Locations are one-based. Span offsets and lengths are UTF-16 code units."
  [input]
  (parser/parse input))
