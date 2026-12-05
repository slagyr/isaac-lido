(ns isaac.lido.chats
  "Chat records are Lido-owned; session history remains owned by the agent."
  (:require [clojure.edn :as edn]
            [isaac.agent.session.store.spi :as store]
            [isaac.agent.session.transcript :as transcript]
            [isaac.foundation.fs :as fs]
            [isaac.agent.session.store.impl-common :as common]))

(defn- record-path [root] (str root "/lido/chats.edn"))

(defn- titles [filesystem root]
  (if-let [content (fs/slurp filesystem (record-path root))]
    (edn/read-string content)
    {}))

(defn- chat [session records]
  {:id (:id session)
   :title (get-in records [(:id session) :title] (:id session))
   :crew (:crew session)
   :updated (:updated-at session)})

(defn list-chats [session-store filesystem root]
  (let [records (titles filesystem root)]
    (->> (store/list-sessions session-store)
         (filter #(store/has-tag? % :lido))
         (sort-by :updated-at #(compare %2 %1))
         (mapv #(chat % records)))))

(defn open-chat [session-store filesystem root id]
  (when-let [session (store/get-session session-store id)]
    (when (and (= id (:id session)) (store/has-tag? session :lido))
      (assoc (chat session (titles filesystem root))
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

(defn create-chat! [session-store filesystem root config title crew]
  (if-not (contains? (:crew config) crew)
    {:error (str "unknown crew: " crew)}
    (let [id (str "lido-" (java.util.UUID/randomUUID))
          session (store/open-session! session-store id {:crew crew :tags #{:lido} :origin {:kind :lido}})
          records (assoc (titles filesystem root) id {:title title})]
      (common/atomic-spit! filesystem (record-path root) (pr-str records))
      (chat session records))))
