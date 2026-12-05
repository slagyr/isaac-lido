(ns isaac.lido.ui.app
  "Browser entry point: one state atom, one dispatch function, re-render on
   every change. Mounts itself when the page has an #app element."
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]))

(defonce store (atom actions/initial-state))

(def TOKEN-KEY "isaac.lido/token")

(defn- stored-token []
  (try (.getItem js/localStorage TOKEN-KEY)
       (catch :default _ nil)))

(defn- persist-token! [token]
  (try (if (seq token)
         (.setItem js/localStorage TOKEN-KEY token)
         (.removeItem js/localStorage TOKEN-KEY))
       (catch :default _ nil)))

(defonce mounted-el (atom nil))
(declare render!)

(defn- load-widgets! [token]
  (widgets/load! token
                 #(do (swap! store actions/apply-action [:auth/rejected] {})
                      (persist-token! nil))
                 #(when-let [el @mounted-el] (render! el @store))))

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
      (let [before @store
            after (swap! store actions/apply-action action event)]
        (when (not= (:token before) (:token after))
          (persist-token! (:token after)))
        (when (and (nil? (:token before)) (:token after))
          (load-widgets! (:token after)))))))

(defn mount! [el]
  (reset! mounted-el el)
  (reset! store (assoc actions/initial-state :token (stored-token)))
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (render! el state)))
  (render! el @store)
  (when (:token @store)
    (load-widgets! (:token @store))))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
