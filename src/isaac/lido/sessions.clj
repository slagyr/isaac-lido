(ns isaac.lido.sessions
  "Session metadata and transcripts are owned by the agent."
  (:require [isaac.agent.session.store.spi :as store]
            [isaac.agent.session.transcript :as transcript]))

(defn- session-view [session]
  {:id (:id session)
   :title (:title session)
   :crew (:crew session)
   :updated (:updated-at session)})

(defn list-sessions [session-store]
  (->> (store/list-sessions session-store)
       (sort-by :updated-at #(compare %2 %1))
       (mapv session-view)))

(defn open-session [session-store id]
  (when-let [session (store/get-session session-store id)]
    (when (= id (:id session))
      (assoc (session-view session)
             :messages (->> (store/chronicle-transcript session-store id)
                            (filter #(= "message" (:type %)))
                            (map :message)
                            (filter #(#{"user" "assistant"} (:role %)))
                            (keep (fn [{:keys [role content]}]
                                    (when-let [text (transcript/content->text content)]
                                      {:role role :text text})))
                            vec)))))

(defn crews [config]
  {:crews (->> (:crew config) keys (map name) sort vec)
   :default (some-> (get-in config [:defaults :frequencies :crew]) name)})

(defn create-session! [session-store config title crew]
  (if-not (contains? (:crew config) crew)
    {:error (str "unknown crew: " crew)}
    (let [id (str "lido-" (java.util.UUID/randomUUID))]
      (session-view (store/open-session! session-store id {:crew crew :title title :origin {:kind :lido}})))))
