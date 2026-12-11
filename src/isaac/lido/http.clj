(ns isaac.lido.http
  "Lido HTTP doors: page, session API, and a live NDJSON stream."
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [ring.util.codec :as codec]
            [isaac.agent.api :as agent]
            [isaac.agent.slash.registry :as slash]
            [isaac.agent.session.store.spi :as store]
            [isaac.foundation.config.loader :as config]
            [isaac.foundation.fs :as fs]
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

(defn message-handler [request]
  (let [id (get-in request [:route-params :id])
        session (store/get-session (store/registered-store) id)]
    (cond
      (not= id (:id session)) (json-response 404 {:error "session not found"})
      :else (let [text (try (get (json/parse-string (if (string? (:body request))
                                                     (:body request) (slurp (:body request)))) "text")
                           (catch Exception _ nil))]
              (if (or (not (string? text)) (str/blank? text))
                (json-response 400 {:error "a message needs text"})
                (do (sessions/remember-opened! id)
                    (.execute turn-executor
                              ^Runnable (fn [] (agent/dispatch! {:session-key id :input text :crew (:crew session)
                                                                 :origin {:kind :lido}
                                                                 :from (let [{:keys [name display-name email via]} (:isaac/principal request)]
                                                                         (if (= :token via)
                                                                           {:kind :http :id name}
                                                                           (cond-> {:kind :handle :comm :lido :id name
                                                                                    :name (or display-name name) :authenticated true}
                                                                             email (assoc :email email))))
                                                                 :comm (if (str/starts-with? text "/")
                                                                                           (comm/live-command (or (second (re-find #"^/([^\s]+)" text)) ""))
                                                                                           comm/live)
                                                                 :config (or (:config request) (config/snapshot "Lido HTTP request entry"))})))
                    (json-response 202 {:session id})))))))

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
                  (send! {:type "heartbeat"})
                  (httpkit/on-close channel (fn [_] (reset! closed? true)
                                              (unsubscribe) (.cancel heartbeat false)))))}))

;; All API doors share the same method policy; the host still authenticates and
;; checks :lido scope before invoking these route handlers.
(defn api-settings-handler [request] (api-handler settings-handler request))
(defn api-events-handler [request] (api-handler events-handler request))
(defn api-message-handler [request] (api-handler message-handler request))
(defn api-commands-handler [request] (api-handler commands-handler request))
(defn api-session-commands-handler [request] (api-handler session-commands-handler request))
(defn api-list-sessions-handler [request] (api-handler list-sessions-handler request))
(defn api-create-session-handler [request] (api-handler create-session-handler request))
(defn api-rename-session-handler [request] (api-handler rename-session-handler request))
(defn api-open-session-handler [request] (api-handler open-session-handler request))
(defn api-crews-handler [request] (api-handler crews-handler request))
(defn api-widgets-handler [request] (api-handler widgets-handler request))
(defn api-me-handler [request] (api-handler me-handler request))
