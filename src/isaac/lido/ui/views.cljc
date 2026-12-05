(ns isaac.lido.ui.views
  "The page as data: pure functions from state to Replicant hiccup. Events are
   data too ({:on {:input [[:draft/set]]}}); isaac.lido.ui.app dispatches them.")

(defn chat-list [{:keys [chats current new-chat? new-title new-crew crews]}]
  [:nav.chats
   [:header.chats-head
    [:h2 "Chats"]
    [:button.new-chat {:on {:click [[:new-chat/show]]}} "New chat"]]
   (when new-chat?
     [:form.new-chat-form {:on {:submit [[:new-chat/submit]]}}
      [:label {:for "chat-title"} "Title"]
      [:input {:id "chat-title" :value (or new-title "") :on {:input [[:new-chat/title]]}}]
      [:label {:for "chat-crew"} "Crew"]
      [:select {:id "chat-crew" :value (or new-crew "") :on {:change [[:new-chat/crew]]}}
       (for [crew crews] [:option {:replicant/key crew :value crew} crew])]
      [:button {:type "submit"} "Create"]
      [:button {:type "button" :on {:click [[:new-chat/hide]]}} "Cancel"]])
   (if (seq chats)
     [:ul
      (for [{:keys [id title]} chats]
        [:li {:replicant/key id :class (when (= id current) "current") :on {:click [[:chat/open id]]}}
         (or title "Untitled")])]
     [:p.empty "No chats yet."])])

(defn transcript [{:keys [messages]}]
  [:section.transcript
   (if (seq messages)
     (for [[index {:keys [role text]}] (map-indexed vector messages)]
       [:div.message {:replicant/key index :class (name role)} text])
     [:p.empty "Choose a chat to read its conversation."])])

(defn composer [{:keys [draft]}]
  [:form.composer
   [:textarea {:placeholder "Talk to Isaac…"
               :value       (or draft "")
               :on          {:input [[:draft/set]]}}]
   [:button {:type "submit" :disabled true :title "Sending comes next"} "Send"]
   [:small "Sending comes next."]])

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
     (chat-list state)
     [:main.conversation
      [:header.session-controls [:button.sign-out {:on {:click [[:sign-out]]}} "Sign out"]]
      (transcript state) (composer state)]
     (widget-panel widgets)]))
