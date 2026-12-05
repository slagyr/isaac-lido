(ns isaac.lido.ui.app
  "Browser entry point: one state atom, one dispatch function, re-render on
   every change. Mounts itself when the page has an #app element."
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]))

(defonce store (atom actions/initial-state))

(defn render! [el state]
  (r/render el (views/page state (widgets/render-all state))))

(defn dispatch!
  "Replicant's single event handler: every action vector in `handler-data`
   is applied to the store, with the event target's value when it has one."
  [{:replicant/keys [dom-event]} handler-data]
  (when (= "submit" (some-> dom-event .-type))
    (.preventDefault dom-event))
  (let [event {:value (some-> dom-event .-target .-value)}]
    (doseq [action handler-data]
      (swap! store actions/apply-action action event))))

(defn mount! [el]
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (render! el state)))
  (render! el @store)
  (widgets/load! #(render! el @store)))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
