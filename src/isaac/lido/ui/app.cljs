(ns isaac.lido.ui.app
  "Browser entry point: one state atom, one dispatch function, re-render on
   every change. Mounts itself when the page has an #app element."
  (:require [clojure.string :as str]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]
            [isaac.lido.ui.widgets :as widgets]
            [replicant.dom :as r]))

(defonce store (atom actions/initial-state))
(defonce applied-colors (atom []))

(def TOKEN-KEY "isaac.lido/token")
(def CREW-KEY "isaac.lido/crew")
(def SIDEBAR-KEY "isaac.lido/sidebar-collapsed")
(def SIDEBAR-WIDTH-KEY "isaac.lido/sidebar-width")
(def DRAFTS-KEY "isaac.lido.drafts")

(def SETTINGS-COOKIE "lido_settings")

(defn- cookie-settings []
  (try
    (when-let [encoded (some->> (str/split (.-cookie js/document) #";\s*")
                           (some #(when (str/starts-with? % (str SETTINGS-COOKIE "="))
                                    (subs % (inc (count SETTINGS-COOKIE))))))]
      (js->clj (js/JSON.parse (js/decodeURIComponent encoded)) :keywordize-keys true))
    (catch :default _ nil)))

(defn- persist-settings! [state]
  (let [settings (cond-> {:crew (:preferred-crew state)} (:theme state) (assoc :theme (:theme state)))]
    (set! (.-cookie js/document)
          (str SETTINGS-COOKIE "=" (js/encodeURIComponent (js/JSON.stringify (clj->js settings)))
               "; Path=/lido; Max-Age=31536000; SameSite=Lax"
               (when (= "https:" (.-protocol js/location)) "; Secure")))))

(defn- stored-settings []
  (let [cookie (cookie-settings)
        legacy (when-not cookie
                 (try (.getItem js/localStorage CREW-KEY) (catch :default _ nil)))
        crew (or (:crew cookie) legacy)]
    (when legacy (persist-settings! {:preferred-crew legacy}))
    (try (.removeItem js/localStorage CREW-KEY) (catch :default _ nil))
    (cond-> {:preferred-crew crew :new-crew crew}
      (#{"light" "dark"} (:theme cookie)) (assoc :theme (:theme cookie)))))

(declare mounted-el)

(defn in-focused-pane
  "The first element matching `selector` in the focused pane of a split view, else on the page."
  [selector]
  (when-let [el @mounted-el]
    (or (.querySelector el (str ".split-grid > .pane.focused " selector))
        (.querySelector el selector))))

(defn- focus-composer! []
  ;; After a render, so a pane that just became focused has its class.
  (js/setTimeout #(some-> (in-focused-pane ".composer textarea") (.focus)) 0))

(defn- stored-sidebar []
  (try (= "true" (.getItem js/localStorage SIDEBAR-KEY)) (catch :default _ false)))

(defn- stored-sidebar-width []
  (try (some-> (.getItem js/localStorage SIDEBAR-WIDTH-KEY) js/parseInt (#(when-not (js/isNaN %) %)))
       (catch :default _ nil)))

(defn- start-sidebar-resize!
  "Drag the sidebar's edge: follow the pointer until it's released, then remember the width."
  [dom-event]
  (.preventDefault dom-event)
  (let [sidebar (some-> (.-target dom-event) (.closest ".sessions"))
        start-x (.-clientX dom-event)
        start-width (or (:sidebar-width @store) (some-> sidebar .getBoundingClientRect .-width) 240)
        body (.-classList (.-body js/document))
        on-move (fn [e] (swap! store actions/apply-action [:sidebar/width (+ start-width (- (.-clientX e) start-x))] {}))
        on-up (atom nil)]
    (.add body "resizing-sidebar")
    (reset! on-up (fn [_]
                    (.removeEventListener js/window "pointermove" on-move)
                    (.removeEventListener js/window "pointerup" @on-up)
                    (.remove body "resizing-sidebar")
                    (try (when-let [w (:sidebar-width @store)] (.setItem js/localStorage SIDEBAR-WIDTH-KEY (str w)))
                         (catch :default _ nil))))
    (.addEventListener js/window "pointermove" on-move)
    (.addEventListener js/window "pointerup" @on-up)))

(defn reload-page! [] (.reload js/location))

(defn- refresh-page!
  "Loads Lido's current code, keeping what is written and not sent: in this tab only, until the page is back."
  []
  (try (.setItem js/sessionStorage DRAFTS-KEY (js/JSON.stringify (clj->js (actions/drafts @store))))
       (catch :default _ nil))
  (reload-page!))

(defn- restore-drafts! []
  (try (when-let [saved (.getItem js/sessionStorage DRAFTS-KEY)]
         (.removeItem js/sessionStorage DRAFTS-KEY)
         (swap! store actions/apply-action [:drafts/restore]
                {:value (js->clj (js/JSON.parse saved) :keywordize-keys true)}))
       (catch :default _ nil)))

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

(defn request-json [url options] (js/fetch url options))

(defn- api!
  "Fetch `path` with the token and hand the JSON body to `done`. A failure goes to the console,
   and to `(:on-error options)` when the caller needs to know."
  [token path options done & [not-found]]
  (let [headers (merge {"Authorization" (str "Bearer " token)} (:headers options))
        on-error (:on-error options)]
    (-> (request-json path (clj->js (-> options (dissoc :on-error) (assoc :headers headers))))
        (.then (fn [response]
                 (if (#{401 403} (.-status response))
                   (do (swap! store actions/apply-action [:auth/rejected] {})
                       (persist-token! nil)
                       nil)
                   (if (.-ok response) (.json response)
                       (if (and (= 404 (.-status response)) not-found)
                         (js/Promise.resolve #js {:not-found true})
                         (throw (js/Error. (str "HTTP " (.-status response) " for " path))))))))
        (.then #(when % (done (js->clj % :keywordize-keys true))))
        (.catch (fn [error]
                  (js/console.error (str "Lido request failed: " error))
                  (when on-error (on-error error)))))))

(defn- load-sign-in-methods! []
  (-> (js/fetch "/lido/sign-in")
      (.then (fn [response]
               (if (.-ok response) (.json response)
                   (throw (js/Error. (str "HTTP " (.-status response) " for /lido/sign-in"))))))
      (.then (fn [body]
               (dispatch! {} [[:sign-in/methods (js->clj (.-methods body) :keywordize-keys true)]])))
      (.catch #(js/console.error (str "Lido sign-in methods failed: " %)))))

(defonce google-script (atom nil))
(defonce google-client (atom nil))
(defonce google-refresh-timer (atom nil))

(defn- google-method [state]
  (some #(when (and (= "oidc" (:type %)) (= "https://accounts.google.com" (:issuer %))) %)
        (:sign-in-methods state)))

(defn- google-token-claims [token]
  (try
    (let [part (second (str/split token #"\."))]
      (js/JSON.parse (js/atob (-> part (str/replace "-" "+") (str/replace "_" "/")))))
    (catch :default _ nil)))

(defn- google-token-expiry [token]
  (some-> (google-token-claims token) .-exp))

(defn- schedule-google-refresh! [token]
  (when @google-refresh-timer (js/clearTimeout @google-refresh-timer))
  (when-let [expiry (google-token-expiry token)]
    (reset! google-refresh-timer
            (js/setTimeout #(when (and (:token @store) (.-google js/window))
                              (.. js/google -accounts -id (prompt)))
                           (max 1000 (- (* 1000 expiry) (.now js/Date) 60000))))))

(defn- google-credential! [response]
  (let [token (.-credential response)]
    (when (seq token)
      (schedule-google-refresh! token)
      (dispatch! {} [[:sign-in/credential token]]))))

(defn- load-google-script! []
  (or @google-script
      (let [script (.createElement js/document "script")]
        (.setAttribute script "src" "https://accounts.google.com/gsi/client")
        (.setAttribute script "async" "")
        (reset! google-script
                (js/Promise. (fn [resolve reject]
                               (.addEventListener script "load" (fn [_] (resolve true)))
                               (.addEventListener script "error" (fn [_] (reject (js/Error. "Google sign-in unavailable")))))))
        (.appendChild (.-head js/document) script)
        @google-script)))

(defn- initialize-google! [client-id]
  (when (not= @google-client client-id)
    (.. js/google -accounts -id
        (initialize (clj->js {:client_id client-id :callback google-credential!
                              :auto_select true})))
    (reset! google-client client-id)))

(defn- renew-google! [token]
  (when-let [{:keys [client-id]} (google-method @store)]
    (when (and client-id (= "https://accounts.google.com" (some-> (google-token-claims token) .-iss)))
      (-> (load-google-script!)
          (.then (fn [_]
                   (when (= token (:token @store))
                     (initialize-google! client-id)
                     (schedule-google-refresh! token))))
          (.catch #(js/console.error (str "Google sign-in failed: " %)))))))

(defn- offer-google! []
  (when-let [{:keys [client-id]} (google-method @store)]
    (when (and (not (:token @store)) client-id)
      (-> (load-google-script!)
          (.then (fn [_]
                   (when-let [button (some-> @mounted-el (.querySelector ".google-button"))]
                     (when (not (:token @store))
                       (initialize-google! client-id))
                     (when (and (not (:token @store)) (not= "true" (.getAttribute button "data-rendered")))
                       (.. js/google -accounts -id (renderButton button (clj->js {:theme "outline" :size "large"})))
                       (.setAttribute button "data-rendered" "true")
                       (.. js/google -accounts -id (prompt))))))
          (.catch #(js/console.error (str "Google sign-in failed: " %)))))))

(defonce search-timer (atom nil))
(defonce search-generation (atom 0))

(defn load-session-list! [token]
  (let [query (:search @store)
        generation (swap! search-generation inc)
        path (str "/lido/api/sessions" (when (seq query) (str "?q=" (js/encodeURIComponent query))))]
    (api! token path {}
          #(when (= generation @search-generation)
             (swap! store actions/apply-action [:sessions/loaded] {:value (:sessions %)})))))

(defonce command-generation (atom 0))

(defn- load-commands! [token id crew]
  (when (and token (or id crew))
    (let [generation (swap! command-generation inc)
          path (if id (str "/lido/api/sessions/" (js/encodeURIComponent id) "/commands")
                 (str "/lido/api/commands?crew=" (js/encodeURIComponent crew)))]
      (api! token path {}
            #(when (and (= generation @command-generation)
                        (= id (:current @store))
                        (or id (= crew (:new-crew @store))))
               (swap! store actions/apply-action [:commands/loaded] {:value %}))))))

(defonce crew-generations (atom {}))

(defn load-crew-sessions! [token crew limit]
  (let [generation (get (swap! crew-generations update crew (fnil inc 0)) crew)]
    (swap! store actions/apply-action [:crew-sessions/loading crew] {})
    (api! token (str "/lido/api/sessions?crew=" (js/encodeURIComponent crew) "&limit=" limit) {}
          #(when (= generation (get @crew-generations crew))
             (swap! store actions/apply-action [:crew-sessions/loaded]
                    {:value (assoc % :crew crew :limit limit)})))))

(defn visible? [] (= "visible" (.-visibilityState js/document)))

(defn mark-looked-at!
  "A session on a visible screen has been looked at: it stops waiting, here at once and on the server."
  []
  (when (and (:token @store) (visible?))
    (doseq [id (actions/looked-at @store)]
      (swap! store actions/apply-action [:session/seen id] {})
      ;; If this doesn't arrive, the server still lists it and the next refresh tries again.
      (api! (:token @store) (str "/lido/api/sessions/" (js/encodeURIComponent id) "/seen")
            {:method "POST" :headers {"Content-Type" "application/json"} :body "{}" :on-error (fn [_] nil)}
            (fn [_] nil)))))

(defonce crews-request (atom nil))   ;; nil, :running, or :again (another refresh was asked for meanwhile)

(defn refresh-crews!
  "Reload the crew list and the open crew's sessions. Calls made while one is running
   collapse into a single follow-up, so a slow server never builds a queue of them."
  [token]
  (if @crews-request
    (reset! crews-request :again)
    (do (reset! crews-request :running)
        (api! token "/lido/api/crews"
              {:on-error (fn [_] (reset! crews-request nil))}
              #(do (swap! store actions/apply-action [:crews/loaded] {:value %})
                   (mark-looked-at!)
                   (when-let [crew (:open-crew @store)]
                     (load-crew-sessions! token crew (or (get-in @store [:crew-sessions crew :limit]) 5)))
                   (let [again? (= :again @crews-request)]
                     (reset! crews-request nil)
                     (when again? (refresh-crews! (or (:token @store) token)))))))))

(defn load-sessions! [token]
  (load-session-list! token)
  (api! token "/lido/api/settings" {} #(swap! store actions/apply-action [:settings/loaded] {:value %}))
  (refresh-crews! token))

(defonce session-generation (atom 0))
(defonce history-request (atom false))

(defonce session-loaded-at (atom {}))   ;; session id -> when its page last arrived (ms)

(defn- open-session! [token id]
  (swap! session-generation inc)
  (reset! history-request false)
  (mark-looked-at!)
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id)) {}
        #(when (some #{id} (map :current (or (:panes @store) [@store])))
           (if (:not-found %)
             (swap! store actions/apply-action [:session/not-found id] {})
               (do (swap! session-loaded-at assoc id (.now js/Date))
                   (swap! store actions/apply-action [:session/pane-loaded id] {:value %})
                 (refresh-crews! token)
                 (load-commands! token id nil)
                 (focus-composer!))))
        :not-found))

(defn- navigate! [path replace?]
  (when (not= path (str (.-pathname js/location) (.-search js/location)))
    (if replace?
      (.replaceState js/history nil "" path)
      (.pushState js/history nil "" path))))

(declare send-message! flash! create-session!)

(defn- attachment-ids [files]
  (mapv :id (filter :id files)))

(defn upload-request [] (js/XMLHttpRequest.))

(defn- upload-files! [token session-id files]
  (doseq [file files]
    (let [local-id (str (random-uuid))
          image? (str/starts-with? (or (.-type file) "") "image/")
          preview (when image? (js/URL.createObjectURL file))
          xhr (upload-request)]
      (swap! store actions/apply-action [:attachment/add]
             {:value {:local-id local-id :name (.-name file) :media-type (.-type file)
                      :progress 0 :preview preview}})
      (if (> (.-size file) (* 20 1024 1024))
        (swap! store actions/apply-action [:attachment/error local-id] {:value "File exceeds 20 MB"})
        (do
          (.open xhr "POST" (str "/lido/api/sessions/" (js/encodeURIComponent session-id) "/attachments"))
          (.setRequestHeader xhr "Authorization" (str "Bearer " token))
          (.setRequestHeader xhr "Content-Type" (or (not-empty (.-type file)) "application/octet-stream"))
          (.setRequestHeader xhr "X-File-Name" (js/encodeURIComponent (.-name file)))
          (.addEventListener (.-upload xhr) "progress"
                             (fn [event] (when (.-lengthComputable event)
                                           (swap! store actions/apply-action [:attachment/progress local-id]
                                                  {:value (int (* 100 (/ (.-loaded event) (.-total event))))}))))
          (.addEventListener xhr "load"
                             (fn [] (if (<= 200 (.-status xhr) 299)
                                      (swap! store actions/apply-action [:attachment/uploaded local-id]
                                             {:value (js->clj (js/JSON.parse (.-responseText xhr)) :keywordize-keys true)})
                                      (swap! store actions/apply-action [:attachment/error local-id]
                                             {:value (str "Upload failed (" (.-status xhr) ")")}))))
          (.addEventListener xhr "error" (fn [] (swap! store actions/apply-action [:attachment/error local-id]
                                                      {:value "Upload failed"})))
          (.send xhr file))))))

(defn- add-files! [files]
  (let [files (vec (array-seq files))
        state @store]
    (when (seq files)
      (if-let [id (:current state)]
        (upload-files! (:token state) id files)
        (create-session! (:token state) (:new-crew state) nil files)))))

(defn- load-attachment-images! [el state]
  (doseq [image (array-seq (.querySelectorAll el "img[data-attachment]"))]
    (let [url (.getAttribute image "data-attachment")]
      (when (and (not= url (.getAttribute image "data-loaded")) (:token state))
        (.setAttribute image "data-loaded" url)
        (-> (request-json url #js {:headers #js {"Authorization" (str "Bearer " (:token state))}})
            (.then (fn [response] (if (.-ok response) (.blob response) (throw (js/Error. "Attachment unavailable")))))
            (.then (fn [blob] (let [object-url (js/URL.createObjectURL blob)]
                                (set! (.-src image) object-url))))
            (.catch (fn [_] (.removeAttribute image "data-loaded"))))))))


(defn- create-session! [token crew text & [files attachments]]
  (api! token "/lido/api/sessions"
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:crew crew}))}
        (fn [session]
          (swap! store actions/apply-action [:session/created] {:value session})
          (navigate! (actions/page-url @store) true)
          (if (or text (seq attachments))
            (send-message! token (:id session) (or text "") attachments)
            (open-session! token (:id session)))
          (when (seq files) (upload-files! token (:id session) files))
          (refresh-crews! token)
          (load-commands! token (:id session) nil)
          (focus-composer!))))

(defn- save-title! [token id title]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/title")
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js {:title title}))}
        (fn [session]
          (when (some #{id} (map :current (or (:panes @store) [@store])))
            (swap! store actions/apply-action [:title/saved] {:value session})))))

;; A message goes out to every open page, this one too. By this name the page knows its own.
(defonce page-name (str (random-uuid)))

(defn- send-message! [token id text attachments join? sent-by]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/messages")
        {:method "POST" :headers {"Content-Type" "application/json"}
         :body (js/JSON.stringify (clj->js (cond-> {:text text :attachments (attachment-ids attachments) :sent-by sent-by :page page-name}
                                                 join? (assoc :join true))))
         :on-error (fn [_]
                     (swap! store actions/apply-action [:message/failed id] {:value text})
                     (when join? (swap! store actions/apply-action [:queue/join-failed id] {}))
                     (flash! "Not sent: Isaac didn't answer. Your message is back in the composer." 6000))}
        (fn [_] nil)))

(defn- join-waiting! [token id sent-by]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/join")
        {:method "POST" :headers {"Content-Type" "application/json"} :body (js/JSON.stringify #js {"sent-by" sent-by})
         :on-error (fn [_]
                     (swap! store actions/apply-action [:queue/join-failed id] {})
                     (flash! "Not sent now: Isaac didn't answer. Your messages still wait for the turn to end." 6000))}
        (fn [_] nil)))

(defn- stop-turn! [token id]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/cancel")
        {:method "POST" :headers {"Content-Type" "application/json"} :body "{}"
         :on-error (fn [_]
                     (swap! store actions/apply-action [:stop/failed id] {})
                     (flash! "Not stopped: Isaac didn't answer. The turn is still running." 6000))}
        ;; Nothing was running there. If the turn just ended, its turn-end says so.
        #(when-not (:cancelled %) (swap! store actions/apply-action [:stop/failed id] {}))))

(defn- unblock! [token id blocked]
  (api! token (str "/lido/api/sessions/" (js/encodeURIComponent id) "/unblock")
        {:method "POST" :headers {"Content-Type" "application/json"} :body "{}"
         :on-error (fn [_]
                     (swap! store actions/apply-action [:session/unblock-failed id blocked] {})
                     (flash! "Not unblocked: Isaac didn't answer. Try once more." 6000))}
        #(flash! "Unblocked. Send your message again." 6000)))

(defonce stream-generation (atom 0))
(defonce stream-retry (atom nil))
(defonce stream-reader (atom nil))
(defonce stream-last-chunk-at (atom 0))

;; The server sends a heartbeat every 15s. Silence well past that means a half-open connection
;; (sleeping phone, dropped wifi) that never errors; drop it so the catch reloads and reconnects.
(def ^:private stream-silence-ms 40000)

(defn- watch-stream! []
  (when (and @stream-reader (< stream-silence-ms (- (.now js/Date) @stream-last-chunk-at)))
    (js/console.warn "Lido stream went silent; reconnecting")
    (reset! stream-last-chunk-at (.now js/Date))
    (.cancel @stream-reader)))

(defn- reload-current! []
  (when (:token @store)
    (doseq [id (distinct (keep :current (or (:panes @store) [@store])))]
      (open-session! (:token @store) id))))

(defn- reload-on-return!
  "Coming back to the window: reload only sessions not loaded in the last 15 seconds.
   Turn ends and stream drops still reload at once (reload-current!)."
  []
  (when (:token @store)
    (let [now (.now js/Date)]
      (doseq [id (distinct (keep :current (or (:panes @store) [@store])))
              :when (< 15000 (- now (get @session-loaded-at id 0)))]
        (open-session! (:token @store) id)))))

(defn- apply-stream-event! [event]
  (let [before @store]
    (swap! store actions/apply-action [:stream/event] {:value event})
    (when (= "active" (:type event)) (mark-looked-at!))
    (when (and (= "turn-end" (:type event)) (some #{(:session event)} (map :current (or (:panes before) [before])))
               (not (:started? before)) (not (:command-turn? before)))
      (reload-current!))
    (when (and (= "turn-end" (:type event)) (some #{(:session event)} (map :current (or (:panes before) [before]))))
      (swap! store assoc :started? false :command-turn? false)
      (refresh-crews! (:token @store)))))

(defn stream-event! [event]
  ;; This page showed its own message when it sent it.
  (when-not (and (= "sent" (:type event)) (= page-name (:page event)))
    (apply-stream-event! event)))

;; The stream can deliver text faster than the page can be drawn. Drawing each event on its own
;; would hold up the keyboard until the page caught up, so streamed events share one drawing per frame.
(defonce receiving? (atom false))

(defn receive-events!
  "Apply streamed `lines` to the store; the page shows them on its next frame."
  [lines]
  (reset! receiving? true)
  (try
    (doseq [line lines]
      (when (seq line) (stream-event! (js->clj (js/JSON.parse line) :keywordize-keys true))))
    (finally (reset! receiving? false))))

(defn- read-stream! [reader generation pending]
  (when (= generation @stream-generation)
    (-> (.read reader)
        (.then (fn [part]
                 (if (.-done part)
                   (throw (js/Error. "stream closed"))
                   (let [_ (reset! stream-last-chunk-at (.now js/Date))
                         text (str pending (.decode (js/TextDecoder.) (.-value part)))
                         lines (.split text "\n")]
                     (receive-events! (butlast (array-seq lines)))
                     (read-stream! reader generation (last (array-seq lines))))))))))

(defn stream-request [token]
  (js/fetch "/lido/api/events" (clj->js {:headers {"Authorization" (str "Bearer " token)}})))

(defn connect-stream! [token delay-ms]
  (let [generation (swap! stream-generation inc)]
    (-> (stream-request token)
        (.then (fn [response]
                 (cond
                   (#{401 403} (.-status response))
                   (when (= generation @stream-generation)
                     (dispatch! {} [[:auth/rejected]]))

                   (not (.-ok response)) (throw (js/Error. (str "stream HTTP " (.-status response))))

                   :else (do (reset! stream-last-chunk-at (.now js/Date))
                             (reset! stream-reader (.getReader (.-body response)))
                             ;; Sub-agents may have started or finished while nobody listened.
                             (when (< 1 generation) (refresh-crews! token))
                             (read-stream! @stream-reader generation "")))))
        (.catch (fn [error]
                  (when (= generation @stream-generation)
                    (js/console.warn (str "Lido stream dropped: " error))
                    (reload-current!)
                    (reset! stream-retry
                            (js/setTimeout #(when-let [current-token (:token @store)]
                                              (connect-stream! current-token (min 30000 (* 2 delay-ms))))
                                           delay-ms))))))))

(defn- transcript-el
  "The focused conversation's transcript: the focused pane's in a split view."
  [el]
  (when el
    (or (.querySelector el ".split-grid > .pane.focused .transcript")
        (.querySelector el ".transcript"))))

(defn- pane-transcripts
  "Each pane's transcript in a split view, by pane index (nil for an empty pane)."
  [el]
  (mapv #(.querySelector % ".transcript") (array-seq (.querySelectorAll el ".split-grid > .pane"))))

(defn- distance-from-bottom [transcript]
  (max 0 (- (.-scrollHeight transcript) (.-clientHeight transcript) (.-scrollTop transcript))))

(defonce last-scroll-top (atom nil))
(defonce returning-to-bottom? (atom false))
(defonce touch-start-y (atom nil))

(defn- scroll-bottom! [el]
  (when-let [transcript (transcript-el el)]
    (set! (.-scrollTop transcript) (.-scrollHeight transcript))
    (reset! last-scroll-top (.-scrollTop transcript))))

(defonce flash-count (atom 0))

(defn flash!
  "Show `text` briefly in the page's flash: 1.6 seconds, or `ms`."
  ([text] (flash! text 1600))
  ([text ms]
   (let [id (swap! flash-count inc)]
     (swap! store actions/apply-action [:flash/show] {:value {:id id :text text :ms ms}})
     (js/setTimeout #(swap! store actions/apply-action [:flash/clear id] {}) ms))))

(defn copy-selection!
  "Copy the page's selected text to the clipboard, unless the selection is in a field."
  []
  (let [text (str (.getSelection js/window))
        field? (#{"TEXTAREA" "INPUT"} (some-> js/document .-activeElement .-tagName))]
    (when (and (not (str/blank? text)) (not field?) (.-clipboard js/navigator))
      (-> (.writeText (.-clipboard js/navigator) text)
          (.then #(flash! "Copied to clipboard"))
          (.catch (fn [_] nil))))))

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
                  (set! (.-scrollTop transcript) (+ offset (- (.-scrollHeight transcript) height)))
                  (reset! last-scroll-top (.-scrollTop transcript)))
                (reset! history-request false)))))))

(defn- max-composer-height
  "Up to 40% of the window, but never more than half the pane the box is in."
  [textarea]
  (let [window-cap (* 0.4 (.-innerHeight js/window))
        pane (.closest textarea ".pane")]
    (if pane (min window-cap (* 0.5 (.-clientHeight pane))) window-cap)))

(defn- resize-composer! [textarea]
  (let [style (.-style textarea)
        scroll-top (.-scrollTop textarea)]
    (set! (.-height style) "auto")
    (set! (.-height style) (str (min (.-scrollHeight textarea) (max-composer-height textarea)) "px"))
    (set! (.-overflowY style)
          (if (> (.-scrollHeight textarea) (.-clientHeight textarea)) "auto" "hidden"))
    ;; Measuring at "auto" height can move the text; put it back.
    (set! (.-scrollTop textarea) scroll-top)))

;; Measuring a box makes the browser lay out the whole page again, so a box is measured only when
;; something that decides its height has changed. Textarea element -> what it was last measured with.
(defonce fitted (js/WeakMap.))

(defn- fit-inputs [textarea]
  [(.-value textarea) (.-clientWidth textarea) (max-composer-height textarea)
   ;; A web font that arrives late changes where lines wrap.
   (some-> js/document .-fonts .-status)])

(defn- resize-composers!
  "Fit every pane's box to its text, wrapped lines included."
  [el]
  (doseq [textarea (array-seq (.querySelectorAll el ".composer textarea"))]
    (when (not= (fit-inputs textarea) (.get fitted textarea))
      (resize-composer! textarea)
      ;; Read again: a scrollbar that came with the new height narrows the box.
      (.set fitted textarea (fit-inputs textarea)))))

(def DEFAULT-ICON "/lido/public/icons/isaac-64.png")

(defonce pane-sessions (atom {}))

(defn- at-bottom? [transcript]
  (or (nil? transcript) (<= (distance-from-bottom transcript) 4)))

(defn- scroll-other-panes!
  "In a split view the focused pane follows its pinned state. Every other pane starts at its
   newest message when it shows a new session or its session finishes loading, and stays at the
   bottom when it was there before this render."
  [el state before]
  (let [focused (:focused state)
        shown (into {} (map-indexed (fn [i p] [i [(:current p) (boolean (:session/loading? p))]]) (:panes state)))]
    (doseq [[index transcript] (map-indexed vector (pane-transcripts el))
            :when (and transcript (not= index focused))]
      (let [[current loading?] (get shown index)
            [was was-loading?] (get @pane-sessions index)]
        (when (or (get before index true) (not= current was) (and was-loading? (not loading?)))
          (set! (.-scrollTop transcript) (.-scrollHeight transcript)))))
    (reset! pane-sessions shown)))

(defn render! [el state]
  (let [before (mapv at-bottom? (pane-transcripts el))]
    (r/render el (views/page state (widgets/render-all state)))
    ;; Before scrolling: a taller box leaves its transcript less room.
    (resize-composers! el)
    (scroll-other-panes! el state before))
  (load-attachment-images! el state)
  (when-not (:token state) (offer-google!))
  (when (and (:transcript/pinned? state) (transcript-el el))
    (scroll-bottom! el))
  (set! (.-title js/document)
        (str (when (:busy? state) "● ") (get-in state [:text :title] (:title views/DEFAULT-TEXT))))
  ;; The host's icon when it sets one; otherwise the Isaac logo Lido ships.
  (let [icon (.querySelector js/document "link[rel=icon]")
        link (or icon (.createElement js/document "link"))
        href (or (:icon state) DEFAULT-ICON)]
    (when (not= href (.getAttribute link "href"))
      (.setAttribute link "rel" "icon")
      (.setAttribute link "href" href))
    (when-not icon (.appendChild (.-head js/document) link)))
  (let [root (.-documentElement js/document)]
    (if-let [theme (:theme state)]
      (when (not= theme (.getAttribute root "data-theme")) (.setAttribute root "data-theme" theme))
      (.removeAttribute root "data-theme")))
  (let [style (.. js/document -documentElement -style)]
    (doseq [name @applied-colors]
      (.removeProperty style (str "--" name)))
    (doseq [[name color] (:colors state)]
      (when (re-matches #"[a-z][a-z0-9-]*" name)
        (.setProperty style (str "--" name) color)))
    (reset! applied-colors (keys (:colors state)))))

(defn next-frame!
  "Call `f` before the browser next paints. A hidden page never paints, so there it's a timer."
  [f]
  (if (= "hidden" (.-visibilityState js/document))
    (js/setTimeout f 0)
    (js/requestAnimationFrame f)))

(defonce draw-waiting? (atom false))

(defn- draw-now! [el state]
  (reset! draw-waiting? false)
  (render! el state))

(defn- draw-next-frame! [el]
  (when-not @draw-waiting?
    (reset! draw-waiting? true)
    ;; Anything drawn in the meantime already showed the streamed events.
    (next-frame! #(when @draw-waiting? (draw-now! el @store)))))

(defn mount-transcript! [el]
  "Mount an already-loaded page with its normal store watch, without network or timers."
  (reset! mounted-el el)
  (reset! last-scroll-top nil)
  (reset! returning-to-bottom? false)
  (r/set-dispatch! dispatch!)
  (add-watch store ::render (fn [_ _ _ state]
                              (if @receiving? (draw-next-frame! el) (draw-now! el state))))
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
        title-key? (#{:title/key :title/activate} action-name)
        event {:value (cond
                        (= :transcript/scrolled action-name) (distance-from-bottom (.-target dom-event))
                        (= "checkbox" (some-> dom-event .-target .-type)) (some-> dom-event .-target .-checked)
                        :else (some-> dom-event .-target .-value))}]
    (when (or (and (= :transcript/wheel action-name) (pos? (.-deltaY dom-event)))
              (and (= :transcript/key action-name) (#{"PageDown" "ArrowDown" "End"} key)))
      (reset! returning-to-bottom? true))
    (when (= :transcript/touch-start action-name)
      (reset! touch-start-y (some-> dom-event .-touches (aget 0) .-clientY)))
    (when (or (and (= :transcript/wheel action-name) (neg? (.-deltaY dom-event)))
              (and (= :transcript/touch-move action-name)
                   @touch-start-y
                   (> (some-> dom-event .-touches (aget 0) .-clientY) @touch-start-y))
              (and (= :transcript/key action-name)
                   (#{"PageUp" "ArrowUp" "Home"} key)))
      (reset! returning-to-bottom? false)
      (swap! store actions/apply-action [:transcript/scrolled-up] {}))
    (when (and (= :transcript/touch-move action-name) @touch-start-y
               (< (some-> dom-event .-touches (aget 0) .-clientY) @touch-start-y))
      (reset! returning-to-bottom? true))
    (when (= :transcript/touch-move action-name)
      (reset! touch-start-y (some-> dom-event .-touches (aget 0) .-clientY)))
    (when composer-key?
      (cond
        (and (= key "Enter") (or (.-ctrlKey dom-event) (.-metaKey dom-event)))
        (do (.preventDefault dom-event) (dispatch! {} [[:message/send :join (if (.-ctrlKey dom-event) "ctrl-enter" "cmd-enter")]]))
        (and (#{"Enter" "Tab"} key) (seq (actions/command-matches @store)) (not shift?))
        (do (.preventDefault dom-event) (dispatch! {} [[:command/pick]]))
        (and (= key "Enter") (not shift?)) (do (.preventDefault dom-event)
                                                  (dispatch! {} [[:message/send nil "enter"]]))
        (and (= key "ArrowDown") (seq (actions/command-matches @store)))
        (do (.preventDefault dom-event) (dispatch! {} [[:command/move 1]]))
        (and (= key "ArrowUp") (seq (actions/command-matches @store)))
        (do (.preventDefault dom-event) (dispatch! {} [[:command/move -1]]))
        (and (= key "Escape") (seq (actions/command-matches @store)))
        (do (.preventDefault dom-event) (dispatch! {} [[:command/close]]))
        (and (= key "ArrowUp") (empty? (:draft @store)))
        (do (.preventDefault dom-event) (dispatch! {} [[:draft/recall]]))))
    (when (and dom-event (#{:attachment/pick :attachment/paste :attachment/drop :attachment/dragover} action-name))
      (when (#{:attachment/drop :attachment/dragover} action-name) (.preventDefault dom-event))
      (when (#{:attachment/pick :attachment/paste :attachment/drop} action-name)
        (let [files (case action-name
                      :attachment/pick (.. dom-event -target -files)
                      :attachment/paste (some-> dom-event .-clipboardData .-files)
                      :attachment/drop (some-> dom-event .-dataTransfer .-files))]
          (when (and files (pos? (.-length files)))
            (when (= :attachment/paste action-name) (.preventDefault dom-event))
            (add-files! files)))))
    (when (= :attachment/open action-name)
      (.preventDefault dom-event)
      (let [[_ id attachment] (first handler-data)
            url (views/attachment-url id attachment)]
        (-> (js/fetch url #js {:headers #js {"Authorization" (str "Bearer " (:token @store))}})
            (.then #(.blob %))
            (.then (fn [blob] (.open js/window (js/URL.createObjectURL blob) "_blank"))))))
    (when (and title-key? dom-event)
      (cond
        (and (= :title/key action-name) (= key "Escape")) (do (.preventDefault dom-event)
                                                               (dispatch! {} [[:title/cancel]]))
        ;; Space opens the editor from the label; inside the editor it's just a space.
        (and (= :title/activate action-name) (#{"Enter" " "} key)) (do (.preventDefault dom-event)
                                                                        (dispatch! {} [[:title/edit]]))
        (and (= :title/key action-name) (= key "Enter")) (do (.preventDefault dom-event)
                                                              (dispatch! {} [[:title/save]]))))
    (when (and (#{:settings/inside :search/inside} action-name) dom-event) (.stopPropagation dom-event))
    (when (= :code/copy action-name)
      (let [button (.-currentTarget dom-event)
            code (.querySelector (.-parentElement button) "pre code, pre")
            text (.-textContent code)]
        (-> (.writeText (.-clipboard js/navigator) text)
            (.then (fn []
                     (set! (.-innerHTML button) "<svg aria-hidden=\"true\" viewBox=\"0 0 24 24\"><path d=\"M4 12l5 5L20 6\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\"/></svg><span class=\"sr-only\">Copied</span>")
                     (.setAttribute button "aria-label" "Copied")
                     (js/setTimeout (fn []
                                      (set! (.-innerHTML button) "<svg aria-hidden=\"true\" viewBox=\"0 0 24 24\"><path d=\"M8 4h12v15H8zM4 8H2v13h14v-2\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\"/></svg><span class=\"sr-only\">Copy</span>")
                                      (.setAttribute button "aria-label" "Copy code")) 1500))))))
    (when-not (or (and (= :session/open action-name) dom-event
                       (or (.-metaKey dom-event) (.-ctrlKey dom-event) (.-shiftKey dom-event)
                           (.-altKey dom-event) (not= 0 (or (.-button dom-event) 0))))
                  composer-key? title-key? (= :code/copy action-name) (= :attachment/open action-name)
                  (#{:attachment/pick :attachment/paste :attachment/drop :attachment/dragover} action-name)
                  (#{:transcript/wheel :transcript/touch-start :transcript/touch-move :transcript/key} action-name))
    (doseq [action handler-data]
      (let [;; As the action it stands for, so closing a panel also restores the focus.
            action (or (when (= :escape/press (first action)) (actions/escape-action @store)) action)
            route-action (if (= :route/changed (first action))
                           (actions/route (first (str/split (second action) #"\?"))) action)
            before @store
            scroll? (= :transcript/scrolled (first action))
            top (when scroll? (.-scrollTop (.-target dom-event)))
            moved? (and scroll? (not= top @last-scroll-top))
            toward-bottom? (and moved? (or (nil? @last-scroll-top) (> top @last-scroll-top)))
            allow-scroll? (and moved? (or (> (:value event) 4)
                                         (and toward-bottom? @returning-to-bottom?)
                                         (:transcript/pinned? before)))
            after (if (and scroll? (not allow-scroll?))
                    before
                    (swap! store actions/apply-action action event))]
        (when (and dom-event (= :session/open (first action)) (= "click" (.-type dom-event)))
          (.preventDefault dom-event))
        (when (and (not= :route/changed (first action))
                   (#{:session/open :session/new :session/close :subagent/open} (first action)))
          (navigate! (actions/page-url after) false))
        (when (and (not= :route/changed (first action))
                   (#{:layout/set :pane/focus :pane/close} (first action)))
          (navigate! (actions/page-url after) true))
        (when (and (= :sidebar/resize-start (first action)) dom-event)
          (start-sidebar-resize! dom-event))
        (when (= :sidebar/width-reset (first action))
          (try (.removeItem js/localStorage SIDEBAR-WIDTH-KEY) (catch :default _ nil)))
        (when (= :sidebar/toggle (first action))
          (try (.setItem js/localStorage SIDEBAR-KEY (str (boolean (:sidebar-collapsed? after))))
               (catch :default _ nil)))
        (when moved?
          (reset! last-scroll-top top)
          (when (> (:value event) 4) (reset! returning-to-bottom? true))
          (when (and (<= (:value event) 4) (:transcript/pinned? after))
            (reset! returning-to-bottom? false)))
        (when (and (#{:message/send :transcript/jump-to-bottom :session/open :session/loaded :session/created} (first action))
                   (:transcript/pinned? after))
          (scroll-bottom! @mounted-el))
        (when (not= (:token before) (:token after))
          (persist-token! (:token after)))
        (when (and (= :transcript/scrolled (first action))
                   (<= (.-scrollTop (.-target dom-event)) 200))
          (load-history! (.-target dom-event)))
        (when (= :attachment/remove (first action))
          (when-let [preview (some (fn [item] (when (= (second action) (:local-id item)) (:preview item)))
                                   (:attachments before))]
            (js/URL.revokeObjectURL preview)))
        (when (and (= :message/send (first action)) (not= before after) (:token after))
          (cond
            (and (:current before) (empty? (:draft before)) (empty? (:attachments before)))
            (join-waiting! (:token after) (:current before) (nth action 2 "button"))
            (:current before)
            (send-message! (:token after) (:current before) (:draft before) (:attachments before) (= :join (second action))
                           (nth action 2 "button"))
            :else
            (create-session! (:token after) (:new-crew before) (:draft before) nil (:attachments before)))
          (focus-composer!))
        (when (and (= :queue/join (first action)) (not= before after))
          (join-waiting! (:token after) (or (second action) (:current before)) "button")
          (when (.-matches (js/matchMedia "(pointer: fine)")) (focus-composer!)))
        (when (= :turn/stop (first action))
          (doseq [id (remove (actions/stops-sent before) (actions/stops-sent after))]
            (stop-turn! (:token after) id))
          ;; The button goes away with the press. A phone's keyboard stays down.
          (when (.-matches (js/matchMedia "(pointer: fine)")) (focus-composer!)))
        (when (= :session/unblock (first action))
          (let [id (second action)]
            (unblock! (:token after) id
                      (some #(when (= id (:current %)) (:blocked %)) (or (:panes before) [before]))))
          (when (.-matches (js/matchMedia "(pointer: fine)")) (focus-composer!)))
        (when (#{:session/new :crew/pick :settings/crew} (first route-action))
          (load-commands! (:token after) nil (:new-crew after)))
        (when (and (= :crews/loaded (first action)) (nil? (:current after)))
          (load-commands! (:token after) nil (:new-crew after)))
        (when (= :update/refresh (first action)) (refresh-page!))
        (when (#{:settings/crew :settings/theme} (first action))
          (persist-settings! after))
        (when (= :title/edit (first action))
          (some-> (in-focused-pane "input.session-label") (.focus)))
        (when (and (= :title/save (first action)) (:title-editing? before) (:current before))
          (swap! store actions/apply-action [:title/saved]
                 {:value {:id (:current before) :title (not-empty (str/trim (:title-draft before)))
                          :label (or (not-empty (str/trim (:title-draft before))) (:session-label before) "New session")}})
          (save-title! (:token before) (:current before) (:title-draft before)))
        (when (= :settings/open (first action))
          (some-> @mounted-el (.querySelector ".settings-close") (.focus)))
        (when (= :settings/close (first action))
          (when-let [button (some-> @mounted-el (.querySelector ".account-button"))]
            (.focus button)
))
        (when (= :starter/send (first action))
          (swap! store assoc :draft (second action))
          (dispatch! {} [[:message/send]]))
        (when (= :crew/pick (first action))
          (swap! store assoc :preferred-crew (:new-crew after))
          (persist-settings! @store))
        (when (and (= :sign-in/methods (first action)) (:token after))
          (renew-google! (:token after)))
        (when (= :sign-out (first action))
          (when @google-refresh-timer (js/clearTimeout @google-refresh-timer))
          (when (.-google js/window) (.. js/google -accounts -id (disableAutoSelect))))
        (when (and (:token before) (nil? (:token after)))
          (load-sign-in-methods!))
        (when (and (nil? (:token before)) (:token after))
          (connect-stream! (:token after) 1000))
        (when (and (:token before) (nil? (:token after)))
          (swap! stream-generation inc)
          (when @stream-retry (js/clearTimeout @stream-retry))
          (when @stream-reader (.cancel @stream-reader)))
        (if (= :route/changed (first action))
          ;; A URL can name several panes (a reload of a split view): load every one.
          (when (:token after)
            (doseq [id (distinct (keep :current (or (:panes after) [after])))]
              (open-session! (:token after) id)))
          (when (and (= :session/open (first route-action)) (:token after)
                     (not (some #{(second route-action)} (map :current (remove #(= % (nth (or (:panes before) [before]) (or (:focused before) 0))) (or (:panes before) [before]))))))
            (open-session! (:token after) (second route-action))))
        (when (= :command/pick (first action)) (focus-composer!))
        (when (= :session/open (first action)) (focus-composer!))
        (when (= :subagent/open (first action))
          (open-session! (:token after) (second action))
          (focus-composer!))
        (when (= :session/close (first action)) (focus-composer!))
        (when (= :session/new (first action)) (focus-composer!))
        (when (= :crew/open (first action))
          (when-let [crew (:open-crew after)]
            (load-crew-sessions! (:token after) crew 5)))
        (when (= :crew-sessions/more (first action))
          (let [crew (second action)]
            (load-crew-sessions! (:token after) crew (+ 10 (or (get-in after [:crew-sessions crew :limit]) 5)))))
        (when (= :search/open (first action))
          (some-> @mounted-el (.querySelector ".session-search") (.focus)))
        (when (= :search/set (first action))
          (when @search-timer (js/clearTimeout @search-timer))
          (swap! search-generation inc)
          (when (:token after)
            (if (seq (:search after))
              (reset! search-timer (js/setTimeout #(load-session-list! (:token after)) 250))
              (load-session-list! (:token after)))))
        (when (and (nil? (:token before)) (:token after))
          (load-widgets! (:token after))
          (load-sessions! (:token after))
          (api! (:token after) "/lido/api/me" {}
                #(swap! store actions/apply-action [:me/loaded] {:value %}))))))))

(defn- withdraw-stop!
  "Any other key or a click takes back the question the first Escape asked."
  []
  (when (actions/stop-asked? @store)
    (swap! store actions/apply-action [:stop/withdraw] {})))

(defn mount! [el]
  (reset! mounted-el el)
  (reset! store (merge actions/initial-state (stored-settings)
                       {:sidebar-collapsed? (stored-sidebar) :sidebar-width (stored-sidebar-width) :token (stored-token) :hour (.getHours (js/Date.))}))
  (swap! store actions/apply-action [:time-zone/set]
         {:value (.. (js/Intl.DateTimeFormat.) (resolvedOptions) -timeZone)})
  (swap! store actions/apply-action [:time/tick] {:value (.now js/Date)})
  (mount-transcript! el)
  (dispatch! {} [[:route/changed (str (.-pathname js/location) (.-search js/location))]])
  (restore-drafts!)
  (focus-composer!)
  (.addEventListener js/window "popstate"
                     (fn [_] (dispatch! {} [[:route/changed (str (.-pathname js/location) (.-search js/location))]])))
  (.addEventListener js/document "keydown"
                     (fn [event]
                       (if (= "Escape" (.-key event))
                         ;; Not when a field already used this Escape, when it is held down, or when it
                         ;; ends the composing of an accented or Japanese character.
                         (when-not (or (.-defaultPrevented event) (.-repeat event) (.-isComposing event))
                           (.preventDefault event)
                           (dispatch! {} [[:escape/press]]))
                         (withdraw-stop!))))
  (.addEventListener js/document "click"
                     (fn [event]
                       (withdraw-stop!)
                       (when (and (:user-menu-open? @store)
                                  (not (some-> @mounted-el (.querySelector ".account")
                                               (.contains (.-target event)))))
                         (dispatch! {} [[:user-menu/close]]))
                       (when (and (:layout-menu? @store)
                                  (not (some-> (.-target event) (.closest ".layout-menu"))))
                         (dispatch! {} [[:layout-menu/close]]))))
  ;; Selecting text copies it, as in a terminal; the composer and other fields keep their own selection.
  (.addEventListener js/document "mouseup" (fn [_] (js/setTimeout copy-selection! 0)))
  (.addEventListener js/document "touchend" (fn [_] (js/setTimeout copy-selection! 0)))
  (js/setInterval (fn [] (swap! store actions/apply-action [:time/tick] {:value (.getTime (js/Date.))})) 1000)
  (.addEventListener js/document "visibilitychange"
                     (fn [] (when (visible?) (mark-looked-at!) (watch-stream!) (reload-on-return!))))
  (.addEventListener js/window "focus" (fn [] (watch-stream!) (reload-on-return!)))
  (js/setInterval watch-stream! 10000)
  (load-sign-in-methods!)
  (when (:token @store)
    (api! (:token @store) "/lido/api/me" {}
          #(swap! store actions/apply-action [:me/loaded] {:value %})))
  (when (:token @store)
    (when (:new-crew @store) (load-commands! (:token @store) nil (:new-crew @store)))
    (connect-stream! (:token @store) 1000)
    (load-widgets! (:token @store))
    (load-sessions! (:token @store))))

(when-let [el (js/document.getElementById "app")]
  (mount! el))
