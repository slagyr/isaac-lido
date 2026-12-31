(ns lido.proto.app
  "The prototypes page: a sidebar of component pages and whole-page screens;
   the chosen page shows each of its sections at desktop and phone width.
   Every specimen is the real view rendered from mock state, so a change to
   lido.css or views.cljc shows here on reload."
  (:require [clojure.string :as str]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [lido.proto.icons :as icons]
            [lido.proto.pages :as pages]
            [lido.proto.screens :as screens]
            [replicant.dom :as r]))

(defonce app (atom {:route nil :widths :both :states {}}))

(defn- route [] (let [hash (subs (or (.-hash js/location) "") 1)] (if (seq hash) hash "new")))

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

(def new-badge [:span.proto-new "new"])

(defn- specimen [page index {:keys [title meta state height space new?]} widths states]
  (let [id (str (:id page) "/" index)
        state (get states id state)
        sample (fn [width]
                 [:div.proto-sample {:class [(name width) (when (= :page (:view page)) "full")] :data-specimen id
                                     :style (when space {:padding-top (str space "px")})}
                  (render-view (:view page) state height)])]
    [:section.proto-section {:replicant/key id}
     [:h2.proto-section-title title (when new? new-badge)]
     (when meta [:p.proto-section-meta meta])
     [:div.proto-samples
      (when (#{:both :desktop} widths) (sample :desktop))
      ;; The page's layout follows the window, not the frame: whole-page
      ;; sections show phone width on the Screens page (real iframes).
      (when (and (#{:both :phone} widths) (not= :page (:view page))) (sample :phone))]]))

(defn- screen-section [{:keys [key title only new?]} widths]
  [:section.proto-section {:replicant/key key}
   [:h2.proto-section-title title (when new? new-badge) " " [:a {:href (str "/prototypes/screen.html?s=" key) :target "_blank"} "open"]]
   [:div.proto-samples
    (for [width [:desktop :phone]
          :when (and (#{:both width} widths) (contains? #{nil width} only))]
      [:iframe.proto-screen {:replicant/key (name width) :class (name width) :src (str "/prototypes/screen.html?s=" key)
                             :title (str title ", " (name width))}])]])

(defn- new-page
  "Everything marked :new?, in one walk: the parts first, then the whole page in each layout."
  [widths states]
  (let [parts (for [page pages/pages [index section] (map-indexed vector (:sections page)) :when (:new? section)]
                [page index section])
        ;; The sidebar tells the story; the rest follows from it.
        parts (sort-by (fn [[page]] (if (= "sidebar" (:id page)) 0 1)) parts)
        screens (filter :new? screens/all)]
    [:div
     [:header.proto-page-header [:h1 "What's new"]
      [:p.proto-lede "Which sessions are busy, and which wait for you. Scroll down: first each new part, then the whole page in each layout. Everything can be clicked, and nothing is sent anywhere."]]
     [:ol.proto-trail
      (for [[page _ section] parts] [:li {:replicant/key (:title section)} (:title section) " (" [:a {:href (str "#" (:id page))} (:label page)] ")"])
      (for [{:keys [key title]} screens] [:li {:replicant/key key} title " (" [:a {:href "#screens"} "Screens"] ")"])]
     (for [[page index section] parts] (specimen page index section widths states))
     (for [screen screens] (screen-section screen widths))]))

(defn- screens-page [widths]
  [:div
   [:header.proto-page-header [:h1 "Screens"]
    [:p.proto-lede "The whole page in a few states. Each frame is the real page; click around."]]
   (for [screen screens/all] (screen-section screen widths))])

(defn- nav [current]
  [:nav.proto-nav
   [:h1.proto-brand "Lido prototypes"]
   [:div.proto-group [:ul [:li [:a {:href "#new" :class (when (= "new" current) "current")} "What's new"]]]]
   (for [group (distinct (map :group pages/pages))
         :let [items (filter #(= group (:group %)) pages/pages)]]
     [:div.proto-group {:replicant/key group}
      [:h2 (:group (first items))]
      [:ul (for [{:keys [id label sections]} items]
             [:li {:replicant/key id} [:a {:href (str "#" id) :class (when (= id current) "current")} label (when (some :new? sections) new-badge)]])]])
   [:div.proto-group [:h2 "Whole page"]
    [:ul [:li [:a {:href "#screens" :class (when (= "screens" current) "current")} "Screens" (when (some :new? screens/all) new-badge)]]]]
   [:div.proto-group [:h2 "Library"]
    [:ul [:li [:a {:href "#icons" :class (when (= "icons" current) "current")} "Icons"]]]]])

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
        (case route "new" (new-page widths states) "icons" (icons/page) (screens-page widths)))]]))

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
