(ns isaac.lido.feature-bootstrap
  "Loaded after isaac.**-steps. Drops colliding step templates so Lido
   features can share the foundation/session/server step surface without
   ambiguous matches (the isaac-hooks pattern)."
  (:require [isaac.agent.session.session-steps :as session-steps]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.logger :as log]
            [isaac.foundation.nexus :as nexus]
            [gherclj.core :as g]))

(log/set-output! :memory)

;; Agent's shared transcript fixture does not yet seed ack entries. Extend it
;; at the fixture boundary so the Lido scenario exercises the real sidecar store.
(let [original session-steps/session-has-transcript]
  (alter-var-root #'session-steps/session-has-transcript
    (constantly
      (fn [key-str table]
        (doseq [row (:rows table)]
          (let [entry (zipmap (:headers table) row)]
            (if (= "ack" (get entry "type"))
              (nexus/-with-nested-nexus {:fs (or (g/get :mem-fs) (nexus/get :fs) (fs/real-fs))}
                (store/append-ack! (store/registered-store) key-str {:text (get entry "text")}))
              (original key-str (assoc table :rows [row])))))))))

;; Shared session fixtures predate child sessions: retain their real store creation,
;; then fill the child metadata from the same row in the same feature filesystem.
;; Seeded sessions start idle: a turn an earlier scenario left running (the
;; process-wide in-flight registry outlives its root) must not mark them busy.
(let [original session-steps/sessions-exist]
  (alter-var-root #'session-steps/sessions-exist
    (constantly
      (fn [table]
        (reset! @#'store/in-flight* {})
        (original table)
        (nexus/-with-nested-nexus {:fs (or (g/get :mem-fs) (nexus/get :fs) (fs/real-fs))}
          (doseq [row (:rows table)
                  :let [entry (zipmap (:headers table) row)
                        updates (cond-> {}
                                  (seq (get entry "parent")) (assoc :parent (get entry "parent"))
                                  (seq (get entry "title")) (assoc :title (get entry "title")))]
                  :when (seq updates)]
            (store/update-session! (store/registered-store) (get entry "name") updates)))))))

(def ^:private session-ns 'isaac.agent.session.session-steps)
(def ^:private configurator-ns 'isaac.http.configurator-steps)
(def ^:private harness-ns 'isaac.foundation.harness-config-steps)
(def ^:private server-ns 'isaac.http.server-steps)

(defn- without-templates [entries templates]
  (let [drop? (set (or templates []))]
    (vec (remove #(contains? drop? (:template %)) entries))))

(defn- server-owns-config? [registry]
  (some (fn [[ns-sym entries]]
          (when (= ns-sym server-ns)
            (some #(= "config:" (:template %)) entries)))
        registry))

(when-let [registry-var (some-> (find-ns 'gherclj.core) ns-interns (get 'registry))]
  (swap! @registry-var
         (fn [m]
           (into {}
                 (map (fn [[ns-sym entries]]
                        [ns-sym
                         (cond
                           ;; Prefer session's Grover setup over server configurator.
                           (= ns-sym configurator-ns)
                           (without-templates entries ["default Grover setup"])

                           ;; Prefer server's config: over session/harness when present.
                           (= ns-sym session-ns)
                           (without-templates entries
                                              (cond-> []
                                                (server-owns-config? m) (conj "config:")))

                           (= ns-sym harness-ns)
                           (without-templates entries
                                              (when (server-owns-config? m) ["config:"]))

                           :else entries)]))
                 m))))
