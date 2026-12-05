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

(defn load-chats! [token]
  (api! token "/lido/api/chats" {} #(swap! store actions/apply-action [:chats/loaded] {:value (:chats %)}))
  (api! token "/lido/api/crews" {} #(swap! store actions/apply-action [:crews/loaded] {:value %})))

(defn- open-chat! [token id]
  (api! token (str "/lido/api/chats/" (js/encodeURIComponent id)) {}
        #(when (= id (:current @store))
           (swap! store actions/apply-action [:chat/loaded] {:value %}))))

(defn- create-chat! [token title crew]
  (api! token "/lido/api/chats"
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:title title :crew crew}))}
        (fn [chat]
          (swap! store actions/apply-action [:chat/created] {:value chat})
          (open-chat! token (:id chat)))))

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
        (when (and (= :chat/open (first action)) (:token after))
          (open-chat! (:token after) (second action)))
        (when (and (= :new-chat/submit (first action)) (:token after)
                   (seq (:new-title before)) (seq (:new-crew before)))
          (create-chat! (:token after) (:new-title before) (:new-crew before)))
        (when (and (nil? (:token before)) (:token after))
          (load-widgets! (:token after))
          (load-chats! (:token after)))))))

(defn mount! [el]
  (reset! mounted-el el)
  (reset! store (assoc actions/initial-state :token (stored-token)))
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (render! el state)))
  (render! el @store)
  (when (:token @store)
    (load-widgets! (:token @store))
    (load-chats! (:token @store))))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
