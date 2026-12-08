(ns lido.proto.split
  "PROPOSAL: several sessions side by side (split view). Renders one layout
   (?l=<key>, &rail=1 for a collapsed sidebar, &picker=1 to show the layout
   menu open). Panes use Lido's real transcript and composer; the pane
   header, layout menu and sidebar rail are sketches (split.css)."
  (:require [clojure.string :as str]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [lido.proto.fixtures :as f]
            [replicant.dom :as r]))

(def layouts
  ;; Equal grids only: [key label columns rows]
  [["1" "One" 1 1] ["2" "Two" 2 1] ["3" "Three" 3 1] ["4" "Four" 2 2] ["6" "Six" 3 2]])

(def conversations
  [{:id "lido-beacon" :label "Check the beacon logs" :crew "cordelia"
    :messages [f/question f/ack f/read-call f/grep-call {:role :assistant :text f/short-reply :model "sprint"}]}
   {:id "lido-seeds" :label "Seed catalog for spring" :crew "atticus"
    :messages [{:role :user :text "Which seeds are late this year?"}
               {:role :assistant :text "Two: **sweet peas** and **chard**. Both ship Friday."}]}
   {:id "discord-417" :label "North pier lantern" :crew "cordelia" :busy? true
    :messages [{:role :user :text "Is the north pier lantern out?"} f/ack (assoc f/running-call :id "r1")]}
   {:id "lido-rota" :label "Lighthouse rota" :crew "bramble"
    :messages [{:role :user :text "Who has the night watch Thursday?"}
               {:role :assistant :text "Bramble, then Cordelia from 2 AM."}]}
   {:id "lido-tides" :label "Tide tables" :crew "atticus"
    :messages [{:role :user :text "High tide tomorrow?"}
               {:role :assistant :text "6:42 AM and 7:10 PM. The evening one is the higher, 4.1 m."}]}
   {:id "lido-ferry" :label "Ferry schedule" :crew "bramble"
    :messages [{:role :user :text "Did the ferry dock on time?"}
               {:role :assistant :text "Yes, 9:15 sharp."}]}
   {:id "lido-fuel" :label "Lantern fuel order" :crew "cordelia"
    :messages [{:role :user :text "Order fuel for all three lanterns."} f/ack f/edit-call
               {:role :assistant :text "Ordered 60 L. Arrives Wednesday."}]}
   {:id "lido-gulls" :label "Gull count" :crew "atticus"
    :messages [{:role :user :text "How many gulls on the breakwater?"}
               {:role :assistant :text "About 140, up from 90 last week."}]}
   {:id "lido-paint" :label "Repaint the keeper's door" :crew "bramble"
    :messages [{:role :user :text "What color was the door before?"}
               {:role :assistant :text "Harbor blue, #2E5E8C."}]}
   {:id "lido-fog" :label "Fog horn test" :crew "cordelia"
    :messages [{:role :user :text "Run the fog horn test."} f/spec-call
               {:role :assistant :text "All three blasts clear."}]}
   {:id "lido-boat" :label "Rowboat repairs" :crew "atticus"
    :messages [{:role :user :text "Is the rowboat seaworthy?"}
               {:role :assistant :text "Not yet: the oarlock is cracked."}]}
   {:id "lido-log" :label "Keeper's log" :crew "bramble"
    :messages [{:role :user :text "Summarize this week's log."}
               {:role :assistant :text "Quiet week: one storm Tuesday, no outages."}]}])

(defn- param [k] (.get (js/URLSearchParams. (.-search js/location)) k))

(defn- pane-state [{:keys [id label crew messages busy?]}]
  (f/state {:current id :session-crew crew :session-label label :messages messages
            :session/before 1 :busy? (boolean busy?)}))

(defn- icon [kind]
  (case kind
    :plus [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round"}
           [:path {:d "M12 5v14M5 12h14"}]]
    :search [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round"}
             [:circle {:cx "11" :cy "11" :r "6.5"}] [:path {:d "M16 16l4.5 4.5"}]]
    :sidebar [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linejoin "round"}
              [:rect {:x "3.5" :y "4.5" :width "17" :height "15" :rx "2.5"}] [:path {:d "M9.5 4.5v15"}]]
    :grid [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linejoin "round"}
           [:rect {:x "4" :y "4" :width "7" :height "7" :rx "1.5"}] [:rect {:x "13" :y "4" :width "7" :height "7" :rx "1.5"}]
           [:rect {:x "4" :y "13" :width "7" :height "7" :rx "1.5"}] [:rect {:x "13" :y "13" :width "7" :height "7" :rx "1.5"}]]
    :account [:svg {:viewBox "0 0 24 24" :aria-hidden "true" :fill "none" :stroke "currentColor" :stroke-width "2" :stroke-linecap "round"}
              [:circle {:cx "12" :cy "8" :r "4"}] [:path {:d "M4 21c1.5-4 4.5-6 8-6s6.5 2 8 6"}]]))

(declare layout-menu)

(defn- sidebar [state rail? picker? k]
  (if rail?
    [:nav.split-rail
     [:button.rail-button {:type "button" :aria-label "Show sessions"} (icon :sidebar)]
     [:button.rail-button {:type "button" :aria-label "New session"} (icon :plus)]
     [:button.rail-button {:type "button" :aria-label "Search"} (icon :search)]
     [:button.rail-button {:type "button" :aria-label "Layout"} (icon :grid)]
     [:button.rail-button.rail-account {:type "button" :aria-label "Account"} (icon :account)]]
    (let [[tag attrs [htag & head] & more] (views/session-list state)
          ;; real sidebar, with the sketch's bigger icons and a collapse button
          head (map (fn [node]
                      (cond (and (vector? node) (= :button.new-session (first node))) (assoc node 2 (icon :plus))
                            (and (vector? node) (= :button.search-button (first node))) (assoc node 2 (icon :search))
                            :else node)) head)]
      (-> (into [tag attrs (-> (into [htag] head)
                               (conj (layout-menu picker? k))
                               (conj [:button.collapse-sidebar {:type "button" :aria-label "Hide sessions"} (icon :sidebar)]))]
                more)
          (conj [:button.sidebar-account {:type "button" :aria-label "Account"} (icon :account) [:span "Account"]])))))

(defn- layout-thumb [[k label cols rows] current]
  [:button.layout-option {:type "button" :class (when (= k current) "current") :aria-label (str label " sessions")}
   [:span.layout-thumb {:style {:grid-template-columns (str "repeat(" cols ", 1fr)")
                                :grid-template-rows (str "repeat(" rows ", 1fr)")}}
    (for [i (range (* cols rows))] [:span {:replicant/key i}])]
   [:span.layout-label k]])

(defn- layout-menu [picker? k]
  [:div.layout-menu
   [:button.layout-button {:type "button" :aria-label "Layout" :aria-expanded (boolean picker?)} (icon :grid)]
   (when picker?
     [:div.layout-popover
      [:p.layout-heading "Sessions on screen"]
      [:div.layout-options (map #(layout-thumb % k) layouts)]])])

(defn- pane [conversation focused? compact?]
  (let [state (pane-state conversation)]
    [:section.pane {:class [(when focused? "focused") (when compact? "compact")]}
     [:div.pane-title-pill
      [:span.pane-dot {:style {:background (views/crew-color (:crew conversation))}}]
      [:span.pane-title (:label conversation)]
      [:span.pane-crew (:crew conversation)]]
     [:button.pane-close {:type "button" :aria-label "Close pane"} "×"]
     [:div.lido.pane-body
      [:main.conversation (views/transcript state)
       (views/composer state)]]]))

(def recent-off-screen
  [{:label "Spring planting plan" :crew "atticus" :when "3d ago"}
   {:label "Storm shutters" :crew "bramble" :when "4d ago"}
   {:label "Lens cleaning" :crew "cordelia" :when "6d ago"}])

(defn- empty-pane [focused?]
  [:section.pane.empty-pane {:class (when focused? "focused")}
   [:button.pane-close {:type "button" :aria-label "Close pane"} "×"]
   [:div.slot-picker
    [:p.slot-heading "Open a session here"]
    [:ul.slot-recents
     (for [{:keys [label crew when]} recent-off-screen]
       [:li {:replicant/key label}
        [:button {:type "button"}
         [:span.pane-dot {:style {:background (views/crew-color crew)}}]
         [:span.slot-label label] [:small (str crew " · " when)]]])]
    [:button.crew-new {:type "button"} "+ New session with cordelia"]
    [:p.slot-hint "or click any session in the sidebar"]]])

(defn- page []
  (let [k (or (param "l") "4")
        [_ _ cols rows] (or (some #(when (= k (first %)) %) layouts) (nth layouts 3))
        n (* cols rows)
        rail? (= "1" (param "rail"))
        picker? (= "1" (param "picker"))
        empties (js/parseInt (or (param "empty") "0"))
        state (f/state {:current "lido-beacon" :open-crew "cordelia"})]
    [:div.lido.split {:class (when rail? "railed")}
     (sidebar state rail? picker? k)
     [:main.split-main
      [:div.split-grid {:style {:grid-template-columns (str "repeat(" cols ", minmax(0, 1fr))")
                                :grid-template-rows (str "repeat(" rows ", minmax(0, 1fr))")}}
       (for [i (range n)]
         (if (>= i (- n empties))
           (empty-pane (and (pos? empties) (= i (- n empties))))
           (pane (nth conversations i) (and (zero? empties) (zero? i)) (>= n 6))))]]]))

(r/set-dispatch! (fn [_ _] nil))
(set! (.-title js/document) (str "Split: " (or (param "l") "4")))
(r/render (js/document.getElementById "app") (page))
