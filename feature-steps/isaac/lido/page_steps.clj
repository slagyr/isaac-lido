(ns isaac.lido.page-steps
  (:require [clojure.string :as str]
            [gherclj.core :as g :refer [defgiven defwhen defthen helper!]]
            [isaac.lido.ui.actions :as actions]
            [isaac.lido.ui.views :as views]))

(helper! isaac.lido.page-steps)

(defn reply [crew text]
  (g/assoc! :page (-> actions/initial-state
                      (assoc :token "feature-token" :current "reply" :session-crew crew)
                      (actions/apply-action [:stream/event]
                                            {:value {:type "reply" :session "reply" :text text}}))))

(defn render []
  (g/assoc! :view (views/page (g/get :page) [])))

(defn- elements [selector]
  (let [[tag class] (str/split selector #"\.")]
    (->> (tree-seq #(or (vector? %) (seq? %)) seq (g/get :view))
         (filter vector?)
         (filter (fn [node]
                   (when (keyword? (first node))
                     (let [[node-tag & classes] (str/split (name (first node)) #"\.")]
                       (and (= tag node-tag) (or (nil? class) (some #{class} classes))))))))))

(defn- text-of [node]
  (apply str (filter string? (tree-seq #(or (vector? %) (seq? %)) seq node))))

(defn shows [table]
  (doseq [row (:rows table)
          :let [expected (zipmap (:headers table) row)
                matches (elements (get expected "element"))]]
    (g/should (some (fn [node]
                      (and (= (get expected "text") (str/trim (text-of node)))
                           (every? (fn [key] (or (not (contains? expected key))
                                                 (= (get expected key) (get (second node) (keyword key)))))
                                   ["href" "target"]))) matches))))

(defn hides [selector]
  (g/should= nil (seq (elements selector))))

(defgiven "the page holds a reply from {crew:string}:" isaac.lido.page-steps/reply)
(defwhen "the page renders the conversation" isaac.lido.page-steps/render)
(defthen "the page shows:" isaac.lido.page-steps/shows)
(defthen "the page shows no {selector:string} element" isaac.lido.page-steps/hides)
