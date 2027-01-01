(ns agent.toolkit.cli.acl
  "Owner-only Windows installation and writer directories. Fail closed if
  the filesystem cannot establish or read back an exclusive inherited ACL."
  (:require [agent.toolkit.cli.schema :refer [fail]]
            [clojure.java.io :as io])
  (:import [java.nio.file Files LinkOption Path]
           [java.nio.file.attribute AclEntry AclEntryFlag AclEntryPermission AclEntryType AclFileAttributeView]
           [java.util EnumSet]))

(def ^:private nofollow (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))

(defn- view ^AclFileAttributeView [^Path p]
  (or (Files/getFileAttributeView p AclFileAttributeView nofollow)
      (fail 4 "OWNERSHIP" "No ACL support for private toolkit state.")))

(defn- owner []
  (Files/getOwner (.toPath (io/file (System/getProperty "user.home"))) nofollow))

(defn permissions
  "Keep ACE order, including denies. Capture data only for deterministic approval and recovery."
  [p]
  {:entries (mapv (fn [^AclEntry entry]
                    {:principal (.getName (.principal entry))
                     :type (str (.type entry))
                     :permissions (sort (map str (.permissions entry)))
                     :flags (sort (map str (.flags entry)))})
                  (.getAcl (view p)))
   :readonly (Files/getAttribute p "dos:readonly" nofollow)})

(defn check! [p]
  (let [v (view p)
        user (owner)
        grants (filter #(= AclEntryType/ALLOW (.type ^AclEntry %)) (.getAcl v))]
    (when-not (and (= user (.getOwner v)) (seq grants)
                   (every? #(= user (.principal ^AclEntry %)) grants))
      (fail 4 "OWNERSHIP" "Private toolkit state must grant access only to the owner."
            "Check ACL inheritance on the installation and writer directories."))))

(defn private! [p created?]
  (when created?
    (let [v (view p)
          entry (-> (AclEntry/newBuilder)
                    (.setType AclEntryType/ALLOW)
                    (.setPrincipal (owner))
                    (.setFlags (EnumSet/of AclEntryFlag/FILE_INHERIT AclEntryFlag/DIRECTORY_INHERIT))
                    (.setPermissions (EnumSet/allOf AclEntryPermission))
                    (.build))]
      (.setAcl v [entry])))
  (check! p))
