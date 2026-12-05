(ns isaac.lido.ui.views
  "The page as data: pure functions from state to Replicant hiccup. Events are
   data too ({:on {:input [[:draft/set]]}}); isaac.lido.ui.app dispatches them.")

(defn chat-list [{:keys [chats current]}]
  [:nav.chats
   [:header.chats-head
    [:h2 "Chats"]
    [:button.new-chat {:disabled true :title "Coming soon"} "New chat"]]
   (if (seq chats)
     [:ul
      (for [{:keys [id title]} chats]
        [:li {:replicant/key id :class (when (= id current) "current")}
         (or title "Untitled")])]
     [:p.empty "No chats yet."])])

(defn transcript [{:keys [messages]}]
  [:section.transcript
   (if (seq messages)
     (for [{:keys [id role text]} messages]
       [:div.message {:replicant/key id :class (name role)} text])
     [:p.empty "Lido isn't connected to Isaac yet."])])

(defn composer [{:keys [draft]}]
  [:form.composer
   [:textarea {:placeholder "Talk to Isaac…"
               :value       (or draft "")
               :on          {:input [[:draft/set]]}}]
   [:button {:type "submit" :disabled true :title "Not connected to Isaac yet"} "Send"]])

(defn widget-panel
  "Each entry is {:id :title :view}, the view already rendered by its widget."
  [widgets]
  (when (seq widgets)
    [:aside.widgets
     (for [{:keys [id title view]} widgets]
       [:section.widget {:replicant/key (str id)}
        [:h3 title]
        view])]))

(defn page [state widgets]
  [:div.lido
   (chat-list state)
   [:main.conversation (transcript state) (composer state)]
   (widget-panel widgets)])
