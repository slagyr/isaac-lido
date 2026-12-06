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

(defn- api! [token path options done]
  (let [headers (merge {"Authorization" (str "Bearer " token)} (:headers options))]
    (-> (js/fetch path (clj->js (assoc options :headers headers)))
        (.then (fn [response]
                 (if (#{401 403} (.-status response))
                   (do (swap! store actions/apply-action [:auth/rejected] {})
                       (persist-token! nil)
                       nil)
                   (if (.-ok response) (.json response)
                       (throw (js/Error. (str "HTTP " (.-status response) " for " path)))))))
        (.then #(when % (done (js->clj % :keywordize-keys true))))
        (.catch #(js/console.error (str "Lido request failed: " %))))))

(defn load-sessions! [token]
  (api! token "/lido/api/sessions" {} #(swap! store actions/apply-action [:sessions/loaded] {:value (:sessions %)}))
  (api! token "/lido/api/crews" {} #(swap! store actions/apply-action [:crews/loaded] {:value %})))

(defn- open-session! [token id]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id)) {}
        #(when (= id (:current @store))
           (swap! store actions/apply-action [:session/loaded] {:value %}))))

(defn- create-session! [token title crew]
  (api! token "/lido/api/sessions"
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:title title :crew crew}))}
        (fn [session]
          (swap! store actions/apply-action [:session/created] {:value session})
          (open-session! token (:id session)))))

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
        (when (and (= :session/open (first action)) (:token after))
          (open-session! (:token after) (second action)))
        (when (and (= :new-session/submit (first action)) (:token after)
                   (seq (:new-title before)) (seq (:new-crew before)))
          (create-session! (:token after) (:new-title before) (:new-crew before)))
        (when (and (nil? (:token before)) (:token after))
          (load-widgets! (:token after))
          (load-sessions! (:token after)))))))

(defn mount! [el]
  (reset! mounted-el el)
  (reset! store (assoc actions/initial-state :token (stored-token)))
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (render! el state)))
  (render! el @store)
  (when (:token @store)
    (load-widgets! (:token @store))
    (load-sessions! (:token @store))))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
