(ns isaac.lido.ui.actions
  "The page's state transitions. Replicant hands every event to one dispatch
   function as data ([:draft/set], …); this namespace turns each action into
   the next state, as a pure function."
  (:require [clojure.string :as str]))

(defn work?
  "Whether a message is the crew at work (a tool call, or thinking) rather than something said."
  [message]
  (contains? #{:tool :thinking} (keyword (:role message))))

(defn- settle-tool [messages id status result]
  (mapv (fn [message]
          (if (and (= :tool (keyword (:role message))) (= id (:id message)))
            (assoc message :status status :result result :open? (= "error" status))
            message)) messages))

(defn- settle-unfinished
  "Once no turn runs, a tool with no result never gets one: its turn was stopped or cut off."
  [state]
  (if (:busy? state)
    state
    (update state :messages (fn [messages]
                              (mapv #(if (and (= :tool (keyword (:role %))) (nil? (:status %)))
                                       (assoc % :status "unfinished") %)
                                    messages)))))

(defn- toggle-tool [messages id]
  (mapv (fn [message]
          (if (and (work? message) (= id (:id message)))
            (update message :open? not) message)) messages))

(defn- toggle-run [state id]
  (update state :open-runs (fn [runs] (if (contains? (or runs #{}) id)
                                        (disj runs id) (conj (or runs #{}) id)))))

(defn- settle-run [state id status result]
  (let [messages (settle-tool (:messages state) id status result)
        first-id (some (fn [run]
                         (when (some #(and (= :tool (keyword (:role %))) (= id (:id %))) run)
                           (:id (first run))))
                       (partition-by work? messages))]
    (cond-> (assoc state :messages messages)
      (and (= status "error") first-id) (update :open-runs (fnil conj #{}) first-id))))

(defn command-matches [state]
  (let [draft (:draft state)
        query (when (and (string? draft) (re-matches #"/[^\s]*" draft)) (subs draft 1))
        commands (or (get-in state [:commands (or (:current state) (:new-crew state))]) [])]
    (if (and query (not (:command-menu-closed? state)))
      (->> commands (filter #(str/starts-with? (:name %) query))
           (sort-by (fn [{:keys [name]}] [(if (= name query) 0 1) name])) vec)
      [])))

(defn- settle-chatter
  "Ends every in-progress bubble: something else came after it, so it's done."
  [state]
  (update state :messages (fn [messages] (mapv #(dissoc % :pending?) messages))))

(defn- finish-aside
  "Ends the bubble these words were written into. Words written before them in the same bubble are a
   message of their own. An aside that arrives late, after other words began, changes nothing."
  [state text]
  (let [{:keys [pending?] written :text :as message} (last (:messages state))]
    (if (and pending? (seq text) (str/ends-with? (or written "") text))
      (let [before (subs written 0 (- (count written) (count text)))
            done   (dissoc message :pending?)]
        (update state :messages #(into (pop (vec %))
                                       (if (str/blank? before)
                                         [done]
                                         [(assoc done :text before) (assoc done :text text)]))))
      state)))

(defn- think
  "Adds to the thinking under way, or starts a new piece after anything else."
  [state text at]
  (if (= :thinking (keyword (:role (last (:messages state)))))
    (update-in state [:messages (dec (count (:messages state))) :text] str text)
    (let [state (settle-chatter state)]
      (update state :messages conj (cond-> {:role :thinking :id (str "thinking-" (count (:messages state))) :text text}
                                     at (assoc :at at))))))

(defn- unqueue
  "Takes the first queued prompt that satisfies `pred` off the queue, if any does."
  [state pred]
  (let [[before [_ & after]] (split-with (complement pred) (:queued state))]
    (cond-> state (some pred (:queued state)) (assoc :queued (vec (concat before after))))))

(defn- join-queued
  "Everything waiting goes to the running turn, in order."
  [state]
  (cond-> state (seq (:queued state)) (update :queued (partial mapv #(assoc % :joining? true)))))

(defn- unjoin-queued [state]
  (cond-> state (seq (:queued state)) (update :queued (partial mapv #(dissoc % :joining?)))))

(defn- user-text-counts [messages]
  (frequencies (map :text (filter #(= :user (keyword (:role %))) messages))))

(defn- unqueue-arrived
  "Takes queued prompts off the queue when `loaded`, the session's transcript, has them and the page didn't yet.
   Counting tells a queued \"yes\" from an earlier one."
  [state loaded]
  (let [shown (user-text-counts (:messages state))]
    (reduce (fn [state [text n]]
              (nth (iterate (fn [state] (unqueue state #(= text (:text %)))) state)
                   (max 0 (- n (get shown text 0)))))
            state (user-text-counts loaded))))

(defn- waiting-loaded
  "A page that just opened the session learns from the server what waits there; one that sent the messages knows."
  [state waiting]
  (cond-> state
    (and (empty? (:queued state)) (seq waiting))
    (assoc :queued (mapv #(cond-> (select-keys % [:text :attachments]) (:joining %) (assoc :joining? true)) waiting))))

(defn- join-message
  "A message the running turn took in: it starts no turn of its own, so this is what brings it into the conversation."
  [state {:keys [id text at sender sender-id attachments]}]
  (if (some #(= id (:joined-id %)) (:messages state))
    state
    (-> (settle-chatter state)
        (unqueue #(= text (:text %)))
        (assoc :last-sent text)
        (update :messages conj (cond-> {:role :user :text text :joined-id id}
                                 at (assoc :at at)
                                 sender (assoc :sender sender)
                                 sender-id (assoc :sender-id sender-id)
                                 (seq attachments) (assoc :attachments attachments))))))

(defn- still-running [subagents]
  (filterv #(= "running" (:status %)) subagents))

(defn- sent-elsewhere
  "A message another page sent, shown as that page shows it: in the conversation with the crew at work,
   or behind the running turn. This page may know of a turn just asked for that the server doesn't yet."
  [state {:keys [text at sender sender-id attachments waits-for]}]
  (let [message (cond-> {:text text} (seq attachments) (assoc :attachments attachments))]
    (if (or waits-for (:busy? state))
      (cond-> (-> (assoc state :busy? true) (update :queued (fnil conj []) message))
        (not (:busy? state)) (assoc :turn-started-at (:now state))
        (= "step" waits-for) join-queued)
      (-> (assoc state :busy? true :ack nil :awaiting-start? true :command-turn? false
                 :turn-started-at (:now state) :subagents (still-running (:subagents state)))
          (update :messages conj (cond-> (assoc message :role :user)
                                   at (assoc :at at)
                                   sender (assoc :sender sender)
                                   sender-id (assoc :sender-id sender-id)))))))

(defn- unqueue-command
  "A queued slash command starts no turn either; its answer brings it into the conversation."
  [state command at]
  (let [asked? #(= (str "/" command) (first (str/split (or (:text %) "") #"\s" 2)))]
    (if-let [prompt (first (filter asked? (:queued state)))]
      (-> (unqueue state asked?)
          (update :messages conj (cond-> {:role :user :text (:text prompt)} at (assoc :at at))))
      state)))

(defn activity
  "The session's entry in the Active list, or nil when it is quiet."
  [state id]
  (some #(when (= id (:id %)) %) (:active state)))

(defn looked-at
  "The sessions on screen that still say they wait for the reader."
  [state]
  (filterv #(= "your-turn" (:state (activity state %)))
           (distinct (keep :current (or (:panes state) [state])))))

(defn- stream-event [state {:keys [type session text tool id summary status result kind model reason dispatch at command subagent label tokens unprompted] :as event}]
  (if (not= session (:current state))
    state
    (let [state (if (= false (:transcript/pinned? state))
                  (assoc state :transcript/new-messages? true) state)]
      (case type
      ;; A prompt sent while the crew worked waited in :queued; its turn starting brings it into the conversation.
      ;; The turn for the page's own send (:awaiting-start?) starts first; only a later start takes a queued prompt.
      ;; An unprompted turn (a command's or sub-agent's report, a timer) is nobody's prompt.
      "turn-start" (cond-> (assoc state :busy? true :ack nil :subagents (still-running (:subagents state)))
                     (not unprompted) (assoc :awaiting-start? false)
                     (not (:busy? state)) (assoc :turn-started-at (:now state))
                     (and (not unprompted) (seq (:queued state)) (not (:awaiting-start? state))) (-> (update :messages conj (cond-> (cond-> {:role :user :text (:text (first (:queued state)))} (seq (:attachments (first (:queued state)))) (assoc :attachments (:attachments (first (:queued state)))))
                                                                         at (assoc :at at)))
                                               (update :queued #(vec (rest %)))
                                               (assoc :started? true :last-sent (:text (first (:queued state))))))
      "subagent" (if (and subagent label (#{"running" "done" "failed"} status))
                   (let [chip (cond-> {:id subagent :label label :status status}
                                       (and at (= "running" status)) (assoc :started at))
                         chips (vec (or (:subagents state) []))
                         index (first (keep-indexed (fn [i item] (when (= subagent (:id item)) i)) chips))]
                     (assoc state :subagents (if index (assoc chips index chip) (conj chips chip)))) state)
      "bulletin" (case kind
                   "dispatch/ack" (if (seq text)
                                    (-> state (assoc :ack text) (update :messages conj (cond-> {:role :ack :text text} at (assoc :at at)))) state)
                   "compaction/start" (update state :messages conj (cond-> {:role :note :text "Tidying up my notes…"} at (assoc :at at)))
                   "compaction/failure" (if (seq text) (update state :messages conj (cond-> {:role :note :text text} at (assoc :at at))) state)
                   state)
      "sent" (sent-elsewhere state event)
      "joining" (join-queued state)
      "joined" (join-message state event)
      "command" (-> (unqueue-command state command at) (assoc :ack nil :busy? false :command-turn? true)
                    (update :messages conj (cond-> {:role :command :command command :text text} at (assoc :at at))))
      "chatter" (if (and (:pending? (last (:messages state))) (:busy? state))
                    (update-in state [:messages (dec (count (:messages state))) :text] str text)
                    (update state :messages conj (cond-> {:role :assistant :text text :pending? true} at (assoc :at at))))
      "aside" (finish-aside state text)
      "thinking" (think state text at)
      "tool-call" (update (settle-chatter state) :messages conj
                          (cond-> {:role :tool :text tool :tool tool :summary (or summary tool)}
                            id (assoc :id id)
                            (:now state) (assoc :started-at (:now state))
                            at (assoc :at at)))
      "tool-result" (settle-run state id status result)
      "reply" (if (:pending? (last (:messages state)))
                  (-> state (assoc :ack nil) (update :messages (fn [messages] (conj (pop messages) (cond-> {:role :assistant :text text} at (assoc :at at))))))
                  (-> (settle-chatter state) (assoc :ack nil) (update :messages conj (cond-> {:role :assistant :text text} at (assoc :at at)))))
      "error" (update (settle-chatter state) :messages conj (cond-> {:role :error :text text} at (assoc :at at)))
      "turn-end" (cond-> (settle-unfinished (assoc (settle-chatter state) :busy? false
                                                   ;; A slash command runs even in a blocked session, and says nothing about it.
                                                   :blocked (if (:command-turn? state) (:blocked state) (:blocked event))))
                   model (assoc :last-model model)
                   (and model (= :assistant (:role (last (:messages state)))))
                   (update :messages (fn [messages]
                                       (conj (pop messages)
                                             (cond-> (assoc (last messages) :model model)
                                               (and (number? tokens) (pos? tokens)) (assoc :tokens tokens)
                                               (and (= "routed" dispatch) reason) (assoc :reason reason))))))
      state))))

(defn- learn-version
  "The first version heard is the one this page was loaded with; hearing another later means Lido was updated.
   A version the reader put off isn't offered again each time the page reconnects."
  [{:keys [page-version declined-version] :as state} version]
  (let [state (assoc state :server-version version)]
    (cond
      (nil? page-version)                         (assoc state :page-version version)
      (#{page-version declined-version} version)  (dissoc state :update-ready?)
      :else                                       (assoc state :update-ready? true))))

(defn- preferred-first [crews preferred]
  (if (some #{preferred} crews)
    (into [preferred] (remove #{preferred} crews))
    crews))

(def initial-state {:sessions [] :current nil :messages [] :draft "" :attachments [] :token nil :token-draft "" :auth-message nil :sign-in-methods [{:type "token"}] :me nil
                    :crews [] :crew-updated {} :open-crew nil :crew-sessions {} :new-crew nil :search "" :search-open? false :picker? false :menu? false :commands {} :command-menu-index 0 :command-menu-closed? false :user-menu-open? false :settings-open? false :host-crew nil :open-runs #{} :transcript/pinned? true :transcript/new-messages? false :session/before nil :session/history-loading? false :command-turn? false})

(defn route [path]
  (cond
    (re-matches #"/lido/sessions/([^/]+)" (or path ""))
    [:session/open #?(:cljs (js/decodeURIComponent (second (re-matches #"/lido/sessions/([^/]+)" path)))
                      :clj (java.net.URLDecoder/decode (second (re-matches #"/lido/sessions/([^/]+)" path)) "UTF-8"))]
    (re-matches #"/lido/crews/([^/]+)/new" (or path ""))
    [:session/new #?(:cljs (js/decodeURIComponent (second (re-matches #"/lido/crews/([^/]+)/new" path)))
                     :clj (java.net.URLDecoder/decode (second (re-matches #"/lido/crews/([^/]+)/new" path)) "UTF-8"))]
    :else [:session/new]))

(declare apply-action apply-focused-action)

(def PANE-KEYS
  [:current :messages :draft :attachments :busy? :ack :started? :command-turn? :last-sent
   :session-title :session-label :session-crew :session/not-found :session/before
   :session/history-loading? :session/loading? :transcript/pinned? :transcript/new-messages?
   :title-editing? :title-draft :open-runs :subagents :queued :awaiting-start? :new-session? :new-crew :picker? :command-menu-index
   ;; :asked after the first Escape, :sent once the turn has been told to stop.
   :command-menu-closed? :stopping
   ;; Why the session takes no turns, until the reader unblocks it.
   :blocked])

(defn- pane [state] (select-keys state PANE-KEYS))
(defn- show-pane [state index]
  (-> (apply dissoc state PANE-KEYS)
      (merge (nth (:panes state) index))
      (assoc :focused index)))

(defn- save-pane [state]
  (if (:panes state)
    (assoc-in state [:panes (:focused state)] (pane state))
    state))

(defn drafts
  "What the reader has written in each pane and not sent, to outlive a refresh. A file still uploading is left out."
  [state]
  (mapv (fn [{:keys [current new-crew draft attachments]}]
          {:current current :new-crew new-crew :draft (or draft "")
           :attachments (mapv #(select-keys % [:local-id :id :name :media-type]) (filter :id attachments))})
        (or (:panes (save-pane state)) [(pane state)])))

(defn- restore-drafts
  "Puts `saved` drafts back, each in the pane it was written in, if that pane still shows the same session."
  [state saved]
  (let [restore (fn [pane {:keys [current new-crew draft attachments]}]
                  (if (= current (:current pane))
                    (cond-> (assoc pane :draft (or draft "") :attachments (vec attachments))
                      (and (nil? current) new-crew) (assoc :new-crew new-crew))
                    pane))]
    (if (:panes state)
      (-> state
          (update :panes #(into (mapv restore % saved) (drop (count saved) %)))
          (show-pane (or (:focused state) 0)))
      (restore state (first saved)))))

(defn- empty-pane [state]
  (pane (apply-focused-action state [:session/close] {})))

(defn- encode-id [id]
  #?(:cljs (js/encodeURIComponent id)
     :clj (java.net.URLEncoder/encode id "UTF-8")))

(defn- decode-id [id]
  #?(:cljs (js/decodeURIComponent id)
     :clj (java.net.URLDecoder/decode id "UTF-8")))

(def LAYOUTS
  "Split-view layouts, named by shape: [id columns rows]. At most 4 columns and 2 rows."
  [["1" 1 1] ["2" 2 1] ["3" 3 1] ["4" 4 1] ["2x2" 2 2] ["6" 3 2] ["8" 4 2]])

(defn layout-shape
  "[columns rows] for a layout id (a number is read as its id), else nil."
  [id]
  (let [id (str id)] (some (fn [[k cols rows]] (when (= k id) [cols rows])) LAYOUTS)))

(defn- layout-size [id] (let [[cols rows] (layout-shape id)] (* cols rows)))

(defn page-url [state]
  (let [panes (or (:panes state) [(pane state)])
        focused (nth panes (or (:focused state) 0))
        id (:current focused)
        base (if id (str "/lido/sessions/" (encode-id id))
                 (if-let [crew (:new-crew focused)]
                   (str "/lido/crews/" (encode-id crew) "/new") "/lido"))]
    (if (> (count panes) 1)
      (str base "?panes=" (str/join "," (map #(if-let [id (:current %)] (encode-id id) "") panes))
           "&layout=" (or (:layout state) (count panes)))
      base)))

(defn- restore-grid [state path]
  (let [[pathname query] (str/split path #"\?" 2)
        params (into {} (map #(str/split % #"=" 2) (if (seq query) (str/split query #"&") [])))
        layout (if (layout-shape (get params "layout")) (get params "layout") "1")
        n (layout-size layout)
        ids (when-let [raw (get params "panes")] (str/split raw #"," -1))
        destination (route pathname)
        focused-id (when (= :session/open (first destination)) (second destination))
        ids (if (and ids (= n (count ids))) (mapv #(when (seq %) (decode-id %)) ids)
                (into [focused-id] (repeat (dec n) nil)))
        index (or (first (keep-indexed #(when (and focused-id (= focused-id %2)) %1) ids)) 0)
        base (apply-focused-action state destination {})
        panes (mapv (fn [id] (if (= id focused-id) (pane base)
                                  (assoc (empty-pane base) :current id :session/loading? true))) ids)]
    (if (= n 1) (dissoc base :panes :layout :focused)
        (show-pane (assoc base :panes panes :layout layout :layout-menu? false) index))))

(defn- fill-panes [state layout]
  (let [n (layout-size layout)
        state (save-pane state)
        old (or (:panes state) [(pane state)])
        kept (vec (take n old))
        used (set (keep :current kept))
        available (remove #(contains? used (:id %)) (:sessions state))
        added (mapv (fn [session]
                      (if session (assoc (empty-pane state) :current (:id session)
                                          :session-crew (:crew session) :session-label (:label session))
                          (empty-pane state)))
                    (take (- n (count kept)) (concat available (repeat nil))))
        panes (into kept added)
        index (if (some #(nil? (:current %)) added)
                (+ (count kept) (first (keep-indexed #(when (nil? (:current %2)) %1) added)))
                (min (or (:focused state) 0) (dec n)))]
    (if (= n 1) (-> (assoc state :panes panes) (show-pane 0) (dissoc :panes :layout :focused)
                   (assoc :layout-menu? false))
        (show-pane (assoc state :panes panes :layout layout :layout-menu? false) index))))

(defn working?
  "Does the open session show its crew at work? A slash command runs without the working line."
  [state]
  (boolean (and (:busy? state) (not (str/starts-with? (or (:last-sent state) "") "/")))))

(defn escape-action
  "What Escape does now: close whatever is open, else ask about the running turn, else stop it."
  [state]
  (cond
    (:settings-open? state) [:settings/close]
    (:user-menu-open? state) [:user-menu/close]
    (:search-open? state) [:search/close]
    (:layout-menu? state) [:layout-menu/close]
    (seq (command-matches state)) [:command/close]
    (:title-editing? state) [:title/cancel]
    (not (and (working? state) (:current state))) nil
    (= :asked (:stopping state)) [:turn/stop (:current state)]
    (nil? (:stopping state)) [:stop/ask]))

(defn stop-asked? [state]
  (boolean (some #(= :asked (:stopping %)) (or (:panes state) [state]))))

(defn stops-sent
  "The sessions whose running turn has been told to stop."
  [state]
  (into #{} (comp (filter #(= :sent (:stopping %))) (keep :current)) (or (:panes state) [state])))

(defn- withdraw-stop [pane]
  (if (= :asked (:stopping pane)) (dissoc pane :stopping) pane))

(defn- in-session
  "Applies `f` to the pane showing session `id`, focused or not."
  [state id f]
  (cond-> (if (= id (:current state)) (f state) state)
    (:panes state) (update :panes (fn [panes] (mapv #(if (= id (:current %)) (f %) %) panes)))))

(defn- focused-action
  "Next state for `action` (a vector like [:draft/set]). `event` carries what
   the dispatcher read off the DOM event, e.g. {:value \"…\"}."
  [state [action & _args] {:keys [value]}]
  (case action
    :route/changed (let [destination (route (or (first _args) value))]
                     (cond-> (apply-action state destination {})
                       (= :session/new (first destination)) (assoc :route-crew (second destination))))
    :session/not-found (if (or (= (:current state) (or (first _args) value)) (nil? (:current state)))
                         (assoc state :current nil :session/not-found (or (first _args) value) :messages [] :session/loading? false) state)
    :stop/ask (assoc state :stopping :asked)
    :draft/set (assoc (withdraw-stop state) :draft (or value "") :command-menu-closed? false :command-menu-index 0)
    :commands/loaded (assoc-in state [:commands (or (:current state) (:new-crew state))] (:commands value))
    :command/close (assoc state :command-menu-closed? true :command-menu-index nil)
    :command/move (let [matches (command-matches state)]
                    (if (seq matches) (assoc state :command-menu-index (mod (+ (or (:command-menu-index state) 0) (first _args)) (count matches))) state))
    :command/pick (let [matches (command-matches state)
                        selected (or (when (string? (first _args)) (some #(when (= (:name %) (first _args)) %) matches))
                                     (nth matches (min (or (:command-menu-index state) 0) (dec (count matches))) nil))]
                    (if selected (assoc state :draft (str "/" (:name selected) " ") :command-menu-closed? true :command-menu-index nil) state))
    :transcript/scrolled (assoc state :transcript/pinned? (<= value 4)
                               :transcript/new-messages? (and (> value 4) (:transcript/new-messages? state)))
    :transcript/scrolled-up (assoc state :transcript/pinned? false)
    :transcript/jump-to-bottom (assoc state :transcript/pinned? true :transcript/new-messages? false)
    :attachment/add (update state :attachments (fnil conj []) value)
    :attachment/remove (update state :attachments (fn [items] (vec (remove #(= (first _args) (:local-id %)) items))))
    :attachment/progress (update state :attachments (fn [items] (mapv #(if (= (:local-id %) (first _args)) (assoc % :progress value) %) items)))
    :attachment/uploaded (update state :attachments (fn [items] (mapv #(if (= (:local-id %) (first _args))
                                                                              (merge % value {:progress 100}) %) items)))
    :attachment/error (update state :attachments (fn [items] (mapv #(if (= (:local-id %) (first _args))
                                                                           (assoc % :error value) %) items)))
    :message/send (cond
                    (some #(nil? (:id %)) (:attachments state)) state
                    (and (or (seq (:draft state)) (seq (:attachments state))) (:busy? state) (:current state))
                    (-> (assoc state :draft "" :attachments [] :command-menu-closed? true)
                        (update :queued (fnil conj []) (cond-> {:text (:draft state)} (seq (:attachments state)) (assoc :attachments (:attachments state))))
                        ;; Enter waits for the turn to end; Ctrl-Enter sends this and all that waits into it.
                        (cond-> (= :join (first _args)) join-queued))
                    (and (= :join (first _args)) (:busy? state) (:current state)) (join-queued state)
                    (and (or (seq (:draft state)) (seq (:attachments state))) (not (:busy? state)) (or (:current state) (:new-crew state)))
                    (-> (assoc state :draft "" :attachments [] :command-turn? false :command-menu-closed? true :last-sent (:draft state) :busy? true :started? true :ack nil :awaiting-start? true
                               :transcript/pinned? true :transcript/new-messages? false :subagents (still-running (:subagents state)) :turn-started-at (:now state))
                        (update :messages conj (cond-> (cond-> {:role :user :text (:draft state)} (seq (:attachments state)) (assoc :attachments (:attachments state)))
                                                 (:now state) (assoc :at #?(:clj (str (java.time.Instant/ofEpochMilli (:now state)))
                                                                            :cljs (str (.substring (.toISOString (js/Date. (:now state))) 0 19) "Z"))))))
                    :else state)
    ;; The server never took the message (it was restarting, or the network dropped): take it back
    ;; out of the conversation, stop the working line, and put the text back in the composer.
    :message/failed (if (some #(= value (:text %)) (:queued state))
                      (let [queued (vec (:queued state))
                            at (last (keep-indexed (fn [i q] (when (= value (:text q)) i)) queued))]
                        (assoc state :queued (into (subvec queued 0 at) (subvec queued (inc at)))
                                     :draft (if (str/blank? (:draft state)) value (:draft state))
                                     :attachments (if (empty? (:attachments state)) (:attachments (nth queued at)) (:attachments state))))
                    (let [text value
                          index (last (keep-indexed (fn [i m] (when (and (= :user (keyword (:role m))) (= text (:text m))) i))
                                                    (:messages state)))]
                      (cond-> (assoc state :busy? false :started? false :turn-started-at nil
                                     :draft (if (str/blank? (:draft state)) text (:draft state))
                                     :attachments (if (empty? (:attachments state)) (or (:attachments (nth (:messages state) index nil)) []) (:attachments state)))
                        index (update :messages #(into (subvec (vec %) 0 index) (subvec (vec %) (inc index)))))))
    :draft/recall (if (empty? (:draft state)) (assoc state :draft (or (:last-sent state) "")) state)
    :tool/toggle (update state :messages toggle-tool (first _args))
    :tool-run/toggle (toggle-run state (first _args))
    :settings/open (assoc state :settings-open? true :user-menu-open? false)
    :settings/close (assoc state :settings-open? false)
    :settings/crew (let [crew (not-empty (or (first _args) value))]
                     (assoc state :preferred-crew crew :new-crew (or crew (:host-crew state)) :picker? false
                            :crews (preferred-first (:crews state) (or crew (:host-crew state)))))
    :settings/theme (let [theme (or (first _args) value)]
                      (if (#{"light" "dark"} theme) (assoc state :theme theme) (dissoc state :theme)))
    :settings/loaded (assoc state :text (:text value) :icon (:icon value) :colors (:colors value))
    :stream/event (stream-event state value)
    :sessions/loaded (assoc state :sessions (or value []))
    :title/edit (if (:current state)
                  (assoc state :title-editing? true :title-draft (or (:session-title state) "")) state)
    :title/draft (assoc state :title-draft (or value ""))
    :title/cancel (assoc state :title-editing? false)
    :title/saved (if (= (:current state) (:id value))
                   (-> state
                       (assoc :title-editing? false :session-title (:title value) :session-label (:label value))
                       (update :sessions (fn [sessions] (mapv #(if (= (:id %) (:id value)) (merge % value) %) sessions)))
                       (update-in [:crew-sessions (:session-crew state) :sessions]
                                  (fn [sessions] (mapv #(if (= (:id %) (:id value)) (merge % value) %) sessions))))
                   state)
    :search/set (assoc state :search (or value ""))
    :search/open (assoc state :search-open? true)
    :search/close (assoc state :search-open? false :search "")
    :crew/open (update state :open-crew #(when (not= % (first _args)) (first _args)))
    :crew-sessions/loaded (assoc-in state [:crew-sessions (:crew value)] (select-keys value [:sessions :more :limit]))
    :crew-sessions/loading (assoc-in state [:crew-sessions (first _args) :loading?] true)
    ;; :new-session? lets an empty split-view pane show the new-session composer instead of its picker.
    :session/new (assoc state :new-session? true :route-crew nil :title-editing? false :session-title nil :session-label nil :session-crew nil
                        :current nil :session/not-found nil :session/loading? false :messages [] :subagents [] :busy? false :command-turn? false :menu? false :search-open? false
                        :new-crew (or (first _args) (:preferred-crew state) (:host-crew state)))
    :crews/loaded (assoc state :active (vec (:active value)) :crews (preferred-first (:crews value) (:preferred-crew state)) :crew-updated (:updated value) :host-crew (:default value)
                         :new-crew (if (:current state)
                                     (:new-crew state)
                                     (or (:route-crew state)
                                         (when (some #{(:preferred-crew state)} (:crews value)) (:preferred-crew state))
                                         (:default value))))
    :session/open (assoc state :new-session? false :queued [] :search-open? false :title-editing? false :session-title nil :session-label nil :session-crew nil :current (or (first _args) value) :session/not-found nil :messages [] :subagents [] :menu? false :busy? false :command-turn? false :ack nil
                               :session/before nil :session/history-loading? false :session/loading? true
                               :transcript/pinned? true :transcript/new-messages? false)
    :session/close (assoc state :new-session? false :queued [] :title-editing? false :session-title nil :session-label nil :current nil :session/not-found nil :session/loading? false :messages [] :subagents [] :busy? false :ack nil :session/before nil :session/history-loading? false)
    :session/history-loading (assoc state :session/history-loading? true)
    :session/history-loaded (-> state
                                (update :messages #(into (vec (:messages value)) %))
                                (assoc :session/before (:before value) :session/history-loading? false))
    :session/history-failed (assoc state :session/history-loading? false)
    :session/loaded (settle-unfinished
                     (assoc (waiting-loaded (unqueue-arrived state (:messages value)) (:waiting value)) :messages (:messages value) :busy? (boolean (:busy value)) :session/before (:before value)
                           :session/history-loading? false :session/loading? false :transcript/pinned? true :transcript/new-messages? false
                           :session-crew (:crew value) :session-title (:title value) :session-label (:label value) :subagents (:subagents value)
                           :open-crew (:crew value) :blocked (:blocked value)
                           ;; A turn still running here was started after the stop, or outlived it.
                           :stopping (when (= :asked (:stopping state)) :asked)))
    :session/created (-> state (assoc :open-crew (:crew value)) (update :sessions #(into [value] %))
                         (assoc :current (:id value) :session-crew (:crew value) :session-title (:title value) :session-label (:label value) :subagents (:subagents value)
                                ;; keep the first message, sent before the session existed
                                :messages (vec (filter #(= :user (:role %)) (:messages state)))
                                :session/loading? false :transcript/pinned? true :transcript/new-messages? false))
    :crew/picker (update state :picker? not)
    :crew/pick (let [crew (or (first _args) value)]
                 (assoc state :new-crew crew :preferred-crew crew :picker? false
                              :crews (preferred-first (:crews state) crew)))
    :crew/remember (assoc state :remember? (boolean value))
    :user-menu/toggle (update state :user-menu-open? not)
    :user-menu/close (assoc state :user-menu-open? false)
    :menu/toggle (update state :menu? not)
    :session/seen (update state :active (fn [active] (vec (remove #(and (= (first _args) (:id %)) (= "your-turn" (:state %))) active))))
    :time/tick (assoc state :now value)
    :time-zone/set (assoc state :time-zone value)
    :sign-in/methods (assoc state :sign-in-methods (or (first _args) value))
    :me/loaded (assoc state :me value)
    :sign-in/credential (assoc state :token (or (first _args) value) :auth-message nil)
    :token/draft (assoc state :token-draft (or value ""))
    :sign-in/submit (if (seq (:token-draft state))
                      (assoc state :token (:token-draft state) :auth-message nil :token-draft "")
                      state)
    :sign-out (assoc state :token nil :token-draft "" :auth-message nil :user-menu-open? false :me nil)
    :auth/rejected (assoc state :token nil :token-draft ""
                          :auth-message (if (and (get-in state [:me :method])
                                                 (not= "token" (get-in state [:me :method])))
                                          "Your sign-in has expired. Sign in again."
                                          "That token was refused.") :me nil)
    state))

(defn apply-focused-action
  "focused-action, keeping a question or a stop only while its turn runs."
  [state action event]
  (let [state (focused-action state action event)]
    (if (and (:stopping state) (:busy? state)) state (dissoc state :stopping))))

(defn apply-action [state [action & args :as command] event]
  (let [state (if (:panes state) (save-pane state) state)
        panes (:panes state)
        focused (or (:focused state) 0)]
    (case action
      :escape/press (if-let [action (escape-action state)] (apply-action state action event) state)
      :turn/stop (in-session state (or (first args) (:current state))
                             #(if (and (:current %) (working? %)) (assoc % :stopping :sent) %))
      :stop/failed (in-session state (first args) #(dissoc % :stopping))
      :session/unblock (in-session state (first args) #(dissoc % :blocked))
      :session/unblock-failed (in-session state (first args) #(assoc % :blocked (second args)))
      :queue/join (in-session state (or (first args) (:current state)) join-queued)
      :queue/join-failed (in-session state (first args) unjoin-queued)
      :stop/withdraw (cond-> (withdraw-stop state)
                       panes (update :panes (partial mapv withdraw-stop)))
      :route/changed (restore-grid state (or (first args) (:value event) "/lido"))
      :layout-menu/toggle (update state :layout-menu? not)
      :layout-menu/close (assoc state :layout-menu? false)
      :update/later (-> state (assoc :declined-version (:server-version state)) (dissoc :update-ready?))
      :drafts/restore (restore-drafts state (:value event))
      ;; A brief note for the whole page ("Copied to clipboard"); it clears itself unless a newer one replaced it.
      :flash/show (assoc state :flash (:value event))
      :flash/clear (if (= (first args) (get-in state [:flash :id])) (dissoc state :flash) state)
      :sidebar/toggle (update state :sidebar-collapsed? not)
      :sidebar/width (assoc state :sidebar-width
                            (-> (or (first args) (:value event)) double (max 200.0) (min 480.0) #?(:clj Math/round :cljs js/Math.round) int))
      :sidebar/width-reset (dissoc state :sidebar-width)
      :layout/set (if (layout-shape (first args)) (fill-panes state (str (first args))) state)
      :pane/focus (if (and panes (<= 0 (first args)) (< (first args) (count panes)))
                    (-> state (update :pane/recent (fn [recent] (conj (vec (remove #{(first args)} recent)) (first args))))
                        (show-pane (first args))) state)
      :pane/close (if (and panes (<= 0 (first args)) (< (first args) (count panes)))
                    (show-pane (assoc-in state [:panes (first args)] (empty-pane state)) (first args)) state)
      :subagent/open (let [id (first args)
                           panes (or panes [(pane state)])
                           parent-index (or (when (second args) (first (keep-indexed (fn [i p] (when (= (second args) (:current p)) i)) panes))) focused)
                           parent (nth panes parent-index)
                           chip (some #(when (= id (:id %)) %) (:subagents parent))
                           existing (first (keep-indexed (fn [i p] (when (= id (:current p)) i)) panes))
                           empty-index (first (keep-indexed (fn [i p] (when (and (not= i parent-index) (nil? (:current p))) i)) panes))
                           expansion (when (and (nil? existing) (nil? empty-index))
                                       (case (:layout state)
                                         "2x2" "6"
                                         "6" "8"
                                         (when (< (count panes) 4) (str (inc (count panes))))))
                           target (or existing empty-index (when expansion (count panes))
                                      (first (sort-by (fn [i] (or (first (keep-indexed
                                                                       (fn [rank n] (when (= n i) rank))
                                                                       (:pane/recent state))) -1))
                                                      (remove #{parent-index} (range (count panes))))))]
                       (if (and (:current parent) chip target)
                         (let [base (if expansion
                                      (into panes (repeat (- (layout-size expansion) (count panes)) (empty-pane state)))
                                      panes)
                               child (-> (empty-pane state) (assoc :current id :session-label (:label chip)))
                               updated (if existing base (assoc base target child))]
                           (show-pane (assoc state :panes updated :layout (or expansion (:layout state) "2")) target))
                         state))
      :session/open (if-let [index (and panes (first (keep-indexed
                                            (fn [i p] (when (= (:current p) (or (first args) (:value event))) i)) panes)))]
                      (show-pane state index)
                      (save-pane (apply-focused-action state command event)))
      :title/saved (let [id (get-in event [:value :id])
                         updated (update state :sessions
                                         (fn [sessions] (mapv #(if (= (:id %) id) (merge % (:value event)) %) sessions)))
                         updated (update-in updated [:crew-sessions (or (get-in event [:value :crew])
                                                                         (:session-crew state)) :sessions]
                                            (fn [sessions] (mapv #(if (= (:id %) id) (merge % (:value event)) %) sessions)))]
                     (if-let [index (and panes (first (keep-indexed (fn [i p] (when (= (:current p) id) i)) panes)))]
                       (let [changed (apply-focused-action (show-pane updated index) command event)]
                         (show-pane (assoc-in changed [:panes index] (pane changed)) focused))
                       (apply-focused-action updated command event)))
      :session/not-found (if panes
                           (if-let [index (first (keep-indexed (fn [i p] (when (= (:current p) (or (first args) (:value event))) i)) panes))]
                             (let [changed (apply-focused-action (show-pane state index) command event)]
                               (show-pane (assoc-in state [:panes index] (pane changed)) focused)) state)
                           (apply-focused-action state command event))
      :message/failed (if-let [index (first (keep-indexed (fn [i p] (when (= (:current p) (first args)) i)) panes))]
                        (let [updated (apply-focused-action (show-pane state index) [:message/failed] event)]
                          (show-pane (assoc-in state [:panes index] (pane updated)) focused))
                        (if (= (:current state) (first args)) (apply-focused-action state [:message/failed] event) state))
      :session/pane-loaded (if-let [index (first (keep-indexed (fn [i p] (when (= (:current p) (first args)) i)) panes))]
                             (let [updated (apply-focused-action (show-pane state index) [:session/loaded] event)]
                               (show-pane (assoc-in state [:panes index] (pane updated)) focused))
                             (if (= (:current state) (first args)) (apply-focused-action state [:session/loaded] event) state))
      :stream/event (cond
                        ;; The whole list of busy and waiting sessions; it belongs to no conversation.
                        (= "active" (get-in event [:value :type])) (assoc state :active (vec (get-in event [:value :active])))
                        (= "version" (get-in event [:value :type])) (learn-version state (get-in event [:value :version]))
                        panes
                        (if-let [index (first (keep-indexed
                                               (fn [i p] (when (= (:current p) (get-in event [:value :session])) i)) panes))]
                          (let [updated (apply-focused-action (show-pane state index) command event)]
                            (show-pane (assoc-in state [:panes index] (pane updated)) focused))
                          state)
                        :else (apply-focused-action state command event))
      (save-pane (apply-focused-action state command event)))))
