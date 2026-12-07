(ns lido.proto.proposals
  "Sketches of designs not built yet, drawn with the page's own pieces
   (avatar, crew colors, skin variables). When the real component lands,
   its page section replaces the sketch here."
  (:require [isaac.lido.ui.views :as views]
            [lido.proto.fixtures :as f]))

(def avatar #'isaac.lido.ui.views/avatar)

(def crew-sessions
  {"cordelia" [{:id "lido-beacon" :label "Check the beacon logs" :updated (f/ago 2) :comm "Lido"}
               {:id "discord-417" :label "Is the north pier lantern out?" :updated (f/ago 300) :comm "Discord"}
               {:id "chat-88" :label "Ferry times for Saturday" :updated (f/ago 1400) :comm "Chat"}
               {:id "lido-fog" :label "Fog horn schedule" :updated (f/ago 3000) :comm "Lido"}
               {:id "cron-dusk" :label "Dusk check" :updated (f/ago 4300) :comm "Cron"}]
   "atticus" [{:id "lido-seeds" :label "Seed catalog for spring" :updated (f/ago 95) :comm "Lido"}]
   "bramble" []})

(def crews
  [{:crew "cordelia" :updated (f/ago 2)}
   {:crew "atticus" :updated (f/ago 95)}
   {:crew "bramble" :updated (f/ago 2900)}])

(defn crew-sidebar
  "The crew sidebar: crews by latest activity; one open at a time, with its
   newest sessions, a Show more link and its own New session button."
  [{:keys [open current more? busy?]}]
  [:nav.prop-crews
   [:header.sessions-head
    [:h2 "Crew"]
    [:button.new-session {:type "button"} "New session"]]
   [:input.session-search {:type "search" :placeholder "Search all sessions" :aria-label "Search sessions"}]
   [:ul.prop-crew-list
    (for [{:keys [crew updated]} crews
          :let [open? (= crew open)
                sessions (get crew-sessions crew)]]
      [:li.prop-crew {:replicant/key crew :class (when open? "open")}
       [:button.prop-crew-head {:type "button" :aria-expanded open?}
        (avatar crew)
        [:span.prop-crew-name crew]
        [:time.session-time (views/relative-time updated f/now)]
        [:span.prop-chevron {:aria-hidden "true"} (if open? "▾" "▸")]]
       (when open?
         [:div.prop-crew-body
          [:button.prop-crew-new {:type "button"} "+ New session with " crew]
          (if (seq sessions)
            [:ul.prop-sessions
             (for [{:keys [id label updated comm]} (take 5 sessions)]
               [:li {:replicant/key id :class (when (= id current) "current")}
                [:span.prop-session-title label]
                (when (and busy? (= id current)) [:span.row-spinner {:aria-label "Working"}])
                [:span.prop-session-meta comm " · " (views/relative-time updated f/now)]])]
            [:p.prop-empty "No sessions yet."])
          (when more? [:button.prop-more {:type "button"} "Show more"])])])]])
