(ns agent.toolkit.check-links.core
  (:require [agent.toolkit.check-links.resolve :as resolve]
            [agent.toolkit.markdown.interface :as markdown]))

(def ^:private messages
  {"LINK_INVALID" "Destination is not valid percent-encoded UTF-8."
   "LINK_UNSAFE" "Destination crosses a project boundary or uses a denied path or scheme."
   "LINK_CASE" "Destination does not match the stored path's case."
   "LINK_MISSING" "Target does not exist in this snapshot."
   "ANCHOR_MISSING" "No matching heading in the target Markdown document."
   "TARGET_UNTRACKED" "Target exists locally but is absent from the Git index."})

(defn- finding [source {:keys [line raw kind span]} {:keys [path fragment]} code]
  ;; Internal comparison keys never change the public JSON shape.
  (with-meta
    {:code code :severity (if (= "TARGET_UNTRACKED" code) :warning :error)
     :path source :line line :target raw :message (get messages code)}
    {:kind kind :offset (:offset (first span)) :resolved (when path [path fragment])}))

(defn- document [{:keys [entries documents]} path]
  (let [text (get-in entries [path :text])
        cached (get documents path)]
    (cond
      (not (string? text))
      (throw (ex-info "Missing UTF-8 text for a selected Markdown source."
                      {:code "SOURCE_UNREADABLE" :exit 5 :path path}))
      (= text (:text cached)) cached
      :else (markdown/parse {:path path :text text :profile :github-local}))))

(defn- resolve-use [index source link]
  (let [{:keys [path fragment] :as dest} (resolve/destination source link)
        entry (when path (resolve/locate index dest))
        check-anchor? (and fragment (= :file (:kind entry)) (resolve/markdown? path))]
    {:source source :link link :dest dest :entry entry
     :headings? check-anchor?
     :needed? (or (:probe? entry) (and check-anchor? (nil? (:text entry))))}))

(defn- diagnose [entries anchors {:keys [source link dest entry headings?]}]
  (let [{:keys [path fragment]} dest
        code (or (:code dest)
                 (:code entry)
                 (when (and headings? (not (contains? (anchors path) fragment)))
                   "ANCHOR_MISSING")
                 (when (and (true? (get-in entries [source :tracked]))
                            (false? (:tracked entry)))
                   "TARGET_UNTRACKED"))]
    (when code (finding source link dest code))))

(defn- coverage [uses documents skipped]
  (let [external (for [{:keys [source dest]} uses :when (:external dest)]
                   {:reason "external" :path source})
        fragments (for [{:keys [source dest entry headings?]} uses
                        :when (and (:fragment dest) (not (:code entry)) (not headings?))]
                    {:reason "unsupported-fragment" :path source})
        headings (for [[path doc] documents h (:headings doc) :when (nil? (:id h))]
                   {:reason "empty-heading-id" :path path})
        unsupported (concat fragments headings)]
    {:coverage {:external (count external) :unsupported (count unsupported)
                :skipped (count skipped)}
     :details (->> (concat external unsupported skipped)
                   frequencies
                   (map (fn [[detail n]] (assoc detail :count n)))
                   (sort-by (juxt :path (comp str :reason))) vec)}))

(defn analyze [{:keys [entries skipped] :as snapshot} sources]
  (let [sources (sort (distinct sources))
        index (resolve/index entries)
        docs (into {} (map (fn [p] [p (document snapshot p)]) sources))
        uses (vec (for [p sources link (:links (docs p))]
                    (resolve-use index p link)))
        load-paths (into #{} (for [{:keys [headings? needed? dest]} uses
                                   :when (and headings? (not needed?))]
                               (:path dest)))
        docs (reduce (fn [docs p]
                       (if (contains? docs p) docs (assoc docs p (document snapshot p))))
                     docs load-paths)
        anchors (into {} (map (fn [p] [p (set (keep :id (:headings (docs p))))]) load-paths))
        issues (concat (mapcat :findings (vals docs))
                       (keep (partial diagnose entries anchors) uses))]
    (merge
     {:files (count sources)
      :documents docs
      :targets (into #{} (keep (comp :path :dest)) uses)
      :heading-targets (into #{} (for [{{:keys [path fragment]} :dest} uses
                                       :when (and path fragment (resolve/markdown? path))]
                                   path))
      :needed (into #{} (keep #(when (:needed? %) (get-in % [:dest :path]))) uses)
      :findings (vec (sort-by (juxt :path :line :code :target) issues))}
     (coverage uses docs skipped))))

(defn- identity-key [f]
  (let [{:keys [kind resolved]} (meta f)]
    [(:code f) (:path f) (or kind (:kind f))
     (or resolved (:resolved f) (:target f) (:subject f) (:id f))]))

(defn- errors [findings]
  (filter #(contains? #{:error "error"} (:severity %)) findings))

(defn regressions [base head]
  (let [counts (frequencies (map identity-key (errors base)))
        ;; Reporting sorts by raw target. Equivalent spellings on the same
        ;; line must still consume the baseline in original source order.
        sorted (sort-by (juxt :path :line (comp :offset meta)) (errors head))]
    (second
     (reduce (fn [[remaining added] f]
               (let [k (identity-key f)]
                 (if (pos? (get remaining k 0))
                   [(update remaining k dec) added]
                   [remaining (conj added f)])))
             [counts []] sorted))))

(defn diff [base head]
  (let [added (count (regressions base head))
        persisting (- (count (errors head)) added)]
    {:added added :persisting persisting :resolved (- (count (errors base)) persisting)}))
