#!/usr/bin/env bb
;; Runs Lido's page specs inside Scittle in headless Chrome.
;;
;; Serves the module's real page files (resources/, src/isaac/lido/ui/), the
;; specs and speclj's own sources (from the speclj jar on the classpath; speclj
;; runs in Scittle since 3.14) on a free localhost port, opens
;; spec-browser/index.html in headless Chrome, and reads the results the page
;; mirrors into <pre id="out">. Exits 1 on any failure, Scittle error, or if
;; the run never finishes.
;;
;;   bb browser-spec              # CHROME=/path/to/chrome to pick a browser
(require '[cheshire.core]
         '[babashka.fs :as fs]
         '[babashka.process :as p]
         '[clojure.java.io :as io]
         '[clojure.string :as str]
         '[org.httpkit.server :as http])

(def mounts
  [["/lido/public/" "resources/isaac/lido/public/"]
   ["/lido/ui/"     "src/isaac/lido/ui/"]
   ["/spec-browser/" "spec-browser/"]
   ["/spec/"        "spec/"]
   ["/fixtures/"    "spec-browser/fixtures/"]])

(def widget-list
  ;; One widget that loads, and one whose script is missing.
  "{\"widgets\":[{\"id\":\"marigold/beacon\",\"title\":\"Beacon\",\"src\":\"/fixtures/beacon_widget.cljs\"},
                 {\"id\":\"marigold/ghost\",\"title\":\"Ghost\",\"src\":\"/fixtures/ghost_widget.cljs\"}]}")

(def observed-authorization (atom nil))
(def observed-session-request (atom nil))
(def observed-message-request (atom nil))
(def event-stream-connections (atom 0))
(def opened-harbor (atom false))
(def session-list "{\"sessions\":[{\"id\":\"lido-beacon\",\"title\":\"Beacon\",\"crew\":\"cordelia\"}]}")
(def conversation "{\"id\":\"lido-beacon\",\"title\":\"Beacon\",\"before\":30,\"messages\":[{\"role\":\"user\",\"text\":\"Is the beacon lit?\"},{\"role\":\"ack\",\"text\":\"On it.\"}]}")

(def content-types {"html" "text/html" "js" "text/javascript" "css" "text/css" "json" "application/json"})

(defn- file-response [path]
  (let [f (fs/file path)]
    (if (and (fs/regular-file? f) (not (str/includes? path "..")))
      {:status 200 :headers {"Content-Type" (get content-types (fs/extension f) "text/plain")} :body f}
      {:status 404 :body "Not found"})))

(defn handler [{:keys [uri headers request-method body query-string]}]
  (cond
    (#{"/" "/lido"} uri)       (file-response "spec-browser/index.html")
    (or (= uri "/lido/api/commands") (str/ends-with? uri "/commands"))
    {:status 200 :headers {"Content-Type" "application/json"}
     :body "{\"commands\":[{\"name\":\"crew\",\"description\":\"Show or switch crew\"},{\"name\":\"status\",\"description\":\"Show session status\"}]}"}
    (= uri "/lido/api/observed") {:status 200 :body (or @observed-authorization "none")}
    (= uri "/lido/sign-in") {:status 200 :headers {"Content-Type" "application/json"}
                            ;; The second method is not Google's, so no page loads Google's script from the network.
                            :body "{\"methods\":[{\"type\":\"token\"},{\"type\":\"oidc\",\"id\":\"lantern-staff\",\"issuer\":\"https://accounts.lantern.test\",\"client-id\":\"harbor-client\"}]}"}
    (= uri "/lido/api/me") {:status 200 :headers {"Content-Type" "application/json"} :body "{\"id\":\"phone\",\"name\":\"phone\",\"method\":\"token\"}"}
    (= uri "/lido/api/settings") {:status 200 :headers {"Content-Type" "application/json"} :body "{\"text\":{}}"}
    (= uri "/lido/api/crews") {:status 200 :headers {"Content-Type" "application/json"}
                                 :body "{\"crews\":[\"cordelia\",\"atticus\"],\"default\":\"cordelia\"}"}
    (= uri "/lido/api/observed-message") {:status 200 :body (or @observed-message-request "none")}
    (= uri "/lido/api/observed-stream") {:status 200 :body (str @event-stream-connections)}
    (= uri "/lido/api/events")
    (do (swap! event-stream-connections inc)
        {:status 200 :headers {"Content-Type" "application/x-ndjson"}
         :body "{\"type\":\"heartbeat\"}\n"})
    (= uri "/lido/api/sessions/lido-new/messages")
    (do (reset! observed-message-request (slurp body))
        {:status 202 :headers {"Content-Type" "application/json"} :body "{\"session\":\"lido-new\"}"})
    (= uri "/lido/api/sessions/lido-beacon/title")
    (let [title (:title (cheshire.core/parse-string (slurp body) true))]
      {:status 200 :headers {"Content-Type" "application/json"}
       :body (cheshire.core/generate-string {:id "lido-beacon" :crew "cordelia" :title title :label (or (not-empty title) "Is the beacon lit?")})})
    (= uri "/lido/api/sessions/lido-beacon/messages")
    (do (reset! observed-message-request (slurp body))
        {:status 202 :headers {"Content-Type" "application/json"}
         :body "{\"session\":\"lido-beacon\"}"})
    (and (= uri "/lido/api/sessions/lido-beacon") (= query-string "before=30"))
    {:status 200 :headers {"Content-Type" "application/json"}
     :body "{\"before\":null,\"messages\":[{\"role\":\"user\",\"text\":\"Older beacon report\"}]}"}
    (= uri "/lido/api/sessions/lido-beacon") {:status 200 :headers {"Content-Type" "application/json"} :body conversation}
    ;; A server that is restarting: the proxy in front of it answers for it.
    (= uri "/lido/api/sessions/lido-restarting/messages") {:status 502 :body "Bad Gateway"}
    (= uri "/lido/api/sessions/harbor")
    (do (reset! opened-harbor true)
        {:status 200 :headers {"Content-Type" "application/json"} :body "{\"messages\":[]}"})
    (= uri "/lido/api/sessions/lido-new") {:status 200 :headers {"Content-Type" "application/json"} :body "{\"messages\":[]}"}
    (and (= uri "/lido/api/sessions") (str/starts-with? (or query-string "") "crew="))
    (let [crew (second (re-find #"crew=([^&]+)" query-string))
          limit (or (some-> (re-find #"limit=(\d+)" query-string) second parse-long) 5)
          sessions (if (= crew "cordelia")
                     [{:id "lido-beacon" :label "Beacon" :crew crew :comm "lido"}
                      {:id "discord-417" :label "Lantern" :crew crew :comm "discord"}
                      {:id "extra" :label "Extra" :crew crew :comm "cli"}
                      {:id "four" :label "Fourth" :crew crew :comm "cli"}
                      {:id "five" :label "Fifth" :crew crew :comm "cli"}
                      {:id "six" :label "Sixth" :crew crew :comm "cli"}]
                     [{:id "harbor" :label "Harbor" :crew crew :comm "cli"}])]
      {:status 200 :headers {"Content-Type" "application/json"}
       :body (cheshire.core/generate-string {:sessions (vec (take limit sessions)) :more (> (count sessions) limit)})})
    (= uri "/lido/api/sessions")
    (if (= :post request-method)
      (do (reset! observed-session-request {:authorization (get headers "authorization") :body (slurp body)})
          {:status 201 :headers {"Content-Type" "application/json"}
           :body "{\"id\":\"lido-new\",\"label\":\"New session\",\"crew\":\"atticus\"}"})
      {:status 200 :headers {"Content-Type" "application/json"}
       :body (if (= query-string "q=harbor")
               "{\"sessions\":[{\"id\":\"harbor\",\"label\":\"Harbor\",\"crew\":\"atticus\"}]}"
               (if @opened-harbor
                 "{\"sessions\":[{\"id\":\"harbor\",\"label\":\"Harbor\",\"crew\":\"atticus\"},{\"id\":\"lido-beacon\",\"label\":\"Beacon\",\"crew\":\"cordelia\"}]}"
                 session-list))})
    (= uri "/lido/api/observed-session") {:status 200 :body (or (:body @observed-session-request) "none")}
    (= uri "/lido/api/widgets")
    (do (reset! observed-authorization (get headers "authorization"))
        (cond
          (= "Bearer refused" @observed-authorization) {:status 401 :body "Refused"}
          (= "Bearer phone-secret" @observed-authorization)
          {:status 200 :headers {"Content-Type" "application/json"} :body widget-list}
          :else {:status 401 :body "Missing token"}))
    (str/starts-with? uri "/speclj/")                       ; speclj's sources, straight from its jar
    (if-let [r (and (not (str/includes? uri "..")) (io/resource (subs uri 1)))]
      {:status 200 :headers {"Content-Type" "text/plain"} :body (slurp r)}
      {:status 404 :body "Not found"})
    :else (if-let [[prefix dir] (first (filter #(str/starts-with? uri (first %)) mounts))]
            (file-response (str dir (subs uri (count prefix))))
            {:status 404 :body "Not found"})))

(defn- free-port []
  (with-open [s (java.net.ServerSocket. 0)] (.getLocalPort s)))

(defn- chrome []
  (or (System/getenv "CHROME")
      (first (filter fs/executable?
                     ["/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
                      "/Applications/Chromium.app/Contents/MacOS/Chromium"]))
      (some #(some-> (fs/which %) str) ["google-chrome" "google-chrome-stable" "chromium" "chromium-browser"])
      (do (println "browser-spec: no Chrome found; set CHROME=/path/to/chrome") (System/exit 1))))

(defn- page-output [dom]
  (when-let [[_ body] (re-find #"(?s)<pre id=\"out\">(.*?)</pre>" dom)]
    (-> body (str/replace "&lt;" "<") (str/replace "&gt;" ">") (str/replace "&quot;" "\"")
        (str/replace "&#39;" "'") (str/replace "&amp;" "&"))))

(let [port   (free-port)
      stop   (http/run-server handler {:ip "127.0.0.1" :port port})
      result (try
               (p/shell {:out :string :err :string :continue true}
                        (chrome) "--headless=new" "--disable-gpu" "--no-sandbox" "--no-first-run"
                        "--virtual-time-budget=30000" "--dump-dom" (str "http://127.0.0.1:" port "/lido"))
               (finally (stop)))
      out    (or (page-output (:out result)) "")
      [_ failures] (re-find #"LIDO-BROWSER-SPECS failures=(\d+)" out)]
  (println (str/trim (str/replace out #"LIDO-BROWSER-SPECS failures=\d+" "")))
  (cond
    (nil? failures)
    (do (println "\nbrowser-spec: the run did not finish. Chrome said:")
        (println (str/trim (:err result)))
        (System/exit 1))

    (or (pos? (parse-long failures)) (re-find #"(?m)^(UNCAUGHT|ERROR: -----)" out))
    (System/exit 1)

    :else (System/exit 0)))
