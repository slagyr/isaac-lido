(ns lido.proto.screen
  "Renders one whole-page screen (?s=<key>) with Lido's real views. Clicks
   apply the page's real actions to a local store; nothing goes over the
   network."
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [lido.proto.screens :as screens]
            [replicant.dom :as r]))

(def store (atom nil))

(defn- screen-key []
  (or (.get (js/URLSearchParams. (.-search js/location)) "s") (:key (first screens/all))))

(defn- dispatch! [{:replicant/keys [dom-event]} handler-data]
  (when (= "submit" (some-> dom-event .-type)) (.preventDefault dom-event))
  (let [target (some-> dom-event .-target)
        event {:value (if (= "checkbox" (some-> target .-type)) (.-checked target) (some-> target .-value))}]
    (doseq [action handler-data]
      (when-not (#{:composer/key :transcript/scrolled} (first action))
        (when (and dom-event (= :session/open (first action)) (= "click" (.-type dom-event))
                   (not (or (.-metaKey dom-event) (.-ctrlKey dom-event) (.-shiftKey dom-event)
                            (.-altKey dom-event) (not= 0 (or (.-button dom-event) 0)))))
          (.preventDefault dom-event))
        (swap! store actions/apply-action action event)
        (when (#{:session/open :session/new} (first action))
          (.pushState js/history nil ""
                      (if (= :session/open (first action))
                        (views/session-url (second action))
                        (if-let [crew (second action)]
                          (str "/lido/crews/" (js/encodeURIComponent crew) "/new") "/lido"))))))))

(let [el (js/document.getElementById "app")
      screen (or (some #(when (= (screen-key) (:key %)) %) screens/all) (first screens/all))]
  (set! (.-title js/document) (:title screen))
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (r/render el (views/page state []))))
  (reset! store (:state screen)))
