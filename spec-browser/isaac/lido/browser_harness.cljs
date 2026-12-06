(ns isaac.lido.browser-harness
  "Exercise real page fetches and DOM events before running browser specs."
  (:require [isaac.lido.ui.app :as app]
            [isaac.lido.ui.widgets :as widgets]
            [speclj.run.standard :as runner]))

(defonce loaded-widget-ids (atom nil))
(defonce widget-authorization (atom nil))
(defonce rejected-state (atom nil))
(defonce created-state (atom nil))
(defonce created-request (atom nil))
(defonce loaded-state (atom nil))
(defonce opened-state (atom nil))
(defonce loaded-dom (atom nil))
(defonce opened-dom (atom nil))
(defonce reconnected-count (atom nil))
(defonce reconnected-conversation (atom nil))

(defn console-output []
  (.-textContent (js/document.getElementById "out")))

(defn- run-specs! []
  (runner/arm)
  (let [failures (runner/run-specs :color false :reporters ["documentation"])]
    (println (str "LIDO-BROWSER-SPECS failures=" failures))))

(defn- when-state! [key pred callback]
  (add-watch app/store key
    (fn [_ _ _ state]
      (when (pred state)
        (remove-watch app/store key)
        (callback state)))))

(defn- capture-rejection! []
  (.setItem js/localStorage "isaac.lido/token" "refused")
  (when-state! ::rejected :auth-message
    (fn [state]
      (reset! rejected-state state)
      (run-specs!)))
  (app/mount! (js/document.createElement "div")))

(defn- create-session! [el]
  (.dispatchEvent (.querySelector el ".new-session")
                  (js/Event. "click" #js {:bubbles true}))
  (let [title (.querySelector el "#session-title")]
    (set! (.-value title) "New beacon")
    (.dispatchEvent title (js/Event. "input" #js {:bubbles true})))
  (when-state! ::created #(= "lido-new" (:current %))
    (fn [state]
      (reset! created-state state)
      (-> (js/fetch "/lido/api/observed-session")
          (.then #(.text %))
          (.then (fn [body]
                   (reset! created-request body)
                   (reset! app/store (assoc @app/store :current "lido-beacon"))
                   (app/connect-stream! "phone-secret" 5)
                   (js/setTimeout
                     (fn []
                       (-> (js/fetch "/lido/api/observed-stream")
                           (.then #(.text %))
                           (.then (fn [count]
                                    (reset! reconnected-count (js/parseInt count))
                                    (reset! reconnected-conversation (:messages @app/store))
                                    (capture-rejection!))))) 180))))) )
  (.dispatchEvent (.querySelector el ".new-session-form")
                  (js/Event. "submit" #js {:bubbles true :cancelable true})))

(defn- open-session! [el]
  (.dispatchEvent (.querySelector el ".sessions li")
                  (js/Event. "click" #js {:bubbles true}))
  (when-state! ::opened #(seq (:messages %))
    (fn [state]
      (reset! opened-state state)
      (js/setTimeout
        (fn []
          (reset! opened-dom (.-innerHTML el))
          (create-session! el)) 40))))

(defn start! []
  (widgets/load! "phone-secret" (fn [] nil)
    (fn []
      (reset! loaded-widget-ids (mapv :id (widgets/render-all {})))
      (-> (js/fetch "/lido/api/observed")
          (.then #(.text %))
          (.then (fn [authorization]
                   (reset! widget-authorization authorization)
                   (.setItem js/localStorage "isaac.lido/token" "phone-secret")
                   (let [el (js/document.createElement "div")]
                     (when-state! ::loaded #(seq (:sessions %))
                       (fn [state]
                         (reset! loaded-state state)
                         (js/setTimeout
                           (fn []
                             (reset! loaded-dom (.-innerHTML el))
                             (open-session! el)) 40)))
                     (app/mount! el))))))))
