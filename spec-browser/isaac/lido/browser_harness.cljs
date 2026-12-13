(ns isaac.lido.browser-harness
  "Exercise real page fetches and DOM events before running browser specs."
  (:require [isaac.lido.ui.app :as app]
            [isaac.lido.ui.widgets :as widgets]
            [speclj.run.standard :as runner]))

(defonce history-query (atom nil))
(defonce history-state (atom nil))
(defonce history-offset (atom nil))
(defonce history-restored-offset (atom nil))
(defonce history-start-label (atom nil))
(defonce loaded-widget-ids (atom nil))
(defonce widget-authorization (atom nil))
(defonce rejected-state (atom nil))
(defonce fetched-sign-in-methods (atom nil))
(defonce created-state (atom nil))
(defonce created-url (atom nil))
(defonce created-request (atom nil))
(defonce created-message (atom nil))
(defonce loaded-state (atom nil))
(defonce opened-state (atom nil))
(defonce loaded-dom (atom nil))
(defonce opened-dom (atom nil))
(defonce opened-bottom (atom nil))
(defonce reconnected-count (atom nil))
(defonce reconnected-conversation (atom nil))
(defonce search-state (atom nil))
(defonce cleared-state (atom nil))
(defonce search-opened-state (atom nil))
(defonce send-failed-state (atom nil))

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

(declare capture-rejection!)

(defn- leave-stream! []
  (swap! app/stream-generation inc)
  (when-let [retry @app/stream-retry] (js/clearTimeout retry))
  (reset! app/stream-retry nil)
  (when-let [reader @app/stream-reader] (.cancel reader))
  (reset! app/stream-reader nil))

(defn- capture-history! []
  (leave-stream!)
  (let [el (js/document.createElement "div")]
    (set! (.. el -style -height) "300px")
    (set! (.. el -style -width) "600px")
    (.appendChild (.-body js/document) el)
    (reset! app/store (assoc @app/store :current "lido-beacon" :messages
                             (vec (repeat 50 {:role :user :text "Recent beacon report"}))
                             :session/before 30))
    (app/mount-transcript! el)
    (let [transcript (.querySelector el ".transcript")]
      (set! (.. transcript -style -height) "180px")
      (set! (.. transcript -style -overflowY) "auto")
      (set! (.-scrollTop transcript) 100)
      (reset! history-offset (.-scrollTop transcript))
      (let [height (.-scrollHeight transcript)]
        (when-state! ::history #(and (nil? (:session/before %)) (= "Older beacon report" (get-in % [:messages 0 :text])))
          (fn [state]
            (reset! history-query "before=30")
            (reset! history-state state)
            (js/setTimeout
              (fn []
                (reset! history-restored-offset (- (.-scrollTop transcript) (- (.-scrollHeight transcript) height)))
                (reset! history-start-label (some-> (.querySelector el ".session-start") .-textContent))
                (.remove el)
                (capture-rejection!)) 0)))
        (.dispatchEvent transcript (js/Event. "scroll" #js {:bubbles false}))))))

(defn- capture-send-failure!
  "Send to a server that is restarting: the request fails."
  []
  (leave-stream!)
  (swap! app/store assoc :token "phone-secret" :auth-message nil :current "lido-restarting"
         :draft "Status?" :messages [] :busy? false)
  (when-state! ::send-failed #(and (not (:busy? %)) (= "Status?" (:draft %)) (:flash %))
    (fn [state]
      (reset! send-failed-state state)
      (run-specs!)))
  (app/dispatch! {} [[:message/send]])
  ;; Never hang the run: after two seconds report whatever state the page reached.
  (js/setTimeout (fn [] (when-not @send-failed-state
                          (remove-watch app/store ::send-failed)
                          (reset! send-failed-state (assoc @app/store :timed-out true))
                          (run-specs!))) 2000))

(defn- capture-rejection! []
  (leave-stream!)
  (.setItem js/localStorage "isaac.lido/token" "refused")
  (when-state! ::rejected :auth-message
    (fn [state]
      (reset! rejected-state state)
      (capture-send-failure!)))
  (app/mount! (js/document.createElement "div")))

(defn- create-session! [el]
  (leave-stream!)
  (.dispatchEvent (.querySelector el ".new-session")
                  (js/Event. "click" #js {:bubbles true}))
  (when-state! ::created #(= "lido-new" (:current %))
    (fn [state]
      (reset! created-state state)
      (js/setTimeout #(reset! created-url (.-pathname js/location)) 0)
      (-> (js/fetch "/lido/api/observed-session")
          (.then #(.text %))
          (.then (fn [body]
                   (reset! created-request body)
                   (-> (js/fetch "/lido/api/observed-message")
                       (.then #(.text %))
                       (.then (fn [message]
                                (reset! created-message message)
                                (reset! app/store (assoc @app/store :current "lido-beacon"))
                                (app/connect-stream! "phone-secret" 5)
                                (js/setTimeout
                                  (fn []
                                    (-> (js/fetch "/lido/api/observed-stream")
                                        (.then #(.text %))
                                        (.then (fn [count]
                                                 (reset! reconnected-count (js/parseInt count))
                                                 (reset! reconnected-conversation (:messages @app/store))
                                                 (capture-history!))))) 180)))))))))
  (reset! app/store (assoc @app/store :new-crew "atticus"))
  (.dispatchEvent (.querySelector el ".starters button:last-child") (js/Event. "click" #js {:bubbles true})))

(declare open-session!)

(defn- search-sessions! [el]
  (.click (.querySelector el ".search-button"))
  (let [search (.querySelector el ".session-search")]
    (set! (.-value search) "harbor")
    (.dispatchEvent search (js/Event. "input" #js {:bubbles true})))
  (when-state! ::searched #(= "harbor" (get-in % [:sessions 0 :id]))
    (fn [state]
      (reset! search-state state)
      (let [search (.querySelector el ".session-search")]
        (set! (.-value search) "")
        (.dispatchEvent search (js/Event. "input" #js {:bubbles true})))
      (when-state! ::cleared #(= "lido-beacon" (get-in % [:sessions 0 :id]))
        (fn [state]
          (reset! cleared-state state)
          (let [search (.querySelector el ".session-search")]
            (set! (.-value search) "harbor")
            (.dispatchEvent search (js/Event. "input" #js {:bubbles true})))
          (when-state! ::search-again #(= "harbor" (get-in % [:sessions 0 :id]))
            (fn [_]
              (.dispatchEvent (.querySelector el ".search-results a") (js/Event. "click" #js {:bubbles true}))
              (when-state! ::search-opened #(and (= "harbor" (:current %))
                                                (= "harbor" (get-in % [:sessions 0 :id])))
                (fn [state]
                  (reset! search-opened-state state)
                  (.click (.querySelector el ".search-button"))
                  (let [search (.querySelector el ".session-search")]
                    (set! (.-value search) "")
                    (.dispatchEvent search (js/Event. "input" #js {:bubbles true})))
                  (create-session! el))))))))))

(defn- open-session! [el]
  (leave-stream!)
  (.click (.querySelector el ".crew-head"))
  (when-state! ::crew-loaded #(seq (get-in % [:crew-sessions "cordelia" :sessions]))
    (fn [_] (.dispatchEvent (.querySelector el ".crew-sessions a")
                  (js/Event. "click" #js {:bubbles true}))))
  (when-state! ::opened #(seq (:messages %))
    (fn [state]
      (reset! opened-state state)
      (js/setTimeout
        (fn []
          (reset! opened-dom (.-innerHTML el))
          (let [transcript (.querySelector el ".transcript")]
            (reset! opened-bottom (= (.-scrollTop transcript)
                                     (- (.-scrollHeight transcript) (.-clientHeight transcript)))))
          (search-sessions! el)) 40))))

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
                     (when-state! ::sign-in-methods #(< 1 (count (:sign-in-methods %)))
                       (fn [state] (reset! fetched-sign-in-methods (:sign-in-methods state))))
                     (when-state! ::loaded #(and (seq (:crews %)) (seq (:sessions %)))
                       (fn [state]
                         (reset! loaded-state state)
                         (js/setTimeout
                           (fn []
                             (reset! loaded-dom (.-innerHTML el))
                             (open-session! el)) 40)))
                     (app/mount! el))))))))
