(ns lido.gallery.sample
  "Renders one sample (?s=<key>) with Lido's real views. Clicks apply the
   page's real actions to a local store; nothing goes over the network."
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [lido.gallery.samples :as samples]
            [replicant.dom :as r]))

(def store (atom nil))

(defn- sample-key []
  (or (.get (js/URLSearchParams. (.-search js/location)) "s") (:key (first samples/all))))

(defn- dispatch! [{:replicant/keys [dom-event]} handler-data]
  (when (= "submit" (some-> dom-event .-type)) (.preventDefault dom-event))
  (let [target (some-> dom-event .-target)
        event {:value (if (= "checkbox" (some-> target .-type)) (.-checked target) (some-> target .-value))}]
    (doseq [action handler-data]
      (when-not (#{:composer/key :transcript/scrolled} (first action))
        (swap! store actions/apply-action action event)))))

(let [el (js/document.getElementById "app")
      sample (or (some #(when (= (sample-key) (:key %)) %) samples/all) (first samples/all))]
  (set! (.-title js/document) (:title sample))
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (r/render el (views/page state []))))
  (reset! store (samples/state sample)))
