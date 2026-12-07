(ns isaac.lido.ui.app
  "Browser entry point: one state atom, one dispatch function, re-render on
   every change. Mounts itself when the page has an #app element."
  (:require [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]))

(defonce store (atom actions/initial-state))

(def TOKEN-KEY "isaac.lido/token")
(def CREW-KEY "isaac.lido/crew")
(def TOOL-DISPLAY-KEY "isaac.lido/tool-display")

(defn- stored-tool-display []
  (try (let [value (.getItem js/localStorage TOOL-DISPLAY-KEY)]
         (if (#{"hidden" "collapsed" "expanded"} value) (keyword value) :collapsed))
       (catch :default _ :collapsed)))

(defn- stored-crew []
  (try (.getItem js/localStorage CREW-KEY) (catch :default _ nil)))

(defn- persist-crew! [crew]
  (try (.setItem js/localStorage CREW-KEY crew) (catch :default _ nil)))

(declare mounted-el)

(defn- focus-composer! []
  (when-let [textarea (some-> @mounted-el (.querySelector ".composer textarea"))]
    (js/setTimeout #(.focus textarea) 0)))

(defn- stored-token []
  (try (.getItem js/localStorage TOKEN-KEY)
       (catch :default _ nil)))

(defn- persist-token! [token]
  (try (if (seq token)
         (.setItem js/localStorage TOKEN-KEY token)
         (.removeItem js/localStorage TOKEN-KEY))
       (catch :default _ nil)))

(defonce mounted-el (atom nil))
(declare render! dispatch!)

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

(defonce search-timer (atom nil))
(defonce search-generation (atom 0))

(defn load-session-list! [token]
  (let [query (:search @store)
        generation (swap! search-generation inc)
        path (str "/lido/api/sessions" (when (seq query) (str "?q=" (js/encodeURIComponent query))))]
    (api! token path {}
          #(when (= generation @search-generation)
             (swap! store actions/apply-action [:sessions/loaded] {:value (:sessions %)})))))

(defn load-sessions! [token]
  (load-session-list! token)
  (api! token "/lido/api/settings" {} #(swap! store actions/apply-action [:settings/loaded] {:value %}))
  (api! token "/lido/api/crews" {} #(swap! store actions/apply-action [:crews/loaded] {:value %})))

(defonce session-generation (atom 0))
(defonce history-request (atom false))

(defn- open-session! [token id]
  (swap! session-generation inc)
  (reset! history-request false)
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id)) {}
        #(when (= id (:current @store))
           (swap! store actions/apply-action [:session/loaded] {:value %})
           (load-session-list! token)
           (focus-composer!))))

(declare send-message!)

(defn- create-session! [token crew text]
  (api! token "/lido/api/sessions"
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:crew crew}))}
        (fn [session]
          (swap! store actions/apply-action [:session/created] {:value session})
          (if text
            (do (swap! store update :messages conj {:role :user :text text})
                (send-message! token (:id session) text))
            (open-session! token (:id session)))
          (focus-composer!))))

(defn- send-message! [token id text]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/messages")
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:text text}))}
        (fn [_] nil)))

(defonce stream-generation (atom 0))
(defonce stream-retry (atom nil))
(defonce stream-reader (atom nil))

(defn- reload-current! []
  (when (and (:token @store) (:current @store))
    (open-session! (:token @store) (:current @store))))

(defn stream-event! [event]
  (let [before @store]
    (swap! store actions/apply-action [:stream/event] {:value event})
    (when (and (= "turn-end" (:type event)) (= (:session event) (:current before))
               (not (:started? before)))
      (reload-current!))
    (when (and (= "turn-end" (:type event)) (= (:session event) (:current before)))
      (swap! store assoc :started? false)
      (load-session-list! (:token @store)))))

(defn- read-stream! [reader generation pending]
  (when (= generation @stream-generation)
    (-> (.read reader)
        (.then (fn [part]
                 (if (.-done part)
                   (throw (js/Error. "stream closed"))
                   (let [text (str pending (.decode (js/TextDecoder.) (.-value part)))
                         lines (.split text "\n")]
                     (doseq [line (butlast (array-seq lines))]
                       (when (seq line) (stream-event! (js->clj (js/JSON.parse line) :keywordize-keys true))))
                     (read-stream! reader generation (last (array-seq lines))))))))))

(defn connect-stream! [token delay-ms]
  (let [generation (swap! stream-generation inc)]
    (-> (js/fetch "/lido/api/events" (clj->js {:headers {"Authorization" (str "Bearer " token)}}))
        (.then (fn [response]
                 (when-not (.-ok response) (throw (js/Error. (str "stream HTTP " (.-status response)))))
                 (reset! stream-reader (.getReader (.-body response)))
                 (read-stream! @stream-reader generation "")))
        (.catch (fn [error]
                  (when (= generation @stream-generation)
                    (js/console.warn (str "Lido stream dropped: " error))
                    (reload-current!)
                    (reset! stream-retry (js/setTimeout #(connect-stream! token (min 30000 (* 2 delay-ms))) delay-ms))))))))

(defn- transcript-el [el]
  (some-> el (.querySelector ".transcript")))

(defn- distance-from-bottom [transcript]
  (max 0 (- (.-scrollHeight transcript) (.-clientHeight transcript) (.-scrollTop transcript))))

(defn- scroll-bottom! [el]
  (when-let [transcript (transcript-el el)]
    (set! (.-scrollTop transcript) (.-scrollHeight transcript))))

(defn- load-history! [transcript]
  (let [{:session/keys [before history-loading?] :keys [token current]} @store]
    (when (and current token before (not history-loading?) (not @history-request))
      (reset! history-request true)
      (swap! store actions/apply-action [:session/history-loading] {})
      (let [generation @session-generation
            height (.-scrollHeight transcript)
            offset (.-scrollTop transcript)]
        (api! token (str "/lido/api/sessions/" (js/encodeURIComponent current) "?before=" before) {}
              (fn [page]
                (when (and (= generation @session-generation) (= current (:current @store)))
                  (swap! store actions/apply-action [:session/history-loaded] {:value page})
                  (set! (.-scrollTop transcript) (+ offset (- (.-scrollHeight transcript) height))))
                (reset! history-request false)))))))

(defn- resize-composer! [el]
  (when-let [textarea (.querySelector el ".composer textarea")]
    (set! (.. textarea -style -height) "auto")
    (set! (.. textarea -style -height) (str (min (.-scrollHeight textarea)
                                                 (* 0.4 (.-innerHeight js/window))) "px"))
    (set! (.. textarea -style -overflowY)
          (if (> (.-scrollHeight textarea) (.-clientHeight textarea)) "auto" "hidden"))))

(defn render! [el state]
  (r/render el (views/page state (widgets/render-all state)))
  (resize-composer! el)
  (when (and (:transcript/pinned? state) (transcript-el el))
    (scroll-bottom! el))
  (when-let [title (js/document.querySelector "title")]
    (set! (.-textContent title) (str (when (:busy? state) "● ") (get-in state [:text :title] "Lido")))))

(defn mount-transcript! [el]
  "Mount an already-loaded page with its normal store watch, without network or timers."
  (reset! mounted-el el)
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state] (render! el state)))
  (render! el @store))

(defn dispatch!
  "Replicant's single event handler: every action vector in `handler-data`
   is applied to the store, with the event target's value when it has one."
  [{:replicant/keys [dom-event]} handler-data]
  (when (= "submit" (some-> dom-event .-type))
    (.preventDefault dom-event))
  (let [action-name (ffirst handler-data)
        key (some-> dom-event .-key)
        shift? (some-> dom-event .-shiftKey)
        composer-key? (= :composer/key action-name)
        event {:value (cond
                        (= :transcript/scrolled action-name) (distance-from-bottom (.-target dom-event))
                        (= "checkbox" (some-> dom-event .-target .-type)) (some-> dom-event .-target .-checked)
                        :else (some-> dom-event .-target .-value))}]
    (when composer-key?
      (cond
        (and (= key "Enter") (not shift?)) (do (.preventDefault dom-event)
                                                  (dispatch! {} [[:message/send]]))
        (and (= key "ArrowUp") (empty? (:draft @store)))
        (do (.preventDefault dom-event) (dispatch! {} [[:draft/recall]]))))
    (when-not composer-key?
    (doseq [action handler-data]
      (let [before @store
            after (swap! store actions/apply-action action event)]
        (when (and (#{:message/send :transcript/jump-to-bottom :session/open :session/loaded :session/created} (first action))
                   (:transcript/pinned? after))
          (scroll-bottom! @mounted-el))
        (when (not= (:token before) (:token after))
          (persist-token! (:token after)))
        (when (and (= :transcript/scrolled (first action))
                   (<= (.-scrollTop (.-target dom-event)) 200))
          (load-history! (.-target dom-event)))
        (when (and (= :message/send (first action)) (not= before after) (:token after))
          (if (:current before)
            (send-message! (:token after) (:current before) (:draft before))
            (create-session! (:token after) (:new-crew before) (:draft before)))
          (focus-composer!))
        (when (= :tool-display/set (first action))
          (try (.setItem js/localStorage TOOL-DISPLAY-KEY (name (:tool-display after)))
               (catch :default _ nil)))
        (when (= :starter/send (first action))
          (swap! store assoc :draft (second action))
          (dispatch! {} [[:message/send]]))
        (when (and (= :crew/pick (first action)) (not= false (:remember? before)))
          (persist-crew! (:new-crew after)))
        (when (= :crew/remember (first action))
          (if (:remember? after)
            (persist-crew! (:new-crew after))
            (try (.removeItem js/localStorage CREW-KEY) (catch :default _ nil))))
        (when (and (nil? (:token before)) (:token after))
          (connect-stream! (:token after) 1000))
        (when (and (:token before) (nil? (:token after)))
          (swap! stream-generation inc)
          (when @stream-retry (js/clearTimeout @stream-retry))
          (when @stream-reader (.cancel @stream-reader)))
        (when (and (= :session/open (first action)) (:token after))
          (open-session! (:token after) (second action)))
        (when (= :session/open (first action)) (focus-composer!))
        (when (= :session/close (first action)) (focus-composer!))
        (when (= :search/set (first action))
          (when @search-timer (js/clearTimeout @search-timer))
          (swap! search-generation inc)
          (when (:token after)
            (if (seq (:search after))
              (reset! search-timer (js/setTimeout #(load-session-list! (:token after)) 250))
              (load-session-list! (:token after)))))
        (when (and (nil? (:token before)) (:token after))
          (load-widgets! (:token after))
          (load-sessions! (:token after))))))))

(defn mount! [el]
  (reset! mounted-el el)
  (reset! store (assoc actions/initial-state :token (stored-token) :new-crew (stored-crew)
                       :hour (.getHours (js/Date.)) :tool-display (stored-tool-display)))
  (mount-transcript! el)  (focus-composer!)
  (js/setInterval (fn [] (swap! store actions/apply-action [:time/tick] {:value (.getTime (js/Date.))})) 1000)
  (.addEventListener js/document "visibilitychange"
                     (fn [] (when (= "visible" (.-visibilityState js/document)) (reload-current!))))
  (.addEventListener js/window "focus" (fn [] (reload-current!)))
  (when (:token @store)
    (connect-stream! (:token @store) 1000)
    (load-widgets! (:token @store))
    (load-sessions! (:token @store))))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
