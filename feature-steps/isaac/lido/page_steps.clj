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

(defn open-page [session crew]
  (g/assoc! :page (assoc actions/initial-state :token "feature-token" :current session :session-crew crew)))

(defn tool-display [level]
  (g/update! :page assoc :tool-display (keyword level)))

(defn messages [table]
  (g/update! :page assoc :messages
             (mapv (fn [row]
                     (let [m (zipmap (map keyword (:headers table)) row)]
                       (cond-> {:role (keyword (:role m))}
                         (seq (:id m)) (assoc :id (:id m))
                         (seq (:tool m)) (assoc :tool (:tool m))
                         (seq (:summary m)) (assoc :summary (:summary m))
                         (seq (:status m)) (assoc :status (:status m))
                         (seq (:text m)) (assoc :text (:text m))))) (:rows table))))

(defn render-page []
  (g/assoc! :page-tree (views/page (g/get :page) [])))

(defn apply-page-action [action]
  (g/update! :page actions/apply-action (read-string action) {})
  (render-page))

(defn- elements [selector]
  (let [[tag & classes] (str/split selector #"\.")]
    (filter (fn [node]
              (and (vector? node) (keyword? (first node))
                   (let [[node-tag & node-classes] (str/split (name (first node)) #"\.")
                         attr-classes (str/split (or (:class (second node)) "") #"\s+")]
                     (and (= tag node-tag)
                          (every? (set (concat node-classes attr-classes)) classes)))))
            (tree-seq #(or (vector? %) (seq? %)) seq (g/get :page-tree)))))

(defn- full-text [node]
  (apply str (filter string? (tree-seq #(or (vector? %) (seq? %)) seq node))))

(defn page-shows [table]
  (doseq [row (:rows table)
          :let [expected (zipmap (:headers table) row)
                selector (get expected "element")]]
    (g/should (some (fn [node]
                      (and (= (get expected "text")
                              (str/trim (if (str/starts-with? selector "li.tool-call")
                                          (some->> (tree-seq #(or (vector? %) (seq? %)) seq node)
                                                   (filter (fn [n] (and (vector? n) (= :span.tool-summary (first n)))))
                                                   first full-text)
                                          (full-text node))))
                           (every? (fn [key] (or (not (contains? expected key))
                                                 (= (get expected key) (get (second node) (keyword key)))))
                                   ["href" "target"]))) (elements selector)))))

(defn page-shows-no [selector]
  (g/should (empty? (elements selector))))

(defgiven "the page holds a reply from {crew:string}:" isaac.lido.page-steps/reply)
(defgiven "the page has session {session:string} open with {crew:string}" isaac.lido.page-steps/open-page)
(defgiven "the page's tool display is {level:string}" isaac.lido.page-steps/tool-display)
(defgiven "the page holds the messages:" isaac.lido.page-steps/messages)
(defwhen "the page renders the conversation" isaac.lido.page-steps/render-page)
(defwhen #"the page applies the action (\[.+\])" isaac.lido.page-steps/apply-page-action)
(defthen "the page shows:" isaac.lido.page-steps/page-shows)
(defthen "the page shows no {selector:string} element" isaac.lido.page-steps/page-shows-no)
