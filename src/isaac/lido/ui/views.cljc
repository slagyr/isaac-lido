(ns isaac.lido.ui.views
  "Page state to Replicant hiccup."
  (:require [clojure.string :as str]
            [isaac.lido.ui.markdown :as markdown]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.timestamps :as timestamps]))

(defn crew-color [crew]
  (str "var(--crew-" (reduce (fn [n i] (mod (+ (* 31 n) #?(:clj (int (.charAt (or crew "") i))
                                             :cljs (.charCodeAt (or crew "") i))) 8))
                              0 (range (count (or crew "")))) ")"))

(defn relative-time [updated now]
  (if-not updated ""
    (let [minutes (max 0 (quot (- now #?(:clj (.toEpochMilli (java.time.Instant/parse updated))
                                          :cljs (.getTime (js/Date. updated)))) 60000))]
      (cond (< minutes 1) "just now"
            (< minutes 60) (str minutes "m ago")
            (< minutes 1440) (str (quot minutes 60) "h ago")
            :else (str (quot minutes 1440) "d ago")))))

(defn- avatar [crew]
  [:span.avatar {:style {:background-color (crew-color crew)} :aria-hidden "true"}
   (str/upper-case (subs (or (not-empty crew) "?") 0 1))])

(defn session-url [id]
  (str "/lido/sessions/" #?(:cljs (js/encodeURIComponent id)
                              :clj (java.net.URLEncoder/encode id "UTF-8"))))

(defn- icon [kind]
  (case kind
    :stop [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:rect {:x "6" :y "6" :width "12" :height "12" :rx "2" :class "fill"}]]
    :send [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:path {:d "M12 19V5M6 11l6-6 6 6"}]]
    :plus [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:path {:d "M12 5v14M5 12h14"}]]
    :search [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:circle {:cx "11" :cy "11" :r "6.5"}] [:path {:d "M16 16l4.5 4.5"}]]
    :sidebar [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:rect {:x "3.5" :y "4.5" :width "17" :height "15" :rx "2.5"}] [:path {:d "M9.5 4.5v15"}]]
    :grid [:svg {:viewBox "0 0 24 24" :aria-hidden "true"}
           (for [[x y] [[4 4] [13 4] [4 13] [13 13]]]
             [:rect {:replicant/key (str x "-" y) :x x :y y :width "7" :height "7" :rx "1.5"}])]
    :account [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:circle {:cx "12" :cy "8" :r "4"}]
              [:path {:d "M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6"}]]
    :clock [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:circle {:cx "12" :cy "12" :r "9"}] [:path {:d "M12 7v5l3.5 2"}]]
    :alert [:svg {:viewBox "0 0 24 24" :aria-hidden "true"} [:circle {:cx "12" :cy "12" :r "9"}] [:path {:d "M12 7v6M12 16.5v.5"}]]
    :bot [:svg {:viewBox "0 0 24 24" :aria-hidden "true"}
          [:rect {:x "5" :y "8" :width "14" :height "11" :rx "3"}]
          [:path {:d "M12 8V4.5M2.5 13v2M21.5 13v2"}] [:circle {:cx "12" :cy "3.5" :r "1"}]
          [:circle {:cx "9.5" :cy "13" :r "1.2" :class "fill"}] [:circle {:cx "14.5" :cy "13" :r "1.2" :class "fill"}]]))

(defn- elapsed [started now]
  (when (and started now)
    (timestamps/duration-text (- now (timestamps/millis started)))))

(defn- counted [n thing] (when (pos? n) (str n " " thing (when (< 1 n) "s"))))

(def ^:private most-chips "More than this many fold into one." 3)

(defn- helpers-text
  "What runs in the background, in one line: what is at work, then what is over."
  [commands subagents]
  (let [{:strs [running failed done]} (update-vals (group-by :status subagents) count)
        at-work (keep identity [(counted (count commands) "command") (counted (or running 0) "sub-agent")])]
    (str/join " · " (keep identity [(when (seq at-work) (str (str/join ", " at-work) " running"))
                                    (when failed (str failed " failed"))
                                    (when done (str done " done"))]))))

(defn- command-chip [{:keys [id command started]} now]
  [:span.background-command {:replicant/key id :role "listitem" :title command}
   [:span.row-state.background (icon :clock)]
   [:span.command-label command]
   (when-let [time (elapsed started now)] [:span.command-elapsed time])])

(defn- subagent-chip [{:keys [id label status started]} current now]
  [:button.subagent {:replicant/key id :type "button" :role "listitem" :class status
                     :on {:click [[:subagent/open id current]]}}
   [:span.subagent-bot (icon :bot)
    (case status
      "running" [:span.subagent-spin {:aria-label "Working"}]
      "failed" [:span.subagent-badge {:aria-label "Failed"} "✗"]
      [:span.subagent-badge {:aria-label "Done"} "✓"])]
   [:span.subagent-label label]
   (when (= "running" status)
     (when-let [time (elapsed started now)] [:span.subagent-time time]))])

(defn subagents
  "The sub-agents this session spawned and the commands it runs in the background, under the composer.
   A few show as chips; more fold into one that opens them."
  [{:keys [subagents current now open-runs] :as state}]
  (let [commands (:commands (actions/activity state current))
        many? (< most-chips (+ (count commands) (count subagents)))
        open? (contains? (or open-runs #{}) "helpers")]
    (when (or (seq commands) (seq subagents))
      [:div.helpers
       (when many?
         [:button.helpers-toggle {:type "button" :aria-expanded open? :on {:click [[:tool-run/toggle "helpers"]]}}
          [:span.row-state.background (icon :clock)]
          [:span.helpers-text (helpers-text commands subagents)]
          [:span {:aria-hidden "true"} (if open? "▾" "▸")]])
       (when (or open? (not many?))
         [:div.subagents {:role "list" :aria-label "Running in the background"}
          (map #(command-chip % now) commands)
          (map #(subagent-chip % current now) subagents)])])))


(defn- activity-text
  "What a busy or waiting session is doing, in a few words."
  [{:keys [state failed commands subagents]}]
  (case state
    "working" "Working"
    "background" (str/join ", " (keep identity [(counted (count commands) "command") (counted (count subagents) "sub-agent")]))
    "your-turn" (if failed "Your turn · failed" "Your turn")
    nil))

(defn- state-kind [{:keys [state failed]}] (if (and failed (= "your-turn" state)) "failed" state))

(defn- state-mark
  "The small icon for what a session is doing, with the words for those who can't see it."
  [kind text]
  [:span.row-state {:replicant/key kind :class (str kind (when (= "failed" kind) " your-turn")) :title text}
   (case kind
     "working" [:span.row-spinner {:aria-hidden "true"}]
     "background" (icon :clock)
     "failed" (icon :alert)
     [:span.your-turn-dot {:aria-hidden "true"}])
   [:span.sr-only text]])

(defn- marks
  "One icon for each thing the sessions in `items` are doing: what waits for the reader first."
  [items]
  (let [kinds (frequencies (map state-kind items))]
    (for [[kind words] [["failed" "failed, your turn"] ["your-turn" "your turn"] ["working" "working"] ["background" "running in the background"]]
          :let [n (get kinds kind)] :when n]
      (state-mark kind (str n " " words)))))

(defn- crew-marks [{:keys [active]} crew] (marks (filter #(= crew (:crew %)) active)))

(defn- hidden-mark
  "On the button that opens the sidebar: the most pressing thing in any session, while the sidebar can't show it."
  [{:keys [active]}]
  (when-let [mark (first (marks active))] [:span.hidden-mark mark]))

(defn- crew-rows
  "The crew's listed sessions, led by any busy or waiting one too old to be among them."
  [{:keys [active]} crew sessions]
  (let [listed (set (map :id sessions))]
    (concat (for [{:keys [id finished-at started] :as item} active
                  :when (and (= crew (:crew item)) (not (listed id)))]
              (assoc (select-keys item [:id :label :crew]) :updated (or finished-at started)))
            sessions)))

(defn- layout-menu [state]
  [:div.layout-menu
   [:button.layout-button {:type "button" :aria-label "Layout" :title "Sessions on screen" :aria-expanded (boolean (:layout-menu? state))
                            :on {:click [[:layout-menu/toggle]]}} (icon :grid)]
   (when (:layout-menu? state)
     [:div.layout-popover [:p.layout-heading "Sessions on screen"]
      [:div.layout-options
       (for [[id cols rows] actions/LAYOUTS
             :let [label (str/replace id "x" "×")]]
         [:button.layout-option {:replicant/key id :type "button" :class (when (= id (or (:layout state) "1")) "current")
                                 :on {:click [[:layout/set id]]}
                                 :aria-label (str (* cols rows) " sessions, " cols " across" (when (= 2 rows) ", 2 rows"))}
          [:span.layout-thumb {:style {:grid-template-columns (str "repeat(" cols ", 1fr)")
                                       :grid-template-rows (str "repeat(" rows ", 1fr)")}}
           (for [i (range (* cols rows))] [:span {:replicant/key i}])]
          [:span.layout-label label]])]])])

(defn- account [state]
  [:div.account
   [:button.account-button {:type "button" :aria-label "Account" :aria-expanded (boolean (:user-menu-open? state))
                            :on {:click [[:user-menu/toggle]]}} (icon :account)]
   (when (:user-menu-open? state)
     [:div.user-menu
      (when-let [me (:me state)]
        [:div.user-menu-who
         (when-let [picture (:picture me)] [:img {:src picture :alt ""}])
         (or (:name me) (:id me))])
      [:button.user-menu-item {:type "button" :on {:click [[:settings/open]]}} "Settings"]
      [:button.user-menu-item {:type "button" :on {:click [[:sign-out]]}} "Sign out"]])])

(defn- session-row [{:keys [id label crew updated comm]} {:keys [current busy? now] :as state}]
  [:li {:replicant/key id :class (when (some #{id} (map :current (or (:panes state) [{:current current}]))) "on-screen")}
   [:span.session-meta
    [:a {:href (session-url id) :on {:click [[:session/open id]]}} [:span.session-title (or label "New session")]]
    [:small.session-origin (str (or comm crew) " · " (relative-time updated (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date)))))]]
   ;; The open session knows it is busy the moment a message is sent, before the server says so.
   (let [item (if (and busy? (= id current)) {:state "working"} (actions/activity state id))]
     (when item (state-mark (state-kind item) (activity-text item))))])

(defn session-list [{:keys [sessions crews open-crew crew-sessions crew-updated search menu? now text] :as state}]
  [:nav.sessions {:class (when menu? "visible")}
   [:header.sessions-head
    [:span.site-title (get text :title "Isaac")]
    (when (:icon state) [:img.host-icon {:src (:icon state) :alt ""}])
    [:button.new-session {:type "button" :aria-label "New session" :title "New session" :on {:click [[:session/new]]}} (icon :plus)]
    [:button.search-button {:type "button" :aria-label "Search" :title "Search sessions" :on {:click [[:search/open]]}} (icon :search)]
    (layout-menu state)
    [:button.collapse-sidebar {:type "button" :aria-label "Hide sessions" :title "Hide sessions" :on {:click [[:sidebar/toggle]]}} (icon :sidebar)]]
   [:ul.crew-list
    (for [crew crews
          :let [open? (= crew open-crew)
                {:keys [sessions more loading?]} (get crew-sessions crew)
                sessions (crew-rows state crew sessions)]]
      [:li.crew {:replicant/key crew :class (when open? "open")}
       [:button.crew-head {:type "button" :aria-expanded open? :on {:click [[:crew/open crew]]}}
        (avatar crew) [:span.crew-name crew]
        (if-let [marks (seq (crew-marks state crew))]
          [:span.crew-states marks]
          [:time.session-time (relative-time (get crew-updated crew) (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date))))])
        [:span.chevron {:aria-hidden "true"} (if open? "▾" "▸")]]
       (when open?
         [:div.crew-body
          [:button.crew-new {:type "button" :aria-label (str "New session with " crew)
                             :on {:click [[:session/new crew]]}} "+ New session with " crew]
          ;; A refresh keeps the list it has on screen; "Loading" only when there is nothing yet.
          (cond (and loading? (empty? sessions)) [:p.empty "Loading sessions…"]
                (seq sessions) [:ul.crew-sessions (map #(session-row % state) sessions)]
                :else [:p.empty "No sessions yet."])
          (when more [:button.show-more {:type "button" :on {:click [[:crew-sessions/more crew]]}} "Show more"])])])]
   (account state)
   [:div.sidebar-resizer {:role "separator" :aria-orientation "vertical" :aria-label "Resize sessions"
                          :title "Drag to resize, double-click to reset"
                          :on {:pointerdown [[:sidebar/resize-start]] :dblclick [[:sidebar/width-reset]]}}]])

(defn search-dialog [{:keys [search sessions now] :as state}]
  [:div.search-backdrop {:on {:click [[:search/close]]}}
   [:section.search-dialog {:role "dialog" :aria-modal "true" :aria-label "Search every session"
                            :on {:click [[:search/inside]]}}
    [:label.search-label {:for "session-search"} "Search every session"]
    [:button.search-close {:type "button" :aria-label "Close search" :on {:click [[:search/close]]}} "×"]
    [:input.session-search {:id "session-search" :type "search" :value (or search "")
                            :on {:input [[:search/set]]}}]
    (when (seq search)
      (if (seq sessions)
        [:ul.search-results (for [{:keys [id crew] :as session} sessions]
                              [:li {:replicant/key id}
                               (avatar crew)
                               [:a {:href (session-url id) :on {:click [[:session/open id]]}}
                                [:span.session-title (or (:label session) "New session")]]])]
        [:p.empty "No sessions found."]))]])

(defn- tool-icon [tool]
  (cond (str/includes? (or tool "") "grep") "⌕"
        (str/includes? (or tool "") "glob") "⌕"
        (str/starts-with? (or tool "") "fs__") "▤"
        (str/starts-with? (or tool "") "exec__") ">_"
        (str/starts-with? (or tool "") "web__") "◎"
        :else "◇"))

(defn- tool-output [tool status result]
  (let [result (or result (if (= status "unfinished") "This tool didn't finish." "Still working…"))]
    (cond
      (= status "error") result
      (str/includes? (or tool "") "fs__edit")
      (into [:code] (interpose "\n" (map (fn [line]
                                        (cond (str/starts-with? line "+") [:span.diff-added line]
                                              (str/starts-with? line "-") [:span.diff-removed line]
                                              :else line)) (str/split result #"\n" -1))))
      (re-find #"(?:read|grep)" (or tool ""))
      (into [:code] (markdown/highlight result "clojure"))
      :else result)))

;; The page redraws on every keystroke, clock tick and streamed word, and formatting a long
;; conversation takes far longer than a frame. State is immutable, so what was drawn for a
;; message still holds while its inputs do; an entry goes when its message does.
#?(:cljs (defonce ^:private drawn (js/WeakMap.)))

(defn- reuse
  "What `draw` made for `owner` last time when `inputs` haven't changed, else a new drawing."
  [owner inputs draw]
  #?(:clj  (draw)
     :cljs (let [previous (when owner (.get drawn owner))]
             (if (and previous (= inputs (:inputs previous)))
               (:view previous)
               (let [view (draw)]
                 (when owner (.set drawn owner {:inputs inputs :view view}))
                 view)))))

(defn- tool-row [{:keys [id tool summary status result open?]}]
  [:li.tool-call {:replicant/key (or id summary) :class (when (= status "error") "failed")}
   [:button.tool-head {:type "button" :on {:click [[:tool/toggle id]]} :aria-expanded (boolean open?)}
    [:span.tool-summary (or summary tool)]
    (case status
      "ok" [:span.tool-ok {:aria-label "Succeeded"} "✓"]
      "error" [:span.tool-error {:aria-label "Failed"} "✗"]
      "unfinished" [:span.tool-unfinished {:aria-label "Didn't finish"} "–"]
      [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
   (when open? [:div.tool-result.code-block
                [:button.copy-code {:type "button" :aria-label "Copy code" :on {:click [[:code/copy]]}}
                 [:svg.copy-icon {:aria-hidden "true" :viewBox "0 0 24 24"} [:path {:d "M8 4h12v15H8zM4 8H2v13h14v-2" :fill "none" :stroke "currentColor" :stroke-width "2"}]] [:span.sr-only "Copy"]]
                [:pre (tool-output tool status result)]])])

(defn- thinking-row [{:keys [id text open?]}]
  [:li.thought {:replicant/key id}
   [:button.tool-head {:type "button" :on {:click [[:tool/toggle id]]} :aria-expanded (boolean open?)}
    [:span.tool-summary "Thinking"]]
   (when open? [:div.thought-text (str/trim (or text ""))])])

(defn- work-row [message]
  (if (= :thinking (keyword (:role message))) (thinking-row message) (tool-row message)))

(defn- tool-run [work {:keys [open-runs]}]
  (let [id (:id (first work))
        run (filter #(= :tool (keyword (:role %))) work)
        count-tools (count run)
        open? (or (contains? open-runs id) (some #(= "error" (:status %)) run))
        summaries (map #(or (:summary %) (:tool %)) run)
        preview (str/join ", " (take 2 summaries))
        label (str (if open? "▾ " "▸ ")
                   (if (zero? count-tools)
                     "Thinking"
                     (str count-tools " " (if (= 1 count-tools) "tool" "tools")
                          ": " preview (when (> count-tools 2) ", …"))))]
    [:div.tool-run-group
       [:button.tool-run {:type "button" :on {:click [[:tool-run/toggle id]]} :aria-expanded (boolean open?)}
        label (when (some #(nil? (:status %)) run)
                [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
       (when open? [:ul.tool-calls (map work-row work)])]))

(defn- report-node
  "What a background command sent back, folded like the tool calls until the reader opens it."
  [{:keys [id command status result]} {:keys [open-runs]}]
  (let [open? (contains? open-runs id)]
    [:div.tool-run-group.report
     [:button.tool-run {:type "button" :on {:click [[:tool-run/toggle id]]} :aria-expanded (boolean open?)}
      [:span.report-label (str (if open? "▾ " "▸ ")
                               (case status "ok" "Finished" "error" "Failed" "Update")
                               ": " (or command "background command"))]
      (case status
        "ok" [:span.tool-ok {:aria-label "Succeeded"} "✓"]
        "error" [:span.tool-error {:aria-label "Failed"} "✗"]
        nil)]
     (when open? [:div.tool-result.code-block [:pre (if (str/blank? result) "No output." result)]])]))

(defn- reply-meta [{:keys [at model tokens]} zone now asked-at]
  (when model
    [:div.reply-meta
     (str/join " · " (remove nil? [(when at (timestamps/meta-time at now zone))
                                   model
                                   (when (and at asked-at) (timestamps/duration-text (- (timestamps/millis at) (timestamps/millis asked-at))))
                                   (when (and tokens (pos? tokens)) (timestamps/tokens-text tokens))]))]))

(defn attachment-url [session-id {:keys [id name]}]
  (str "/lido/api/sessions/" #?(:cljs (js/encodeURIComponent session-id)
                                 :clj (java.net.URLEncoder/encode (or session-id "") "UTF-8"))
       "/attachments/" id "-" #?(:cljs (js/encodeURIComponent name)
                                   :clj (java.net.URLEncoder/encode name "UTF-8"))))

(defn- attachment-image? [attachment]
  (str/starts-with? (or (:media-type attachment) "") "image/"))

(defn- message-attachment [session-id attachment]
  (if (attachment-image? attachment)
    [:a.message-attachment {:href "#"
                            :on {:click [[:attachment/open session-id attachment]]}}
     [:img {:alt (:name attachment) :data-attachment (attachment-url session-id attachment)}]]
    [:span.message-attachment (:name attachment)]))

(defn- prompt-text [text]
  (let [parts (markdown/fenced-text text)]
    (if (every? string? parts) text (into [:div.prompt-text] parts))))

(defn- message-node [{:keys [role text pending?] :as message} session-crew zone now asked-at session-id me-id]
  (cond
    (= :subagent (keyword role))
    [:div.message.subagent
     [:div.subagent-report (icon :bot) [:span (str (if-let [sender (:sender message)] (str (str/upper-case (subs sender 0 1)) (subs sender 1)) "A sub-agent") " reported")]]
     (into [:div.reply-markdown] (markdown/render text))]
    (= :ack (keyword role))
    [:div.message.ack {:style {:color (crew-color session-crew)}}
     (avatar session-crew) [:em text]]
    (= :command (keyword role))
    [:div.message.command
     [:span.command-label (str "/" (:command message))]
     [:pre.command-output text]]
    (= :note (keyword role)) [:div.message.note text]
    :else [:div.message {:class (name role)}
           ;; Who sent it, unless it was the person reading.
           (when (and (= :user (keyword role)) (:sender message)
                      (not (and me-id (= (str me-id) (str (or (:sender-id message) (:sender message)))))))
             [:span.message-sender (:sender message)])
           (if (= :assistant (keyword role)) (into [:div.reply-markdown] (markdown/render text)) (prompt-text text))
           (when (seq (:attachments message))
             [:div.message-attachments (for [attachment (:attachments message)]
                                         (message-attachment session-id attachment))])
           (when pending? [:span.caret {:aria-hidden "true"} "▍"])
           (when (and (= :assistant (keyword role)) (not pending?)) (reply-meta message zone now asked-at))]))

(defn- transcript-units [messages]
  (mapcat (fn [run] (if (actions/work? (first run)) [run] (map vector run)))
          (partition-by actions/work? messages)))

(defn- draw-transcript [{:keys [messages session-crew] :as state} zone now today]
  (let [me-id (get-in state [:me :id])]
    (into [:section.transcript {:tabindex "0" :on {:scroll [[:transcript/scrolled]]
                                              :wheel [[:transcript/wheel]]
                                              :touchstart [[:transcript/touch-start]]
                                              :touchmove [[:transcript/touch-move]]
                                              :keydown [[:transcript/key]]}}
     (when (:session/history-loading? state) [:div.history-loading "Loading earlier messages…"])
     (cond
       (and (:current state) (:session/loading? state))
       [:div.session-loading {:role "status"} [:span.dots {:aria-hidden "true"} [:i] [:i] [:i]] "Loading the conversation…"]
       (and (:current state) (nil? (:session/before state)) (not (:session/history-loading? state)))
       [:div.session-start "Start of the session"])]
     ;; A turn runs from the reader's message to the reply that names its model.
     (loop [units (seq (transcript-units messages)) asked-at nil out []]
       (if-let [unit (first units)]
         (let [message (first unit)
               role (keyword (:role message))]
           (recur (next units)
                  (if (= :user role) (:at message) asked-at)
                  (conj out (cond
                              (actions/work? message)
                              (reuse message [unit (:open-runs state)] #(tool-run unit state))
                              (= :report role)
                              (reuse message [(:open-runs state)] #(report-node message state))
                              :else
                              (reuse message [session-crew zone today asked-at (:current state) me-id]
                                     #(message-node message session-crew zone now asked-at (:current state) me-id))))))
         out)))))

(defn transcript [{:keys [messages time-zone now] :as state}]
  (let [zone (or time-zone "UTC")
        now (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date)))
        ;; Replies name their day, never how long ago they came, so the clock matters only at midnight.
        today (timestamps/today now zone)]
    (reuse messages
           [zone today (:me state)
            (select-keys state [:current :session-crew :open-runs :session/before :session/loading? :session/history-loading?])]
           #(draw-transcript state zone now today))))

(defn- crew-pill [{:keys [new-crew crews picker?]}]
  [:div.crew-choice
   [:button.crew-pill {:type "button" :style {:border-color (crew-color new-crew)}
                       :on {:click [[:crew/picker]]} :aria-expanded (boolean picker?)}
    (avatar new-crew) (or new-crew "crew") " ▾"]
   (when picker?
     [:div.crew-picker
      (for [candidate crews]
        [:button {:replicant/key candidate :type "button" :on {:click [[:crew/pick candidate]]}}
         (avatar candidate) candidate])])])

(declare text-setting)

(defn- queued-prompts
  "Prompts sent while the crew worked: they wait here, in order, until the turn
   ends. Send now, on the first one waiting, gives them all to the running turn,
   as Ctrl-Enter does: the crew reads them after the step it is on."
  [{:keys [queued stopping current] :as state}]
  (when (seq queued)
    (let [crew     (str/capitalize (or (:session-crew state) (:new-crew state) "The crew"))
          running? (and (actions/working? state) (not= :sent stopping))
          offer    (when (and running? current)
                     (first (keep-indexed (fn [index prompt] (when-not (:joining? prompt) index)) queued)))]
      [:ul.queued {:aria-label "Waiting messages"}
       (map-indexed (fn [index {:keys [text joining?]}]
                      [:li.queued-prompt {:replicant/key index}
                       [:div.queued-message
                        [:span.queued-label (cond
                                              (not running?) (str crew " will read this next")
                                              joining?       (str crew " will read this after the current step")
                                              :else          (str "Waiting for " crew " to finish"))]
                        [:span.queued-text text]]
                       (when (= index offer)
                         [:button.send-now {:type "button" :title "Send now (Ctrl-Enter)" :on {:click [[:queue/join current]]}}
                          (icon :send) [:span.sr-only "Send now"]])]) queued)])))

(defn- blocked-notice
  "The session takes no turns: its conversation got too long and couldn't be shortened."
  [{:keys [blocked current session-crew] :as state}]
  (when (and blocked current (not (actions/working? state)))
    [:div.blocked-notice {:role "alert"}
     (icon :alert)
     [:p.blocked-text [:strong "This session is blocked. "]
      (str (str/capitalize (or session-crew "The crew"))
           " couldn't shorten the conversation, so it can't answer. Unblock it, then send your message again.")]
     [:button.unblock {:type "button" :on {:click [[:session/unblock current]]}} "Unblock"]]))

(defn composer [{:keys [draft] :as state}]
  [:div.composer-wrap
   (blocked-notice state)
   (queued-prompts state)
   (when-let [matches (seq (actions/command-matches state))]
     [:div.command-menu {:role "listbox" :aria-label "Slash commands"}
      (map-indexed (fn [index {:keys [name description params]}]
                     [:button.command-option (cond-> {:replicant/key name :type "button" :role "option"
                                                      :aria-selected (= index (or (:command-menu-index state) 0))
                                                      :on {:click [[:command/pick name]]}}
                                               description (assoc :title description))
                      [:span.command-name (str "/" name)
                       (when (seq params)
                         [:span.command-params (str " " (str/join " " (map #(str "<" % ">") params)))])]
                      [:span.command-description description]]) matches)])
   [:form.composer {:on {:submit [[:message/send]] :dragover [[:attachment/dragover]]
                         :drop [[:attachment/drop]] :paste [[:attachment/paste]]}}
   (when (seq (:attachments state))
     [:div.attachment-chips
      (for [{:keys [local-id name media-type progress error preview] :as attachment} (:attachments state)]
        [:div.attachment-chip {:replicant/key local-id}
         (when (and (attachment-image? attachment) preview) [:img {:src preview :alt name}])
         [:span name]
         (when (and (nil? (:id attachment)) (nil? error)) [:progress {:max 100 :value (or progress 0)}])
         (when error [:span.attachment-error {:role "alert"} error])
         [:button {:type "button" :aria-label (str "Remove " name) :on {:click [[:attachment/remove local-id]]}} "×"]])])
   [:div.prompt-line
    [:span.prompt-mark {:aria-hidden "true"} "❯"]
    [:textarea (cond-> {:rows (min 12 (inc (count (re-seq #"\n" (or draft "")))))
                        :aria-label "Message" :value (or draft "") :on {:input [[:draft/set]] :keydown [[:composer/key]]}}
                 (text-setting state :placeholder) (assoc :placeholder (text-setting state :placeholder)))]
    ;; Files can also be dropped or pasted onto the box; the picker stays small, at the end of the line.
    [:label.attachment-picker {:aria-label "Attach files" :title "Attach files"}
     [:svg {:viewBox "0 0 24 24" :aria-hidden "true"}
      [:path {:d "M21 11.5l-8.6 8.6a5.5 5.5 0 0 1-7.8-7.8l8.9-8.9a3.7 3.7 0 0 1 5.2 5.2l-8.9 8.9a1.8 1.8 0 0 1-2.6-2.6l8.1-8.1"}]]
     [:input {:type "file" :multiple true :accept "image/*,application/pdf,*/*" :on {:change [[:attachment/pick]]}}]]]
   [:button.phone-send {:type "submit" :aria-label "Send message" :disabled (boolean (or (and (str/blank? draft) (empty? (:attachments state)))
                                                                               (some #(nil? (:id %)) (:attachments state))))} "➤"]]
   (subagents state)])

(defn widget-panel [widgets]
  (when (seq widgets)
    [:aside.widgets
     (for [{:keys [id title view]} widgets]
       [:section.widget {:replicant/key (str id)} [:h3 title] view])]))

(defn sign-in [{:keys [token-draft auth-message sign-in-methods]}]
  [:main.sign-in
   [:h1 "Sign in"]
   (for [{:keys [type issuer id client-id]} sign-in-methods
         :when (and (= "oidc" type) (= "https://accounts.google.com" issuer))]
     [:div.sign-in-google {:replicant/key id}
      [:p.sign-in-with "Sign in with Google"]
      [:div.google-button {:data-client-id client-id}]])
   (when (some #(= "token" (:type %)) sign-in-methods)
     [:div
      [:form {:on {:submit [[:sign-in/submit]]}}
    [:label {:for "lido-token"} "Token"]
    [:input {:id "lido-token" :type "password" :value (or token-draft "")
             :on {:input [[:token/draft]]}}]
    [:button {:type "submit"} "Sign in"]]
      [:p.sign-in-help "Ask whoever runs this Isaac for a Lido token."]])
   (when auth-message [:p.auth-error {:role "alert"} auth-message])])

(def DEFAULT-TEXT
  {:title "Isaac" :greeting "Good {part-of-day}"
   :empty-line "{crew} is here. What's on your mind?"
   :starters ["What did the crew get done today?" "Anything waiting on me?" "Surprise me"]})

(defn- text-setting [state key]
  (get (:text state) key (get DEFAULT-TEXT key)))

(defn- interpolate [template values]
  (reduce-kv (fn [text key value] (str/replace text (str "{" (name key) "}") value)) template values))

(defn- greeting [state hour]
  (interpolate (text-setting state :greeting)
               {:part-of-day (cond (< hour 12) "morning" (< hour 18) "afternoon" :else "evening")}))

(def starters (:starters DEFAULT-TEXT))

(defn- home [state]
  (let [hour (or (:hour state) 12)
        crew (or (:new-crew state) "The crew")]
    [:section.home
     (when (:icon state) [:img.host-icon {:src (:icon state) :alt ""}])
     [:h1 [:svg {:width "24" :height "24" :viewBox "0 0 24 24" :aria-hidden "true"}
           (if (or (< hour 6) (>= hour 18))
             [:path {:d "M20.5 14.5A8.5 8.5 0 1 1 9.5 3.5a6.5 6.5 0 0 0 11 11z" :fill "currentColor"}]
             [:circle {:cx "12" :cy "12" :r "7" :fill "currentColor"}])]
      " " (greeting state hour)]
     [:p (interpolate (text-setting state :empty-line) {:crew (str/capitalize crew)})]
     [:div.starters
      (for [prompt (text-setting state :starters)]
        [:button {:replicant/key prompt :type "button" :on {:click [[:starter/send prompt]]}} prompt])]]))

(defn- thinking
  "While the crew works: \"<Crew> is working\" and how long the turn has run,
   counting up each second. The crew's ack shows once, in the conversation, not here.
   Stop ends the turn; so does Escape twice, and the first one asks here."
  [{:keys [now turn-started-at stopping current] :as state}]
  (let [crew (or (:session-crew state) (:new-crew state) "The crew")
        elapsed (when (and now turn-started-at) (timestamps/duration-text (- now turn-started-at)))]
    [:div.thinking {:style {:color (crew-color crew)}}
     [:span.dots {:aria-hidden "true"} [:i] [:i] [:i]]
     [:span.status-text {:role "status"}
      [:span.status-crew (case stopping
                           :asked "Press Escape again to cancel the turn."
                           :sent "Stopping…"
                           (str (str/capitalize crew) " is working"))]
      (when elapsed [:span.status-elapsed " · " elapsed])]
     (when (and current (not= :sent stopping))
       [:button.stop-turn {:type "button" :title "Stop" :on {:click [[:turn/stop current]]}}
        (icon :stop) [:span.sr-only "Stop"]])]))

(defn- settings-sheet [state]
  [:div.settings-backdrop {:on {:click [[:settings/close]]}}
   [:section.settings-sheet {:role "dialog" :aria-modal "true" :aria-label "Settings"
                             :on {:click [[:settings/inside]]}}
    [:div.settings-heading [:h2 "Settings"]
     [:button.settings-close {:type "button" :aria-label "Close settings" :on {:click [[:settings/close]]}} "×"]]
    [:label {:for "theme"} "Appearance"]
    [:select {:id "theme" :aria-label "Appearance" :value (or (:theme state) "system")
              :on {:change [[:settings/theme]]}}
     (for [[value label] [["system" "System"] ["light" "Light"] ["dark" "Dark"]]]
       [:option {:replicant/key value :value value :selected (= value (or (:theme state) "system"))} label])]
    [:label {:for "preferred-crew"} "New sessions talk to"]
    [:select {:id "preferred-crew" :aria-label "New sessions talk to" :value (or (:preferred-crew state) "")
              :on {:change [[:settings/crew]]}}
     [:option {:value "" :selected (nil? (:preferred-crew state))}
      (str "Host default" (when (:host-crew state) (str " (" (:host-crew state) ")")))]
     (for [crew (:crews state)]
       [:option {:replicant/key crew :value crew :selected (= crew (:preferred-crew state))} crew])]]])

(defn- update-notice
  "This page runs older code than the server now has. It waits for a click: a refresh is the reader's to time."
  []
  [:div.update-notice {:role "status"}
   [:span.update-text "Lido was updated."]
   [:button.update-refresh {:type "button" :on {:click [[:update/refresh]]}} "Refresh"]
   [:button.update-later {:type "button" :aria-label "Not now" :title "Not now" :on {:click [[:update/later]]}} "×"]])

(declare page)

(defn- pane-view [state index pane widgets]
  ;; The page's dialogs (settings, search) open once for the page, not in every pane.
  (let [pane-state (merge (apply dissoc state :panes :layout :settings-open? :search-open? actions/PANE-KEYS) pane)]
    [:section.pane {:replicant/key index :class (str (when (= index (:focused state)) "focused ")
                                              (when (= 2 (second (actions/layout-shape (:layout state)))) (when (<= 3 (first (actions/layout-shape (:layout state)))) "compact"))
                                              (when (nil? (:current pane)) "empty-pane"))
                    :on (cond-> {:click [[:pane/focus index]]}
                          ;; The cursor entering another pane (a click or Tab into its box) makes it the focused
                          ;; pane, so what you type goes to that pane's draft.
                          (not= index (:focused state)) (assoc :focusin [[:pane/focus index]]))}
     (if (or (:current pane) (:new-session? pane))
       [:div.pane-body (let [view (page pane-state (if (zero? index) widgets []))]
                         ;; page returns the outer shell; render only its conversation
                         (first (filter #(and (vector? %) (= :main.conversation (first %))) (drop 3 view))))]
       [:div.slot-picker
        [:p.slot-heading "Open a session here"]
        [:ul.slot-recents
         (for [{:keys [id label crew]} (take 3 (remove #(some #{(:id %)} (map :current (:panes state))) (:sessions state)))]
           [:li {:replicant/key id} [:button {:type "button" :on {:click [[:pane/focus index] [:session/open id]]}}
                                      [:span.pane-dot {:style {:background (crew-color crew)}}] (or label "New session")]])]
        [:button.crew-new {:type "button" :on {:click [[:pane/focus index] [:session/new]]}}
         "+ New session with " (or (:new-crew state) (:host-crew state) "crew")]])
     [:button.pane-close {:type "button" :aria-label "Close pane" :on {:click [[:pane/close index]]}} "×"]]))

(defn page [state widgets]
  (if-not (seq (:token state))
    [:div.lido (sign-in state)]
    [:div.lido (cond-> {:class (when (seq widgets) "has-widgets")}
                 (:sidebar-width state) (assoc :style {:--sidebar-width (str (:sidebar-width state) "px")}))
     (if (:sidebar-collapsed? state)
       [:nav.sessions-rail
        [:button {:type "button" :aria-label "Show sessions" :title "Show sessions" :on {:click [[:sidebar/toggle]]}} (icon :sidebar) (hidden-mark state)]
        [:button {:type "button" :aria-label "New session" :title "New session" :on {:click [[:session/new]]}} (icon :plus)]
        [:button {:type "button" :aria-label "Search" :title "Search sessions" :on {:click [[:search/open]]}} (icon :search)]
        (layout-menu state) (account state)]
       (session-list state))
     (if (and (:panes state) (> (count (:panes state)) 1))
       [:main.split-main
        [:button.menu-button {:type "button" :aria-label "Sessions" :on {:click [[:menu/toggle]]}} "☰" (hidden-mark state)]
        [:div.split-grid {:style (let [[cols rows] (or (actions/layout-shape (:layout state)) [1 1])]
                                   {:grid-template-columns (str "repeat(" cols ", minmax(0, 1fr))")
                                    :grid-template-rows (str "repeat(" rows ", minmax(0, 1fr))")})}
         (map-indexed #(pane-view state %1 %2 widgets) (:panes state))]
        (when (:search-open? state) (search-dialog state))
        (when (:settings-open? state) (settings-sheet state))]
       [:main.conversation
      [:button.menu-button {:type "button" :aria-label "Sessions" :on {:click [[:menu/toggle]]}} "☰" (hidden-mark state)]
      [:div.pane-title-pill (avatar (:session-crew state))
         (if (:title-editing? state)
           [:input.session-label {:type "text" :aria-label "Session name" :value (or (:title-draft state) "")
                                  :on {:input [[:title/draft]] :keydown [[:title/key]] :blur [[:title/save]]}}]
           [:span.session-label {:class "pane-title" :role "button" :tabindex 0 :on {:click [[:title/edit]] :keydown [[:title/activate]]}}
            (or (when (:current state) (:session-label state))
                (:label (some #(when (= (:id %) (:current state)) %) (:sessions state))) "New session")])
         (when-let [crew (or (:session-crew state) (:new-crew state))]
           [:span.session-crew {:class "pane-crew"} crew])]
      (when (:search-open? state) (search-dialog state))
      (when (:settings-open? state) (settings-sheet state))
      (cond (:session/not-found state)
            [:section.home.not-found [:h2.not-found "Session not found"]
             [:p (:session/not-found state)]
             [:a {:href "/lido" :on {:click [[:session/new]]}} "New session"]]
            (:current state) (transcript state)
            :else (home state))
      (when (:transcript/new-messages? state)
        [:button.new-messages {:type "button" :on {:click [[:transcript/jump-to-bottom]]}} "↓ New messages"])
      (when (actions/working? state) (thinking state))
      (when-not (:session/not-found state) (composer state))])
     (widget-panel widgets)
     (when (:update-ready? state) (update-notice))
     (when-let [flash (:flash state)]
       [:div.flash (cond-> {:replicant/key (:id flash) :role "status"}
                    (:ms flash) (assoc :style {:animation-duration (str (:ms flash) "ms")})) (:text flash)])]))
