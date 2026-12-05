(ns isaac.lido.http
  "Lido's doors on the HTTP host: the page shell, its static files, the page's
   own namespaces (served as source for Scittle), and the widget list."
  (:require [cheshire.core :as json]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [isaac.lido.widgets :as widgets]))

(def ^:private public-root "isaac/lido/public/")
(def ^:private ui-root "isaac/lido/ui/")

(def ^:private content-types
  {"html"        "text/html; charset=utf-8"
   "css"         "text/css; charset=utf-8"
   "js"          "text/javascript; charset=utf-8"
   "cljs"        "text/plain; charset=utf-8"
   "cljc"        "text/plain; charset=utf-8"
   "json"        "application/json"
   "svg"         "image/svg+xml"
   "png"         "image/png"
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
     :body    (slurp url)}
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
