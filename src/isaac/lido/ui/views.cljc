(ns isaac.lido.ui.views
  "Page state to Replicant hiccup."
  (:require [clojure.string :as str]
            [isaac.lido.ui.markdown :as markdown]))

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

(defn session-list [{:keys [sessions current search now busy? menu?]}]
  [:nav.sessions {:class (when menu? "visible")}
   [:header.sessions-head
    [:h2 "Sessions"]
    [:button.new-session {:on {:click [[:session/close]]}} "New session"]]
   [:input.session-search {:type "search" :placeholder "Search all sessions" :aria-label "Search sessions"
                           :value (or search "") :on {:input [[:search/set]]}}]
   (if (seq sessions)
     [:ul
      (for [{:keys [id label crew updated]} sessions]
        [:li {:replicant/key id :class (when (= id current) "current") :on {:click [[:session/open id]]}}
         (avatar crew)
         [:span.session-meta [:span.session-title (or label "New session")]
          [:small.session-crew crew]]
         (when (and busy? (= id current)) [:span.row-spinner {:aria-label "Working"}])
         [:time.session-time {:datetime updated} (relative-time updated (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date))))]])]
     [:p.empty "No sessions yet."])])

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

(defn- tool-row [{:keys [id tool summary status result open?]}]
  [:li.tool-call {:replicant/key (or id summary) :class (when (= status "error") "failed")}
   [:button.tool-head {:type "button" :on {:click [[:tool/toggle id]]} :aria-expanded (boolean open?)}
    [:span.tool-summary (or summary tool)]
    (case status
      "ok" [:span.tool-ok {:aria-label "Succeeded"} "✓"]
      "error" [:span.tool-error {:aria-label "Failed"} "✗"]
      [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
   (when open? [:pre.tool-result (tool-output tool status result)])])

(defn- tool-run [run {:keys [tool-display open-runs]}]
  (let [id (:id (first run))
        count-tools (count run)
        open? (or (= :expanded tool-display) (contains? open-runs id) (some #(= "error" (:status %)) run))
        summaries (map #(or (:summary %) (:tool %)) run)
        preview (str/join ", " (take 2 summaries))
        label (str (if open? "▾ " "▸ ") count-tools " " (if (= 1 count-tools) "tool" "tools")
                   ": " preview (when (> count-tools 2) ", …"))]
    (if (= :hidden tool-display)
      [:span.tool-count (str "used " count-tools " " (if (= 1 count-tools) "tool" "tools"))]
      [:div.tool-run-group
       [:button.tool-run {:type "button" :on {:click [[:tool-run/toggle id]]} :aria-expanded (boolean open?)}
        label (when (some #(nil? (:status %)) run)
                [:span.tool-running [:span.spinner {:aria-label "Running"}]])]
       (when open? [:ul.tool-calls (map tool-row run)])])))

(defn transcript [{:keys [messages session-crew] :as state}]
  [:section.transcript {:on {:scroll [[:transcript/scrolled]]}}
   (when (:session/history-loading? state) [:div.history-loading "Loading earlier messages…"])
   (when (and (:current state) (nil? (:session/before state)) (not (:session/history-loading? state)))
     [:div.session-start "Start of the session"])
   (for [run (partition-by #(= :tool (keyword (:role %))) messages)
         :let [{:keys [role text pending?] :as message} (first run)]]
     (if (= :tool (keyword role))
       (tool-run run state)
       (for [{:keys [role text pending?] :as message} run]
         (cond
           (= :ack (keyword role))
           [:div.message.ack {:style {:color (crew-color session-crew)}} (avatar session-crew) [:em text]]
           (= :note (keyword role)) [:div.message.note text]
           :else [:div.message (cond-> {:class (name role)}
                           (and (= :assistant (keyword role)) (:model message))
                           (assoc :title (str "Answered by " (:model message)
                                              (when-let [reason (:reason message)] (str " · " reason)))))
                  (if (= :assistant (keyword role)) (into [:div.reply-markdown] (markdown/render text)) text)
                  (when pending? [:span.caret {:aria-hidden "true"} "▍"])]))))])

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
  [:form.composer {:on {:submit [[:message/send]]}}
   (when-not (:current state) (crew-pill state))
   [:textarea {:rows (min 12 (inc (count (re-seq #"\n" (or draft "")))))
               :placeholder (text-setting state :placeholder) :aria-label "Message"               :value (or draft "") :on {:input [[:draft/set]] :keydown [[:composer/key]]}}]
   [:button.phone-send {:type "submit" :aria-label "Send message" :disabled (or (str/blank? draft) busy?)} "➤"]])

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
       [:span.site-title (text-setting state :title)]
       (when (:current state)
         [:div.session-crew-label (avatar (:session-crew state)) [:span.session-crew (:session-crew state)]
          (if (:title-editing? state)
            [:input.session-label {:type "text" :aria-label "Session name" :value (or (:title-draft state) "")
                                   :on {:input [[:title/draft]] :keydown [[:title/key]] :blur [[:title/save]]}}]
            [:span.session-label {:role "button" :tabindex 0
                                  :on {:click [[:title/edit]] :keydown [[:title/activate]]}}
             (or (:session-label state) "New session")])])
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
      (when (:settings-open? state)
        [:div.settings-backdrop {:on {:click [[:settings/close]]}}
         [:section.settings-sheet {:role "dialog" :aria-modal "true" :aria-label "Settings"
                                   :on {:click [[:settings/inside]]}}
          [:div.settings-heading [:h2 "Settings"]
           [:button.settings-close {:type "button" :aria-label "Close settings" :on {:click [[:settings/close]]}} "×"]]
          [:label {:for "tool-display"} "Tool calls"]
          [:select {:id "tool-display" :aria-label "Tool calls" :value (name (or (:tool-display state) :collapsed))
                    :on {:change [[:tool-display/set]]}}
           (for [mode [:hidden :collapsed :expanded]]
             [:option {:replicant/key (name mode) :value (name mode)
                       :selected (= mode (or (:tool-display state) :collapsed))} (str/capitalize (name mode))])]
          [:label {:for "preferred-crew"} "New sessions talk to"]
          [:select {:id "preferred-crew" :aria-label "New sessions talk to" :value (or (:preferred-crew state) "")
                    :on {:change [[:settings/crew]]}}
           [:option {:value "" :selected (nil? (:preferred-crew state))}
            (str "Host default" (when (:host-crew state) (str " (" (:host-crew state) ")")))]
           (for [crew (:crews state)]
             [:option {:replicant/key crew :value crew :selected (= crew (:preferred-crew state))} crew])]]])
      (if (:current state) (transcript state) (home state))
      (when (:transcript/new-messages? state)
        [:button.new-messages {:type "button" :on {:click [[:transcript/jump-to-bottom]]}} "↓ New messages"])
      (when (:busy? state) (thinking state))
      (composer state)]
     (widget-panel widgets)]))
