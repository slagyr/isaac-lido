(ns isaac.lido.comm
  "Live, page-wide fan-out for Lido turns. No transcript state lives here."
  (:require [clojure.string :as str]
            [isaac.agent.comm.factory :as factory]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.comm.render :as render]
            [isaac.agent.drive.observer :as observer]
            [isaac.agent.session.store.spi :as store]
            [isaac.lido.activity :as activity]
            [isaac.foundation.logger :as log]))

(defn- argument [args key]
  (or (get args key) (get args (name key))))

(defn- public-summary [{:keys [name arguments]}]
  (let [arg #(argument arguments %)
        path (or (arg :file_path) (arg :path) ".")
        line (some-> (arg :command) str str/split-lines first)
        summary (case name
                  "fs__grep" (str "grep \"" (arg :pattern) "\" in " (or (arg :path) "."))
                  "fs__glob" (str "glob " (arg :pattern))
                  "fs__read" (str "read " path)
                  "fs__edit" (str "edit " path)
                  "fs__write" (str "write " path)
                  "exec__run" (if (> (count (or line "")) 80) (str (subs line 0 79) "…") line)
                  "web__fetch" (str (arg :url))
                  "web__search" (str (arg :query))
                  (str name " " (or (first (filter string? (vals arguments))) "")))
        summary (str/trim (or summary name))]
    (if (> (count summary) 100) (str (subs summary 0 99) "…") summary)))

(defn visible-tool? [{:keys [name]}]
  ;; The page stream and saved history have no per-contact audience.
  ;; Check the wire name even when the originating module is no longer installed.
  (and (string? name) (not (str/blank? name)) (not (str/starts-with? name "agenda__"))))

(defn tool-summary [call]
  (when (visible-tool? call) (public-summary call)))

(defn said-text
  "What a comm__say call told the person: the crew's message, not a tool to list."
  [{:keys [name arguments]}]
  (when (= "comm__say" name)
    (let [text (argument arguments :text)]
      (when (and (string? text) (not (str/blank? text))) text))))

(defn result-excerpt [result]
  (let [text (str result)
        lines (str/split text #"\n" -1)
        head (str/join "\n" (take 20 lines))
        cut? (or (> (count lines) 20) (> (count head) 2000))]
    (str (subs head 0 (min 2000 (count head))) (when cut? "\n…"))))

(defn tool-status [result]
  (if (or (and (string? result) (str/starts-with? result "Error:"))
          (and (map? result) (or (:isError result) (:error result)))) "error" "ok"))

(declare subagent-observer)

(defonce ^:private listeners (atom #{}))

(defn- child-label [id turn-id]
  ((requiring-resolve 'isaac.lido.sessions/child-label) (store/registered-store) id turn-id))

(defn subscribe! [listener]
  (swap! listeners conj listener)
  (let [watcher (observer/attach! (subagent-observer listener child-label))]
    #(do (swap! listeners disj listener) (observer/detach! watcher))))

(defn listening? "Whether any page is open." [] (boolean (seq @listeners)))

(defn publish! [event]
  (doseq [listener @listeners]
    (try (listener event)
         (catch Throwable _ (swap! listeners disj listener)))))

(defn- emit! [publish event]
  (publish (assoc event :at (str (java.time.Instant/now)))))

(defn announce!
  "Tells every open page what a person did in a session. Best effort: what they did goes on regardless."
  [event]
  (emit! publish! event))

(defn turn-tokens
  "The tokens a turn used, prompt plus output, when its result reports usage."
  [result]
  (let [{:keys [prompt-tokens output-tokens]} (:usage result)
        total (+ (or prompt-tokens 0) (or output-tokens 0))]
    (when (pos? total) total)))

(defn joined-messages [id]
  ((requiring-resolve 'isaac.lido.sessions/joined-messages) (store/registered-store) id))

(defn- publish-joined!
  "A message that waited for a running turn may be taken into it, just before its next cycle. The agent
   announces no turn for it, so the page learns of it here. Best effort: the turn goes on regardless."
  [publish session {:keys [n]}]
  (when (< 1 (or n 1))
    (try
      (doseq [message (joined-messages session)]
        (emit! publish (-> (dissoc message :role) (assoc :type "joined" :session session))))
      (catch Exception e
        (log/warn :lido/joined-messages-failed :session session :error (.getMessage e))))))

(defn- emit-turn-end! [publish session result]
  (when-let [error (:error result)]
    (emit! publish {:type "error" :session session :text (str (or (:message result) error))}))
  (emit! publish
         (cond-> {:type "turn-end" :session session}
           ;; The session took no turn, or this one blocked it: the page offers the way out.
           (= :blocked (:reason result)) (assoc :blocked "compaction-failed")
           (:model result) (assoc :model (:model result))
           (turn-tokens result) (assoc :tokens (turn-tokens result))
           (get-in result [:dispatch :model])
           (assoc :dispatch "routed" :reason (get-in result [:dispatch :reason]))
           (get-in result [:dispatch :fallback])
           (assoc :dispatch (name (get-in result [:dispatch :fallback]))))))

;; Turns whose events reach the page through Lido's own channel. The others answer a
;; command, a sub-agent or a timer, or came in by another channel; the page hears of
;; those from the agent's word that a turn started or ended.
(defonce ^:private own-turns (atom #{}))

(defn announce-start! [session-key session]
  (when-not (contains? @own-turns session-key)
    (emit! publish! {:type "turn-start" :session session :unprompted true})))

(defn announce-end! [session-key session content result]
  (let [[own _] (swap-vals! own-turns disj session-key)]
    (when-not (contains? own session-key)
      (when-let [text (not-empty (render/chunk-text content))]
        (emit! publish! {:type "reply" :session session :text text}))
      (emit-turn-end! publish! session result))))

(deftype LidoComm [publish])

(extend LidoComm comm/Comm
  (merge comm/defaults
         {:on-turn-start (fn [this session _]
                           (swap! own-turns conj session)
                           (emit! (.-publish this) {:type "turn-start" :session session}))
          :on-cycle-start (fn [this session cycle] (publish-joined! (.-publish this) session cycle))
          :on-chatter (fn [this session _ chunk]
                        (emit! (.-publish this) {:type "chatter" :session session :text (render/chunk-text chunk)}))
          :on-reckoning (fn [this session _ chunk]
                          (when-let [text (not-empty (render/chunk-text chunk))]
                            (emit! (.-publish this) {:type "thinking" :session session :text text})))
          ;; Its words already went out as chatter; this says they are finished.
          :on-aside (fn [this session _ text]
                      (when-let [text (not-empty (render/chunk-text text))]
                        (emit! (.-publish this) {:type "aside" :session session :text text})))
          :on-tool-call (fn [this session call]
                          (when-let [summary (tool-summary call)]
                            (emit! (.-publish this) {:type "tool-call" :session session :tool (:name call)
                                                    :id (:id call) :summary summary})))
          :on-tool-result (fn [this session call result]
                            (when (visible-tool? call)
                              (emit! (.-publish this) {:type "tool-result" :session session :tool (:name call)
                                                      :id (:id call) :status (tool-status result)
                                                      :result (result-excerpt result)})))
          :on-bulletin (fn [this session bulletin]
                         (emit! (.-publish this) {:type "bulletin" :session session
                                            :kind (some-> (:kind bulletin) str (str/replace #"^:" ""))
                                            :text (or (:text bulletin) (:message bulletin))}))
          :on-reply (fn [this session text]
                      (emit! (.-publish this) {:type "reply" :session session :text (render/chunk-text text)}))
          :on-turn-end (fn [this session result]
                         (activity/turn-over! session result)
                         (emit-turn-end! (.-publish this) session result))
          :send! (fn [this record]
                   (emit! (.-publish this) {:type "reply" :session (:session record)
                                      :text (or (:text record) (:content record) (:message record))})
                   {:ok true})}))

(defn channel [publish] (->LidoComm publish))
(defonce live (channel publish!))
(defmethod factory/create :lido [_ _] live)

;; A per-dispatch comm keeps the name isolated from concurrent Lido turns.
(deftype CommandComm [publish command answer])

(extend CommandComm comm/Comm
  (merge comm/defaults
         {:on-turn-start (fn [_ session _] (swap! own-turns conj session))
          :on-chatter (fn [this _ _ chunk]
                        (swap! (.-answer this) str (render/chunk-text chunk)))
          :on-turn-end (fn [this session result]
                         (activity/turn-over! session result)
                         (when-let [error (:error result)]
                           (when (empty? @(.-answer this)) (swap! (.-answer this) str error)))
                         (emit! (.-publish this) {:type "command" :session session
                                                  :command (.-command this) :text @(.-answer this)})
                         (emit! (.-publish this) {:type "turn-end" :session session}))}))

(defn command-channel [publish name] (->CommandComm publish name (atom "")))
(defn command-name [channel] (when (instance? CommandComm channel) (.-command ^CommandComm channel)))
(defn live-command [name] (command-channel publish! name))


(defn subagent-observer [publish child-view]
  (let [send! (fn [ctx status]
                (when-let [{:keys [id parent label crew parent-label]} (child-view (:session-key ctx) (:request-id ctx))]
                  (when (and parent id label)
                    (emit! publish (cond-> {:type "subagent" :session parent :subagent id
                                            :label label :status status}
                                     crew (assoc :crew crew)
                                     parent-label (assoc :parent-label parent-label))))))]
    (reify observer/TurnObserver
      (on-turn-started [_ ctx] (send! ctx "running"))
      (on-turn-ended [_ ctx outcome]
        (when-not (= :suspended outcome)
          (send! ctx (if (= :ok outcome) "done" "failed"))))
      (on-turn-died [_ ctx _] (send! ctx "failed")))))
