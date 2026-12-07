#!/usr/bin/env bb
;; Lido's prototypes: each part of the page in all its states, for refining the UI.
;;
;; Serves the module's real page files (resources/, src/isaac/lido/ui/) and
;; the prototypes (prototypes/) on localhost. Every specimen renders the real
;; views with the real CSS and skin, so a style change seen here is the
;; change that ships. No server, no token, no network: actions apply locally.
;;
;;   bb proto              # http://localhost:8791
;;   bb proto 9000         # another port
(require '[babashka.fs :as fs]
         '[clojure.string :as str]
         '[org.httpkit.server :as http])

(def mounts
  [["/lido/public/" "resources/isaac/lido/public/"]
   ["/lido/ui/"     "src/isaac/lido/ui/"]
   ["/prototypes/"  "prototypes/"]])

(def content-types {"html" "text/html" "js" "text/javascript" "css" "text/css"
                    "cljs" "text/plain" "cljc" "text/plain" "svg" "image/svg+xml"})

(defn- file-response [path]
  (let [f (fs/file path)]
    (if (and (fs/regular-file? f) (not (str/includes? path "..")))
      {:status 200 :headers {"Content-Type" (get content-types (fs/extension f) "text/plain")
                             "Cache-Control" "no-store"}
       :body f}
      {:status 404 :body "Not found"})))

(defn handler [{:keys [uri]}]
  (if (= "/" uri)
    (file-response "prototypes/index.html")
    (if-let [[prefix dir] (first (filter #(str/starts-with? uri (first %)) mounts))]
      (file-response (str dir (subs uri (count prefix))))
      {:status 404 :body "Not found"})))

(let [port (or (some-> (first *command-line-args*) parse-long) 8791)]
  (http/run-server handler {:port port :ip "127.0.0.1"})
  (println (str "Lido prototypes: http://localhost:" port))
  @(promise))
