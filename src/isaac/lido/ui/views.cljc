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

(defn- session-row [{:keys [id label crew updated comm]} {:keys [current busy? now]}]
  [:li {:replicant/key id :class (when (= id current) "current")}
   [:span.session-meta
    [:a {:href (session-url id) :on {:click [[:session/open id]]}} [:span.session-title (or label "New session")]]
    [:small.session-origin (str (or comm crew) " · " (relative-time updated (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date)))))]]
   (when (and busy? (= id current)) [:span.row-spinner {:aria-label "Working"}])])

(defn session-list [{:keys [sessions crews open-crew crew-sessions crew-updated search menu? now text icon] :as state}]
  [:nav.sessions {:class (when menu? "visible")}
   [:header.sessions-head
    [:span.site-title (get text :title "Isaac")]
    (when icon [:img.host-icon {:src icon :alt ""}])
    [:button.new-session {:type "button" :aria-label "New session" :on {:click [[:session/new]]}} "+"]
    [:button.search-button {:type "button" :aria-label "Search" :on {:click [[:search/open]]}} "⌕"]]
   [:ul.crew-list
    (for [crew crews
          :let [open? (= crew open-crew)
                {:keys [sessions more loading?]} (get crew-sessions crew)]]
      [:li.crew {:replicant/key crew :class (when open? "open")}
       [:button.crew-head {:type "button" :aria-expanded open? :on {:click [[:crew/open crew]]}}
        (avatar crew) [:span.crew-name crew]
        [:time.session-time (relative-time (get crew-updated crew) (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date))))]
        [:span.chevron {:aria-hidden "true"} (if open? "▾" "▸")]]
       (when open?
         [:div.crew-body
          [:button.crew-new {:type "button" :aria-label (str "New session with " crew)
                             :on {:click [[:session/new crew]]}} "+ New session with " crew]
          (cond loading? [:p.empty "Loading sessions…"]
                (seq sessions) [:ul.crew-sessions (map #(session-row % state) sessions)]
                :else [:p.empty "No sessions yet."])
          (when more [:button.show-more {:type "button" :on {:click [[:crew-sessions/more crew]]}} "Show more"])])])]])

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
  (let [result (or result "Still working…")]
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

(defn- tool-row [{:keys [id tool summary status result open? at]} zone]
  [:li.tool-call (cond-> {:replicant/key (or id summary) :class (when (= status "error") "failed")}
                   at (assoc :title (timestamps/full-time at zone)))
   [:button.tool-head {:type "button" :on {:click [[:tool/toggle id]]} :aria-expanded (boolean open?)}
    [:span.tool-summary (or summary tool)]
    (case status
      "ok" [:span.tool-ok {:aria-label "Succeeded"} "✓"]
      "error" [:span.tool-error {:aria-label "Failed"} "✗"]
      [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
   (when open? [:div.tool-result.code-block
                [:button.copy-code {:type "button" :aria-label "Copy code" :on {:click [[:code/copy]]}}
                 [:svg.copy-icon {:aria-hidden "true" :viewBox "0 0 24 24"} [:path {:d "M8 4h12v15H8zM4 8H2v13h14v-2" :fill "none" :stroke "currentColor" :stroke-width "2"}]] [:span.sr-only "Copy"]]
                [:pre (tool-output tool status result)]])])

(defn- tool-run [run {:keys [open-runs time-zone]}]
  (let [id (:id (first run))
        count-tools (count run)
        open? (or (contains? open-runs id) (some #(= "error" (:status %)) run))
        summaries (map #(or (:summary %) (:tool %)) run)
        preview (str/join ", " (take 2 summaries))
        label (str (if open? "▾ " "▸ ") count-tools " " (if (= 1 count-tools) "tool" "tools")
                   ": " preview (when (> count-tools 2) ", …"))]
    [:div.tool-run-group (cond-> {} (:at (first run)) (assoc :title (timestamps/full-time (:at (first run)) (or time-zone "UTC"))))
       [:button.tool-run {:type "button" :on {:click [[:tool-run/toggle id]]} :aria-expanded (boolean open?)}
        label (when (some #(nil? (:status %)) run)
                [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
       (when open? [:ul.tool-calls (map #(tool-row % (or time-zone "UTC")) run)])]))

(defn- message-node [{:keys [role text pending? at model reason] :as message} session-crew zone]
  (let [title (when at (timestamps/full-time at zone))]
    (cond
      (= :ack (keyword role))
      [:div.message.ack (cond-> {:style {:color (crew-color session-crew)}} title (assoc :title title))
       (avatar session-crew) [:em text]]
      (= :command (keyword role))
      [:div.message.command (cond-> {} title (assoc :title title))
       [:span.command-label (str "/" (:command message))]
       [:pre.command-output text]]
      (= :note (keyword role)) [:div.message.note (cond-> {} title (assoc :title title)) text]
      :else [:div.message (cond-> {:class (name role)}
                            title (assoc :title (str title (when (and (= :assistant (keyword role)) model)
                                                           (str " · Answered by " model
                                                                (when reason (str " · " reason))))))
                            (and (not title) (= :assistant (keyword role)) model)
                            (assoc :title (str "Answered by " model (when reason (str " · " reason)))))
             (if (= :assistant (keyword role)) (into [:div.reply-markdown] (markdown/render text)) text)
             (when pending? [:span.caret {:aria-hidden "true"} "▍"])])))

(defn- transcript-units [messages]
  (mapcat (fn [run] (if (= :tool (keyword (:role (first run)))) [run] (map vector run)))
          (partition-by #(= :tool (keyword (:role %))) messages)))

(defn transcript [{:keys [messages session-crew time-zone now] :as state}]
  (let [zone (or time-zone "UTC")
        now (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date)))]
    (into [:section.transcript {:tabindex "0" :on {:scroll [[:transcript/scrolled]]
                                              :wheel [[:transcript/wheel]]
                                              :touchstart [[:transcript/touch-start]]
                                              :touchmove [[:transcript/touch-move]]
                                              :keydown [[:transcript/key]]}}
     (when (:session/history-loading? state) [:div.history-loading "Loading earlier messages…"])
     (when (and (:current state) (nil? (:session/before state)) (not (:session/history-loading? state)))
       [:div.session-start "Start of the session"]) ]
     (loop [units (seq (transcript-units messages)) previous nil out []]
       (if-let [unit (first units)]
         (let [message (first unit)
               at (:at message)
               previous-at (:at previous)
               day (when at (timestamps/local-day at zone))
               new-day? (and at (not= day (when previous-at (timestamps/local-day previous-at zone))))
               gap? (and at previous-at (> (- (timestamps/millis at) (timestamps/millis previous-at)) 600000))
               label? (#{:user :assistant :error} (keyword (:role message)))
               marks (cond new-day? [[:div.day-divider [:span (str (timestamps/day-text at now zone)
                                                                     " · " (timestamps/time-label at zone))]]]
                           (and gap? label?) [[:div.time-label (timestamps/time-label at zone)]]
                           :else [])
               node (if (= :tool (keyword (:role message)))
                      (tool-run unit state)
                      (message-node message session-crew zone))]
           (recur (next units) (last unit) (into out (conj (vec marks) node))))
         out)))))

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

(defn composer [{:keys [draft busy?] :as state}]
  [:div.composer-wrap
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
   [:form.composer {:on {:submit [[:message/send]]}}
   [:textarea {:rows (min 12 (inc (count (re-seq #"\n" (or draft "")))))
               :placeholder (text-setting state :placeholder) :aria-label "Message"               :value (or draft "") :on {:input [[:draft/set]] :keydown [[:composer/key]]}}]
   [:button.phone-send {:type "submit" :aria-label "Send message" :disabled (or (str/blank? draft) busy?)} "➤"]]])

(defn widget-panel [widgets]
  (when (seq widgets)
    [:aside.widgets
     (for [{:keys [id title view]} widgets]
       [:section.widget {:replicant/key (str id)} [:h3 title] view])]))

(defn sign-in [{:keys [token-draft auth-message]}]
  [:main.sign-in
   [:h1 "Sign in"]
   [:form {:on {:submit [[:sign-in/submit]]}}
    [:label {:for "lido-token"} "Token"]
    [:input {:id "lido-token" :type "password" :value (or token-draft "")
             :on {:input [[:token/draft]]}}]
    [:button {:type "submit"} "Sign in"]]
   [:p "Mint a token: " [:code "isaac http auth mint <name> --scopes lido"]]
   (when auth-message [:p.auth-error {:role "alert"} auth-message])])

(def DEFAULT-TEXT
  {:title "Isaac" :greeting "Good {part-of-day}"
   :empty-line "{crew} is here. What's on your mind?"
   :placeholder "Say something to the crew…"
   :starters ["What did the crew get done today?" "Anything waiting on me?" "Surprise me"]
   :thinking ["{crew} is working…" "{crew} is thinking…" "{crew} is looking around…"]})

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
             [:path {:d "M20 16a8 8 0 0 1-12-12A8 8 0 1 0 20 16" :fill "currentColor"}]
             [:circle {:cx "12" :cy "12" :r "7" :fill "currentColor"}])]
      " " (greeting state hour)]
     [:p (interpolate (text-setting state :empty-line) {:crew (str/capitalize crew)})]
     [:div.starters
      (for [prompt (text-setting state :starters)]
        [:button {:replicant/key prompt :type "button" :on {:click [[:starter/send prompt]]}} prompt])]]))

(defn- thinking [state]
  (let [crew (or (:session-crew state) (:new-crew state) "The crew")
        lines (text-setting state :thinking)
        index (mod (quot (or (:now state) 0) 4000) (count lines))]
    [:div.thinking {:style {:color (crew-color crew)} :role "status"}
     [:span.dots {:aria-hidden "true"} [:i] [:i] [:i]]
     " " (if-let [ack (:ack state)] [:span.ack-line ack]
           [:span.playful (interpolate (nth lines index) {:crew (str/capitalize crew)})])]))

(defn page [state widgets]
  (if-not (seq (:token state))
    [:div.lido (sign-in state)]
    [:div.lido {:class (when (seq widgets) "has-widgets")}
     (session-list state)
     [:main.conversation
      [:header.session-controls
       [:button.menu-button {:type "button" :aria-label "Sessions" :on {:click [[:menu/toggle]]}} "☰"]

       [:div.session-crew-label
          (when (:current state) (avatar (:session-crew state)))
          (when (:current state) (if (:title-editing? state)
            [:input.session-label {:type "text" :aria-label "Session name" :value (or (:title-draft state) "")
                                   :on {:input [[:title/draft]] :keydown [[:title/key]] :blur [[:title/save]]}}]
            [:span.session-label {:role "button" :tabindex 0
                                  :on {:click [[:title/edit]] :keydown [[:title/activate]]}}
             (or (:session-label state) "New session")]))
        (when-not (:current state) [:span.session-label "New session"])
        (when-let [crew (or (:session-crew state) (:new-crew state))]
          [:span.session-crew crew])]
       [:div.account
        [:button.account-button {:type "button" :aria-label "Account"
                                 :aria-expanded (boolean (:user-menu-open? state))
                                 :on {:click [[:user-menu/toggle]]}}
         [:svg {:width "18" :height "18" :viewBox "0 0 24 24" :aria-hidden "true" :fill "none"
                :stroke "currentColor" :stroke-width "2" :stroke-linecap "round"}
          [:circle {:cx "12" :cy "8" :r "4"}]
          [:path {:d "M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6"}]]]
        (when (:user-menu-open? state)
          [:div.user-menu
           [:button.user-menu-item {:type "button" :on {:click [[:settings/open]]}} "Settings"]
           [:button.user-menu-item {:type "button" :on {:click [[:sign-out]]}} "Sign out"]])]]
      (when (:search-open? state) (search-dialog state))
      (when (:settings-open? state)
        [:div.settings-backdrop {:on {:click [[:settings/close]]}}
         [:section.settings-sheet {:role "dialog" :aria-modal "true" :aria-label "Settings"
                                   :on {:click [[:settings/inside]]}}
          [:div.settings-heading [:h2 "Settings"]
           [:button.settings-close {:type "button" :aria-label "Close settings" :on {:click [[:settings/close]]}} "×"]]
          [:label {:for "preferred-crew"} "New sessions talk to"]
          [:select {:id "preferred-crew" :aria-label "New sessions talk to" :value (or (:preferred-crew state) "")
                    :on {:change [[:settings/crew]]}}
           [:option {:value "" :selected (nil? (:preferred-crew state))}
            (str "Host default" (when (:host-crew state) (str " (" (:host-crew state) ")")))]
           (for [crew (:crews state)]
             [:option {:replicant/key crew :value crew :selected (= crew (:preferred-crew state))} crew])]]])
      (cond (:session/not-found state)
            [:section.home.not-found [:h2.not-found "Session not found"]
             [:p (:session/not-found state)]
             [:a {:href "/lido" :on {:click [[:session/new]]}} "New session"]]
            (:current state) (transcript state)
            :else (home state))
      (when (:transcript/new-messages? state)
        [:button.new-messages {:type "button" :on {:click [[:transcript/jump-to-bottom]]}} "↓ New messages"])
      (when (and (:busy? state) (not (str/starts-with? (or (:last-sent state) "") "/"))) (thinking state))
      (when-not (:session/not-found state) (composer state))]
     (widget-panel widgets)]))
