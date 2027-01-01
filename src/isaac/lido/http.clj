(ns isaac.lido.http
  "Lido HTTP doors: page, session API, and a live NDJSON stream."
  (:require [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [ring.util.codec :as codec]
            [isaac.agent.api :as agent]
            [isaac.agent.bridge.cancellation :as cancellation]
            [isaac.agent.turn.queue :as queue]
            [isaac.agent.slash.registry :as slash]
            [isaac.agent.session.store.spi :as store]
            [isaac.agent.session.store.impl-common :as store-path]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
            [isaac.foundation.logger :as log]
            [isaac.lido.activity :as activity]
            [isaac.lido.comm :as comm]
            [isaac.lido.sessions :as sessions]
            [isaac.lido.widgets :as widgets]
            [isaac.http.auth :as auth]
            [isaac.http.oidc :as oidc]
            [org.httpkit.server :as httpkit])
  (:import (java.util.concurrent Executors TimeUnit)))

(def ^:private public-root "isaac/lido/public/")
(def ^:private ui-root "isaac/lido/ui/")

(def ^:private content-types
  {"html" "text/html; charset=utf-8"
   "css" "text/css; charset=utf-8"
   "js" "text/javascript; charset=utf-8"
   "cljs" "text/plain; charset=utf-8"
   "cljc" "text/plain; charset=utf-8"
   "json" "application/json"
   "svg" "image/svg+xml"
   "png" "image/png"
   "ico" "image/x-icon"
   "jpg" "image/jpeg"
   "webp" "image/webp"
   "webmanifest" "application/manifest+json"})

(def ^:private not-found
  {:status 404 :headers {"Content-Type" "text/plain"} :body "Not found"})

(defn- extension [path]
  (second (re-find #"\.([A-Za-z0-9]+)$" path)))

(defn- safe-relative? [path]
  (and (string? path)
       (not (str/blank? path))
       (not (str/starts-with? path "/"))
       (not (str/includes? path "\\"))
       (not-any? #{".." "."} (str/split path #"/"))))

(defn- resource-response [resource-path]
  (if-let [url (and (extension resource-path) (io/resource resource-path))]
    {:status  200
     :headers {"Content-Type"  (get content-types (extension resource-path) "application/octet-stream")
               "Cache-Control" "no-cache"}
     ;; Bytes, not text: slurp would turn every image byte that isn't valid UTF-8 into U+FFFD.
     :body    (java.io.ByteArrayInputStream. (with-open [in (io/input-stream url)] (.readAllBytes in)))}
    not-found))

(defn- rest-path [request] (get-in request [:route-params :*]))

(defn page-handler [_request]
  (resource-response (str public-root "index.html")))

(defn- digest-page []
  (let [html   (slurp (io/resource (str public-root "index.html")))
        files  (keep (fn [[_ kind path]]
                       (io/resource (str (if (= "ui" kind) ui-root public-root) path)))
                     (re-seq #"(?:src|href)=\"/lido/(ui|public)/([^\"]+)\"" html))
        digest (java.security.MessageDigest/getInstance "SHA-256")]
    (.update digest (.getBytes ^String html "UTF-8"))
    (doseq [file files]
      (.update digest ^bytes (with-open [in (io/input-stream file)] (.readAllBytes in))))
    (subs (.formatHex (java.util.HexFormat/of) (.digest digest)) 0 12)))

(def page-version
  "Names the page's code: a digest of the page and every file of Lido's own it loads. A page loaded from other
   files than these is out of date."
  (delay (digest-page)))

(defn public-handler [request]
  (let [path (rest-path request)]
    (if (safe-relative? path)
      (resource-response (str public-root path))
      not-found)))

(defn ui-handler [request]
  (let [path (rest-path request)]
    (if (and (safe-relative? path) (#{"cljs" "cljc"} (extension path)))
      (resource-response (str ui-root path))
      not-found)))

(defn widgets-handler [_request]
  {:status  200
   :headers {"Content-Type" "application/json"}
   :body    (json/generate-string {:widgets (widgets/page-descriptions)})})

(defn widget-script-handler [request]
  (if-let [{:keys [script]} (some-> (rest-path request) keyword widgets/widget)]
    (resource-response script)
    not-found))

(defn- json-response [status value]
  {:status status :headers {"Content-Type" "application/json"} :body (json/generate-string value)})

(defn- cfg [request]
  (or (:config request) (config/snapshot "Lido HTTP request entry")))

(defn sign-in-methods [config]
  (mapv (fn [id]
          (if (= :token id)
            {:type "token"}
            (let [rule (some #(when (= id (:id %)) %) (auth/identity-rules config))
                  resolved (oidc/resolve-rule rule config)]
              {:type "oidc" :id (name id) :issuer (:issuer resolved) :client-id (:audience resolved)})))
        (get-in config [:lido :sign-in] [:token])))

(defn sign-in-handler [request]
  (json-response 200 {:methods (sign-in-methods (cfg request))}))

(defn me-handler [request]
  (let [{:keys [name display-name email picture via]} (:isaac/principal request)]
    (json-response 200 {:id name :name (or display-name name) :email email
                        :picture picture :method (some-> via clojure.core/name)})))

(defn api-handler [handler request]
  (if (or (and (nil? (:isaac/principal request))
               (empty? (get-in (cfg request) [:http :auth :identity]))
               (empty? (get-in (cfg request) [:http :auth :principals]))
               (empty? (get-in (cfg request) [:http :auth :token])))
          (some #{(get-in request [:isaac/principal :via])} (get-in (cfg request) [:lido :sign-in] [:token])))
    (handler request)
    (json-response 403 {:error "sign-in method not allowed for Lido"})))

(defn validate-sign-in [{:keys [config]}]
  (let [known (into #{:token} (map :id (auth/identity-rules config)))]
    {:errors (vec (for [id (get-in config [:lido :sign-in] [:token])
                        :when (not (contains? known id))]
                    {:key "lido.sign-in" :value (str "unknown sign-in method " id)}))}))

(def DEFAULT-TEXT
  {:title "Isaac" :greeting "Good {part-of-day}"
   :empty-line "{crew} is here. What's on your mind?"
   :starters ["What did the crew get done today?" "Anything waiting on me?" "Surprise me"]})

(defn- branding-config [request]
  (:lido (or (:config request) (config/snapshot "Lido HTTP request entry"))))

(defn settings-handler [request]
  (let [{:keys [text icon colors]} (branding-config request)]
    (json-response 200 (cond-> {:text (merge DEFAULT-TEXT text)}
                         icon (assoc :icon "/lido/icon")
                         colors (assoc :colors colors)))))

(defn icon-handler [request]
  (let [path (:icon (branding-config request))
        root (io/file (config/root))
        file (when (safe-relative? path) (io/file root path))
        fs* (or (and file (fs/instance)) (fs/real-fs))]
    (if (and file
             (.startsWith (.toPath (.getCanonicalFile file)) (.toPath (.getCanonicalFile root)))
             (contains? (select-keys content-types ["svg" "png" "ico" "jpg" "webp"]) (extension path))
             (fs/file? fs* (.getCanonicalPath file)))
      {:status 200 :headers {"Content-Type" (get content-types (extension path)) "Cache-Control" "no-cache"}
       :body (java.io.ByteArrayInputStream. (fs/read-bytes fs* (.getCanonicalPath file) 0 (fs/size fs* (.getCanonicalPath file))))}
      not-found)))

(declare nonnegative-integer)

(defn list-sessions-handler [request]
  (let [query (merge (when (seq (:query-string request)) (codec/form-decode (:query-string request)))
                     (:query-params request))
        crew (get query "crew")
        raw-limit (get query "limit")
        limit (if raw-limit (nonnegative-integer raw-limit) 5)]
    (if crew
      (if (or (nil? limit) (zero? limit))
        (json-response 400 {:error "invalid pagination query"})
        (json-response 200 (sessions/crew-sessions (store/registered-store) crew (min 200 limit))))
      (json-response 200 {:sessions (sessions/list-sessions (store/registered-store) (get query "q"))}))))

(defn create-session-handler [request]
  (let [{:strs [title crew]} (json/parse-string (if (string? (:body request)) (:body request) (slurp (:body request))))
        cfg (or (:config request) (config/snapshot "Lido HTTP request entry"))
        result (sessions/create-session! (store/registered-store) cfg title crew)]
    (json-response (if (:error result) 400 201) result)))

(defn rename-session-handler [request]
  (let [body (try (json/parse-string (if (string? (:body request)) (:body request) (slurp (:body request))))
                  (catch Exception _ nil))
        title (when (map? body) (get body "title"))]
    (if-not (string? title)
      (json-response 400 {:error "a title must be a string"})
      (if-let [session (sessions/rename-session! (store/registered-store) (get-in request [:route-params :id]) title)]
        (json-response 200 session)
        (json-response 404 {:error "session not found"})))))

(defn- nonnegative-integer [value]
  (when (and (string? value) (re-matches #"[0-9]+" value))
    (try (Long/parseLong value) (catch NumberFormatException _ nil))))

(defn open-session-handler [request]
  (let [id (get-in request [:route-params :id])
        query (merge (when (seq (:query-string request)) (codec/form-decode (:query-string request)))
                     (:query-params request))
        raw-limit (get query "limit")
        raw-before (get query "before")
        limit (if (nil? raw-limit) 50 (nonnegative-integer raw-limit))
        before (when raw-before (nonnegative-integer raw-before))]
    (cond
      (or (nil? limit) (zero? limit) (and raw-before (nil? before)))
      (json-response 400 {:error "invalid pagination query"})
      :else
      (if-let [session (sessions/open-session (store/registered-store) id
                                             (cond-> {:limit (min 200 limit)} raw-before (assoc :before before)))]
        (json-response 200 session)
        (json-response 404 {:error "session not found"})))))

(defn- command-list [cfg crew session-key]
  {:commands (->> (slash/all-commands (:module-index cfg)
                                      {:config cfg :crew crew :session-key session-key
                                       :cwd (get-in cfg [:crew crew :cwd])})
                  (map (fn [command]
                         (cond-> (select-keys command [:name :description])
                           (seq (:params command)) (assoc :params (mapv name (:params command))))))
                  (sort-by :name) vec)})

(defn session-commands-handler [request]
  (let [id (get-in request [:route-params :id])
        session (store/get-session (store/registered-store) id)]
    (if (= id (:id session))
      (json-response 200 (command-list (or (:config request) (config/snapshot "Lido commands")) (:crew session) id))
      (json-response 404 {:error "session not found"}))))

(defn commands-handler [request]
  (let [cfg (or (:config request) (config/snapshot "Lido commands"))
        query (merge (when (seq (:query-string request)) (codec/form-decode (:query-string request)))
                     (:query-params request))
        crew (get query "crew")]
    (if (contains? (:crew cfg) crew)
      (json-response 200 (command-list cfg crew nil))
      (json-response 404 {:error "crew not found"}))))

(defn crews-handler [request]
  (json-response 200 (sessions/crews (or (:config request) (config/snapshot "Lido HTTP request entry")) (store/registered-store))))

(defonce ^:private turn-executor
  (Executors/newCachedThreadPool
    ^java.util.concurrent.ThreadFactory (reify java.util.concurrent.ThreadFactory
      (newThread [_ task] (doto (Thread. task "lido-turn") (.setDaemon true))))))

(def MAX-ATTACHMENT-BYTES (* 20 1024 1024))

(defn- attachment-dir [session]
  (let [fs* (fs/real-fs)
        loc (store-path/resolve-session-loc (config/root) (:id session) fs*)]
    ;; Session membership is checked before this call. Resolve the actual store
    ;; location rather than reconstructing a path from user-controlled names.
    (str (or (:dir loc) (store-path/session-dir (config/root) (:crew session) (:id session))) "/attachments")))

(defn- attachment-file [id attachment-id]
  (when (and (string? attachment-id) (re-matches #"[0-9a-f]{12}" attachment-id))
    (let [dir (io/file (attachment-dir (store/get-session (store/registered-store) id)))]
      (some (fn [^java.io.File file]
              (when (and (.isFile file) (str/starts-with? (.getName file) (str attachment-id "-")))
                file)) (or (.listFiles dir) [])))))

(defn- valid-file-name? [name]
  (and (string? name) (not (str/blank? name))
       (not (str/starts-with? name "."))
       (not (re-find #"[/\\\p{Cntrl}]" name))))

(defn upload-attachment-handler [request]
  (let [id (get-in request [:route-params :id])
        session (store/get-session (store/registered-store) id)
        name (try (some-> (get-in request [:headers "x-file-name"])
                          (java.net.URLDecoder/decode "UTF-8"))
                  (catch IllegalArgumentException _ nil))
        length (some-> (get-in request [:headers "content-length"]) nonnegative-integer)]
    (cond
      (not= id (:id session)) (json-response 404 {:error "session not found"})
      (or (not (valid-file-name? name)) (> (count name) 200)) (json-response 400 {:error "unsafe file name"})
      (and length (> length MAX-ATTACHMENT-BYTES)) (json-response 413 {:error "file exceeds 20 MB"})
      :else
      (let [bytes (with-open [in (io/input-stream (:body request))]
                    (.readNBytes in (inc MAX-ATTACHMENT-BYTES)))]
        (if (> (alength bytes) MAX-ATTACHMENT-BYTES)
          (json-response 413 {:error "file exceeds 20 MB"})
          (let [short-id (subs (str/replace (str (java.util.UUID/randomUUID)) "-" "") 0 12)
                dir (io/file (attachment-dir session))
                file (io/file dir (str short-id "-" name))]
            (.mkdirs dir)
            (with-open [out (io/output-stream file)] (.write out bytes))
            (let [metadata {:id short-id :name name
                            :media-type (or (get-in request [:headers "content-type"]) "application/octet-stream")
                            :bytes (alength bytes)}]
              (spit (io/file dir (str short-id ".edn")) (pr-str metadata))
              (json-response 201 metadata))))))))

(defn attachment-handler [request]
  (let [id (get-in request [:route-params :id])
        name (get-in request [:route-params :name])]
    (if (and (= id (:id (store/get-session (store/registered-store) id)))
             (string? name) (re-matches #"[0-9a-f]{12}-[^/\\]+" name))
      (if-let [file (attachment-file id (subs name 0 12))]
        (if (= name (.getName file))
          {:status 200 :headers {"Content-Type" (or (java.net.URLConnection/guessContentTypeFromName name)
                                                    "application/octet-stream")
                                 "Cache-Control" "private, no-store"}
           :body (io/input-stream file)}
          not-found)
        not-found)
      not-found)))

(def ^:private ways-to-send #{"enter" "ctrl-enter" "cmd-enter" "button"})

(defn- log-send!
  "Records which key or button sent a message and whether it asked to join the
   running turn. Never the text; anything but a known key is left out."
  [event id body]
  (log/info event :session id :sent-by (ways-to-send (get body "sent-by")) :join (boolean (get body "join"))))

(defn- sender-of [{:keys [name display-name email via]}]
  (if (= :token via)
    {:kind :http :id name}
    (cond-> {:kind :handle :comm :lido :id name :name (or display-name name) :authenticated true}
      email (assoc :email email))))

(defn- announce-sent!
  "Shows a message on every page that has its session open. `page` is the sending page's own name for
   itself, by which it knows the message. Best effort: the message is sent whether or not pages hear of it."
  [id {:strs [text join page]} from attachments]
  (try
    (let [sender (:id from)]
      (comm/announce! (cond-> {:type "sent" :session id :text (or text "")}
                        (string? page) (assoc :page page)
                        sender (assoc :sender (or (:name from) sender) :sender-id sender)
                        (seq attachments) (assoc :attachments (sessions/attachment-views attachments))
                        (sessions/busy? (store/registered-store) id) (assoc :waits-for (if join "step" "turn")))))
    (catch Exception e
      (log/warn :lido/announce-failed :session id :error (.getMessage e)))))

(defn message-handler [request]
  (let [id (get-in request [:route-params :id])
        session (store/get-session (store/registered-store) id)]
    (cond
      (not= id (:id session)) (json-response 404 {:error "session not found"})
      :else (let [body (try (json/parse-string (if (string? (:body request))
                                                  (:body request) (slurp (:body request))))
                            (catch Exception _ nil))
                  text (get body "text")
                  ids (get body "attachments")
                  files (when (and (vector? ids) (every? string? ids))
                          (mapv #(attachment-file id %) ids))
                  from (sender-of (:isaac/principal request))
                  attachments (when (and (seq files) (every? some? files))
                                (mapv (fn [^java.io.File file]
                                        (let [metadata (edn/read-string (slurp (io/file (.getParentFile file)
                                                                                 (str (subs (.getName file) 0 12) ".edn"))))]
                                          (select-keys (assoc metadata :path (.getAbsolutePath file))
                                                       [:path :name :media-type :bytes]))) files))]
              (cond
                (or (not (map? body))
                    (and (some? text) (not (string? text)))
                    (not (contains? #{nil true false} (get body "join")))
                    (and (contains? body "attachments") (not (vector? ids)))
                    (and ids (or (nil? files) (some nil? files))))
                (json-response 400 {:error "invalid attachments or text"})
                (and (str/blank? text) (empty? files))
                (json-response 400 {:error "a message needs text"})
                :else
                (do (sessions/remember-opened! id)
                    (activity/remember-written! id)
                    (activity/seen! id)
                    (log-send! :lido/message-sent id body)
                    (announce-sent! id body from attachments)
                    (.execute turn-executor
                              ^Runnable (fn []
                                          ;; What already waits goes in first, in the order it was sent.
                                          (when (get body "join") (queue/join-waiting! id))
                                          (agent/dispatch! (cond-> {:session-key id :input (or text "") :crew (:crew session)
                                                                 :origin {:kind :lido}
                                                                 :mid-turn-input (if (get body "join") :join :queue)
                                                                 :from from
                                                                 :comm (if (str/starts-with? (or text "") "/")
                                                                                           (comm/live-command (or (second (re-find #"^/([^\s]+)" text)) ""))
                                                                                           comm/live)
                                                                 :config (or (:config request) (config/snapshot "Lido HTTP request entry"))}
                                                            (seq attachments) (assoc :attachments attachments)))))
                    (json-response 202 {:session id})))))))

(defn join-handler
  "Gives the session's waiting messages to its running turn, which reads them after the step it is on."
  [request]
  (let [id (get-in request [:route-params :id])]
    (if-not (= id (:id (store/get-session (store/registered-store) id)))
      (json-response 404 {:error "session not found"})
      (let [body (try (json/parse-string (if (string? (:body request)) (:body request) (some-> (:body request) slurp)))
                      (catch Exception _ nil))]
        (log-send! :lido/join-asked id (assoc (if (map? body) body {}) "join" true))
        (let [joined (queue/join-waiting! id)]
          (when (pos? (or joined 0)) (comm/announce! {:type "joining" :session id}))
          (json-response 200 {:joined joined}))))))

(defn cancel-handler
  "Stops the session's running turn, as `isaac sessions cancel` does: the marker is the durable
   signal, and the turn is interrupted too because Lido shares its process. Messages waiting
   behind it keep their turns, and with nothing running nothing is left for a later turn."
  [request]
  (let [id (get-in request [:route-params :id])
        session-store (store/registered-store)]
    (if-not (= id (:id (store/get-session session-store id)))
      (json-response 404 {:error "session not found"})
      (let [running? (store/running-turn? session-store id)]
        (when running?
          (store/request-cancel! session-store id)
          (cancellation/cancel! id))
        (json-response 200 {:cancelled running?})))))

(defn unblock-handler
  "Lets a session whose conversation couldn't be shortened take turns again, as `isaac sessions unblock` does."
  [request]
  (let [id (get-in request [:route-params :id])
        session-store (store/registered-store)]
    (if-not (= id (:id (store/get-session session-store id)))
      (json-response 404 {:error "session not found"})
      (json-response 200 {:unblocked (boolean (store/unblock! session-store id))}))))

(defn seen-handler
  "The reader has looked at the session, so it no longer waits for them."
  [request]
  (let [id (get-in request [:route-params :id])]
    (if-not (= id (:id (store/get-session (store/registered-store) id)))
      (json-response 404 {:error "session not found"})
      (do (activity/seen! id)
          (json-response 200 {:seen id})))))

(defonce ^:private heartbeat-executor (Executors/newSingleThreadScheduledExecutor
                                       (reify java.util.concurrent.ThreadFactory
                                         (newThread [_ task] (doto (Thread. task "lido-heartbeat") (.setDaemon true))))))

(defn events-handler [request]
  (httpkit/as-channel request
    {:on-open (fn [channel]
                (let [closed? (atom false)
                      send! (fn [event]
                              (when-not @closed?
                                (when-not (httpkit/send! channel (str (json/generate-string event) "\n") false)
                                  (reset! closed? true))))
                      unsubscribe (comm/subscribe! send!)
                      heartbeat (.scheduleAtFixedRate heartbeat-executor
                                                      #(send! {:type "heartbeat"}) 15 15 TimeUnit/SECONDS)]
                  (httpkit/send! channel {:status 200
                                          :headers {"Content-Type" "application/x-ndjson"
                                                    "Cache-Control" "no-cache"}
                                          :body "{\"type\":\"heartbeat\"}\n"} false)
                  (send! {:type "version" :version @page-version})
                  (httpkit/on-close channel (fn [_] (reset! closed? true)
                                              (unsubscribe) (.cancel heartbeat false)))))}))

;; All API doors share the same method policy; the host still authenticates and
;; checks :lido scope before invoking these route handlers.
(defn api-settings-handler [request] (api-handler settings-handler request))
(defn api-events-handler [request] (api-handler events-handler request))
(defn api-upload-attachment-handler [request] (api-handler upload-attachment-handler request))
(defn api-attachment-handler [request] (api-handler attachment-handler request))
(defn api-message-handler [request] (api-handler message-handler request))
(defn api-join-handler [request] (api-handler join-handler request))
(defn api-cancel-handler [request] (api-handler cancel-handler request))
(defn api-unblock-handler [request] (api-handler unblock-handler request))
(defn api-seen-handler [request] (api-handler seen-handler request))
(defn api-commands-handler [request] (api-handler commands-handler request))
(defn api-session-commands-handler [request] (api-handler session-commands-handler request))
(defn api-list-sessions-handler [request] (api-handler list-sessions-handler request))
(defn api-create-session-handler [request] (api-handler create-session-handler request))
(defn api-rename-session-handler [request] (api-handler rename-session-handler request))
(defn api-open-session-handler [request] (api-handler open-session-handler request))
(defn api-crews-handler [request] (api-handler crews-handler request))
(defn api-widgets-handler [request] (api-handler widgets-handler request))
(defn api-me-handler [request] (api-handler me-handler request))
