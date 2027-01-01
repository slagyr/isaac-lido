(ns lido.proto.screens
  "Whole-page screens: the full page in a few states, at desktop and phone
   width. For one part of the page in all its states, see the component
   pages (lido.proto.pages)."
  (:require [lido.proto.fixtures :as f]
            [isaac.lido.ui.actions :as actions]))

(defn split-state [n & [options]]
  (let [sessions [{:id "lido-beacon" :label "Beacon maintenance" :crew "cordelia"}
                  {:id "lido-seeds" :label "Seed order" :crew "atticus"}
                  {:id "discord-417" :label "North pier lantern" :crew "cordelia"}
                  {:id "lido-rota" :label "Lighthouse rota" :crew "bramble"}
                  {:id "lido-tides" :label "Tide tables" :crew "atticus"}
                  {:id "lido-ferry" :label "Ferry schedule" :crew "bramble"}
                  {:id "lido-fuel" :label "Lantern fuel order" :crew "cordelia"}
                  {:id "lido-gulls" :label "Gull count" :crew "atticus"}]
        state (-> (f/state {:sessions sessions :current "lido-beacon" :session-label "Beacon maintenance"
                            :session-crew "cordelia" :messages [f/question f/ack f/read-call
                                                                  {:role :assistant :text f/short-reply}]})
                  (actions/apply-action [:layout/set n] {}))]
    (merge state options)))

(def tides [{:id "sub-tides" :label "Fetch the tide tables" :status "running" :started (f/ago 1.1)}])

(def active-conversation
  (f/open [f/question {:role :assistant :text "Both are under way. I'll report when they finish."}]
          {:session-label "Check the beacon logs" :active f/active :subagents tides}))

(defn active-split [n]
  (assoc-in (split-state n {:active f/active}) [:panes 0 :subagents] tides))

(def new-screens
  [{:key "updated" :title "Lido was updated, one session"
    :state (assoc active-conversation :update-ready? true :draft "And how is the south pier")}
   {:key "updated-2x2" :title "Lido was updated, four sessions" :only :desktop
    :state (assoc (active-split "2x2") :update-ready? true)}
   {:key "updated-working" :title "Lido was updated while the crew works"
    :state (f/open [f/question f/ack f/read-call f/running-call]
                   {:busy? true :ack (:text f/ack) :turn-started-at (- f/now 74000) :update-ready? true})}
   {:key "blocked" :title "Whole page, a blocked session"
    :state (f/open [f/question] {:blocked "compaction-failed"})}
   {:key "active" :title "Whole page, one session" :state active-conversation}
   {:key "active-many" :title "Whole page, a dozen things in the background"
    :state (assoc active-conversation :active [f/harbor f/seeds f/crowded f/rota] :subagents f/many-subagents)}
   {:key "active-menu" :title "Whole page, with the phone's sidebar open" :only :phone :state (assoc active-conversation :menu? true)}
   {:key "active-rail" :title "Whole page, sidebar folded away" :only :desktop :state (assoc active-conversation :sidebar-collapsed? true)}
   {:key "active-2" :title "Two sessions side by side" :only :desktop :state (active-split "2")}
   {:key "active-2x2" :title "Four sessions, 2×2" :only :desktop :state (active-split "2x2")}
   {:key "active-6" :title "Six sessions" :only :desktop :state (active-split "6")}])

(def all
  (into (into new-screens [{:key "split-menu" :title "Split view: layout menu"
          :state (split-state 8 {:layout-menu? true})}
         {:key "split-empty" :title "Split view: empty slot"
          :state (-> (split-state 6) (actions/apply-action [:pane/close 5] {}))}
         {:key "split-rail" :title "Split view: sidebar rail"
          :state (split-state 6 {:sidebar-collapsed? true})}
         {:key "split-long-text" :title "Split view: long unbroken text"
          :state (-> (split-state "3")
                     (assoc-in [:panes 0 :messages]
                               [{:role :user :text "Check /Users/cordelia/.isaac/sessions/lido-6ba89b43-1cdc-4121-9ac8-ebf6fe8aeb6a/transcript.ednl and https://beacon.example.com/lido/sessions/lido-6ba89b43-1cdc-4121-9ac8-ebf6fe8aeb6a?panes=a,b,c&layout=3"}
                                {:role :assistant :text "Here it is:\n\n```\n2026-12-08T22:15:21.106599Z ERROR module/activation-failed marigold.beacon berth=:marigold/lantern Only one :marigold/lantern may be registered\n```\n\nThe id: `a-very-long-identifier-without-any-break-points-that-goes-on-and-on-and-on-forever`"}
                                {:role :command :command "status" :text "Crew: cordelia   Model: sprint   Session: lido-6ba89b43-1cdc-4121-9ac8-ebf6fe8aeb6a   Tokens: 123456/200000"}]))}
         {:key "split-working" :title "Split view: turns in progress and stopping"
          :state (reduce (fn [state [index pane]] (update-in state [:panes index] merge {:busy? true :turn-started-at (- f/now 754000)} pane))
                         (split-state "4")
                         [[0 {}] [1 {:stopping :asked}] [2 {:stopping :sent}] [3 {:session-crew "bramble-of-the-lighthouse"}]])}
         {:key "sidebar-wide" :title "Sidebar dragged wider"
          :state (split-state 2 {:sidebar-width 340})}
         {:key "account-open" :title "Account menu open (sidebar)"
          :state (split-state 1 {:user-menu-open? true})}
         {:key "account-open-rail" :title "Account menu open (rail)"
          :state (split-state 1 {:user-menu-open? true :sidebar-collapsed? true})}])
        (concat (for [n ["1" "2" "3" "4" "2x2" "6" "8"]]
                  {:key (str "split-" n) :title (str "Split view: " (clojure.string/replace n "x" "×"))
                   :state (split-state n)})
  [{:key "home" :title "Home: a new session"
    :state (f/state {})}
   {:key "conversation" :title "A conversation"
    :state (f/open (-> [f/question f/ack] (into f/tools)
                       (conj {:role :assistant :text f/reply :model "sprint" :reason "everyday coding"})))}
   {:key "working" :title "A turn in progress"
    :state (f/open [f/question f/ack f/read-call f/running-call]
                   {:busy? true :ack (:text f/ack) :turn-started-at (- f/now 74000)})}
   {:key "waiting" :title "Messages waiting behind a turn in progress"
    :state (f/open [f/question f/ack f/read-call f/running-call]
                   {:busy? true :turn-started-at (- f/now 74000)
                    :queued [{:text "Also check whether the 04:00 sweep ran, and if it did not, find out which lamp held it up"}
                             {:text "And tell me when the beacon bean lands"}]})}
   {:key "joining" :title "Messages sent into the turn, and one still waiting"
    :state (f/open [f/question f/ack f/read-call f/running-call]
                   {:busy? true :turn-started-at (- f/now 74000)
                    :queued [{:text "Also check whether the 04:00 sweep ran, and if it did not, find out which lamp held it up" :joining? true}
                             {:text "Never mind the north lantern" :joining? true}
                             {:text "And tell me when the beacon bean lands"}]})}
   {:key "settings" :title "Settings open"
    :state (f/open [f/question f/ack] {:settings-open? true})}
   {:key "not-found" :title "Session not found"
    :state (f/state {:session/not-found "lido-gone"})}
   {:key "sign-in" :title "Sign in"
    :state (f/state {:token nil})}])))
