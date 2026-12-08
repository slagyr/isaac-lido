(ns lido.proto.app
  "The prototypes page: a sidebar of component pages and whole-page screens;
   the chosen page shows each of its sections at desktop and phone width.
   Every specimen is the real view rendered from mock state, so a change to
   lido.css or views.cljc shows here on reload."
  (:require [clojure.string :as str]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [lido.proto.pages :as pages]
            [lido.proto.screens :as screens]
            [replicant.dom :as r]))

(defonce app (atom {:route nil :widths :both :states {}}))

(defn- route [] (let [hash (subs (or (.-hash js/location) "") 1)] (if (seq hash) hash (:id (first pages/pages)))))

(def private-view
  ;; Views the page keeps private; the prototypes still show them.
  {:thinking #'isaac.lido.ui.views/thinking
   :home #'isaac.lido.ui.views/home})

(defn- conversation [& children]
  [:div.lido [:main.conversation (into [:div.proto-conversation] children)]])

(defn- render-view [view state height]
  (case view
    :transcript (conversation (views/transcript state))
    :thinking (conversation ((private-view :thinking) state))
    :composer (conversation (views/composer state))
    :home (conversation ((private-view :home) state) (views/composer state))
    :sessions [:div.lido.proto-sidebar (views/session-list state)]
    :sign-in [:div.lido (views/sign-in state)]
    :page [:div.proto-frame {:style {:height (str (or height 640) "px")}} (views/page state [])]))

(defn- specimen [page index {:keys [title meta state height space]} widths states]
  (let [id (str (:id page) "/" index)
        state (get states id state)
        sample (fn [width]
                 [:div.proto-sample {:class [(name width) (when (= :page (:view page)) "full")] :data-specimen id
                                     :style (when space {:padding-top (str space "px")})}
                  (render-view (:view page) state height)])]
    [:section.proto-section {:replicant/key id}
     [:h2.proto-section-title title]
     (when meta [:p.proto-section-meta meta])
     [:div.proto-samples
      (when (#{:both :desktop} widths) (sample :desktop))
      ;; The page's layout follows the window, not the frame: whole-page
      ;; sections show phone width on the Screens page (real iframes).
      (when (and (#{:both :phone} widths) (not= :page (:view page))) (sample :phone))]]))

(defn- screens-page [widths]
  [:div
   [:header.proto-page-header [:h1 "Screens"]
    [:p.proto-lede "The whole page in a few states. Each frame is the real page; click around."]]
   (for [{:keys [key title]} screens/all]
     [:section.proto-section {:replicant/key key}
      [:h2.proto-section-title title " " [:a {:href (str "/prototypes/screen.html?s=" key) :target "_blank"} "open"]]
      [:div.proto-samples
       (when (#{:both :desktop} widths)
         [:iframe.proto-screen.desktop {:src (str "/prototypes/screen.html?s=" key) :title (str title ", desktop")}])
       (when (#{:both :phone} widths)
         [:iframe.proto-screen.phone {:src (str "/prototypes/screen.html?s=" key) :title (str title ", phone")}])]])])

(def split-frames
  ;; PROPOSAL: split view (prototypes/split.cljs)
  [["l=4&picker=1" "Choosing a layout" "The grid button sits with + and search. Layouts: 1, 2, 3, 4 or 6 (at most 3 columns and 2 rows)."]
   ["l=6&empty=2" "Six, with only four sessions open" "New slots fill with your most recent sessions that aren't on screen. When those run out, a slot offers recent sessions and New session. The focused slot (outlined) is where a sidebar click lands."]
   ["l=1" "One session" "Today's page: the title floats top left; × shows on hover."]
   ["l=2" "Two" nil] ["l=3" "Three" nil] ["l=4" "Four" nil]
   ["l=6" "Six" "At six, panes go compact: smaller text and padding."]
   ["l=6&rail=1" "Six, sidebar collapsed" "The sidebar folds to a rail: show, new session, search, layout, and account at the foot."]])

(defn- split-page []
  [:div
   [:header.proto-page-header [:h1 "Split view (proposal)"]
    [:p.proto-lede "Several sessions on screen at once. Panes are Lido's real transcript and composer; the pane header, layout menu and sidebar rail are sketches. Open a frame to see it full size."]]
   (for [[q title meta] split-frames]
     [:section.proto-section {:replicant/key q}
      [:h2.proto-section-title title " " [:a {:href (str "/prototypes/split.html?" q) :target "_blank"} "open"]]
      (when meta [:p.proto-section-meta meta])
      [:iframe.proto-screen.split {:src (str "/prototypes/split.html?" q) :title title}]])])

(defn- nav [current]
  [:nav.proto-nav
   [:h1.proto-brand "Lido prototypes"]
   (for [group (distinct (map :group pages/pages))
         :let [items (filter #(= group (:group %)) pages/pages)]]
     [:div.proto-group {:replicant/key group}
      [:h2 (:group (first items))]
      [:ul (for [{:keys [id label]} items]
             [:li {:replicant/key id} [:a {:href (str "#" id) :class (when (= id current) "current")} label]])]])
   [:div.proto-group [:h2 "Whole page"]
    [:ul [:li [:a {:href "#screens" :class (when (= "screens" current) "current")} "Screens"]]]]
   [:div.proto-group [:h2 "Proposals"]
    [:ul [:li [:a {:href "#split" :class (when (= "split" current) "current")} "Split view"]]]]])

(defn- view [{:keys [route widths states]}]
  (let [page (some #(when (= route (:id %)) %) pages/pages)]
    [:div.proto
     (nav route)
     [:main.proto-main
      [:div.proto-toolbar
       [:label "Width "
        [:select {:on {:change [[:proto/widths]]}}
         (for [[value label] [[:both "desktop and phone"] [:desktop "desktop"] [:phone "phone"]]]
           [:option {:replicant/key (name value) :value (name value) :selected (= value widths)} label])]]
       [:span "Edit lido.css or views.cljc, then reload. Try a look in prototypes/scratch.css first if you like."]]
      (if page
        [:div
         [:header.proto-page-header [:h1 (:label page)] [:p.proto-lede (:lede page)]]
         (map-indexed (fn [i section] (specimen page i section widths states)) (:sections page))]
        (if (= "split" route) (split-page) (screens-page widths)))]]))

(defn- render! [] (r/render (js/document.getElementById "app") (view @app)))

(defn- section-state [id]
  (let [[page-id index] (str/split id #"/")
        page (some #(when (= page-id (:id %)) %) pages/pages)]
    (get-in @app [:states id] (:state (nth (:sections page) (js/parseInt index))))))

(defn- dispatch! [{:replicant/keys [dom-event]} handler-data]
  (when (= "submit" (some-> dom-event .-type)) (.preventDefault dom-event))
  (let [target (some-> dom-event .-target)
        value (if (= "checkbox" (some-> target .-type)) (.-checked target) (some-> target .-value))]
    (if (= :proto/widths (ffirst handler-data))
      (swap! app assoc :widths (keyword value))
      (when-let [id (some-> target (.closest "[data-specimen]") (.getAttribute "data-specimen"))]
        (doseq [action handler-data]
          (when-not (#{:composer/key :transcript/scrolled} (first action))
            (swap! app assoc-in [:states id] (actions/apply-action (section-state id) action {:value value}))))))))

(r/set-dispatch! dispatch!)
(add-watch app ::render (fn [_ _ _ _] (render!)))
(.addEventListener js/window "hashchange" (fn [] (swap! app assoc :route (route)) (.scrollTo js/window 0 0)))
(swap! app assoc :route (route))
