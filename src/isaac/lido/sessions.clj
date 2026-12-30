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

(def COMM-NAMES {:imessage "iMessage" :discord "Discord" :gchat "Google Chat"
                 :lido "Lido" :cron "Cron" :hail "Hail" :cli "CLI" :acp "ACP"})

(defn- readable-line [text]
  (some-> text str/split-lines first
          (str/replace #"[\uFFFC\p{Cf}\p{Cc}]" "")
          str/trim not-empty))

(defn- label [_session-store session]
  (let [text (:preview session)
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

(defn list-sessions
  ([session-store] (list-sessions session-store nil))
  ([session-store q]
   (let [q (some-> q str/trim not-empty str/lower-case)
         opened (when-not q (opened-ids))]
     (->> (:sessions (store/query-sessions session-store {:exclude-subagents? true :search q}))
          (filter (fn [{:keys [id origin]}]
                    (or q (= "lido" (some-> (:kind origin) name)) (contains? opened id))))
          ((fn [items] (if q (take 50 items) items)))
          (mapv #(session-view session-store %))))))

(defn crew-sessions [session-store crew limit]
  (let [{:keys [sessions more]} (store/query-sessions session-store
                                                      {:crew crew :exclude-subagents? true :limit limit})]
    {:sessions (mapv #(session-view session-store %) sessions)
     :more more}))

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

(def ^:private agent-kinds #{"subagent" "crew"})

(defn- attachment-views [attachments]
  (mapv (fn [{:keys [path name media-type bytes] :as ref}]
          (if-let [file-name (some-> path java.io.File. .getName)]
            (if (and name (.endsWith file-name (str "-" name))
                     (re-matches #"[0-9a-f]{12}" (subs file-name 0 12)))
              {:id (subs file-name 0 12) :name name :media-type media-type :bytes bytes}
              ref) ref)) attachments))

(defn- message-views [entry results]
  (let [{:keys [role content] :as message} (:message entry)
        at (utc-time (:timestamp entry))]
    (case (:type entry)
      "ack" (when-let [text (not-empty (:text entry))] [{:role "ack" :text text :at at}])
      "reckoning" (when-not (str/blank? (:text entry))
                    [{:role "thinking" :id (:id entry) :text (str/trim (:text entry)) :at at}])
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
                       (and (= "user" role) (agent-kinds (some-> (get-in message [:from :kind]) name)))
                       {:role "subagent" :text text :at at
                        :sender (some-> (or (get-in message [:from :name]) (get-in message [:from :id])) name)}
                       :else {:role role :text text :at at})
               (and (= "user" role) (not (:origin message)) (get-in message [:from :id])
                    (not (agent-kinds (some-> (get-in message [:from :kind]) name))))
               (assoc :sender (some-> (or (get-in message [:from :name]) (get-in message [:from :id])) name)
                      :sender-id (some-> (get-in message [:from :id]) name))
               (and (= "assistant" role) (:model message)) (assoc :model (:model message))
               (and (= "assistant" role) (pos? (get-in message [:usage :total-tokens] 0)))
               (assoc :tokens (get-in message [:usage :total-tokens]))
               (and (= "user" role) (seq (:attachments message)))
               (assoc :attachments (attachment-views (:attachments message))))])))
        (for [call (transcript/tool-calls message)]
          (if-let [said (comm/said-text call)]
            {:role "assistant" :text said :at at}
            (merge {:role "tool" :id (:id call) :tool (:name call) :summary (comm/tool-summary call) :at at}
                   (get results (:id call))))))))))

(defn joined-messages
  "The person's messages at the very end of the transcript. Once a turn is under way, these are the
   ones it just took in: they waited while it worked, and never start a turn of their own."
  [session-store id]
  (->> (store/get-transcript session-store id)
       reverse
       (filter #(= "message" (:type %)))
       (take-while #(= "user" (get-in % [:message :role])))
       reverse
       (mapcat (fn [entry] (map #(assoc % :id (:id entry)) (message-views entry {}))))
       (filterv #(= "user" (:role %)))))

(defn- message-page [entries {:keys [before limit] :or {limit 50}}]
  (let [results (tool-results entries)
        messages (vec (mapcat #(message-views % results) entries))
        end (min (or before (count messages)) (count messages))
        start (max 0 (- end limit))]
    {:messages (subvec messages start end) :before (when (pos? start) start)}))

(defn running-turns [session-store] (store/running-turn-entries session-store))

(defn- listed
  "The session's listing row: unlike the session itself, it carries the preview that labels are made from."
  [session-store identifier]
  (when-let [{:keys [id] :as session} (some->> identifier (store/get-session session-store))]
    (or (first (filter #(= id (:id %)) (:sessions (store/query-sessions session-store {})))) session)))

(defn child-label
  "How a sub-agent's session shows, or nil for any other session. `identifier` is whatever its turn carries:
   the agent addresses a child by display name (\"Glad Thrush\"), not by session id (\"glad-thrush\")."
  [session-store identifier turn-id]
  (when-let [session (listed session-store identifier)]
    (when (= "subagent" (some-> (get-in session [:origin :kind]) name))
      (let [parent (listed session-store (:parent session))
            ;; A child that has just started has no transcript to preview yet; its turn holds the task.
            session (cond-> session
                      (and turn-id (not-any? not-empty [(:title session) (:preview session)]))
                      (assoc :preview (:input (queue/read-held turn-id))))]
        (cond-> {:id (:id session) :parent (:parent session) :label (label session-store session)}
          (:crew session) (assoc :crew (:crew session))
          parent (assoc :parent-label (label session-store parent)))))))

(defn running-subagents
  "Every sub-agent at work, whichever session spawned it, longest-running first."
  [session-store]
  (->> (running-turns session-store)
       (keep (fn [{:keys [session started-at turn-id]}]
               (some-> (child-label session-store session turn-id)
                       (cond-> started-at (assoc :started started-at)))))
       (sort-by (juxt (comp str :started) :id))
       vec))

(defn subagent-status [turn]
  (cond (nil? turn) "done"
        (not= :finished (:state turn)) "running"
        (= :ok (:outcome turn)) "done"
        :else "failed"))

(defn- subagent-view [session-store session turn running]
  (cond-> {:id (:id session) :label (label session-store session)
           :status (if running "running" (subagent-status turn))}
    (:started-at running) (assoc :started (:started-at running))))

(defn- latest-turn-start [session-store id]
  (->> (store/chronicle-transcript session-store id)
       (filter #(and (= "message" (:type %)) (= "user" (get-in % [:message :role]))))
       last :timestamp))

(defn subagents
  "The sub-agents `id` spawned: those of its latest turn, and any earlier ones still at work."
  [session-store id]
  (let [since (latest-turn-start session-store id)
        recent? #(or (nil? since) (not (neg? (compare (or (:created-at %) "") since))))
        children (sort-by :id (:sessions (store/query-sessions session-store {:parent id :origin-kind :subagent})))
        running (when (seq children) (into {} (map (juxt :session identity)) (running-turns session-store)))
        shown (filter #(or (recent? %) (get running (:id %))) children)
        turns (when (some recent? shown) (into {} (map (juxt :session identity)) (queue/all-turns)))]
    ;; A turn names its session by display name or by id.
    (mapv #(subagent-view session-store % (or (get turns (:name %)) (get turns (:id %))) (get running (:id %))) shown)))

(defn waiting-messages
  "What people sent from Lido that still waits behind the session's running turn, in order."
  [id]
  (->> (binding [queue/*root* (str (or (nexus/get :root) (config/root)))] (queue/waiting-groups id))
       (mapcat identity)
       (filter #(= "lido" (some-> (get-in % [:origin :kind]) name)))
       (mapv (fn [{:keys [input attachments mid-turn-input]}]
               (cond-> {:text input :joining (= :join mid-turn-input)}
                 (seq attachments) (assoc :attachments (attachment-views attachments)))))))

(defn open-session
  ([session-store id] (open-session session-store id {}))
  ([session-store id options]
  (when-let [session (store/get-session session-store id)]
    (when (= id (:id session))
      (remember-opened! id)
      (merge (session-view session-store session)
             (message-page (store/chronicle-transcript session-store id) options)
             {:subagents (subagents session-store id)
              :waiting (waiting-messages id)
              :busy (boolean (store/running-turn? session-store id))})))))

(defn rename-session! [session-store id title]
  (when-let [session (store/get-session session-store id)]
    (when (= id (:id session))
      (store/update-session! session-store id {:title (not-empty (str/trim title))})
      (session-view session-store (store/get-session session-store id)))))

(defn crews
  ([config] (crews config nil))
  ([config session-store]
   (let [running (when session-store (running-subagents session-store))
         updated (reduce (fn [result session]
                           (let [crew (some-> (:crew session) name)
                                 timestamp (:updated-at session)]
                             (if (and crew timestamp (contains? (:crew config) crew))
                               (update result crew #(if (pos? (compare timestamp (or % ""))) timestamp %))
                               result))) {} (if session-store (:sessions (store/query-sessions session-store {:exclude-subagents? true})) []))]
     (cond-> {:crews (->> (:crew config) keys (map name)
                  (sort-by (fn [crew] [(if (= crew (some-> (get-in config [:defaults :frequencies :crew]) name)) -1
                                         (if (get updated crew) 0 1))
                                       (when-let [timestamp (get updated crew)]
                                         (mapv - (map int timestamp))) crew])) vec)
      :updated (update-vals updated utc-time)
      :default (some-> (get-in config [:defaults :frequencies :crew]) name)}
       (seq running) (assoc :running running)))))

(defn create-session! [session-store config title crew]
  (let [crew (or crew (get-in config [:defaults :frequencies :crew]))]
    (cond
      (nil? crew) {:error "a new session needs a crew"}
      (not (contains? (:crew config) crew)) {:error (str "unknown crew: " crew)}
      :else (let [id (str "lido-" (java.util.UUID/randomUUID))
                  opts (cond-> {:crew crew :origin {:kind :lido}} (seq title) (assoc :title title))]
              (session-view session-store (store/open-session! session-store id opts))))))
