(ns isaac.lido.ui.views
  "The Lido deck as data: state to Replicant hiccup."
  (:require [clojure.string :as str]
            [isaac.lido.ui.markdown :as markdown]))

(def palette ["#146C80" "#A34428" "#6651A0" "#426D36" "#9A405C" "#8A5A23" "#375F98" "#826343"])

(defn crew-color [crew]
  (nth palette (mod (reduce (fn [n ch] (+ (* 31 n) (int ch))) 0 (or crew "")) (count palette))))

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
    [:h2 "The deck"]
    [:button.new-session {:on {:click [[:session/close]]}} "New chat"]]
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
     [:p.empty "No sessions yet."])
   [:p.deck-footer "Deck chairs stay where you leave them."]])

(defn- tool-icon [tool]
  (cond (str/includes? (or tool "") "grep") "⌕"
        (str/includes? (or tool "") "glob") "⌕"
        (str/starts-with? (or tool "") "fs__") "▤"
        (str/starts-with? (or tool "") "exec__") ">_"
        (str/starts-with? (or tool "") "web__") "◎"
        :else "◇"))

(defn- diff-lines [text]
  (into [:code] (mapcat (fn [line]
                          [(cond (str/starts-with? line "+") [:span.diff-added line]
                                 (str/starts-with? line "-") [:span.diff-removed line]
                                 :else line) "\n"])
                        (str/split-lines text))))

(defn- result-view [tool status result]
  (let [text (or result "Still working…")]
    (cond (= status "error") text
          (str/includes? (or tool "") "fs__edit") (diff-lines text)
          (re-find #"fs__(read|grep)" (or tool "")) (into [:code] (markdown/highlight text "clojure"))
          :else text)))

(defn- tool-card [index {:keys [id tool summary status result open? started-at]} now]
  [:div.tool-card {:replicant/key index :class (when (= status "error") "failed")}
   [:button.tool-head {:type "button" :on {:click [[:tool/toggle id]]} :aria-expanded (boolean open?)}
    [:span.tool-icon {:aria-hidden "true"} (tool-icon tool)]
    [:code (or summary tool)]
    (case status
      "ok" [:span.tool-ok {:aria-label "Succeeded"} "✓"]
      "error" [:span.tool-error {:aria-label "Failed"} "✗"]
      [:span.tool-running [:span.spinner {:aria-label "Running"}] (str (quot (max 0 (- (or now 0) (or started-at now 0))) 1000) "s")])]
   (when open? [:pre.tool-result (result-view tool status result)])])

(defn transcript [{:keys [messages now session-crew]}]
  [:section.transcript
   (for [[index {:keys [role text pending?] :as message}] (map-indexed vector messages)]
     (cond
       (= :tool (keyword role)) (tool-card index message now)
       (= :ack (keyword role))
       [:div.message.ack {:replicant/key index :style {:color (crew-color session-crew)}}
        (avatar session-crew) [:em text]]
       (= :note (keyword role)) [:div.message.note {:replicant/key index} text]
       :else [:div.message (cond-> {:replicant/key index :class (name role)}
                             (and (= :assistant (keyword role)) (:model message))
                             (assoc :title (str "Answered by " (:model message)
                                                (when-let [reason (:reason message)] (str " · " reason)))))
        (if (= :assistant (keyword role)) (into [:div.reply-markdown] (markdown/render text)) text) (when pending? [:span.caret {:aria-hidden "true"} "▍"])]))])

(defn- crew-pill [{:keys [current session-crew new-crew crews picker? remember?]}]
  (let [crew (if current session-crew new-crew)]
    [:div.crew-choice
     [:button.crew-pill {:type "button" :style {:border-color (crew-color crew)}
                         :on (when-not current {:click [[:crew/picker]]})
                         :aria-expanded (boolean (and (not current) picker?))}
      (avatar crew) "to " (or crew "crew") (when-not current " ▾")]
     (when (and picker? (not current))
       [:div.crew-picker
        (for [candidate crews]
          [:button {:replicant/key candidate :type "button" :on {:click [[:crew/pick candidate]]}}
           (avatar candidate) candidate])
        [:label [:input {:type "checkbox" :checked (not= false remember?)
                         :on {:change [[:crew/remember]]}}]
         "Make my pick the default on this device"]])]))

(defn composer [{:keys [draft busy?] :as state}]
  [:form.composer {:on {:submit [[:message/send]]}}
   (crew-pill state)
   [:textarea {:placeholder "Say something to the crew…" :aria-label "Message"
               :value (or draft "") :on {:input [[:draft/set]] :keydown [[:composer/key]]}}]
   [:button.phone-send {:type "submit" :aria-label "Send message" :disabled (or (str/blank? draft) busy?)} "➤"]])

(defn widget-panel [widgets]
  (when (seq widgets)
    [:aside.widgets
     (for [{:keys [id title view]} widgets]
       [:section.widget {:replicant/key (str id)} [:h3 title] view])]))

(defn sign-in [{:keys [token-draft auth-message]}]
  [:main.sign-in
   [:h1 "Sign in to Lido"]
   [:form {:on {:submit [[:sign-in/submit]]}}
    [:label {:for "lido-token"} "Token"]
    [:input {:id "lido-token" :type "password" :value (or token-draft "")
             :on {:input [[:token/draft]]}}]
    [:button {:type "submit"} "Sign in"]]
   [:p "Mint a token: " [:code "isaac http auth mint <name> --scopes lido"]]
   (when auth-message [:p.auth-error {:role "alert"} auth-message])])

(defn- greeting [hour]
  (str (cond (< hour 12) "Morning" (< hour 18) "Afternoon" :else "Evening") " on the Lido deck"))

(def starters ["What did the crew get done today?" "Anything waiting on me?" "Surprise me"])

(defn- empty-deck [state]
  (let [hour (or (:hour state) 12)
        crew (or (:new-crew state) "The crew")]
    [:section.empty-deck
     [:svg.ship {:viewBox "0 0 160 100" :aria-hidden "true"}
      [:path {:d "M10 67 Q80 85 150 67 L132 90 H32Z" :fill "#1E8FA8"}]
      [:path {:d "M80 12 L80 66 L128 66Z" :fill "#E0663F"}]
      [:path {:d "M76 24 L76 66 L40 66Z" :fill "#FFFDF8"}]]
     [:h1 [:svg {:width "24" :height "24" :viewBox "0 0 24 24" :aria-hidden "true"}
           (if (or (< hour 6) (>= hour 18))
             [:path {:d "M20 16a8 8 0 0 1-12-12A8 8 0 1 0 20 16" :fill "currentColor"}]
             [:circle {:cx "12" :cy "12" :r "7" :fill "currentColor"}])]
      " " (greeting hour)]
     [:p (str (str/capitalize crew) " is at the rail, watching the wake. What's on your mind?")]
     [:div.starters
      (for [prompt starters]
        [:button {:replicant/key prompt :type "button" :on {:click [[:starter/send prompt]]}} prompt])]]))

(defn- thinking [state]
  (let [crew (or (:session-crew state) (:new-crew state) "The crew")
        lines ["is fetching fresh towels…" "is mixing something with an umbrella in it…"
               "is checking the horizon…" "is charting a gentle course…" "is watching the wake…"
               "is polishing the brass…" "is finding a shady spot…" "is consulting the stars…"
               "is pouring another cup…" "is taking a look around…"]
        index (mod (quot (or (:now state) 0) 4000) (count lines))]
    [:div.thinking {:style {:color (crew-color crew)} :role "status"}
     [:span.wave {:aria-hidden "true"} [:i] [:i] [:i]]
     " " (if-let [ack (:ack state)] [:span.ack-line ack]
           [:span.playful (str (str/capitalize crew) " " (nth lines index))])]))

(defn page [state widgets]
  (if-not (seq (:token state))
    [:div.lido (sign-in state)]
    [:div.lido {:class (when (seq widgets) "has-widgets")}
     (session-list state)
     [:main.conversation
      [:header.session-controls
       [:button.menu-button {:type "button" :aria-label "Sessions" :on {:click [[:menu/toggle]]}} "☰"]
       [:span.deck-title "Lido"]
       [:button.sign-out {:on {:click [[:sign-out]]}} "Sign out"]]
      (if (:current state) (transcript state) (empty-deck state))
      (when (:busy? state) (thinking state))
      (composer state)]
     (widget-panel widgets)]))
