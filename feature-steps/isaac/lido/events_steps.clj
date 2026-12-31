(ns isaac.lido.events-steps
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [gherclj.core :as g :refer [defgiven defthen helper!]]
            [isaac.http.http :as server-http]
            [isaac.http.routes :as routes]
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
    (when-let [socket (g/get :lido-socket)] (.close socket))
    (when-let [activity (g/get :lido-activity)] (component/stop activity))
    (when-let [instance (g/get :lido-fallback-server)] (server/server-stop! instance))))

(defn open-stream []
  (grover/install-test-fixture!)
  (let [cfg (or (g/get :feature-config) (loader/snapshot "feature stream"))]
    (config/dangerously-install-config!
      (-> cfg
          (assoc-in [:models "echo"] {:model "echo" :provider "grover" :context-window 32768})
          (assoc-in [:providers "grover"] {:api "grover"})
          (assoc-in [:defaults :crew :tools :directories :allow] [:cwd :quarters])) "feature stream"))
  (routes/register-route! :get "/lido/api/events" lido-http/events-handler :lido)
  (let [events (atom [])
        ready (promise)
        port (or (g/get :server-port)
                 (let [instance (server/run-server (server-http/create-handler)
                                                   {:ip "127.0.0.1" :port 0 :legacy-return-value? false})]
                   (g/assoc! :lido-fallback-server instance)
                   ;; This bare server starts no components, as the real one does from the manifest.
                   (g/assoc! :lido-activity (component/start (component-factory/create :lido-activity {})))
                   (server/server-port instance)))
        socket (java.net.Socket. "127.0.0.1" port)]
    (g/assoc! :lido-socket socket)
    (g/assoc! :lido-events events)
    (g/assoc! :lido-stream
      (doto (Thread.
        (fn []
        (try
          (let [writer (java.io.PrintWriter. (.getOutputStream socket) true)
                reader (java.io.BufferedReader. (java.io.InputStreamReader. (.getInputStream socket)))]
            (.print writer (str "GET /lido/api/events HTTP/1.1\r\nHost: 127.0.0.1:" port "\r\nConnection: close\r\n\r\n"))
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
        (.start)))
    (let [result (deref ready 5000 nil)]
      (when-not (= 200 result)
        (throw (ex-info "Lido stream failed to connect" {:response result}))))))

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
