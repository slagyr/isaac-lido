(ns isaac.lido.events-steps
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.http.http :as server-http]
            [isaac.http.routes :as routes]
            [isaac.agent.comm.protocol :as comm]
            [isaac.agent.session.store.spi :as store]
            [isaac.lido.comm :as lido]
            [isaac.lido.http :as lido-http]
            [isaac.agent.llm.api.grover :as grover]
            [isaac.foundation.component.factory :as component-factory]
            [isaac.foundation.component.protocol :as component]
            [isaac.lido.component]
            [isaac.foundation.config.api :as config]
            [isaac.foundation.config.loader :as loader]
            [org.httpkit.server :as server]))

(helper! isaac.lido.events-steps)

(defn- await-turns-over!
  "A scenario may end while its turn still runs. Left alone, that turn ends during a later
   scenario, whose stream then delivers the wrong turn-end."
  []
  (let [turns @#'lido-http/turn-executor
        deadline (+ (System/currentTimeMillis) 5000)]
    (while (pos? (.getActiveCount ^java.util.concurrent.ThreadPoolExecutor turns))
      (when (< deadline (System/currentTimeMillis))
        (throw (ex-info "a Lido turn is still running after its scenario" {})))
      (Thread/sleep 10))))

(g/after-scenario
  (fn []
    (await-turns-over!)
    (doseq [socket (g/get :lido-sockets)] (.close socket))
    (when-let [activity (g/get :lido-activity)] (component/stop activity))
    (when-let [instance (g/get :lido-fallback-server)] (server/server-stop! instance))))

(defn- start-stream-server [opts]
  (grover/install-test-fixture!)
  (let [cfg (or (g/get :feature-config) (loader/snapshot "feature stream"))]
    (config/dangerously-install-config!
      (-> cfg
          (assoc-in [:models "echo"] {:model "echo" :provider "grover" :context-window 32768})
          (assoc-in [:providers "grover"] {:api "grover"})
          (assoc-in [:defaults :crew :tools :directories :allow] [:cwd :quarters])) "feature stream"))
  (routes/register-route! :get "/lido/api/events"
                          (if opts lido-http/api-events-handler lido-http/events-handler) :lido)
  (or (g/get :server-port)
      (let [instance (server/run-server (server-http/create-handler (or opts {}))
                                        {:ip "127.0.0.1" :port 0 :legacy-return-value? false})]
        (g/assoc! :lido-fallback-server instance)
        ;; This bare server starts no components, as the real one does from the manifest.
        (g/assoc! :lido-activity (component/start (component-factory/create :lido-activity {})))
        (server/server-port instance))))

(defn- listen! [port token]
  (let [events (atom [])
        ready (promise)
        socket (java.net.Socket. "127.0.0.1" port)]
    (g/assoc! :lido-sockets (conj (g/get :lido-sockets) socket))
    (doto (Thread.
        (fn []
        (try
          (let [writer (java.io.PrintWriter. (.getOutputStream socket) true)
                reader (java.io.BufferedReader. (java.io.InputStreamReader. (.getInputStream socket)))]
            (.print writer (str "GET /lido/api/events HTTP/1.1\r\nHost: 127.0.0.1:" port "\r\n"
                                (when token (str "Authorization: Bearer " token "\r\n"))
                                "Connection: close\r\n\r\n"))
            (.flush writer)
            (let [status (.readLine reader)]
              (deliver ready (if (str/includes? status " 200 ") 200 status)))
            (loop [line (.readLine reader)]
              (when (seq line) (recur (.readLine reader))))
            (doseq [line (line-seq reader)]
              (when (str/starts-with? line "{")
                (swap! events conj (json/parse-string line true)))))
          (catch Exception e (deliver ready e)))))
        (.setDaemon true)
        (.start))
    (let [result (deref ready 5000 nil)]
      (when-not (= 200 result)
        (throw (ex-info "Lido stream failed to connect" {:response result}))))
    events))

(defn open-stream []
  (g/assoc! :lido-events (listen! (start-stream-server nil) nil)))

(defn stream-delivers [table]
  (let [expected (mapv (fn [row] (into {} (keep (fn [[k v]] (when-not (str/blank? v) [(keyword k) v]))
                                          (map vector (:headers table) row))))
                       (:rows table))
        deadline (+ (System/currentTimeMillis) 5000)]
    (loop []
      (let [remaining (reduce (fn [rows event]
                                (if (and (seq rows) (every? (fn [[k v]] (= v (get event k))) (first rows)))
                                  (subvec rows 1) rows)) expected @(g/get :lido-events))]
        (if (empty? remaining)
          (g/should= [] (if (empty? remaining) remaining {:remaining remaining :received @(g/get :lido-events)}))
          (if (< (System/currentTimeMillis) deadline)
            (do (Thread/sleep 10) (recur))
            (g/should= [] (if (empty? remaining) remaining {:remaining remaining :received @(g/get :lido-events)}))))))))

(defgiven "the client opens the Lido event stream" isaac.lido.events-steps/open-stream)
(defthen "the Lido event stream delivers:" isaac.lido.events-steps/stream-delivers)

(defn two-readers [a b]
  (let [opts (g/get :server-handler-opts)
        cfg ((:cfg-fn opts))
        port (start-stream-server (assoc opts :cfg-fn (constantly cfg)))]
    (g/assoc! :readers (mapv #(listen! port %) [a b]))))

(def private-call {:type "toolCall" :name "agenda__record" :id "private-call"
                   :arguments {:what "Inspect cargo" :when "at dawn"}})

(defn finish-tools [session]
  (doseq [[call result] [[private-call "private-receipt"]
                         [{:name "fs__read" :id "lamp" :arguments {:path "lamp.txt"}} "lit"]]]
    (comm/on-tool-call lido/live session call)
    (comm/on-tool-result lido/live session call result))
  (comm/on-reply lido/live session "Ready."))

(defn only-public []
  (doseq [events (g/get :readers)]
    (g/assoc! :lido-events events)
    (stream-delivers {:headers ["type" "text"] :rows [["reply" "Ready."]]})
    (g/should= [{:type "tool-call" :tool "fs__read" :id "lamp" :summary "read lamp.txt"}
                {:type "tool-result" :tool "fs__read" :id "lamp" :status "ok" :result "lit"}
                {:type "reply" :text "Ready."}]
               (mapv #(dissoc % :session :at) (remove #(#{"heartbeat" "version"} (:type %)) @events)))))

(defn with-private-history [session]
  (doseq [message [{:role "user" :content "Status?"}
                   {:role "assistant" :content [private-call]}
                   {:role "toolResult" :id "private-call" :content "private-receipt"}
                   {:role "assistant" :content "Ready."}]]
    (store/append-message! (store/registered-store) session message)))

(defn public-history []
  (let [body (:body (g/get :http-response))
        history (json/parse-string body true)]
    (g/should= ["Status?" "Ready."] (mapv :text (:messages history)))
    (doseq [private ["agenda__" "private-call" "private-receipt" "Inspect cargo" "at dawn"]]
      (g/should= false (str/includes? body private)))))

(defgiven "two Lido streams authenticated with \"{a:string}\" and \"{b:string}\"" isaac.lido.events-steps/two-readers)
(defwhen "private Agenda and ordinary tool calls finish on \"{session:string}\"" isaac.lido.events-steps/finish-tools)
(defthen "both streams contain only the ordinary call and its result before the reply" isaac.lido.events-steps/only-public)
(defgiven "session \"{session:string}\" contains a private Agenda call between two ordinary messages" isaac.lido.events-steps/with-private-history)
(defthen "the public session history contains only the two ordinary messages" isaac.lido.events-steps/public-history)
