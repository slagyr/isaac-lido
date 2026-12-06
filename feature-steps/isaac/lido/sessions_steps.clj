(ns isaac.lido.sessions-steps
  (:require [cheshire.core :as json]
            [clojure.string :as str]
            [gherclj.core :as g :refer [defthen helper!]]))

(helper! isaac.lido.sessions-steps)

(defn response-json-contains [table]
  (let [body (json/parse-string (:body (g/get :http-response)))]
    (doseq [[path expected] (:rows table)]
      (let [segments (mapv #(if (re-matches #"[0-9]+" %) (parse-long %) %) (str/split path #"\."))]
        (g/should= (json/parse-string expected) (get-in body segments))))))

(defthen "the response JSON contains:" isaac.lido.sessions-steps/response-json-contains)
