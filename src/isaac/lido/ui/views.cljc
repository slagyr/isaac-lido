(ns isaac.lido.ui.views
  "The page as data: pure functions from state to Replicant hiccup. Events are
   data too ({:on {:input [[:draft/set]]}}); isaac.lido.ui.app dispatches them.")

(defn relative-time [updated now]
  (if-not updated ""
    (let [minutes (max 0 (quot (- now #?(:clj (.toEpochMilli (java.time.Instant/parse updated))
                                          :cljs (.getTime (js/Date. updated)))) 60000))]
      (cond (< minutes 1) "just now"
            (< minutes 60) (str minutes "m ago")
            (< minutes 1440) (str (quot minutes 60) "h ago")
            :else (str (quot minutes 1440) "d ago")))))

(defn session-list [{:keys [sessions current new-session? new-crew crews search now]}]
  [:nav.sessions
   [:header.sessions-head
    [:h2 "Sessions"]
    [:button.new-session {:on {:click [[:new-session/show]]}} "New chat"]]
   [:input.session-search {:type "search" :placeholder "Search all sessions" :aria-label "Search sessions"
                           :value (or search "") :on {:input [[:search/set]]}}]
   (when new-session?
     [:form.new-session-form {:on {:submit [[:new-session/submit]]}}
      [:label {:for "session-crew"} "Crew"]
      [:select {:id "session-crew" :value (or new-crew "") :on {:change [[:new-session/crew]]}}
       (for [crew crews] [:option {:replicant/key crew :value crew} crew])]
      [:button {:type "submit"} "Start"]
      [:button {:type "button" :on {:click [[:new-session/hide]]}} "Cancel"]])
   (if (seq sessions)
     [:ul
      (for [{:keys [id label crew updated]} sessions]
        [:li {:replicant/key id :class (when (= id current) "current") :on {:click [[:session/open id]]}}
         [:span.session-title (or label "New session")]
         [:small.session-crew crew]
         [:time.session-time {:datetime updated} (relative-time updated (or now #?(:clj (System/currentTimeMillis) :cljs (.now js/Date))))]])]
     [:p.empty "No sessions yet."])])

(defn transcript [{:keys [messages]}]
  [:section.transcript
   (if (seq messages)
     (for [[index {:keys [role text]}] (map-indexed vector messages)]
       [:div.message {:replicant/key index :class (name role)}
        (if (= :tool role) [:span.tool-chip text] text)])
     [:p.empty "Choose a session to read its conversation."])])

(defn composer [{:keys [draft current busy?]}]
  [:form.composer {:on {:submit [[:message/send]]}}
   [:textarea {:placeholder "Talk to Isaac…"
               :value       (or draft "")
               :on          {:input [[:draft/set]]}}]
   [:button {:type "submit" :disabled (or (nil? current) busy?)} "Send"]
   (when busy? [:small "Thinking…"])])

(defn widget-panel
  "Each entry is {:id :title :view}, the view already rendered by its widget."
  [widgets]
  (when (seq widgets)
    [:aside.widgets
     (for [{:keys [id title view]} widgets]
       [:section.widget {:replicant/key (str id)}
        [:h3 title]
        view])]))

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

(defn page [state widgets]
  (if-not (seq (:token state))
    [:div.lido (sign-in state)]
    [:div.lido
     (session-list state)
     [:main.conversation
      [:header.session-controls [:button.sign-out {:on {:click [[:sign-out]]}} "Sign out"]]
      (transcript state) (composer state)]
     (widget-panel widgets)]))
