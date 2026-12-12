(ns isaac.lido.sessions
  "Session metadata and transcripts are owned by the agent."
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [isaac.agent.session.store.spi :as store]
            [isaac.lido.comm :as comm]
            [isaac.agent.session.transcript :as transcript]
            [isaac.agent.turn.queue :as queue]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.nexus :as nexus]))

(defn- opened-path []
  (str (or (nexus/get :root) (config/root)) "/lido/opened.edn"))

(defn opened-ids []
  (let [fs* (fs/instance) path (opened-path)]
    (if (fs/exists? fs* path) (edn/read-string (fs/slurp fs* path)) #{})))

(defn remember-opened! [id]
  (let [ids (opened-ids)]
    (when-not (contains? ids id)
      (let [fs* (fs/instance) path (opened-path)]
        (fs/mkdirs fs* (fs/parent path))
        (fs/spit fs* path (pr-str (conj ids id)))))))

(defn- first-user-text [session-store id]
  (when-let [entry (->> (store/chronicle-transcript session-store id)
                        (filter #(and (= "message" (:type %)) (= "user" (get-in % [:message :role]))))
                        first)]
    (transcript/content->text (get-in entry [:message :content]))))

(def COMM-NAMES {:imessage "iMessage" :discord "Discord" :gchat "Google Chat"
                 :lido "Lido" :cron "Cron" :hail "Hail" :cli "CLI" :acp "ACP"})

(defn- readable-line [text]
  (some-> text str/split-lines first
          (str/replace #"[\uFFFC\p{Cf}\p{Cc}]" "")
          str/trim not-empty))

(defn- label [session-store session]
  (let [text (first-user-text session-store (:id session))
        kind (some-> (get-in session [:origin :kind]) name keyword)]
    (or (not-empty (:title session))
        (when-let [line (readable-line text)]
          (str (subs line 0 (min 80 (count line))) (when (> (count line) 80) "…")))
        (if (and (= :lido kind) (nil? text))
          "New session"
          (if kind
            (str (or (get COMM-NAMES kind) (str/capitalize (name kind))) " session")
            "Session")))))

(declare utc-time)

(defn- session-view [session-store session]
  (cond-> {:id (:id session) :crew (:crew session) :updated (utc-time (:updated-at session))
           :label (label session-store session)}
    (:title session) (assoc :title (:title session))
    (get-in session [:origin :kind]) (assoc :comm (name (get-in session [:origin :kind])))))

(defn- listed?
  "Sub-agent sessions belong to the session that spawned them: Lido doesn't list them."
  [session]
  (not= "subagent" (some-> (get-in session [:origin :kind]) name)))

(defn list-sessions
  ([session-store] (list-sessions session-store nil))
  ([session-store q]
   (let [q (some-> q str/trim not-empty str/lower-case)
         opened (when-not q (opened-ids))]
     (->> (store/list-sessions session-store)
          (filter listed?)
          (filter (fn [{:keys [id title crew origin]}]
                    (if q
                      (some #(str/includes? (str/lower-case (str %)) q) [id title crew])
                      (or (= "lido" (some-> (:kind origin) name)) (contains? opened id)))))
          (sort-by :updated-at #(compare %2 %1))
          ((fn [items] (if q (take 50 items) items)))
          (mapv #(session-view session-store %))))))

(defn crew-sessions [session-store crew limit]
  (let [items (->> (store/list-sessions session-store)
                   (filter listed?)
                   (filter #(= crew (some-> (:crew %) name)))
                   (sort-by (juxt :updated-at :id) #(compare %2 %1))
                   (take (inc limit)) vec)]
    {:sessions (mapv #(session-view session-store %) (take limit items))
     :more (> (count items) limit)}))

(defn- tool-results [entries]
  (->> entries
       (filter #(= "toolResult" (get-in % [:message :role])))
       (keep (fn [entry]
               (let [{:keys [id toolCallId content isError]} (:message entry)]
                 (when (or id toolCallId)
                   [(or id toolCallId) {:status (if (or isError (= "error" (comm/tool-status content))) "error" "ok")
                                        :result (comm/result-excerpt content)}]))))
       (into {})))

(defn utc-time [timestamp]
  (when timestamp
    (if (re-find #"(?:Z|[+-][0-9]{2}:[0-9]{2})$" timestamp) timestamp (str timestamp "Z"))))

(defn- message-views [entry results]
  (let [{:keys [role content] :as message} (:message entry)
        at (utc-time (:timestamp entry))]
    (if (= "ack" (:type entry))
      (when-let [text (not-empty (:text entry))] [{:role "ack" :text text :at at}])
      (when (= "message" (:type entry))
        (concat
        (when (#{"user" "assistant"} role)
          (when (or (not-empty (transcript/content->text content)) (and (= "user" role) (seq (:attachments message))))
            (let [text (or (transcript/content->text content) "")]
            [(cond-> (cond
                       (and (= "user" role) (:origin message))
                       {:role "system" :text (if (= "timer" (some-> (get-in message [:origin :kind]) name))
                                               (str "Timer fired: " text)
                                               (str "Non-user prompt: " text)) :at at}
                       ;; A sub-agent's result comes back as a user-side message; it is the sub-agent's report, not the person's.
                       (and (= "user" role) (= "subagent" (some-> (get-in message [:from :kind]) name)))
                       {:role "subagent" :text text :at at
                        :sender (some-> (or (get-in message [:from :name]) (get-in message [:from :id])) name)}
                       :else {:role role :text text :at at})
               (and (= "user" role) (not (:origin message)) (get-in message [:from :id])
                    (not= "subagent" (some-> (get-in message [:from :kind]) name)))
               (assoc :sender (some-> (or (get-in message [:from :name]) (get-in message [:from :id])) name)
                      :sender-id (some-> (get-in message [:from :id]) name))
               (and (= "assistant" role) (:model message)) (assoc :model (:model message))
               (and (= "assistant" role) (pos? (get-in message [:usage :total-tokens] 0)))
               (assoc :tokens (get-in message [:usage :total-tokens]))
               (and (= "user" role) (seq (:attachments message)))
               (assoc :attachments (mapv (fn [{:keys [path name media-type bytes] :as ref}]
                                            (if-let [file-name (some-> path java.io.File. .getName)]
                                              (if (and name (.endsWith file-name (str "-" name))
                                                       (re-matches #"[0-9a-f]{12}" (subs file-name 0 12)))
                                                {:id (subs file-name 0 12) :name name :media-type media-type :bytes bytes}
                                                ref) ref)) (:attachments message))))])))
        (for [call (transcript/tool-calls message)]
          (merge {:role "tool" :id (:id call) :tool (:name call) :summary (comm/tool-summary call) :at at}
                 (get results (:id call)))))))))

(defn- message-page [entries {:keys [before limit] :or {limit 50}}]
  (let [results (tool-results entries)
        messages (vec (mapcat #(message-views % results) entries))
        end (min (or before (count messages)) (count messages))
        start (max 0 (- end limit))]
    {:messages (subvec messages start end) :before (when (pos? start) start)}))

(defn child-label [session-store id]
  (when-let [session (store/get-session session-store id)]
    (when (and (= id (:id session)) (= "subagent" (some-> (get-in session [:origin :kind]) name)))
      {:id id :parent (:parent session) :label (label session-store session)})))

(defn subagent-status [turn]
  (if (= :finished (:state turn))
    (if (= :ok (:outcome turn)) "done" "failed")
    "running"))

(defn subagent-view [session-store session turn]
  {:id (:id session) :label (label session-store session) :status (subagent-status turn)})

(defn- latest-turn-start [session-store id]
  (->> (store/chronicle-transcript session-store id)
       (filter #(and (= "message" (:type %)) (= "user" (get-in % [:message :role]))))
       last :timestamp))

(defn subagents [session-store id]
  (let [since (latest-turn-start session-store id)
        children (->> (store/list-sessions session-store)
                      (filter #(and (= id (:parent %))
                                    (= "subagent" (some-> (get-in % [:origin :kind]) name))
                                    (or (nil? since) (not (neg? (compare (or (:created-at %) "") since))))))
                      (sort-by :created-at))
        turns (when (seq children) (into {} (map (juxt :session identity) (queue/all-turns))))]
    (mapv #(subagent-view session-store % (get turns (:id %))) children)))

(defn open-session
  ([session-store id] (open-session session-store id {}))
  ([session-store id options]
  (when-let [session (store/get-session session-store id)]
    (when (= id (:id session))
      (remember-opened! id)
      (merge (session-view session-store session)
             (message-page (store/chronicle-transcript session-store id) options)
             {:subagents (subagents session-store id)
              :busy (boolean (store/running-turn? session-store id))})))))

(defn rename-session! [session-store id title]
  (when-let [session (store/get-session session-store id)]
    (when (= id (:id session))
      (store/update-session! session-store id {:title (not-empty (str/trim title))})
      (session-view session-store (store/get-session session-store id)))))

(defn crews
  ([config] (crews config nil))
  ([config session-store]
   (let [updated (reduce (fn [result session]
                           (let [crew (some-> (:crew session) name)
                                 timestamp (:updated-at session)]
                             (if (and crew timestamp (contains? (:crew config) crew))
                               (update result crew #(if (pos? (compare timestamp (or % ""))) timestamp %))
                               result))) {} (if session-store (filter listed? (store/list-sessions session-store)) []))]
     {:crews (->> (:crew config) keys (map name)
                  (sort-by (fn [crew] [(if (= crew (some-> (get-in config [:defaults :frequencies :crew]) name)) -1
                                         (if (get updated crew) 0 1))
                                       (when-let [timestamp (get updated crew)]
                                         (mapv - (map int timestamp))) crew])) vec)
      :updated (update-vals updated utc-time)
      :default (some-> (get-in config [:defaults :frequencies :crew]) name)})))

(defn create-session! [session-store config title crew]
  (let [crew (or crew (get-in config [:defaults :frequencies :crew]))]
    (cond
      (nil? crew) {:error "a new session needs a crew"}
      (not (contains? (:crew config) crew)) {:error (str "unknown crew: " crew)}
      :else (let [id (str "lido-" (java.util.UUID/randomUUID))
                  opts (cond-> {:crew crew :origin {:kind :lido}} (seq title) (assoc :title title))]
              (session-view session-store (store/open-session! session-store id opts))))))
