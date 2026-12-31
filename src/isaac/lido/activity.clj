(ns isaac.lido.activity
  "Which sessions are busy, and which wait for the reader.

   What runs is asked of the agent each time. What only Lido knows is kept here:
   the sessions whose last turn is over and that nobody has looked at since
   (on disk, so a restart keeps them), and which claimed turns are already over."
  (:require [clojure.edn :as edn]
            [isaac.agent.bridge.cancellation :as cancellation]
            [isaac.agent.drive.observer :as observer]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.logger :as log]
            [isaac.foundation.nexus :as nexus])
  (:import (java.time Instant)))

(defn- path [name] (str (or (nexus/get :root) (config/root)) "/lido/" name))

(defn- read-file [name default]
  (let [fs* (fs/instance) path (path name)]
    (if (fs/exists? fs* path) (edn/read-string (fs/slurp fs* path)) default)))

(defn- write-file! [name value]
  (let [fs* (fs/instance) path (path name)]
    (fs/mkdirs fs* (fs/parent path))
    (fs/spit fs* path (pr-str value))))

(def ^:private file-lock (Object.))

;; region ----- Sessions opened in Lido, and written to from it -----

(defn- remember! [name id]
  (locking file-lock
    (let [ids (read-file name #{})]
      (when-not (contains? ids id) (write-file! name (conj ids id))))))

(defn opened-ids [] (read-file "opened.edn" #{}))
(defn remember-opened! [id] (remember! "opened.edn" id))

(defn- written-ids [] (read-file "written.edn" #{}))

;; endregion

;; region ----- Sessions waiting for the reader -----

(defonce ^:private listeners (atom #{}))

(defn listen!
  "Calls `f` whenever what is running or waiting may have changed. Returns how to stop."
  [f]
  (swap! listeners conj f)
  #(swap! listeners disj f))

(defn- safely
  "This is bookkeeping, called from inside turns and commands: they go on whatever happens here."
  [f]
  (try (f) (catch Exception e (log/ex :lido/activity-failed e))))

(defn changed! [] (doseq [f @listeners] (safely f)))

(defn remember-written!
  "The reader sent the session a message, so from now on its turns can wait for them."
  [id]
  (safely #(remember! "written.edn" id)))

(defn unseen
  "{session id {:finished-at, :failed}}: over, and not looked at since."
  []
  (read-file "unseen.edn" {}))

(defn seen! [id]
  (safely #(when (locking file-lock
                   (let [waiting (unseen)]
                     (when (contains? waiting id) (write-file! "unseen.edn" (dissoc waiting id)) true)))
             (changed!))))

(defn- readers?
  "Whether the reader started this session in Lido or wrote to it from there. Only opening one
   doesn't count, or every automatic session they ever looked into would ask for them.
   A sub-agent answers to its parent."
  [{:keys [id origin]}]
  (let [kind (some-> (:kind origin) name)]
    (and (not= "subagent" kind)
         (or (= "lido" kind) (contains? (written-ids) id)))))

;; endregion

;; region ----- Turns -----

(defonce ^:private over (atom {}))   ;; session id -> the claimed turn that is over

(defn running-turns
  "The turns at work. A turn keeps its claim for a moment after it has ended; that one is left out."
  [session-store]
  (let [over @over]
    (remove (fn [{:keys [session turn-id]}] (and (contains? over session) (= turn-id (get over session))))
            (store/running-turn-entries session-store))))

(defn turn-started! [session-key]
  (safely #(when-let [{:keys [id]} (some-> (store/registered-store) (store/get-session session-key))]
             (swap! over dissoc id)))
  (changed!))

(defn- note-over! [session-key result]
  (let [session-store (store/registered-store)
        outcome (observer/outcome result)]
    (when-let [{:keys [id] :as session} (when (not= :suspended outcome)
                                          (some-> session-store (store/get-session session-key)))]
      (let [turn-id (:turn-id (store/running-turn-entry session-store id))
            [before _] (swap-vals! over assoc id turn-id)]
        (when-not (and (contains? before id) (= turn-id (get before id)))
          (locking file-lock
            (let [waiting (unseen)
                  stopped? (or (cancellation/cancelled-response? result) (= :cancelled (:error result)))]
              (cond (and (not stopped?) (readers? session))
                    (write-file! "unseen.edn" (assoc waiting id (cond-> {:finished-at (str (Instant/now))}
                                                                 (map? outcome) (assoc :failed true))))
                    (contains? waiting id)
                    (write-file! "unseen.edn" (dissoc waiting id))))))))))

(defn turn-over!
  "The session's turn is over. Told by the channel just before the page hears of it and
   by the agent just after, so the second time says nothing new: the reader may have
   looked in between. A turn the reader stopped does not wait for them, and one that
   Isaac suspended is not over."
  [session-key result]
  (safely #(note-over! session-key result))
  (changed!))

;; endregion
